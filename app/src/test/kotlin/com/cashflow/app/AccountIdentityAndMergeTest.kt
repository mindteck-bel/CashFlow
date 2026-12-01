package com.cashflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.repository.RoomAccountMaintenanceStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.WallClock
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.AccountManagementUseCase
import com.cashflow.feature.clarification.domain.ClarificationResolutionUseCase
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Overhaul Phase 4 integration test suite:
 * - Zero auto-created duplicate accounts across institution aliases / BANK-SAVINGS-SALARY variants
 * - Beneficiary masks never create owned accounts
 * - Unrecognized accounts stage into hidden UNASSIGNED_SYSTEM inbox + CONFIRM_ACCOUNT_OWNERSHIP
 * - All 3 confirmation paths: Link to existing, Add as new (Bank / Credit Card / Loan), Not my account
 * - Suppressed ignored references block future alerts cleanly
 * - Atomic mergeAccounts preserves transactions, counterparties, self-counterparty nulling,
 *   balance snapshots, subscriptions, recurring patterns, and linked goals with exact balance sync.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccountIdentityAndMergeTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var smsRepo: RoomSmsAuditRepository
    private lateinit var ignoredRepo: RoomIgnoredAccountReferenceRepository
    private lateinit var maintenanceStore: RoomAccountMaintenanceStore
    private lateinit var subscriptionRepo: RoomSubscriptionRepository
    private lateinit var budgetGoalRepo: RoomBudgetGoalRepository
    private lateinit var processor: DefaultSmsPipelineProcessor
    private lateinit var accountUseCase: AccountManagementUseCase
    private lateinit var clarificationUseCase: ClarificationResolutionUseCase

    private var nowEpochMs = 1_796_092_800_000L // 2026-12-01
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        accountRepo = RoomAccountRepository { db }
        txnRepo = RoomTransactionRepository { db }
        snapshotRepo = RoomBalanceSnapshotRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        clarificationRepo = RoomClarificationRepository { db }
        smsRepo = RoomSmsAuditRepository { db }
        ignoredRepo = RoomIgnoredAccountReferenceRepository { db }
        maintenanceStore = RoomAccountMaintenanceStore { db }
        subscriptionRepo = RoomSubscriptionRepository { db }
        budgetGoalRepo = RoomBudgetGoalRepository { db }

        runBlocking {
            DatabaseSeeder(clock).seedIfNeeded(db, nowEpochMs)
        }

        processor = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsRepo,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            balanceSnapshotRepository = snapshotRepo,
            clarificationDispatcher = ClarificationNotificationDispatcher.NoOp,
            wallClock = clock,
            ignoredAccountReferenceRepository = ignoredRepo,
        )

        accountUseCase = AccountManagementUseCase(
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            balanceSnapshotRepository = snapshotRepo,
            accountMaintenanceStore = maintenanceStore,
            ignoredAccountReferenceRepository = ignoredRepo,
            clarificationRepository = clarificationRepo,
            wallClock = clock,
        )

        clarificationUseCase = ClarificationResolutionUseCase(
            clarificationRepository = clarificationRepo,
            transactionRepository = txnRepo,
            accountRepository = accountRepo,
            merchantRepository = merchantRepo,
            merchantLearningEngine = MerchantLearningEngine(merchantRepo, clock),
            wallClock = clock,
            accountMaintenanceStore = maintenanceStore,
            ignoredAccountReferenceRepository = ignoredRepo,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `zero duplicate accounts across HDFC alias variants and SALARY vs SAVINGS`() = runTest {
        val created = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "HDFC Salary",
                    accountType = AccountType.SALARY,
                    institutionName = "HDFC",
                    maskedNumberInput = "XX4821",
                    openingBalanceInput = "50000.00",
                ),
            ) as AppResult.Success
            ).value

        // SMS 1 arrives from VM-HDFCBK (parsed as HDFC Bank, SAVINGS)
        processor.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Rs.1,200.00 debited from A/c XX4821 on 01-12-26 to VPA swiggy@axisbank. Avl Bal Rs.48,800.00 Ref 433500011122",
                receivedAtEpochMs = nowEpochMs + 1_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        // SMS 2 arrives with HDFC Bank MobileBanking wording and same mask
        processor.processSms(
            RawSmsInput(
                senderAddress = "AD-HDFCBK",
                body = "HDFC Bank: Spent Rs 800.00 from A/c *4821 at Zomato on 01-12-26. Avl Bal INR 48,000.00 Ref 433500022233",
                receivedAtEpochMs = nowEpochMs + 10_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        val activeAccounts = accountRepo.observeActiveAccounts().first()
        assertThat(activeAccounts).hasSize(1)
        assertThat(activeAccounts.single().id).isEqualTo(created.id)
        assertThat(activeAccounts.single().calculatedBalanceMinor).isEqualTo(4_800_000L)
        assertThat(txnRepo.observeTransactions().first()).hasSize(2)
        assertThat(
            clarificationRepo.observeActionableQueue().first().filter {
                it.promptReason == ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP
            },
        ).isEmpty()
    }

    @Test
    fun `beneficiary mask does not create owned account when sender account is confirmed`() = runTest {
        val myHdfc = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "My HDFC",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "4821",
                    openingBalanceInput = "30000.00",
                ),
            ) as AppResult.Success
            ).value

        // Transfer from user's A/c XX4821 to someone else's A/c XX9911
        processor.processSms(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Rs.5,000.00 debited from A/c XX4821 via IMPS to A/c XX9911 (Ramesh Kumar). Avl Bal Rs.25,000.00 Ref 433599887766",
                receivedAtEpochMs = nowEpochMs + 1_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        val activeAccounts = accountRepo.observeActiveAccounts().first()
        assertThat(activeAccounts).hasSize(1)
        assertThat(activeAccounts.single().id).isEqualTo(myHdfc.id)
        assertThat(activeAccounts.single().calculatedBalanceMinor).isEqualTo(2_500_000L)
        assertThat(accountRepo.getById(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)).isNull()
    }

    @Test
    fun `unrecognized account stages in hidden inbox and can be confirmed as new Credit Card`() = runTest {
        // No accounts exist yet -> SMS for ICICI Credit Card *7788 must NOT auto-create a confirmed account
        processor.processSms(
            RawSmsInput(
                senderAddress = "VM-ICICIB",
                body = "Spent INR 3,500.00 on ICICI Bank Credit Card XX7788 at Amazon India on 01-12-26. Avl Lmt INR 96,500.00 Ref 998811223344",
                receivedAtEpochMs = nowEpochMs + 2_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        // Hidden staging account is excluded from visible accounts and portfolio net worth
        assertThat(accountRepo.observeActiveAccounts().first()).isEmpty()
        assertThat(accountRepo.observeAllAccounts().first()).isEmpty()
        val staging = accountRepo.getById(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)
        assertThat(staging).isNotNull()
        assertThat(staging!!.ownershipStatus).isEqualTo(AccountOwnershipStatus.UNASSIGNED_SYSTEM)

        val pendingClarifications = clarificationRepo.observeActionableQueue().first()
        assertThat(pendingClarifications).hasSize(1)
        assertThat(pendingClarifications.single().promptReason)
            .isEqualTo(ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP)

        val summaryBefore = AccountManagementUseCase.summarizePortfolio(
            accounts = accountRepo.observeActiveAccounts().first(),
            transactions = txnRepo.observeTransactions().first(),
            reconciliationsByAccountId = emptyMap(),
        )
        assertThat(summaryBefore.netWorth.amountMinor).isEqualTo(0L)

        // Confirm as a new owned Credit Card via ClarificationResolutionUseCase
        val resolution = clarificationUseCase.resolveAccountOwnershipByCreatingAccount(
            clarificationId = pendingClarifications.single().id,
            accountName = "ICICI Coral Card",
            accountType = AccountType.CREDIT_CARD,
            institutionName = "ICICI Bank",
            maskedSuffix = "7788",
        )
        assertThat(resolution.resolved).isTrue()
        val createdCard = resolution.confirmedAccount!!

        val visibleAccounts = accountRepo.observeActiveAccounts().first()
        assertThat(visibleAccounts).hasSize(1)
        assertThat(visibleAccounts.single().id).isEqualTo(createdCard.id)
        assertThat(visibleAccounts.single().accountType).isEqualTo(AccountType.CREDIT_CARD)
        assertThat(visibleAccounts.single().ownershipStatus).isEqualTo(AccountOwnershipStatus.CONFIRMED)
        // Liability sign convention: ₹3,500 card spend = -350_000 minor units
        assertThat(visibleAccounts.single().calculatedBalanceMinor).isEqualTo(-350_000L)

        val movedTxns = txnRepo.getByAccountId(createdCard.id)
        assertThat(movedTxns).hasSize(1)
        assertThat(movedTxns.single().detectedAccountHint).isNull()
        assertThat(clarificationRepo.observeActionableQueue().first()).isEmpty()
    }

    @Test
    fun `unrecognized account can be linked to existing confirmed account and backfills metadata`() = runTest {
        // User manually created a bank account without entering the last 4 digits yet
        val manualAxis = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "Axis Personal",
                    accountType = AccountType.SAVINGS,
                    institutionName = "My Bank",
                    maskedNumberInput = null,
                    openingBalanceInput = "20000.00",
                ),
            ) as AppResult.Success
            ).value

        // Two SMS alerts arrive for Axis Bank XX3344
        processor.processSms(
            RawSmsInput(
                senderAddress = "VM-AXISBK",
                body = "INR 1,500.00 debited from Axis Bank A/c XX3344 on 01-12-26 at BigBasket. Ref 112233445566",
                receivedAtEpochMs = nowEpochMs + 1_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        processor.processSms(
            RawSmsInput(
                senderAddress = "VM-AXISBK",
                body = "INR 500.00 debited from Axis Bank A/c XX3344 on 01-12-26 at Uber. Ref 112233445577",
                receivedAtEpochMs = nowEpochMs + 5_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        val pendingGroups = AccountManagementUseCase.buildPendingDetectedAccountGroups(
            allTransactions = txnRepo.observeTransactions().first(),
        )
        assertThat(pendingGroups).hasSize(1)
        assertThat(pendingGroups.single().transactionCount).isEqualTo(2)

        // Link staged group to manualAxis
        val linkResult = accountUseCase.linkStagedAccountToExisting(
            detectedAccountHint = pendingGroups.single().detectedAccountHint,
            targetAccountId = manualAxis.id,
        )
        assertThat(linkResult).isInstanceOf(AppResult.Success::class.java)

        val updatedAxis = accountRepo.getById(manualAxis.id)!!
        assertThat(updatedAxis.maskedNumber).isEqualTo("3344")
        assertThat(updatedAxis.calculatedBalanceMinor).isEqualTo(1_800_000L) // 20,000 - 1,500 - 500
        assertThat(txnRepo.getByAccountId(manualAxis.id)).hasSize(2)
        assertThat(clarificationRepo.observeActionableQueue().first()).isEmpty()
    }

    @Test
    fun `ignoring unowned account suppresses future alerts without creating accounts or clarifications`() = runTest {
        // SMS for family member's SBI A/c XX6123
        processor.processSms(
            RawSmsInput(
                senderAddress = "VM-SBIINB",
                body = "Rs.2,500.00 debited from A/c XX6123 on 01-12-26 via UPI to Zomato. Ref 556677889900",
                receivedAtEpochMs = nowEpochMs + 1_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        val pending = clarificationRepo.observeActionableQueue().first()
        assertThat(pending).hasSize(1)

        // User taps "Not my account"
        val ignoreResult = clarificationUseCase.resolveAccountOwnershipByIgnoring(
            clarificationId = pending.single().id,
        )
        assertThat(ignoreResult.resolved).isTrue()
        assertThat(ignoredRepo.getAll()).hasSize(1)
        assertThat(txnRepo.observeTransactions().first().single().verificationStatus)
            .isEqualTo(VerificationStatus.IGNORED)
        assertThat(clarificationRepo.observeActionableQueue().first()).isEmpty()

        // Subsequent SMS for the same unowned SBI XX6123 must be suppressed completely
        processor.processSms(
            RawSmsInput(
                senderAddress = "AD-SBIINB",
                body = "Rs.1,800.00 debited from A/c XX6123 on 01-12-26 via UPI to Swiggy. Ref 556677889911",
                receivedAtEpochMs = nowEpochMs + 10_000L,
            ),
            SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )

        assertThat(accountRepo.observeActiveAccounts().first()).isEmpty()
        assertThat(txnRepo.observeTransactions().first()).hasSize(1) // no second transaction created
        assertThat(clarificationRepo.observeActionableQueue().first()).isEmpty()
    }

    @Test
    fun `atomic mergeAccounts migrates all 6 linked tables, nulls self-counterparty, and reconciles balance`() = runTest {
        val target = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "HDFC Primary",
                    accountType = AccountType.SALARY,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = null, // missing mask -> should be backfilled from source
                    openingBalanceInput = "10000.00",
                ),
            ) as AppResult.Success
            ).value

        val source = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "HDFC Duplicate",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "4821",
                    openingBalanceInput = "0.00",
                ),
            ) as AppResult.Success
            ).value

        val thirdAccount = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "SBI Savings",
                    accountType = AccountType.SAVINGS,
                    institutionName = "State Bank of India",
                    maskedNumberInput = "9876",
                    openingBalanceInput = "5000.00",
                ),
            ) as AppResult.Success
            ).value

        // 1. Transaction on source (debit ₹1,000)
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_src_1",
                accountId = source.id,
                amountMinor = 100_000L,
                direction = TransactionDirection.DEBIT,
                transactionType = TransactionType.EXPENSE,
                categoryId = "cat_food_dining",
                rawMerchantText = "Swiggy",
                occurredAtEpochMs = nowEpochMs + 1_000L,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 95,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "fp_src_1",
                createdAtEpochMs = nowEpochMs + 1_000L,
                updatedAtEpochMs = nowEpochMs + 1_000L,
            ),
        )

        // 2. Transaction on target pointing to source as counterparty (must null counterparty on merge)
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_tgt_self_cp",
                accountId = target.id,
                counterpartyAccountId = source.id,
                amountMinor = 200_000L,
                direction = TransactionDirection.DEBIT,
                transactionType = TransactionType.INTERNAL_TRANSFER,
                categoryId = "cat_transfer_internal",
                occurredAtEpochMs = nowEpochMs + 2_000L,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.USER_VERIFIED,
                dedupFingerprint = "fp_tgt_self_cp",
                createdAtEpochMs = nowEpochMs + 2_000L,
                updatedAtEpochMs = nowEpochMs + 2_000L,
            ),
        )

        // 3. Transaction on thirdAccount pointing to source as counterparty (must re-point to target)
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_third_cp",
                accountId = thirdAccount.id,
                counterpartyAccountId = source.id,
                amountMinor = 50_000L,
                direction = TransactionDirection.DEBIT,
                transactionType = TransactionType.INTERNAL_TRANSFER,
                categoryId = "cat_transfer_internal",
                occurredAtEpochMs = nowEpochMs + 3_000L,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.USER_VERIFIED,
                dedupFingerprint = "fp_third_cp",
                createdAtEpochMs = nowEpochMs + 3_000L,
                updatedAtEpochMs = nowEpochMs + 3_000L,
            ),
        )

        // 4. Balance snapshot on source (more recent: ₹8,500)
        snapshotRepo.insert(
            BalanceSnapshot(
                id = "snap_src_1",
                accountId = source.id,
                reportedBalanceMinor = 850_000L,
                calculatedBalanceAtTimeMinor = 850_000L,
                source = BalanceSnapshotSource.SMS_REPORTED,
                recordedAtEpochMs = nowEpochMs + 4_000L,
            ),
        )

        // 5. Subscription on source
        subscriptionRepo.upsertSubscription(
            Subscription(
                id = "sub_src_1",
                name = "Netflix",
                accountId = source.id,
                categoryId = "cat_subscriptions",
                amountMinor = 64_900L,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-01-01",
                nextDueDateLocal = "2027-01-01",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        // 6. Recurring payment pattern on source
        subscriptionRepo.upsertPattern(
            RecurringPaymentPattern(
                id = "rec_src_1",
                clusterKey = "netflix_monthly",
                normalizedDescriptor = "Netflix",
                accountId = source.id,
                detectedCadence = BillingCycle.MONTHLY,
                intervalDaysMedian = 30,
                intervalJitterDays = 1,
                expectedAmountMinor = 64_900L,
                occurrenceCount = 3,
                firstSeenAtEpochMs = nowEpochMs - 60L * 86_400_000L,
                lastSeenAtEpochMs = nowEpochMs,
                nextExpectedDateLocal = "2027-01-01",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        // 7. Financial goal linked to source
        budgetGoalRepo.upsertGoal(
            FinancialGoal(
                id = "goal_src_1",
                name = "Emergency Fund",
                targetAmountMinor = 50_000_000L,
                currentAmountMinor = 1_000_000L,
                linkedAccountId = source.id,
                iconKey = "savings",
                colorToken = "#0D9488",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        // Execute atomic merge: source -> target
        val mergeResult = accountUseCase.mergeAccounts(sourceAccountId = source.id, targetAccountId = target.id)
        assertThat(mergeResult).isInstanceOf(AppResult.Success::class.java)
        val merged = (mergeResult as AppResult.Success).value

        assertThat(merged.movedTransactionCount).isEqualTo(1)
        assertThat(merged.deletedSourceAccountId).isEqualTo(source.id)

        // Source deleted cleanly; target keeps backfilled mask and reconciled balance
        assertThat(accountRepo.getById(source.id)).isNull()
        val updatedTarget = accountRepo.getById(target.id)!!
        assertThat(updatedTarget.maskedNumber).isEqualTo("4821")
        // Opening ₹10,000 - ₹1,000 expense - ₹2,000 transfer = ₹7,000 calculated, with ₹8,500 latest reported snapshot
        assertThat(updatedTarget.calculatedBalanceMinor).isEqualTo(700_000L)
        assertThat(updatedTarget.lastReportedBalanceMinor).isEqualTo(850_000L)

        // All 6 tables reference target cleanly (and self-counterparty was nulled)
        assertThat(txnRepo.getById("txn_src_1")!!.accountId).isEqualTo(target.id)
        assertThat(txnRepo.getById("txn_tgt_self_cp")!!.counterpartyAccountId).isNull()
        assertThat(txnRepo.getById("txn_third_cp")!!.counterpartyAccountId).isEqualTo(target.id)
        assertThat(snapshotRepo.getLatestForAccount(target.id)!!.id).isEqualTo("snap_src_1")
        assertThat(subscriptionRepo.getById("sub_src_1")!!.accountId).isEqualTo(target.id)
        assertThat(subscriptionRepo.observePatterns().first().single { it.id == "rec_src_1" }.accountId).isEqualTo(target.id)
        assertThat(budgetGoalRepo.getGoalById("goal_src_1")!!.linkedAccountId).isEqualTo(target.id)
    }

    @Test
    fun `loan account creation and portfolio summary report liabilities accurately`() = runTest {
        val savings = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "HDFC Savings",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "1234",
                    openingBalanceInput = "500000.00",
                ),
            ) as AppResult.Success
            ).value

        val loan = (
            accountUseCase.createAccount(
                AccountInput(
                    name = "Home Loan",
                    accountType = AccountType.LOAN,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "7766",
                    openingBalanceInput = "200000.00", // positive input stored as negative liability
                    loanOriginalPrincipalInput = "500000.00",
                    loanInterestRateInput = "8.75",
                    loanEmiAmountInput = "15000.00",
                    loanEmiDay = 5,
                ),
            ) as AppResult.Success
            ).value

        assertThat(loan.accountType).isEqualTo(AccountType.LOAN)
        assertThat(loan.calculatedBalanceMinor).isEqualTo(-20_000_000L)
        assertThat(loan.loanOriginalPrincipalMinor).isEqualTo(50_000_000L)
        assertThat(loan.loanInterestRateBps).isEqualTo(875)
        assertThat(loan.loanEmiAmountMinor).isEqualTo(1_500_000L)
        assertThat(loan.loanEmiDay).isEqualTo(5)

        val recs = mapOf(
            savings.id to AccountBalanceReconciler.reconcile(savings, emptyList(), null),
            loan.id to AccountBalanceReconciler.reconcile(loan, emptyList(), null),
        )
        val summary = AccountManagementUseCase.summarizePortfolio(
            accounts = listOf(savings, loan),
            transactions = emptyList(),
            reconciliationsByAccountId = recs,
        )
        assertThat(summary.totalAssets.amountMinor).isEqualTo(50_000_000L)
        assertThat(summary.totalLiabilities.amountMinor).isEqualTo(20_000_000L)
        assertThat(summary.netWorth.amountMinor).isEqualTo(30_000_000L)
    }
}
