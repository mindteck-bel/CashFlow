package com.cashflow.feature.insights

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.BudgetHealthStatus
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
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
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BudgetsAndGoalsFeatureTest {

    private lateinit var db: CashFlowDatabase
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    @Before
    fun setup() = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        val context = ApplicationProvider.getApplicationContext<Context>()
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
    fun budgetsUpdateLiveWhenTransactionsChangeAndTriggerWarningAndExceededBadges() = runBlocking {
        val budgetRepo = RoomBudgetGoalRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val useCase = BudgetsAndGoalsUseCase(budgetRepo, clock)

        val today = LocalDate.now()
        val epoch = today.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        accountRepo.upsert(
            Account("acc_1", "HDFC", AccountType.SAVINGS, currency = CurrencyCode.INR, createdAtEpochMs = epoch, updatedAtEpochMs = epoch),
        )

        val created = useCase.saveBudget(
            name = "Food Monthly",
            categoryId = DatabaseSeeder.CAT_FOOD_DINING,
            limitInput = "5000.00",
            warningThresholdPct = 80,
            periodType = BudgetPeriodType.MONTHLY,
        )
        assertThat(created).isInstanceOf(AppResult.Success::class.java)

        val vm = BudgetsAndGoalsViewModel(budgetRepo, txnRepo, accountRepo, categoryRepo, useCase)
        try {
            // Initially 0 spent -> ON_TRACK
            val initial = withTimeout(5_000) { vm.uiState.first { it.summary.categoryBudgets.size == 1 } }
            assertThat(initial.summary.categoryBudgets.single().status).isEqualTo(BudgetHealthStatus.ON_TRACK)

            // Add ₹4,200 food expense -> 84% -> APPROACHING_LIMIT
            txnRepo.upsert(
                FinancialTransaction(
                    id = "t_food_1",
                    amountMinor = 420_000L,
                    currency = CurrencyCode.INR,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = epoch,
                    localDate = today.toString(),
                    accountId = "acc_1",
                    categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                    sourceType = TransactionSourceType.MANUAL,
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 100,
                    verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                    dedupFingerprint = "fp_f1",
                    createdAtEpochMs = epoch,
                    updatedAtEpochMs = epoch,
                ),
            )
            val approaching = withTimeout(5_000) {
                vm.uiState.first {
                    it.summary.categoryBudgets.firstOrNull()?.status == BudgetHealthStatus.APPROACHING_LIMIT
                }
            }
            assertThat(approaching.summary.categoryBudgets.single().percentUsed).isEqualTo(BigDecimal("84.00"))
            assertThat(approaching.summary.approachingCount).isEqualTo(1)

            // Add ₹1,000 more food expense -> ₹5,200 (104%) -> EXCEEDED
            txnRepo.upsert(
                FinancialTransaction(
                    id = "t_food_2",
                    amountMinor = 100_000L,
                    currency = CurrencyCode.INR,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = epoch + 1000,
                    localDate = today.toString(),
                    accountId = "acc_1",
                    categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                    sourceType = TransactionSourceType.MANUAL,
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 100,
                    verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                    dedupFingerprint = "fp_f2",
                    createdAtEpochMs = epoch,
                    updatedAtEpochMs = epoch,
                ),
            )
            val exceeded = withTimeout(5_000) {
                vm.uiState.first {
                    it.summary.categoryBudgets.firstOrNull()?.status == BudgetHealthStatus.EXCEEDED
                }
            }
            assertThat(exceeded.summary.categoryBudgets.single().actualSpent.amountMinor).isEqualTo(520_000L)
            assertThat(exceeded.summary.categoryBudgets.single().remaining.amountMinor).isEqualTo(-20_000L)
            assertThat(exceeded.summary.exceededCount).isEqualTo(1)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun savingsGoalCrudAndContributionsAutoCompleteWhenTargetReached() = runBlocking {
        val budgetRepo = RoomBudgetGoalRepository { db }
        val useCase = BudgetsAndGoalsUseCase(budgetRepo, clock)

        val goalRes = useCase.saveGoal(
            name = "Vacation Fund",
            targetInput = "20000.00",
            initialSavedInput = "5000.00",
            targetDateLocal = LocalDate.now().plusMonths(5).toString(),
        )
        assertThat(goalRes).isInstanceOf(AppResult.Success::class.java)
        val goal = (goalRes as AppResult.Success).value
        assertThat(goal.status).isEqualTo(FinancialGoalStatus.ACTIVE)

        val contrib1 = useCase.addGoalContribution(goal.id, "10000.00")
        assertThat((contrib1 as AppResult.Success).value.currentAmountMinor).isEqualTo(1_500_000L)
        assertThat(contrib1.value.status).isEqualTo(FinancialGoalStatus.ACTIVE)

        val contrib2 = useCase.addGoalContribution(goal.id, "5000.00")
        assertThat((contrib2 as AppResult.Success).value.currentAmountMinor).isEqualTo(2_000_000L)
        assertThat(contrib2.value.status).isEqualTo(FinancialGoalStatus.COMPLETED)

        useCase.deleteGoal(goal.id)
        assertThat(budgetRepo.getGoalById(goal.id)).isNull()
    }

    @Test
    fun viewModelSupportsBudgetAndGoalCreateEditContributeAndDeleteFlows(): Unit = runBlocking {
        val budgetRepo = RoomBudgetGoalRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val useCase = BudgetsAndGoalsUseCase(budgetRepo, clock)
        val vm = BudgetsAndGoalsViewModel(budgetRepo, txnRepo, accountRepo, categoryRepo, useCase)

        try {
            // Create budget via ViewModel
            vm.saveBudget(
                name = "Monthly Overall",
                categoryId = null,
                limitInput = "50000",
                warningThresholdPct = 80,
                periodType = BudgetPeriodType.MONTHLY,
            )
            val createdBudgetState = withTimeout(5_000) {
                vm.uiState.first { it.summary.allBudgets.size == 1 }
            }
            val createdBudget = createdBudgetState.summary.allBudgets.single().budget
            assertThat(createdBudget.name).isEqualTo("Monthly Overall")
            assertThat(createdBudget.limitAmountMinor).isEqualTo(5_000_000L)

            // Edit existing budget via ViewModel
            vm.saveBudget(
                name = "Monthly Cap Updated",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                limitInput = "12500.50",
                warningThresholdPct = 90,
                periodType = BudgetPeriodType.QUARTERLY,
                budgetId = createdBudget.id,
            )
            val editedBudgetState = withTimeout(5_000) {
                vm.uiState.first {
                    it.summary.allBudgets.firstOrNull()?.budget?.name == "Monthly Cap Updated"
                }
            }
            val editedBudget = editedBudgetState.summary.allBudgets.single().budget
            assertThat(editedBudget.id).isEqualTo(createdBudget.id)
            assertThat(editedBudget.limitAmountMinor).isEqualTo(1_250_050L)
            assertThat(editedBudget.warningThresholdPct).isEqualTo(90)
            assertThat(editedBudget.categoryId).isEqualTo(DatabaseSeeder.CAT_FOOD_DINING)

            // Delete budget via ViewModel
            vm.deleteBudget(createdBudget.id)
            withTimeout(5_000) { vm.uiState.first { it.summary.allBudgets.isEmpty() } }

            // Create goal via ViewModel
            vm.saveGoal(
                name = "Emergency Fund",
                targetInput = "100000",
                initialSavedInput = "25000",
                targetDateLocal = LocalDate.now().plusMonths(6).toString(),
                notes = "6 months expenses",
            )
            val createdGoalState = withTimeout(5_000) {
                vm.uiState.first { it.summary.goals.size == 1 }
            }
            val createdGoal = createdGoalState.summary.goals.single().goal
            assertThat(createdGoal.name).isEqualTo("Emergency Fund")
            assertThat(createdGoal.notes).isEqualTo("6 months expenses")

            // Edit goal via ViewModel
            vm.saveGoal(
                name = "Rainy Day Fund",
                targetInput = "120000",
                initialSavedInput = "30000",
                targetDateLocal = LocalDate.now().plusMonths(8).toString(),
                notes = "Updated target",
                goalId = createdGoal.id,
            )
            val editedGoalState = withTimeout(5_000) {
                vm.uiState.first {
                    it.summary.goals.firstOrNull()?.goal?.name == "Rainy Day Fund"
                }
            }
            val editedGoal = editedGoalState.summary.goals.single().goal
            assertThat(editedGoal.id).isEqualTo(createdGoal.id)
            assertThat(editedGoal.targetAmountMinor).isEqualTo(12_000_000L)
            assertThat(editedGoal.currentAmountMinor).isEqualTo(3_000_000L)
            assertThat(editedGoal.notes).isEqualTo("Updated target")

            // Contribute to goal via ViewModel
            vm.addContribution(createdGoal.id, "90000")
            val completedGoalState = withTimeout(5_000) {
                vm.uiState.first {
                    it.summary.goals.firstOrNull()?.isCompleted == true
                }
            }
            assertThat(completedGoalState.summary.goals.single().savedAmount.amountMinor).isEqualTo(12_000_000L)

            // Clear status message & delete goal
            vm.clearStatusMessage()
            vm.deleteGoal(createdGoal.id)
            withTimeout(5_000) { vm.uiState.first { it.summary.goals.isEmpty() } }
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
