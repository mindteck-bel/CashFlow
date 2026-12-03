package com.cashflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomCustomAccountTypeRepository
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
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.Argon2idPasswordKdf
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.security.backup.EncryptedBackupEngine
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.WallClock
import com.cashflow.feature.clarification.domain.ClarificationResolutionUseCase
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.cashflow.feature.transactions.domain.ManualTransactionInput
import com.cashflow.feature.transactions.domain.TransactionManagementUseCase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase18DataIntegrityIntegrationTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var customTypeRepo: RoomCustomAccountTypeRepository
    private lateinit var categoryRepo: RoomCategoryRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var smsAuditRepo: RoomSmsAuditRepository
    private lateinit var subscriptionRepo: RoomSubscriptionRepository
    private lateinit var budgetGoalRepo: RoomBudgetGoalRepository
    private lateinit var backupStore: RoomBackupSnapshotStore
    private lateinit var pipeline: DefaultSmsPipelineProcessor
    private lateinit var txnUseCase: TransactionManagementUseCase
    private lateinit var clarificationUseCase: ClarificationResolutionUseCase

    private var nowEpochMs = 1_779_278_400_000L // 2026-05-20T12:00:00Z
    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        accountRepo = RoomAccountRepository { db }
        customTypeRepo = RoomCustomAccountTypeRepository { db }
        categoryRepo = RoomCategoryRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        txnRepo = RoomTransactionRepository { db }
        clarificationRepo = RoomClarificationRepository { db }
        snapshotRepo = RoomBalanceSnapshotRepository { db }
        smsAuditRepo = RoomSmsAuditRepository { db }
        subscriptionRepo = RoomSubscriptionRepository { db }
        budgetGoalRepo = RoomBudgetGoalRepository { db }
        backupStore = RoomBackupSnapshotStore({ db }, wallClock)

        val learningEngine = MerchantLearningEngine(merchantRepo, wallClock)
        pipeline = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsAuditRepo,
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
                ) = Unit
            },
            wallClock = wallClock,
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { db },
        )
        txnUseCase = TransactionManagementUseCase(
            transactionRepository = txnRepo,
            accountRepository = accountRepo,
            customAccountTypeRepository = customTypeRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            merchantLearningEngine = learningEngine,
            wallClock = wallClock,
        )
        clarificationUseCase = ClarificationResolutionUseCase(
            clarificationRepository = clarificationRepo,
            transactionRepository = txnRepo,
            accountRepository = accountRepo,
            merchantRepository = merchantRepo,
            merchantLearningEngine = learningEngine,
            wallClock = wallClock,
        )

        runBlocking { DatabaseSeeder(wallClock).seedIfNeeded(db, nowEpochMs) }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `out-of-order historical SMS never overwrites newer reported balance and partial refund reduces category net spend`() =
        runBlocking {
            val savings = Account(
                id = "acc_hdfc_5678",
                name = "HDFC Savings",
                institutionName = "HDFC Bank",
                maskedNumber = "5678",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 5_000_000L, // ₹50,000
                calculatedBalanceMinor = 5_000_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
            accountRepo.upsert(savings)

            // 1. Newer SMS arrives first (May 20): Avl Bal ₹48,000
            val newerTs = nowEpochMs
            pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.2000.00 debited from A/c XX5678 on 20-05-26 to Amazon India. Ref 614011223344. Avl Bal Rs.48000.00",
                    receivedAtEpochMs = newerTs,
                    androidSmsId = 1001L,
                ),
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
            )
            assertThat(accountRepo.getById(savings.id)!!.lastReportedBalanceMinor).isEqualTo(4_800_000L)

            // 2. Older historical SMS imported AFTER (May 10): Avl Bal ₹50,000 -> MUST NOT overwrite newer ₹48,000 reported balance
            val olderTs = newerTs - 10L * 86_400_000L
            pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.500.00 debited from A/c XX5678 on 10-05-26 to Swiggy. Ref 613011223344. Avl Bal Rs.50000.00",
                    receivedAtEpochMs = olderTs,
                    androidSmsId = 1000L,
                ),
                triggerSource = SmsProcessingTriggerSource.HISTORICAL_IMPORT,
            )
            val afterHistorical = accountRepo.getById(savings.id)!!
            assertThat(afterHistorical.lastReportedBalanceMinor).isEqualTo(4_800_000L)
            assertThat(afterHistorical.lastReportedBalanceAtEpochMs).isEqualTo(newerTs)
            // Calculated balance reflects BOTH debits: 50,000 - 2,000 - 500 = ₹47,500
            assertThat(afterHistorical.calculatedBalanceMinor).isEqualTo(4_750_000L)

            // 3. Partial refund of ₹500 from Amazon India (May 21) links to ₹2,000 debit & inherits cat_shopping
            val refundTs = newerTs + 86_400_000L
            val refundRes = pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Refund of Rs.500.00 credited to A/c XX5678 on 21-05-26 from Amazon India. Ref 614199887766.",
                    receivedAtEpochMs = refundTs,
                    androidSmsId = 1002L,
                ),
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
            )
            assertThat(refundRes.createdTransactionIds).hasSize(1)
            val refundTxn = txnRepo.getById(refundRes.createdTransactionIds.single())!!
            assertThat(refundTxn.linkedTransactionId).isNotNull()
            assertThat(refundTxn.categoryId).isEqualTo("cat_shopping")

            // Summary net shopping expense = ₹2,000 - ₹500 = ₹1,500; gross income remains ₹0
            val allTxns = txnRepo.observeTransactions(TransactionQueryFilter()).first()
            val summary = FinancialSummaryCalculator.summarize(allTxns, CurrencyCode.INR)
            assertThat(summary.grossIncome.amountMinor).isEqualTo(0L)
            assertThat(summary.categoryExpenseTotals["cat_shopping"]?.amountMinor).isEqualTo(150_000L)
            assertThat(summary.netExpenses.amountMinor).isEqualTo(200_000L) // 1,500 shopping + 500 swiggy
        }

    @Test
    fun `ignoring clarification reverses balance, editing previously ignored restores totals, and delete unlinks partner`() =
        runBlocking {
            val accA = Account(
                id = "acc_a_1111",
                name = "Account A",
                institutionName = "HDFC Bank",
                maskedNumber = "1111",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 2_000_000L, // ₹20,000
                calculatedBalanceMinor = 2_000_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
            val accB = Account(
                id = "acc_b_2222",
                name = "Account B",
                institutionName = "ICICI Bank",
                maskedNumber = "2222",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 1_000_000L, // ₹10,000
                calculatedBalanceMinor = 1_000_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
            accountRepo.upsert(accA)
            accountRepo.upsert(accB)

            // Unknown merchant SMS triggers PendingClarification & debits accA by ₹1,200 -> ₹18,800
            val exactSmsTs = nowEpochMs + 13_456L
            val smsRes = pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.1200.00 debited from A/c XX1111 via UPI to mysteryshop@okaxis. Ref 614055566677.",
                    receivedAtEpochMs = exactSmsTs,
                    androidSmsId = 2001L,
                ),
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
            )
            val txnId = smsRes.createdTransactionIds.single()
            val clarId = smsRes.pendingClarificationIds.single()
            assertThat(accountRepo.getById(accA.id)!!.calculatedBalanceMinor).isEqualTo(1_880_000L)

            // Ignore transaction via ClarificationResolutionUseCase -> balance MUST revert to ₹20,000 cleanly!
            assertThat(clarificationUseCase.ignoreTransaction(clarId)).isTrue()
            val accAfterIgnore = accountRepo.getById(accA.id)!!
            assertThat(accAfterIgnore.calculatedBalanceMinor).isEqualTo(2_000_000L)
            val reconciledAfterIgnore = AccountBalanceReconciler.reconcile(accAfterIgnore, txnRepo.getByAccountId(accA.id))
            assertThat(reconciledAfterIgnore.calculatedBalance.amountMinor).isEqualTo(2_000_000L)

            // Now edit that previously IGNORED transaction -> moves to accB, amount ₹1,500, SAME date -> MUST preserve exact timestamp & clear isExcludedFromTotals!
            val originalDate = txnRepo.getById(txnId)!!.localDate
            val edited = (
                txnUseCase.updateTransaction(
                    transactionId = txnId,
                    input = ManualTransactionInput(
                        amountInput = "1500.00",
                        accountId = accB.id,
                        transactionType = TransactionType.EXPENSE,
                        direction = TransactionDirection.DEBIT,
                        localDate = originalDate,
                        categoryId = "cat_shopping",
                        merchantOrRecipient = "Mystery Shop",
                        description = "Restored entry",
                        referenceNumber = "614055566677",
                    ),
                ) as AppResult.Success
            ).value

            assertThat(edited.verificationStatus).isEqualTo(VerificationStatus.USER_VERIFIED)
            assertThat(edited.isExcludedFromTotals).isFalse()
            assertThat(edited.occurredAtEpochMs).isEqualTo(exactSmsTs) // exact timestamp preserved!
            assertThat(accountRepo.getById(accA.id)!!.calculatedBalanceMinor).isEqualTo(2_000_000L)
            assertThat(accountRepo.getById(accB.id)!!.calculatedBalanceMinor).isEqualTo(850_000L) // 10,000 - 1,500

            val summaryAfterEdit = FinancialSummaryCalculator.summarize(
                txnRepo.observeTransactions(TransactionQueryFilter()).first(),
                CurrencyCode.INR,
            )
            assertThat(summaryAfterEdit.netExpenses.amountMinor).isEqualTo(150_000L)

            // Create a paired transfer between accA and accB, then delete one leg -> partner unlinked & balance restored
            pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.3000.00 debited from A/c XX1111 via NEFT. Ref 778899001122.",
                    receivedAtEpochMs = nowEpochMs + 100_000L,
                    androidSmsId = 2002L,
                ),
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
            )
            val legBRes = pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-ICICIB",
                    body = "Rs.3000.00 credited to A/c XX2222 via NEFT. Ref 778899001122.",
                    receivedAtEpochMs = nowEpochMs + 120_000L,
                    androidSmsId = 2003L,
                ),
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
            )
            val legB = txnRepo.getById(legBRes.createdTransactionIds.single())!!
            val legAId = legB.linkedTransactionId!!
            assertThat(legB.transactionType).isEqualTo(TransactionType.INTERNAL_TRANSFER)

            assertThat(txnUseCase.deleteTransaction(legB.id)).isTrue()
            assertThat(txnRepo.getById(legB.id)).isNull()
            assertThat(txnRepo.getById(legAId)!!.linkedTransactionId).isNull()

            // Reconciled balances for BOTH accounts must equal stored calculatedBalanceMinor
            val finalRecs = AccountBalanceReconciler.reconcileAll(
                accountRepo.getAll(),
                txnRepo.observeTransactions(TransactionQueryFilter()).first(),
            ).associateBy { it.accountId }
            assertThat(accountRepo.getById(accA.id)!!.calculatedBalanceMinor)
                .isEqualTo(finalRecs[accA.id]!!.calculatedBalance.amountMinor)
            assertThat(accountRepo.getById(accB.id)!!.calculatedBalanceMinor)
                .isEqualTo(finalRecs[accB.id]!!.calculatedBalance.amountMinor)
        }

    @Test
    fun `encrypted backup and atomic restore preserve every entity table, foreign key, and exact minor-unit balance`() =
        runBlocking {
            val acc = Account(
                id = "acc_full_9001",
                name = "Primary Savings",
                institutionName = "HDFC Bank",
                maskedNumber = "9001",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 12_345_678L,
                calculatedBalanceMinor = 12_345_678L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
            accountRepo.upsert(acc)

            // Populate every entity family: SMS, transaction, subscription, recurring pattern, budget, goal
            pipeline.processSms(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.649.00 debited from A/c XX9001 on 20-05-26 to Netflix. Ref 614088899900. Avl Bal Rs.122807.78",
                    receivedAtEpochMs = nowEpochMs,
                    androidSmsId = 3001L,
                ),
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
            )
            subscriptionRepo.upsertSubscription(
                Subscription(
                    id = "sub_nf",
                    name = "Netflix",
                    merchantId = null,
                    accountId = acc.id,
                    categoryId = "cat_subscriptions",
                    amountMinor = 64_900L,
                    currency = CurrencyCode.INR,
                    billingCycle = BillingCycle.MONTHLY,
                    customIntervalDays = null,
                    startDateLocal = "2026-03-20",
                    nextDueDateLocal = "2026-06-20",
                    status = SubscriptionStatus.ACTIVE,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            subscriptionRepo.upsertPattern(
                RecurringPaymentPattern(
                    id = "rpat_nf",
                    clusterKey = "ck_nf_001",
                    merchantId = null,
                    normalizedDescriptor = "netflix",
                    accountId = acc.id,
                    detectedCadence = BillingCycle.MONTHLY,
                    intervalDaysMedian = 30,
                    intervalJitterDays = 1,
                    expectedAmountMinor = 64_900L,
                    amountToleranceBps = 500,
                    occurrenceCount = 3,
                    sampleTransactionIds = listOf("t1", "t2", "t3"),
                    firstSeenAtEpochMs = nowEpochMs - 60L * 86_400_000L,
                    lastSeenAtEpochMs = nowEpochMs,
                    nextExpectedDateLocal = "2026-06-20",
                    approvalStatus = RecurringApprovalStatus.APPROVED,
                    promotedSubscriptionId = "sub_nf",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            budgetGoalRepo.upsertBudget(
                Budget(
                    id = "bud_1",
                    name = "Monthly Cap",
                    categoryId = null,
                    periodType = BudgetPeriodType.MONTHLY,
                    limitAmountMinor = 5_000_000L,
                    currency = CurrencyCode.INR,
                    warningThresholdPct = 80,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            budgetGoalRepo.upsertGoal(
                FinancialGoal(
                    id = "goal_1",
                    name = "Emergency Fund",
                    targetAmountMinor = 50_000_000L,
                    currentAmountMinor = 12_345_678L,
                    currency = CurrencyCode.INR,
                    targetDateLocal = "2027-05-20",
                    iconKey = "savings",
                    colorToken = "emerald",
                    status = FinancialGoalStatus.ACTIVE,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )

            val beforeSnapshot = backupStore.captureSnapshot(includeSmsHistory = true)
            val beforeTxns = txnRepo.observeTransactions(TransactionQueryFilter()).first()
            val beforeSubs = subscriptionRepo.observeSubscriptions().first()
            val beforeBudgets = budgetGoalRepo.observeActiveBudgets().first()
            val beforeGoals = budgetGoalRepo.observeGoals().first()
            val beforeInsights = FinancialInsightsEngine.compute(
                transactions = beforeTxns,
                accounts = accountRepo.getAll(),
                categories = categoryRepo.observeActiveCategories().first(),
                subscriptions = beforeSubs,
                period = InsightsPeriod.MONTHLY,
                anchorDate = LocalDate.of(2026, 5, 20),
            )
            val beforeBudgetEval = BudgetAndGoalCalculator.evaluate(
                budgets = beforeBudgets,
                goals = beforeGoals,
                transactions = beforeTxns,
                accounts = accountRepo.getAll(),
                anchorDate = LocalDate.of(2026, 5, 20),
            )

            val keyProvider = object : VaultKeyProvider {
                override fun copyActiveDbKeyOrNull(): ByteArray = ByteArray(32) { 0x33 }
            }
            val engine = EncryptedBackupEngine(BackupKeyDerivation(Argon2idPasswordKdf()), keyProvider)
            val fastKdf = KdfParameters(memoryKiB = KdfParameters.MIN_MEMORY_KIB, iterations = 2, parallelism = 1, outputLengthBytes = 32)
            val artifact = (
                engine.createBackup(
                    snapshot = beforeSnapshot,
                    backupPassword = "StrongBackup#2026".toCharArray(),
                    optionalRecoveryKeyFormatted = null,
                    kdfParameters = fastKdf,
                ) as AppResult.Success
            ).value

            // Wipe everything atomically and verify empty
            backupStore.wipeAllFinancialDataAtomically()
            assertThat(accountRepo.getAll()).isEmpty()
            assertThat(txnRepo.observeTransactions(TransactionQueryFilter()).first()).isEmpty()
            assertThat(subscriptionRepo.observeSubscriptions().first()).isEmpty()
            assertThat(budgetGoalRepo.observeActiveBudgets().first()).isEmpty()
            assertThat(budgetGoalRepo.observeGoals().first()).isEmpty()

            // Decrypt & restore atomically
            val decrypted = (
                engine.verifyAndDecrypt(
                    cfbkBytes = artifact.bytes,
                    credential = BackupCredential.Password("StrongBackup#2026".toCharArray()),
                ) as AppResult.Success
            ).value
            backupStore.replaceAllDataAtomically(decrypted.snapshot)

            val afterSnapshot = backupStore.captureSnapshot(includeSmsHistory = true)
            assertThat(afterSnapshot.recordCounts()).isEqualTo(beforeSnapshot.recordCounts())
            assertThat(accountRepo.getById(acc.id)!!.calculatedBalanceMinor).isEqualTo(12_280_778L)
            assertThat(accountRepo.getById(acc.id)!!.lastReportedBalanceMinor).isEqualTo(12_280_778L)
            assertThat(subscriptionRepo.observeSubscriptions().first()).hasSize(1)
            assertThat(afterSnapshot.recurringPatterns).hasSize(1)
            assertThat(budgetGoalRepo.observeGoals().first().single().currentAmountMinor).isEqualTo(12_345_678L)

            val afterTxns = txnRepo.observeTransactions(TransactionQueryFilter()).first()
            val afterInsights = FinancialInsightsEngine.compute(
                transactions = afterTxns,
                accounts = accountRepo.getAll(),
                categories = categoryRepo.observeActiveCategories().first(),
                subscriptions = subscriptionRepo.observeSubscriptions().first(),
                period = InsightsPeriod.MONTHLY,
                anchorDate = LocalDate.of(2026, 5, 20),
            )
            val afterBudgetEval = BudgetAndGoalCalculator.evaluate(
                budgets = budgetGoalRepo.observeActiveBudgets().first(),
                goals = budgetGoalRepo.observeGoals().first(),
                transactions = afterTxns,
                accounts = accountRepo.getAll(),
                anchorDate = LocalDate.of(2026, 5, 20),
            )
            assertThat(afterInsights.summary).isEqualTo(beforeInsights.summary)
            assertThat(afterBudgetEval.allBudgets.map { it.actualSpent })
                .isEqualTo(beforeBudgetEval.allBudgets.map { it.actualSpent })
        }
}
