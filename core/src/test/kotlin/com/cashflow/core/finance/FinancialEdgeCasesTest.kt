package com.cashflow.core.finance

import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class FinancialEdgeCasesTest {

    private val foodCategory = TransactionCategory(
        id = "cat_food_dining",
        name = "Food & Dining",
        kind = CategoryKind.EXPENSE,
        iconKey = "restaurant",
        colorToken = "orange",
        isSystemDefault = true,
        sortOrder = 1,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
    )

    @Test
    fun `multi-currency transactions stay strictly isolated across summary insights and budgets`() {
        val txns = listOf(
            sampleTxn("t_inr_inc", 10_000_000L, CurrencyCode.INR, TransactionDirection.CREDIT, TransactionType.INCOME, "2026-03-01", "cat_salary"),
            sampleTxn("t_inr_exp", 250_000L, CurrencyCode.INR, TransactionDirection.DEBIT, TransactionType.EXPENSE, "2026-03-05", "cat_food_dining"),
            sampleTxn("t_usd_exp", 50_000L, CurrencyCode.USD, TransactionDirection.DEBIT, TransactionType.EXPENSE, "2026-03-06", "cat_food_dining"),
            sampleTxn("t_eur_exp", 30_000L, CurrencyCode.EUR, TransactionDirection.DEBIT, TransactionType.EXPENSE, "2026-03-07", "cat_food_dining"),
        )

        val inrSummary = FinancialSummaryCalculator.summarize(txns, currency = CurrencyCode.INR)
        assertThat(inrSummary.grossIncome.amountMinor).isEqualTo(10_000_000L)
        assertThat(inrSummary.netExpenses.amountMinor).isEqualTo(250_000L)

        val usdSummary = FinancialSummaryCalculator.summarize(txns, currency = CurrencyCode.USD)
        assertThat(usdSummary.grossIncome.amountMinor).isEqualTo(0L)
        assertThat(usdSummary.netExpenses.amountMinor).isEqualTo(50_000L)

        val eurInsights = FinancialInsightsEngine.compute(
            transactions = txns,
            categories = listOf(foodCategory),
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.of(2026, 3, 15),
            currency = CurrencyCode.EUR,
        )
        assertThat(eurInsights.summary.netExpenses.currency).isEqualTo(CurrencyCode.EUR)
        assertThat(eurInsights.summary.netExpenses.amountMinor).isEqualTo(30_000L)
        assertThat(eurInsights.summary.grossIncome.amountMinor).isEqualTo(0L)

        val usdBudget = Budget(
            id = "b_usd",
            name = "USD Dining",
            categoryId = "cat_food_dining",
            periodType = BudgetPeriodType.MONTHLY,
            limitAmountMinor = 60_000L,
            currency = CurrencyCode.USD,
            warningThresholdPct = 80,
            isActive = true,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val budgetEval = BudgetAndGoalCalculator.evaluate(
            budgets = listOf(usdBudget),
            goals = emptyList(),
            transactions = txns,
            categories = listOf(foodCategory),
            currency = CurrencyCode.USD,
            anchorDate = LocalDate.of(2026, 3, 15),
        )
        assertThat(budgetEval.categoryBudgets).hasSize(1)
        assertThat(budgetEval.categoryBudgets.first().actualSpent.amountMinor).isEqualTo(50_000L)
        assertThat(budgetEval.categoryBudgets.first().status).isEqualTo(BudgetHealthStatus.APPROACHING_LIMIT)
    }

    @Test
    fun `leap year month-end and year-boundary dates compute accurately without drift`() {
        // Leap year Jan 31 -> Feb 29 (2024 is leap year)
        assertThat(
            SubscriptionDetectionEngine.computeNextExpectedDate(
                lastDate = LocalDate.of(2024, 1, 31),
                billingCycle = BillingCycle.MONTHLY,
            ),
        ).isEqualTo(LocalDate.of(2024, 2, 29))

        // Non-leap year Jan 31 -> Feb 28 (2025 is non-leap year)
        assertThat(
            SubscriptionDetectionEngine.computeNextExpectedDate(
                lastDate = LocalDate.of(2025, 1, 31),
                billingCycle = BillingCycle.MONTHLY,
            ),
        ).isEqualTo(LocalDate.of(2025, 2, 28))

        // Leap day annual subscription rolls cleanly to Feb 28 in non-leap year
        assertThat(
            SubscriptionDetectionEngine.computeNextExpectedDate(
                lastDate = LocalDate.of(2024, 2, 29),
                billingCycle = BillingCycle.ANNUAL,
            ),
        ).isEqualTo(LocalDate.of(2025, 2, 28))

        // Year-boundary insights: Dec 2025 -> Jan 2026 MoM comparison & 6-month trend
        val yearBoundaryTxns = listOf(
            sampleTxn("t_dec_inc", 5_000_000L, CurrencyCode.INR, TransactionDirection.CREDIT, TransactionType.INCOME, "2025-12-31", "cat_salary"),
            sampleTxn("t_dec_exp", 2_000_000L, CurrencyCode.INR, TransactionDirection.DEBIT, TransactionType.EXPENSE, "2025-12-31", "cat_food_dining"),
            sampleTxn("t_jan_inc", 6_000_000L, CurrencyCode.INR, TransactionDirection.CREDIT, TransactionType.INCOME, "2026-01-01", "cat_salary"),
            sampleTxn("t_jan_exp", 1_500_000L, CurrencyCode.INR, TransactionDirection.DEBIT, TransactionType.EXPENSE, "2026-01-01", "cat_food_dining"),
        )

        val janInsights = FinancialInsightsEngine.compute(
            transactions = yearBoundaryTxns,
            categories = listOf(foodCategory),
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.of(2026, 1, 15),
            currency = CurrencyCode.INR,
        )
        assertThat(janInsights.summary.grossIncome.amountMinor).isEqualTo(6_000_000L)
        assertThat(janInsights.summary.netExpenses.amountMinor).isEqualTo(1_500_000L)
        assertThat(janInsights.monthOverMonth.previousMonth).isEqualTo("2025-12")
        assertThat(janInsights.monthOverMonth.currentMonth).isEqualTo("2026-01")
        assertThat(janInsights.monthOverMonth.expenseDelta.amountMinor).isEqualTo(-500_000L)
        assertThat(janInsights.monthOverMonth.expenseChangePercent).isEqualTo(BigDecimal("-25.00"))
        assertThat(janInsights.monthlyTrends.map { it.yearMonth }).containsExactly(
            "2025-08", "2025-09", "2025-10", "2025-11", "2025-12", "2026-01",
        ).inOrder()
    }

    @Test
    fun `large minor-unit amounts preserve exact decimal precision without floating-point drift`() {
        val parsed = (Money.parse("99999999.99", CurrencyCode.INR) as AppResult.Success).value
        assertThat(parsed.amountMinor).isEqualTo(9_999_999_999L)
        val onePaisa = (Money.parse("0.01", CurrencyCode.INR) as AppResult.Success).value
        val combined = parsed + onePaisa
        assertThat(combined.amountMinor).isEqualTo(10_000_000_000L)
        assertThat(combined.toBigDecimal().toPlainString()).isEqualTo("100000000.00")
    }

    private fun sampleTxn(
        id: String,
        amountMinor: Long,
        currency: CurrencyCode,
        direction: TransactionDirection,
        type: TransactionType,
        localDate: String,
        categoryId: String,
    ) = FinancialTransaction(
        id = id,
        accountId = "acc_1",
        categoryId = categoryId,
        amountMinor = amountMinor,
        currency = currency,
        direction = direction,
        transactionType = type,
        occurredAtEpochMs = 1_767_225_600_000L,
        localDate = localDate,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 100,
        verificationStatus = VerificationStatus.USER_VERIFIED,
        sourceType = TransactionSourceType.MANUAL,
        dedupFingerprint = "fp_$id",
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
    )
}
