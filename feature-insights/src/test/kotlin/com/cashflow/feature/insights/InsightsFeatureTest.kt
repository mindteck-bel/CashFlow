package com.cashflow.feature.insights

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomFinancialObligationRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialObligation
import com.cashflow.core.model.FinancialObligationKind
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodPreferences
import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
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
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class InsightsFeatureTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var prefsStore: SharedPrefsAppPreferencesStore
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    @Before
    fun setup() = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("cashflow_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        prefsStore = SharedPrefsAppPreferencesStore(context)
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(clock).seedIfNeeded(db, clock.nowEpochMs())
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun insightsViewModel_switchesPeriodFiltersAndExcludesInternalTransfers() = runBlocking {
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val subRepo = RoomSubscriptionRepository { db }
        val clarRepo = RoomClarificationRepository { db }
        val budgetGoalRepo = RoomBudgetGoalRepository { db }
        val obligationRepo = RoomFinancialObligationRepository { db }

        val today = LocalDate.now()
        val epoch = today.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        accountRepo.upsert(
            Account("acc_1", "HDFC", AccountType.SAVINGS, currency = CurrencyCode.INR, createdAtEpochMs = epoch, updatedAtEpochMs = epoch),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_this_month",
                amountMinor = 300_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_GROCERIES,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_tm",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_internal_transfer",
                amountMinor = 900_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.INTERNAL_TRANSFER,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_INTERNAL_TRANSFER,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_it",
                isExcludedFromTotals = true,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )

        val vm = InsightsViewModel(txnRepo, accountRepo, categoryRepo, subRepo, clarRepo, budgetGoalRepo, obligationRepo, prefsStore)
        try {
            val monthly = withTimeout(5_000) {
                vm.uiState.first { it.snapshot.summary.netExpenses.amountMinor == 300_000L }
            }
            assertThat(monthly.periodPreferences.kind).isEqualTo(FinancialPeriodKind.SALARY_CYCLE)
            assertThat(monthly.snapshot.summary.excludedTransferVolume.amountMinor).isEqualTo(900_000L)

            prefsStore.setFinancialPeriod(FinancialPeriodPreferences(kind = FinancialPeriodKind.CALENDAR_MONTH))
            val calendar = withTimeout(5_000) {
                vm.uiState.first { it.periodPreferences.kind == FinancialPeriodKind.CALENDAR_MONTH }
            }
            assertThat(calendar.resolvedPeriod.start.dayOfMonth).isEqualTo(1)
            assertThat(calendar.snapshot.summary.netExpenses.amountMinor).isEqualTo(300_000L)

            vm.stepPeriod(-1)
            val prevMonth = withTimeout(5_000) {
                vm.uiState.first { it.periodOffset == -1 }
            }
            assertThat(prevMonth.canStepForward).isTrue()
            vm.stepPeriod(2)
            val resetMonth = withTimeout(5_000) {
                vm.uiState.first { it.periodOffset == 0 }
            }
            assertThat(resetMonth.canStepForward).isFalse()
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun insightsViewModel_tracksPortfolioNetWorthLoanPrincipalSplitAndRefundNetting() = runBlocking {
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val subRepo = RoomSubscriptionRepository { db }
        val clarRepo = RoomClarificationRepository { db }
        val budgetGoalRepo = RoomBudgetGoalRepository { db }
        val obligationRepo = RoomFinancialObligationRepository { db }

        val today = LocalDate.now()
        val epoch = today.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        accountRepo.upsert(
            Account("acc_bank", "HDFC", AccountType.SAVINGS, openingBalanceMinor = 5_000_000L, currency = CurrencyCode.INR, createdAtEpochMs = epoch, updatedAtEpochMs = epoch),
        )
        accountRepo.upsert(
            Account("acc_loan", "Car Loan", AccountType.LOAN, openingBalanceMinor = 3_000_000L, currency = CurrencyCode.INR, createdAtEpochMs = epoch, updatedAtEpochMs = epoch),
        )
        // ₹5,000 expense with ₹1,000 refund -> ₹4,000 net expense
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_exp",
                amountMinor = 500_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_bank",
                categoryId = DatabaseSeeder.CAT_SHOPPING,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_exp_p6",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_ref",
                amountMinor = 100_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.REFUND,
                direction = TransactionDirection.CREDIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_bank",
                categoryId = DatabaseSeeder.CAT_SHOPPING,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_ref_p6",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        // ₹10,000 EMI split: ₹8,000 principal + ₹2,000 interest -> only ₹2,000 adds to expenses!
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_emi_bank",
                amountMinor = 1_000_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EMI,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_bank",
                counterpartyAccountId = "acc_loan",
                principalMinor = 800_000L,
                interestMinor = 200_000L,
                categoryId = DatabaseSeeder.CAT_EMI_LOANS,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_emi_bank_p6",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_emi_loan",
                amountMinor = 1_000_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EMI,
                direction = TransactionDirection.CREDIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_loan",
                counterpartyAccountId = "acc_bank",
                principalMinor = 800_000L,
                interestMinor = 200_000L,
                categoryId = DatabaseSeeder.CAT_EMI_LOANS,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_emi_loan_p6",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )

        budgetGoalRepo.upsertBudget(
            Budget(
                id = "b_shop",
                name = "Shopping",
                categoryId = DatabaseSeeder.CAT_SHOPPING,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 1_000_000L, // ₹10,000
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        obligationRepo.upsert(
            FinancialObligation(
                id = "obl_1",
                title = "Card Bill",
                kind = FinancialObligationKind.CREDIT_CARD_PAYMENT,
                status = FinancialObligationStatus.UPCOMING,
                amountMinor = 250_000L,
                dueDateLocal = today.plusDays(3).toString(),
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )

        val vm = InsightsViewModel(txnRepo, accountRepo, categoryRepo, subRepo, clarRepo, budgetGoalRepo, obligationRepo, prefsStore)
        try {
            val state = withTimeout(5_000) {
                vm.uiState.first {
                    it.snapshot.portfolio.ownedAccountCount == 2 &&
                        it.budgetsAndGoals.allBudgets.isNotEmpty() &&
                        it.upcomingObligationsCount == 1
                }
            }
            // Expenses: ₹5,000 + ₹2,000 interest - ₹1,000 refund = ₹6,000
            assertThat(state.snapshot.summary.netExpenses.amountMinor).isEqualTo(600_000L)
            assertThat(state.snapshot.summary.totalRefundsAndReversals.amountMinor).isEqualTo(100_000L)
            assertThat(state.snapshot.summary.loanPrincipalRepaymentOutflow.amountMinor).isEqualTo(800_000L)
            // Bank balance: ₹50,000 - ₹5,000 + ₹1,000 - ₹10,000 = ₹36,000
            // Loan remaining principal: ₹30,000 - ₹8,000 = ₹22,000
            // Net Worth: ₹36,000 - ₹22,000 = ₹14,000
            assertThat(state.snapshot.portfolio.totalAssets.amountMinor).isEqualTo(3_600_000L)
            assertThat(state.snapshot.portfolio.totalLiabilities.amountMinor).isEqualTo(2_200_000L)
            assertThat(state.snapshot.portfolio.netWorth.amountMinor).isEqualTo(1_400_000L)
            assertThat(state.budgetsAndGoals.allBudgets.first().actualSpent.amountMinor).isEqualTo(400_000L)
            assertThat(state.upcomingObligationsTotal.amountMinor).isEqualTo(250_000L)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
