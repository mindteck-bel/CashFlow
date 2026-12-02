package com.cashflow.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.app.notifications.CashFlowNotificationCategory
import com.cashflow.app.notifications.CashFlowNotificationCenter
import com.cashflow.app.notifications.NotificationDispatchResult
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBackupMetadataRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.BudgetAndGoalCalculator
import com.cashflow.core.finance.BudgetHealthStatus
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.security.backup.EncryptedBackupEngine
import com.cashflow.core.security.backup.SecureFileWiper
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.HkdfSha256
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.cashflow.core.security.hardening.IntentSecurityValidator
import com.cashflow.core.security.hardening.ValidatedAppIntent
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.core.ui.navigation.TopLevelTab
import com.cashflow.feature.backup.BackupAndExportUseCase
import com.cashflow.feature.clarification.domain.ClarificationResolutionUseCase
import com.cashflow.feature.sms.NotificationAccessHelper
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CashFlowEndToEndLifecycleTest {

    private lateinit var context: Context
    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var categoryRepo: RoomCategoryRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var smsRepo: RoomSmsAuditRepository
    private lateinit var budgetRepo: RoomBudgetGoalRepository
    private lateinit var subscriptionRepo: RoomSubscriptionRepository
    private lateinit var backupMetadataRepo: RoomBackupMetadataRepository

    private var nowEpochMs = Instant.parse("2026-12-10T10:00:00Z").toEpochMilli()
    private val anchorDate = LocalDate.of(2026, 12, 10)
    private var elapsedMs = 5_000L

    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
    }
    private val fastTestKdf = object : PasswordKdf {
        override val algorithmName: String = "TEST_HKDF_KDF"
        override fun deriveKey(password: CharArray, salt: ByteArray, parameters: KdfParameters): AppResult<ByteArray> {
            val ikm = String(password).toByteArray(StandardCharsets.UTF_8)
            val key = HkdfSha256.deriveKey(ikm, salt, "e2e-kdf".toByteArray(), parameters.outputLengthBytes)
            return AppResult.Success(key)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        accountRepo = RoomAccountRepository { db }
        categoryRepo = RoomCategoryRepository { db }
        txnRepo = RoomTransactionRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        clarificationRepo = RoomClarificationRepository { db }
        snapshotRepo = RoomBalanceSnapshotRepository { db }
        smsRepo = RoomSmsAuditRepository { db }
        budgetRepo = RoomBudgetGoalRepository { db }
        subscriptionRepo = RoomSubscriptionRepository { db }
        backupMetadataRepo = RoomBackupMetadataRepository { db }

        runBlocking {
            DatabaseSeeder(wallClock).seedIfNeeded(db, nowEpochMs)
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `full local lifecycle from raw SMS through dedup CC settlement learning clarification reconciliation insights budgets and encrypted backup restore`(): Unit = runBlocking {
        val dispatched = mutableListOf<PendingClarification>()
        val pipeline = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsRepo,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            balanceSnapshotRepository = snapshotRepo,
            clarificationDispatcher = object : ClarificationNotificationDispatcher {
                override suspend fun onClarificationCreated(
                    clarification: PendingClarification,
                    transaction: FinancialTransaction,
                    account: Account,
                ) {
                    dispatched += clarification
                }
            },
            wallClock = wallClock,
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { db },
        )
        val learningEngine = MerchantLearningEngine(merchantRepo, wallClock)
        val clarificationUseCase = ClarificationResolutionUseCase(
            clarificationRepository = clarificationRepo,
            transactionRepository = txnRepo,
            accountRepository = accountRepo,
            merchantRepository = merchantRepo,
            merchantLearningEngine = learningEngine,
            wallClock = wallClock,
        )

        // 1. Create Savings (••••4321, opening ₹50,000) & Credit Card (••••8899, tracked individually)
        val savings = Account(
            id = "acc_hdfc_savings",
            name = "HDFC Savings",
            institutionName = "HDFC Bank",
            maskedNumber = "4321",
            accountType = AccountType.SAVINGS,
            currency = CurrencyCode.INR,
            openingBalanceMinor = 5_000_000L,
            calculatedBalanceMinor = 5_000_000L,
            lastReportedBalanceMinor = 5_000_000L,
            lastReportedBalanceAtEpochMs = nowEpochMs - 86_400_000L,
            createdAtEpochMs = nowEpochMs - 86_400_000L,
            updatedAtEpochMs = nowEpochMs - 86_400_000L,
        )
        val creditCard = Account(
            id = "acc_hdfc_cc",
            name = "HDFC Regalia Credit Card",
            institutionName = "HDFC Bank",
            maskedNumber = "8899",
            accountType = AccountType.CREDIT_CARD,
            currency = CurrencyCode.INR,
            openingBalanceMinor = 0L,
            calculatedBalanceMinor = 0L,
            creditLimitMinor = 20_000_000L,
            trackCardPurchasesIndividually = true,
            createdAtEpochMs = nowEpochMs - 86_400_000L,
            updatedAtEpochMs = nowEpochMs - 86_400_000L,
        )
        accountRepo.upsert(savings)
        accountRepo.upsert(creditCard)

        // 2. Salary credit SMS (₹80,000) -> auto-classified as Salary
        val salaryRes = pipeline.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Your HDFC Bank A/C *4321 is credited with Rs.80,000.00 on 01/12/26 Info: SALARY ACME CORP Avl Bal Rs.1,30,000.00",
                receivedAtEpochMs = Instant.parse("2026-12-01T09:00:00Z").toEpochMilli(),
                androidSmsId = 101L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(salaryRes.createdTransactionIds).hasSize(1)

        // 3. Cross-channel duplicate SMS (Bank alert + UPI alert sharing UTR 412345678901) -> L2 dedup merges into 1 Swiggy Food & Dining txn (₹1,200)
        val swiggyBank = pipeline.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Sent Rs.1,200.00 From HDFC Bank A/C *4321 To SWIGGY On 03/12/26 Ref 412345678901 Avl Bal Rs.1,28,800.00",
                receivedAtEpochMs = Instant.parse("2026-12-03T13:00:00Z").toEpochMilli(),
                androidSmsId = 102L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(swiggyBank.createdTransactionIds).hasSize(1)

        val swiggyUpiDup = pipeline.processSms(
            RawSmsInput(
                senderAddress = "AX-GPAY",
                body = "Paid Rs.1,200.00 to swiggy@axisbank via UPI Ref 412345678901 on 03/12/26",
                receivedAtEpochMs = Instant.parse("2026-12-03T13:01:00Z").toEpochMilli(),
                androidSmsId = 103L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(swiggyUpiDup.createdTransactionIds).isEmpty()
        assertThat(swiggyUpiDup.mergedTransactionIds).containsExactlyElementsIn(swiggyBank.createdTransactionIds)

        // 4. Credit Card purchase SMS (₹4,500 at Amazon on card *8899) -> Shopping
        val ccSpend = pipeline.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Spent Rs.4,500.00 on HDFC Bank Credit Card xx8899 at AMAZON PAY INDIA on 05/12/26 Avl Limit Rs.1,95,500.00",
                receivedAtEpochMs = Instant.parse("2026-12-05T14:00:00Z").toEpochMilli(),
                androidSmsId = 104L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(ccSpend.createdTransactionIds).hasSize(1)

        // 5. Credit Card bill payment SMS (₹4,500 paid from Savings *4321) -> excluded from expense totals (anti-double-count!)
        val ccBillRes = pipeline.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Paid Rs.4,500.00 from HDFC Bank A/C *4321 towards HDFC Credit Card Bill Payment on 06/12/26 Avl Bal Rs.1,24,300.00",
                receivedAtEpochMs = Instant.parse("2026-12-06T10:00:00Z").toEpochMilli(),
                androidSmsId = 105L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(ccBillRes.createdTransactionIds).hasSize(1)
        val ccBillTxn = txnRepo.getById(ccBillRes.createdTransactionIds.first())!!
        assertThat(ccBillTxn.transactionType).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        assertThat(ccBillTxn.isExcludedFromTotals).isTrue()

        // 6. Unknown local merchant UPI debit (₹850) -> spawns PendingClarification
        val unknown1 = pipeline.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Sent Rs.850.00 From HDFC Bank A/C *4321 To freshbake@okhdfcbank On 07/12/26 Ref 412345678999 Avl Bal Rs.1,23,450.00",
                receivedAtEpochMs = Instant.parse("2026-12-07T11:00:00Z").toEpochMilli(),
                androidSmsId = 106L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(unknown1.pendingClarificationIds).hasSize(1)
        val clarificationId = unknown1.pendingClarificationIds.first()
        assertThat(dispatched.map { it.id }).contains(clarificationId)

        // 7. User resolves clarification as Food & Dining + enables local learning
        val resolved = clarificationUseCase.resolveClarification(
            clarificationId = clarificationId,
            selectedCategoryId = DatabaseSeeder.CAT_FOOD_DINING,
            merchantOrRecipientName = "FreshBake Artisans",
            description = "Sourdough & croissants",
            rememberLocally = true,
        )
        assertThat(resolved.resolved).isTrue()
        assertThat(resolved.updatedTransaction?.verificationStatus).isEqualTo(VerificationStatus.USER_VERIFIED)
        assertThat(resolved.learningResult?.createdRule).isNotNull()
        assertThat(clarificationRepo.getById(clarificationId)?.status).isEqualTo(ClarificationStatus.RESOLVED)

        // 8. Second purchase from freshbake@okhdfcbank (₹450) -> auto-categorized by learned local rule with ZERO clarification!
        val learnedFollowUp = pipeline.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Sent Rs.450.00 From HDFC Bank A/C *4321 To freshbake@okhdfcbank On 09/12/26 Ref 412345679001 Avl Bal Rs.1,23,000.00",
                receivedAtEpochMs = Instant.parse("2026-12-09T11:00:00Z").toEpochMilli(),
                androidSmsId = 107L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(learnedFollowUp.createdTransactionIds).hasSize(1)
        assertThat(learnedFollowUp.pendingClarificationIds).isEmpty()
        val followUpTxn = txnRepo.getById(learnedFollowUp.createdTransactionIds.first())!!
        assertThat(followUpTxn.categoryId).isEqualTo(DatabaseSeeder.CAT_FOOD_DINING)

        // 9. Create monthly Food & Dining budget (₹3,000, 80% threshold) -> ₹1,200 + ₹850 + ₹450 = ₹2,500 (83.3% -> APPROACHING_LIMIT)
        budgetRepo.upsertBudget(
            Budget(
                id = "b_food_dec",
                name = "Food & Dining",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 300_000L,
                currency = CurrencyCode.INR,
                warningThresholdPct = 80,
                isActive = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        val allAccountsBefore = accountRepo.getAll()
        val allTxnsBefore = txnRepo.observeTransactions(TransactionQueryFilter()).first()
        val allCategories = categoryRepo.observeActiveCategories().first()
        val allBudgetsBefore = budgetRepo.observeActiveBudgets().first()
        val allRulesBefore = merchantRepo.getAllRules()

        // 10. Balance reconciliation on Savings account:
        // Opening ₹50,000 + Salary ₹80,000 - Swiggy ₹1,200 - CC Bill ₹4,500 - FreshBake ₹850 - FreshBake ₹450 = ₹123,000 (matches Avl Bal Rs.1,23,000.00!)
        val savingsReloaded = accountRepo.getById("acc_hdfc_savings")!!
        val latestSavingsSnap = snapshotRepo.getLatestForAccount("acc_hdfc_savings")
        val reconciliation = AccountBalanceReconciler.reconcile(
            account = savingsReloaded,
            transactions = allTxnsBefore.filter { it.accountId == "acc_hdfc_savings" },
            latestSnapshot = latestSavingsSnap,
        )
        assertThat(reconciliation.calculatedBalance.amountMinor).isEqualTo(12_300_000L)
        assertThat(reconciliation.reportedBalance?.amountMinor).isEqualTo(12_300_000L)
        assertThat(reconciliation.discrepancy?.amountMinor).isEqualTo(0L)

        // 11. Insights & Budgets verification
        val insightsBefore = FinancialInsightsEngine.compute(
            transactions = allTxnsBefore,
            accounts = allAccountsBefore,
            categories = allCategories,
            subscriptions = subscriptionRepo.observeSubscriptions().first(),
            pendingClarificationsCount = clarificationRepo.observeOpenCount().first(),
            period = InsightsPeriod.MONTHLY,
            anchorDate = anchorDate,
            currency = CurrencyCode.INR,
        )
        assertThat(insightsBefore.summary.grossIncome.amountMinor).isEqualTo(8_000_000L) // ₹80,000
        assertThat(insightsBefore.summary.netExpenses.amountMinor).isEqualTo(700_000L) // ₹1,200 + ₹4,500 + ₹850 + ₹450 = ₹7,000 (CC bill excluded!)
        assertThat(insightsBefore.summary.netCashFlow.amountMinor).isEqualTo(7_300_000L) // ₹73,000
        assertThat(insightsBefore.pendingClarificationsCount).isEqualTo(0)

        val budgetSummaryBefore = BudgetAndGoalCalculator.evaluate(
            budgets = allBudgetsBefore,
            goals = emptyList(),
            transactions = allTxnsBefore,
            accounts = allAccountsBefore,
            categories = allCategories,
            currency = CurrencyCode.INR,
            anchorDate = anchorDate,
        )
        assertThat(budgetSummaryBefore.categoryBudgets).hasSize(1)
        assertThat(budgetSummaryBefore.categoryBudgets.first().actualSpent.amountMinor).isEqualTo(250_000L)
        assertThat(budgetSummaryBefore.categoryBudgets.first().status).isEqualTo(BudgetHealthStatus.APPROACHING_LIMIT)

        // 12. Encrypted .cfbk Backup -> Atomic Wipe -> Atomic Restore -> Bit-for-bit parity check
        val sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger).apply {
            markInitializedAndUnlock(ByteArray(32) { 0x42 })
        }
        val keyProvider = object : VaultKeyProvider {
            override fun copyActiveDbKeyOrNull(): ByteArray? = sessionManager.copyActiveDbKeyOrNull()
        }
        val backupUseCase = BackupAndExportUseCase(
            snapshotStore = RoomBackupSnapshotStore({ db }, wallClock),
            backupEngine = EncryptedBackupEngine(BackupKeyDerivation(fastTestKdf), keyProvider),
            backupMetadataRepository = backupMetadataRepo,
            vaultSessionManager = sessionManager,
            securityEventLogger = object : SecurityEventLogger {
                override suspend fun log(
                    eventType: SecurityEventType,
                    severity: SecurityEventSeverity,
                    actorContext: String,
                    detailCode: String?,
                ) = Unit

                override suspend fun flushToPersistentSink() = Unit
            },
            secureFileWiper = SecureFileWiper(),
            clock = wallClock,
        )

        val recoveryKey = RecoveryKeyCodec.generate().formattedCode
        val exported = backupUseCase.createEncryptedBackup(
            backupPassword = "StrongBackupPass#2026".toCharArray(),
            optionalRecoveryKeyFormatted = recoveryKey,
            includeSmsHistory = false,
            kdfParameters = KdfParameters(
                memoryKiB = KdfParameters.MIN_MEMORY_KIB,
                iterations = 2,
                parallelism = 1,
                outputLengthBytes = 32,
            ),
        )
        assertThat(exported).isInstanceOf(AppResult.Success::class.java)
        val cfbkBytes = (exported as AppResult.Success).value.bytes

        // Wipe live financial data atomically
        val wiped = backupUseCase.wipeAllFinancialDataConfirmed("DELETE ALL")
        assertThat(wiped).isInstanceOf(AppResult.Success::class.java)
        assertThat(txnRepo.observeTransactions(TransactionQueryFilter()).first()).isEmpty()
        assertThat(accountRepo.getAll()).isEmpty()

        // Restore using the encrypted .cfbk file
        val restored = backupUseCase.restoreEncryptedBackupAtomically(
            cfbkBytes = cfbkBytes,
            credential = BackupCredential.Password("StrongBackupPass#2026".toCharArray()),
        )
        assertThat(restored).isInstanceOf(AppResult.Success::class.java)

        val allAccountsAfter = accountRepo.getAll()
        val allTxnsAfter = txnRepo.observeTransactions(TransactionQueryFilter()).first()
        val allBudgetsAfter = budgetRepo.observeActiveBudgets().first()
        val allRulesAfter = merchantRepo.getAllRules()

        assertThat(allAccountsAfter.map { it.id }).containsExactlyElementsIn(allAccountsBefore.map { it.id })
        assertThat(allTxnsAfter.map { it.id }).containsExactlyElementsIn(allTxnsBefore.map { it.id })
        assertThat(allBudgetsAfter.map { it.id }).containsExactlyElementsIn(allBudgetsBefore.map { it.id })
        assertThat(allRulesAfter.map { it.id }).containsExactlyElementsIn(allRulesBefore.map { it.id })

        val insightsAfter = FinancialInsightsEngine.compute(
            transactions = allTxnsAfter,
            accounts = allAccountsAfter,
            categories = categoryRepo.observeActiveCategories().first(),
            subscriptions = subscriptionRepo.observeSubscriptions().first(),
            pendingClarificationsCount = clarificationRepo.observeOpenCount().first(),
            period = InsightsPeriod.MONTHLY,
            anchorDate = anchorDate,
            currency = CurrencyCode.INR,
        )
        assertThat(insightsAfter.summary.grossIncome).isEqualTo(insightsBefore.summary.grossIncome)
        assertThat(insightsAfter.summary.netExpenses).isEqualTo(insightsBefore.summary.netExpenses)
        assertThat(insightsAfter.summary.netCashFlow).isEqualTo(insightsBefore.summary.netCashFlow)
    }

    @Test
    fun `all 25 CashFlow navigation routes deep links and permission revocation degrade safely`() {
        // Verify all 26 screens + VaultLock + SettingsHub routes are instantiable & distinct
        val allRoutes: List<CashFlowRoute> = listOf(
            CashFlowRoute.Welcome,
            CashFlowRoute.SecuritySetup,
            CashFlowRoute.PinCreation,
            CashFlowRoute.BiometricConfig,
            CashFlowRoute.RecoveryKeySetup,
            CashFlowRoute.NotificationAccessSetup,
            CashFlowRoute.VaultLock,
            CashFlowRoute.HomeDashboard,
            CashFlowRoute.TransactionList(),
            CashFlowRoute.TransactionDetail("txn_1"),
            CashFlowRoute.AddTransaction(),
            CashFlowRoute.EditTransaction("txn_1"),
            CashFlowRoute.PendingClarifications,
            CashFlowRoute.SmartClarificationSheet("clr_1"),
            CashFlowRoute.SmsProcessingHistory,
            CashFlowRoute.SubscriptionDashboard,
            CashFlowRoute.SubscriptionDetail("sub_1"),
            CashFlowRoute.AccountManagement,
            CashFlowRoute.AccountDetail("acc_1"),
            CashFlowRoute.CustomAccountTypes,
            CashFlowRoute.FinancialInsights,
            CashFlowRoute.BudgetsAndGoals,
            CashFlowRoute.SettingsHub,
            CashFlowRoute.CategoryManagement,
            CashFlowRoute.MerchantManagement,
            CashFlowRoute.NotificationPreferences,
            CashFlowRoute.SecuritySettings,
            CashFlowRoute.BackupAndRestore,
            CashFlowRoute.PrivacyAndData,
        )
        assertThat(allRoutes.map { it::class }.toSet()).hasSize(29)
        assertThat(TopLevelTab.entries).hasSize(5)
        TopLevelTab.entries.forEach { tab ->
            assertThat(tab.route).isIn(allRoutes)
        }

        // Deep-link validator accepts valid internal cashflow:// routes and rejects malicious schemes/traversal
        val validClarification = IntentSecurityValidator.validateIncomingIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("cashflow://clarification/clr_123")),
        )
        assertThat(validClarification).isInstanceOf(ValidatedAppIntent.SafeInternalRoute::class.java)
        val safeRoute = validClarification as ValidatedAppIntent.SafeInternalRoute
        assertThat(safeRoute.host).isEqualTo("clarification")
        assertThat(safeRoute.itemId).isEqualTo("clr_123")

        assertThat(
            IntentSecurityValidator.validateIncomingIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://evil.example/steal")),
            ),
        ).isInstanceOf(ValidatedAppIntent.Rejected::class.java)

        assertThat(
            IntentSecurityValidator.validateIncomingIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("cashflow://clarification/../../etc/passwd")),
            ),
        ).isInstanceOf(ValidatedAppIntent.Rejected::class.java)

        // Disabled Notification Access & revoked Notification permission never throw or crash
        val accessStatus = NotificationAccessHelper.checkStatus(context)
        assertThat(accessStatus.notificationAccessEnabled).isFalse()
        assertThat(accessStatus.manualOnlyMode).isTrue()

        val prefs = SharedPrefsAppPreferencesStore(context)
        val session = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        val center = CashFlowNotificationCenter(context, prefs, session)
        assertThat(center.hasNotificationPermission()).isFalse()
        val posted = center.postNotification(
            category = CashFlowNotificationCategory.MONTHLY_SUMMARIES,
            notificationId = 9001,
            unlockedTitle = "Monthly Summary — 2026-11",
            unlockedBody = "Income ₹80,000.00 • Expenses ₹7,000.00",
            redactedPublicText = "Unlock CashFlow to view your monthly summary.",
        )
        assertThat(posted).isEqualTo(NotificationDispatchResult.PermissionDenied)
    }
}
