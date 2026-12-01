package com.cashflow.feature.accounts

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountMaintenanceStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.finance.ReconciliationStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.AccountManagementUseCase
import com.cashflow.feature.accounts.domain.ManualAdjustmentMode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccountManagementTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var useCase: AccountManagementUseCase
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    @Before
    fun setup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(clock).seedIfNeeded(db, clock.nowEpochMs())
        accountRepo = RoomAccountRepository { db }
        txnRepo = RoomTransactionRepository { db }
        snapshotRepo = RoomBalanceSnapshotRepository { db }
        useCase = AccountManagementUseCase(
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            balanceSnapshotRepository = snapshotRepo,
            accountMaintenanceStore = RoomAccountMaintenanceStore { db },
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { db },
            clarificationRepository = RoomClarificationRepository { db },
            wallClock = clock,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun accountCrud_supportsAllRequiredAccountTypesAndArchiveLifecycle() = runTest {
        val types = listOf(
            AccountType.SAVINGS,
            AccountType.SALARY,
            AccountType.CREDIT_CARD,
            AccountType.CASH,
            AccountType.UPI_LINKED,
            AccountType.CUSTOM,
        )
        val created = types.mapIndexed { idx, type ->
            val res = useCase.createAccount(
                AccountInput(
                    name = "My ${type.name}",
                    accountType = type,
                    institutionName = "Bank $idx",
                    maskedNumberInput = "XX${1000 + idx}",
                    openingBalanceInput = "1000.00",
                    creditLimitInput = if (type == AccountType.CREDIT_CARD) "250000.00" else null,
                ),
            )
            assertThat(res).isInstanceOf(AppResult.Success::class.java)
            (res as AppResult.Success).value
        }

        assertThat(created).hasSize(6)
        assertThat(created[0].maskedNumber).isEqualTo("1000")
        assertThat(created[2].creditLimitMinor).isEqualTo(25_000_000L)

        // Update name & archive
        val updated = (
            useCase.updateAccount(
                created[0].id,
                AccountInput(
                    name = "HDFC Primary Savings",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "9876",
                    openingBalanceInput = "2500.00",
                ),
            ) as AppResult.Success
            ).value
        assertThat(updated.name).isEqualTo("HDFC Primary Savings")
        assertThat(updated.openingBalanceMinor).isEqualTo(250_000L)

        useCase.setArchived(updated.id, archived = true)
        assertThat(accountRepo.getById(updated.id)!!.isArchived).isTrue()
        assertThat(accountRepo.observeActiveAccounts().first().map { it.id }).doesNotContain(updated.id)
    }

    @Test
    fun balanceReconciliationAndManualAdjustments_distinguishReportedVsCalculated() = runTest {
        val acc = (
            useCase.createAccount(
                AccountInput(
                    name = "HDFC Savings",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "4321",
                    openingBalanceInput = "50000.00",
                ),
            ) as AppResult.Success
            ).value

        // Add ₹10,000 expense -> calculated balance = ₹40,000
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_exp_1",
                amountMinor = 1_000_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = clock.nowEpochMs(),
                localDate = "2026-12-01",
                accountId = acc.id,
                categoryId = DatabaseSeeder.CAT_SHOPPING,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_exp_1",
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )

        // Mode 1: Record bank-reported balance of ₹39,500 -> discrepancy -₹500, calculated stays ₹40,000
        val snapResult = (
            useCase.applyManualBalanceAdjustment(
                accountId = acc.id,
                targetBalanceInput = "39500.00",
                mode = ManualAdjustmentMode.RECORD_REPORTED_SNAPSHOT,
            ) as AppResult.Success
            ).value
        assertThat(snapResult.calculatedBalance.amountMinor).isEqualTo(4_000_000L)
        assertThat(snapResult.reportedBalance!!.amountMinor).isEqualTo(3_950_000L)
        assertThat(snapResult.discrepancy!!.amountMinor).isEqualTo(-50_000L)
        assertThat(snapResult.status).isEqualTo(ReconciliationStatus.DISCREPANCY_DETECTED)

        val snapshots = snapshotRepo.observeForAccount(acc.id).first()
        assertThat(snapshots.first().source).isEqualTo(BalanceSnapshotSource.MANUAL_ADJUSTMENT)

        // Mode 2: Align opening balance to verified ₹39,500 -> reconciled cleanly with ₹0 delta
        val aligned = (
            useCase.applyManualBalanceAdjustment(
                accountId = acc.id,
                targetBalanceInput = "39500.00",
                mode = ManualAdjustmentMode.ALIGN_OPENING_BALANCE,
            ) as AppResult.Success
            ).value
        assertThat(aligned.status).isEqualTo(ReconciliationStatus.RECONCILED)
        assertThat(aligned.calculatedBalance.amountMinor).isEqualTo(3_950_000L)
        assertThat(aligned.discrepancy!!.amountMinor).isEqualTo(0L)
    }

    @Test
    fun creditCardSettlementAndInternalTransfer_preventDoubleCountingInNetSummaryAndExpenses() = runTest {
        val savings = (
            useCase.createAccount(
                AccountInput("HDFC Savings", AccountType.SAVINGS, "HDFC Bank", "1234", openingBalanceInput = "100000.00"),
            ) as AppResult.Success
            ).value
        val card = (
            useCase.createAccount(
                AccountInput(
                    name = "HDFC Millennia CC",
                    accountType = AccountType.CREDIT_CARD,
                    institutionName = "HDFC Bank",
                    maskedNumberInput = "9999",
                    openingBalanceInput = "0.00",
                    trackCardPurchasesIndividually = true,
                ),
            ) as AppResult.Success
            ).value

        // 1) ₹5,000 purchase on Credit Card
        val purchase = FinancialTransaction(
            id = "txn_cc_buy",
            amountMinor = 500_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = clock.nowEpochMs(),
            localDate = "2026-12-01",
            accountId = card.id,
            categoryId = DatabaseSeeder.CAT_SHOPPING,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 95,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_cc_buy",
            createdAtEpochMs = clock.nowEpochMs(),
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        // 2) ₹5,000 CC Bill Settlement from Savings -> Credit Card (paired, excluded from expense totals)
        val ccDebit = FinancialTransaction(
            id = "txn_cc_pay_out",
            amountMinor = 500_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.CREDIT_CARD_PAYMENT,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = clock.nowEpochMs() + 1000L,
            localDate = "2026-12-01",
            accountId = savings.id,
            counterpartyAccountId = card.id,
            linkedTransactionId = null,
            categoryId = DatabaseSeeder.CAT_CC_SETTLEMENT,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 95,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_cc_out",
            isExcludedFromTotals = true,
            createdAtEpochMs = clock.nowEpochMs(),
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        val ccCredit = ccDebit.copy(
            id = "txn_cc_pay_in",
            direction = TransactionDirection.CREDIT,
            accountId = card.id,
            counterpartyAccountId = savings.id,
            linkedTransactionId = null,
            dedupFingerprint = "fp_cc_in",
        )
        listOf(purchase, ccDebit, ccCredit).forEach { txnRepo.upsert(it) }
        txnRepo.linkTransactions("txn_cc_pay_out", "txn_cc_pay_in", true, clock.nowEpochMs())
        val allTxns = listOf(
            purchase,
            txnRepo.getById("txn_cc_pay_out")!!,
            txnRepo.getById("txn_cc_pay_in")!!,
        )

        val accounts = listOf(savings, card)
        val recs = AccountBalanceReconciler.reconcileAll(accounts, allTxns).associateBy { it.accountId }

        // Savings is ₹95,000, Card is ₹0 -> Net balance across accounts is ₹95,000 (not ₹90,000!)
        val portfolio = AccountManagementUseCase.summarizePortfolio(accounts, allTxns, recs)
        assertThat(portfolio.netCalculatedBalance.amountMinor).isEqualTo(9_500_000L)
        assertThat(portfolio.excludedCardSettlementVolume.amountMinor).isEqualTo(500_000L)

        // Expenses count ONLY the ₹5,000 card purchase, NEVER the ₹5,000 settlement
        val finSummary = FinancialSummaryCalculator.summarize(allTxns, accountsById = accounts.associateBy { it.id })
        assertThat(finSummary.netExpenses.amountMinor).isEqualTo(500_000L)
    }

    @Test
    fun smsAccountSuffixMatching_resolvesInstitutionAndMaskDeterministically() = runTest {
        val hdfc = (
            useCase.createAccount(
                AccountInput("HDFC Savings", AccountType.SAVINGS, "HDFC Bank", "1234"),
            ) as AppResult.Success
            ).value
        val icici = (
            useCase.createAccount(
                AccountInput("ICICI Salary", AccountType.SALARY, "ICICI Bank", "5678"),
            ) as AppResult.Success
            ).value

        assertThat(useCase.matchAccountBySmsHints("HDFC", "XX1234")?.id).isEqualTo(hdfc.id)
        assertThat(useCase.matchAccountBySmsHints(null, "5678")?.id).isEqualTo(icici.id)
        assertThat(useCase.matchAccountBySmsHints("SBI", "9999")).isNull()
    }
}
