package com.cashflow.app

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSmsDataPurgeStore
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.feature.settings.PrivacyAndDataViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class Phase7SmsPurgeAndReleaseVerificationTest {

    private lateinit var context: Context
    private lateinit var db: CashFlowDatabase
    private var nowEpochMs = 1_764_500_000_000L
    private var nowElapsedMs = 50_000L

    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = nowElapsedMs
    }
    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var auditStore: SecurityEventAuditStore
    private lateinit var eventLogger: SecurityEventLoggerImpl

    @Before
    fun setup() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(wallClock).seedIfNeeded(db, nowEpochMs)

        sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        auditStore = SecurityEventAuditStore { db }
        eventLogger = SecurityEventLoggerImpl(wallClock, NoOpSafeLogger).apply {
            attachPersistentSink(auditStore)
        }
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun purgeSmsImportedDataAtomic_deletesOnlySmsRecordsPreservesManualAndUserConfigAndReconcilesBalances(): Unit =
        runBlocking {
            val accountRepo = RoomAccountRepository { db }
            val txnRepo = RoomTransactionRepository { db }
            val snapshotRepo = RoomBalanceSnapshotRepository { db }
            val smsAuditRepo = RoomSmsAuditRepository { db }
            val clarificationRepo = RoomClarificationRepository { db }
            val merchantRepo = RoomMerchantRepository { db }
            val subRepo = RoomSubscriptionRepository { db }
            val budgetGoalRepo = RoomBudgetGoalRepository { db }
            val categoryRepo = RoomCategoryRepository { db }
            val purgeStore = RoomSmsDataPurgeStore { db }

            // 1. Confirmed user accounts (Savings + Credit Card)
            accountRepo.upsert(
                Account(
                    id = "acc_sav",
                    name = "HDFC Savings",
                    accountType = AccountType.SAVINGS,
                    openingBalanceMinor = 5_000_000L, // ₹50,000
                    calculatedBalanceMinor = 3_700_000L, // includes SMS debit + manual debit
                    lastReportedBalanceMinor = 3_700_000L, // stale SMS-reported balance
                    lastReportedBalanceAtEpochMs = nowEpochMs,
                    currency = CurrencyCode.INR,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            accountRepo.upsert(
                Account(
                    id = "acc_cc",
                    name = "ICICI Coral",
                    accountType = AccountType.CREDIT_CARD,
                    openingBalanceMinor = 0L,
                    creditLimitMinor = 10_000_000L, // ₹1,00,000
                    calculatedBalanceMinor = -800_000L,
                    creditCardOutstandingMinor = 800_000L,
                    availableCreditLimitMinor = 9_200_000L,
                    currency = CurrencyCode.INR,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )

            // 2. User-configured merchant, budget, goal, subscription
            merchantRepo.upsertMerchant(
                Merchant(
                    id = "m_custom",
                    canonicalName = "My Local Kirana",
                    defaultCategoryId = DatabaseSeeder.CAT_GROCERIES,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            budgetGoalRepo.upsertBudget(
                Budget(
                    id = "bud_groceries",
                    name = "Monthly Groceries",
                    categoryId = DatabaseSeeder.CAT_GROCERIES,
                    periodType = BudgetPeriodType.MONTHLY,
                    limitAmountMinor = 1_500_000L,
                    currency = CurrencyCode.INR,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            budgetGoalRepo.upsertGoal(
                FinancialGoal(
                    id = "goal_emergency",
                    name = "Emergency Fund",
                    targetAmountMinor = 10_000_000L,
                    currentAmountMinor = 2_000_000L,
                    linkedAccountId = "acc_sav",
                    iconKey = "shield",
                    colorToken = "teal",
                    status = FinancialGoalStatus.ACTIVE,
                    currency = CurrencyCode.INR,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            subRepo.upsertSubscription(
                Subscription(
                    id = "sub_music",
                    name = "Spotify",
                    amountMinor = 11_900L,
                    billingCycle = BillingCycle.MONTHLY,
                    status = SubscriptionStatus.ACTIVE,
                    accountId = "acc_sav",
                    startDateLocal = "2026-01-01",
                    nextDueDateLocal = "2026-12-15",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )

            // 3. SMS audit records + processing history
            smsAuditRepo.insertMessage(
                SmsMessageRecord(
                    id = "sms_auto_1",
                    senderAddress = "HDFCBK",
                    bodySha256 = "hash_auto_1",
                    receivedAtEpochMs = nowEpochMs,
                    receivedMinuteBucket = nowEpochMs / 60_000L,
                    redactedSnippet = "Rs 10000 debited",
                    classificationOutcome = SmsClassificationOutcome.TRANSACTION,
                    createdAtEpochMs = nowEpochMs,
                ),
            )
            smsAuditRepo.insertProcessingHistory(
                SmsProcessingHistoryRecord(
                    id = "hist_1",
                    smsMessageId = "sms_auto_1",
                    processingRunId = "run_1",
                    triggerSource = SmsProcessingTriggerSource.INTAKE_DRAIN,
                    parserVersion = 3,
                    status = SmsProcessingStatus.PARSED,
                    extractedTxnCount = 1,
                    confidenceScore = 90,
                    processedAtEpochMs = nowEpochMs,
                ),
            )

            // 4. SMS_AUTO + SMS_IMPORT transactions AND a MANUAL transaction linked to an SMS txn
            txnRepo.upsert(
                FinancialTransaction(
                    id = "txn_sms_auto",
                    amountMinor = 1_000_000L, // ₹10,000 SMS debit
                    currency = CurrencyCode.INR,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = nowEpochMs,
                    localDate = "2026-12-01",
                    accountId = "acc_sav",
                    categoryId = DatabaseSeeder.CAT_SHOPPING,
                    sourceType = TransactionSourceType.SMS_AUTO,
                    sourceSmsId = "sms_auto_1",
                    confidenceLevel = ConfidenceLevel.LOW,
                    confidenceScore = 50,
                    verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
                    dedupFingerprint = "fp_sms_auto",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            txnRepo.upsert(
                FinancialTransaction(
                    id = "txn_sms_import_cc",
                    amountMinor = 800_000L, // ₹8,000 CC SMS import
                    currency = CurrencyCode.INR,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = nowEpochMs + 1000L,
                    localDate = "2026-12-01",
                    accountId = "acc_cc",
                    categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                    sourceType = TransactionSourceType.SMS_IMPORT,
                    sourceSmsId = "sms_auto_1",
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 95,
                    verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                    dedupFingerprint = "fp_sms_import",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            txnRepo.upsert(
                FinancialTransaction(
                    id = "txn_manual_sav",
                    amountMinor = 300_000L, // ₹3,000 manual debit
                    currency = CurrencyCode.INR,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = nowEpochMs + 2000L,
                    localDate = "2026-12-01",
                    accountId = "acc_sav",
                    categoryId = DatabaseSeeder.CAT_GROCERIES,
                    merchantId = "m_custom",
                    linkedTransactionId = "txn_sms_auto",
                    sourceType = TransactionSourceType.MANUAL,
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 100,
                    verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                    dedupFingerprint = "fp_manual_sav",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )

            // 5. Pending clarifications: one for SMS txn, one for manual txn
            clarificationRepo.upsert(
                PendingClarification(
                    id = "clar_sms",
                    transactionId = "txn_sms_auto",
                    promptReason = ClarificationPromptReason.UNKNOWN_MERCHANT,
                    status = ClarificationStatus.OPEN,
                    createdAtEpochMs = nowEpochMs,
                ),
            )
            clarificationRepo.upsert(
                PendingClarification(
                    id = "clar_manual",
                    transactionId = "txn_manual_sav",
                    promptReason = ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY,
                    status = ClarificationStatus.OPEN,
                    createdAtEpochMs = nowEpochMs,
                ),
            )

            // 6. Balance snapshots: one SMS_REPORTED, one MANUAL_ADJUSTMENT
            snapshotRepo.insert(
                BalanceSnapshot(
                    id = "bs_sms",
                    accountId = "acc_sav",
                    reportedBalanceMinor = 3_700_000L,
                    calculatedBalanceAtTimeMinor = 3_700_000L,
                    currency = CurrencyCode.INR,
                    source = BalanceSnapshotSource.SMS_REPORTED,
                    sourceSmsId = "sms_auto_1",
                    recordedAtEpochMs = nowEpochMs + 5000L,
                ),
            )
            snapshotRepo.insert(
                BalanceSnapshot(
                    id = "bs_manual",
                    accountId = "acc_sav",
                    reportedBalanceMinor = 4_700_000L,
                    calculatedBalanceAtTimeMinor = 4_700_000L,
                    currency = CurrencyCode.INR,
                    source = BalanceSnapshotSource.MANUAL_ADJUSTMENT,
                    recordedAtEpochMs = nowEpochMs + 1000L,
                ),
            )

            // Execute atomic purge
            val result = purgeStore.purgeSmsImportedDataAtomic(nowEpochMs + 10_000L)

            assertThat(result.deletedTransactionCount).isEqualTo(2)
            assertThat(result.deletedSmsMessageCount).isEqualTo(1)
            assertThat(result.deletedProcessingHistoryCount).isEqualTo(1)
            assertThat(result.deletedSmsBalanceSnapshotCount).isEqualTo(1)
            assertThat(result.deletedClarificationCount).isEqualTo(1)
            assertThat(result.reconciledAccountCount).isAtLeast(2)

            // SMS transactions & SMS audit rows gone; manual transaction preserved and unlinked cleanly
            assertThat(txnRepo.getById("txn_sms_auto")).isNull()
            assertThat(txnRepo.getById("txn_sms_import_cc")).isNull()
            val manual = txnRepo.getById("txn_manual_sav")
            assertThat(manual).isNotNull()
            assertThat(manual?.linkedTransactionId).isNull()
            assertThat(smsAuditRepo.getById("sms_auto_1")).isNull()
            assertThat(smsAuditRepo.getProcessingHistoryForSms("sms_auto_1")).isEmpty()

            // SMS clarification deleted; manual clarification kept
            assertThat(clarificationRepo.getById("clar_sms")).isNull()
            assertThat(clarificationRepo.getById("clar_manual")).isNotNull()

            // Account balances authoritatively recomputed from opening + remaining manual txns
            // Savings: ₹50,000 opening - ₹3,000 manual = ₹47,000; latest remaining snapshot = manual ₹47,000
            val sav = accountRepo.getById("acc_sav")!!
            assertThat(sav.calculatedBalanceMinor).isEqualTo(4_700_000L)
            assertThat(sav.lastReportedBalanceMinor).isEqualTo(4_700_000L)

            // Credit card: ₹0 opening + ₹0 remaining txns = ₹0 due, ₹1,00,000 available limit restored!
            val cc = accountRepo.getById("acc_cc")!!
            assertThat(cc.calculatedBalanceMinor).isEqualTo(0L)
            assertThat(cc.creditCardOutstandingMinor).isEqualTo(0L)
            assertThat(cc.availableCreditLimitMinor).isEqualTo(10_000_000L)

            // All user config preserved 100%
            assertThat(categoryRepo.observeActiveCategories().first()).isNotEmpty()
            assertThat(merchantRepo.getMerchantById("m_custom")).isNotNull()
            assertThat(budgetGoalRepo.observeActiveBudgets().first()).hasSize(1)
            assertThat(budgetGoalRepo.observeGoals().first()).hasSize(1)
            assertThat(subRepo.observeSubscriptions().first()).hasSize(1)
        }

    @Test
    fun privacyViewModel_blocksSmsPurgeWhenReauthStaleAndSucceedsAfterFreshReauth(): Unit =
        runBlocking {
            sessionManager.unlock(ByteArray(32) { 1 })
            val accountRepo = RoomAccountRepository { db }
            val txnRepo = RoomTransactionRepository { db }
            val smsAuditRepo = RoomSmsAuditRepository { db }
            val snapshotStore = RoomBackupSnapshotStore({ db }, wallClock)
            val purgeStore = RoomSmsDataPurgeStore { db }

            accountRepo.upsert(
                Account("acc_1", "SBI Savings", AccountType.SAVINGS, openingBalanceMinor = 1_000_000L, currency = CurrencyCode.INR, createdAtEpochMs = nowEpochMs, updatedAtEpochMs = nowEpochMs),
            )
            txnRepo.upsert(
                FinancialTransaction(
                    id = "t_sms",
                    amountMinor = 50_000L,
                    currency = CurrencyCode.INR,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = nowEpochMs,
                    localDate = "2026-12-01",
                    accountId = "acc_1",
                    sourceType = TransactionSourceType.SMS_AUTO,
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 95,
                    verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                    dedupFingerprint = "fp_t_sms",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )

            val vm = PrivacyAndDataViewModel(
                backupSnapshotStore = snapshotStore,
                smsAuditRepository = smsAuditRepo,
                smsDataPurgeStore = purgeStore,
                vaultSessionManager = sessionManager,
                securityEventLogger = eventLogger,
                dispatchers = testDispatchers,
                appPreferencesStore = SharedPrefsAppPreferencesStore(context),
                wallClock = wallClock,
            )
            try {
                // Expire re-auth window -> purge MUST be blocked
                nowElapsedMs += 310_000L
                vm.purgeSmsImportedData()
                assertThat(vm.uiState.value.errorMessage).contains("Verify your identity")
                assertThat(txnRepo.getById("t_sms")).isNotNull()

                // Re-authenticate -> purge succeeds atomically
                sessionManager.markReauthenticated()
                vm.purgeSmsImportedData()
                val completed = withTimeout(5_000) {
                    vm.uiState.first { it.statusMessage?.contains("Cleared 1 imported transaction(s)") == true }
                }
                assertThat(completed.errorMessage).isNull()
                assertThat(completed.statusMessage).contains("Cleared 1 imported transaction(s)")
                assertThat(txnRepo.getById("t_sms")).isNull()
                assertThat(
                    auditStore.getRecentEvents(20).any { it.detailCode == "USER_CONFIRMED_SMS_DATA_PURGE" },
                ).isTrue()
            } finally {
                vm.viewModelScope.cancel()
            }
        }
}
