package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class BudgetAndGoalCalculatorTest {

    private val anchor = LocalDate.of(2026, 12, 15)

    private val card = Account(
        id = "acc_cc",
        name = "HDFC Card",
        accountType = AccountType.CREDIT_CARD,
        trackCardPurchasesIndividually = true,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
    )

    private val categories = listOf(
        TransactionCategory("cat_food", "Food & Dining", kind = CategoryKind.EXPENSE, iconKey = "restaurant", colorToken = "cat_food", isSystemDefault = true, createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
        TransactionCategory("cat_shop", "Shopping", kind = CategoryKind.EXPENSE, iconKey = "bag", colorToken = "cat_shop", isSystemDefault = true, createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
    )

    @Test
    fun evaluatesOverallAndCategoryBudgetsWithThresholdsAndExcludesTransfersAndCardSettlements() {
        val budgets = listOf(
            Budget(
                id = "b_overall",
                name = "Monthly Overall",
                categoryId = null,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 1_000_000L, // ₹10,000
                warningThresholdPct = 80,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
            ),
            Budget(
                id = "b_food",
                name = "Food Budget",
                categoryId = "cat_food",
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 500_000L, // ₹5,000
                warningThresholdPct = 80,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
            ),
            Budget(
                id = "b_shop",
                name = "Shopping Budget",
                categoryId = "cat_shop",
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 300_000L, // ₹3,000
                warningThresholdPct = 80,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
            ),
        )

        val txns = listOf(
            // Food spend ₹4,200 -> 84% of ₹5,000 -> APPROACHING_LIMIT
            txn("t1", 420_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, "2026-12-03", "cat_food"),
            // Shopping spend ₹3,500 -> 116.67% of ₹3,000 -> EXCEEDED
            txn("t2", 350_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, "2026-12-05", "cat_shop"),
            // Internal transfer ₹20,000 -> MUST NOT affect overall budget
            txn("t3", 2_000_000L, TransactionType.INTERNAL_TRANSFER, TransactionDirection.DEBIT, "2026-12-06", null, excluded = true),
            // Credit card bill settlement ₹8,000 -> MUST NOT affect overall budget
            txn("t4", 800_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.DEBIT, "2026-12-07", null, counterpartyId = "acc_cc"),
            // Previous month food spend ₹9,000 -> MUST NOT affect December budget
            txn("t5", 900_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, "2026-11-25", "cat_food"),
        )

        val result = BudgetAndGoalCalculator.evaluate(
            budgets = budgets,
            goals = emptyList(),
            transactions = txns,
            accounts = listOf(card),
            categories = categories,
            anchorDate = anchor,
        )

        // Overall: 420k + 350k = 770k / 1,000k = 77.00% -> ON_TRACK
        val overall = result.overallBudgets.single()
        assertThat(overall.actualSpent.amountMinor).isEqualTo(770_000L)
        assertThat(overall.remaining.amountMinor).isEqualTo(230_000L)
        assertThat(overall.percentUsed).isEqualTo(BigDecimal("77.00"))
        assertThat(overall.status).isEqualTo(BudgetHealthStatus.ON_TRACK)

        val food = result.categoryBudgets.first { it.budget.id == "b_food" }
        assertThat(food.actualSpent.amountMinor).isEqualTo(420_000L)
        assertThat(food.percentUsed).isEqualTo(BigDecimal("84.00"))
        assertThat(food.status).isEqualTo(BudgetHealthStatus.APPROACHING_LIMIT)

        val shop = result.categoryBudgets.first { it.budget.id == "b_shop" }
        assertThat(shop.actualSpent.amountMinor).isEqualTo(350_000L)
        assertThat(shop.remaining.amountMinor).isEqualTo(-50_000L)
        assertThat(shop.percentUsed).isEqualTo(BigDecimal("116.67"))
        assertThat(shop.status).isEqualTo(BudgetHealthStatus.EXCEEDED)

        assertThat(result.approachingCount).isEqualTo(1)
        assertThat(result.exceededCount).isEqualTo(1)
    }

    @Test
    fun evaluatesSavingsGoalsProgressRemainingDaysAndMonthlyPace() {
        val activeGoal = FinancialGoal(
            id = "g1",
            name = "Emergency Fund",
            targetAmountMinor = 10_000_000L, // ₹100,000
            currentAmountMinor = 4_000_000L, // ₹40,000
            targetDateLocal = "2027-06-15", // ~6 months from 2026-12-15
            status = FinancialGoalStatus.ACTIVE,
            iconKey = "savings",
            colorToken = "primary",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val completedGoal = FinancialGoal(
            id = "g2",
            name = "New Laptop",
            targetAmountMinor = 5_000_000L,
            currentAmountMinor = 5_000_000L,
            targetDateLocal = "2027-01-01",
            status = FinancialGoalStatus.COMPLETED,
            iconKey = "laptop",
            colorToken = "tertiary",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        val summary = BudgetAndGoalCalculator.evaluate(
            budgets = emptyList(),
            goals = listOf(activeGoal, completedGoal),
            transactions = emptyList(),
            anchorDate = anchor,
        )

        val g1 = summary.goals.first { it.goal.id == "g1" }
        assertThat(g1.progressPercent).isEqualTo(BigDecimal("40.00"))
        assertThat(g1.remainingAmount.amountMinor).isEqualTo(6_000_000L)
        assertThat(g1.isCompleted).isFalse()
        assertThat(g1.daysRemaining).isEqualTo(182L)
        assertThat(g1.requiredMonthlyPace!!.amountMinor).isIn(990_000L..1_010_000L) // ~₹10,000/mo

        val g2 = summary.goals.first { it.goal.id == "g2" }
        assertThat(g2.progressPercent).isEqualTo(BigDecimal("100.00"))
        assertThat(g2.remainingAmount.amountMinor).isEqualTo(0L)
        assertThat(g2.isCompleted).isTrue()
        assertThat(g2.requiredMonthlyPace!!.amountMinor).isEqualTo(0L)

        assertThat(summary.totalGoalTarget.amountMinor).isEqualTo(15_000_000L)
        assertThat(summary.totalGoalSaved.amountMinor).isEqualTo(9_000_000L)
    }

    private fun txn(
        id: String,
        amountMinor: Long,
        type: TransactionType,
        direction: TransactionDirection,
        localDate: String,
        categoryId: String?,
        excluded: Boolean = false,
        counterpartyId: String? = null,
    ) = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        transactionType = type,
        direction = direction,
        occurredAtEpochMs = 1_765_000_000_000L,
        localDate = localDate,
        accountId = "acc_1",
        counterpartyAccountId = counterpartyId,
        categoryId = categoryId,
        sourceType = TransactionSourceType.MANUAL,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 100,
        verificationStatus = VerificationStatus.MANUALLY_ENTERED,
        dedupFingerprint = "fp_$id",
        isExcludedFromTotals = excluded,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
    )
}
