package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class BudgetHealthStatus {
    ON_TRACK,
    APPROACHING_LIMIT,
    EXCEEDED,
}

data class BudgetProgressSnapshot(
    val budget: Budget,
    val categoryName: String,
    val periodLabel: String,
    val plannedLimit: Money,
    val actualSpent: Money,
    val remaining: Money,
    val percentUsed: BigDecimal,
    val status: BudgetHealthStatus,
)

data class GoalProgressSnapshot(
    val goal: FinancialGoal,
    val targetAmount: Money,
    val savedAmount: Money,
    val remainingAmount: Money,
    val progressPercent: BigDecimal,
    val isCompleted: Boolean,
    val daysRemaining: Long?,
    val requiredMonthlyPace: Money?,
    val isPastTargetDate: Boolean,
)

data class BudgetsAndGoalsSummary(
    val anchorDate: LocalDate,
    val currency: CurrencyCode,
    val overallBudgets: List<BudgetProgressSnapshot>,
    val categoryBudgets: List<BudgetProgressSnapshot>,
    val allBudgets: List<BudgetProgressSnapshot>,
    val approachingCount: Int,
    val exceededCount: Int,
    val goals: List<GoalProgressSnapshot>,
    val totalGoalTarget: Money,
    val totalGoalSaved: Money,
)

/**
 * Pure-Kotlin, decimal-safe calculator for monthly/quarterly/yearly overall & category budgets
 * and savings goals.
 *
 * Delegates expense aggregation to [FinancialSummaryCalculator.summarize] so internal transfers,
 * ignored entries, and tracked credit card bill settlements are strictly excluded.
 */
object BudgetAndGoalCalculator {

    private val HUNDRED = BigDecimal.valueOf(100)
    private val AVERAGE_DAYS_PER_MONTH = BigDecimal("30.4375")

    fun evaluate(
        budgets: List<Budget>,
        goals: List<FinancialGoal>,
        transactions: List<FinancialTransaction>,
        accounts: List<Account> = emptyList(),
        categories: List<TransactionCategory> = emptyList(),
        currency: CurrencyCode = CurrencyCode.INR,
        anchorDate: LocalDate = LocalDate.now(),
    ): BudgetsAndGoalsSummary {
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }
        val summaryCache = mutableMapOf<Pair<LocalDate, LocalDate>, FinancialSummary>()

        fun summaryForRange(start: LocalDate, end: LocalDate): FinancialSummary =
            summaryCache.getOrPut(start to end) {
                val scoped = transactions.filter { txn ->
                    val date = parseLocalDateOrNull(txn.localDate) ?: return@filter false
                    !date.isBefore(start) && !date.isAfter(end)
                }
                FinancialSummaryCalculator.summarize(
                    transactions = scoped,
                    currency = currency,
                    accountsById = accountsById,
                )
            }

        val evaluatedBudgets = budgets
            .filter { it.isActive && it.currency == currency }
            .map { budget ->
                val (start, end, periodLabel) = resolveBudgetRange(budget, anchorDate)
                val summary = summaryForRange(start, end)
                val rawSpentMinor = if (budget.categoryId == null) {
                    summary.netExpenses.amountMinor
                } else {
                    summary.categoryExpenseTotals[budget.categoryId]?.amountMinor ?: 0L
                }
                val spentMinor = maxOf(0L, rawSpentMinor)
                val spent = Money(spentMinor, currency)
                val limit = budget.limitAmount
                val remaining = limit - spent
                val percentUsed = spent.percentageOf(limit)
                val warningThreshold = BigDecimal.valueOf(budget.warningThresholdPct.toLong())

                val status = when {
                    spent.amountMinor >= limit.amountMinor -> BudgetHealthStatus.EXCEEDED
                    percentUsed >= warningThreshold -> BudgetHealthStatus.APPROACHING_LIMIT
                    else -> BudgetHealthStatus.ON_TRACK
                }

                val categoryName = budget.categoryId?.let { id ->
                    categoriesById[id]?.name ?: id
                } ?: "Overall Budget"

                BudgetProgressSnapshot(
                    budget = budget,
                    categoryName = categoryName,
                    periodLabel = periodLabel,
                    plannedLimit = limit,
                    actualSpent = spent,
                    remaining = remaining,
                    percentUsed = percentUsed,
                    status = status,
                )
            }
            .sortedWith(
                compareBy<BudgetProgressSnapshot> { it.budget.categoryId != null }
                    .thenByDescending { it.percentUsed }
                    .thenBy { it.budget.name },
            )

        val evaluatedGoals = goals
            .filter { it.status != FinancialGoalStatus.ARCHIVED && it.currency == currency }
            .map { goal -> evaluateGoal(goal, anchorDate) }

        var totalTargetMinor = 0L
        var totalSavedMinor = 0L
        for (goal in evaluatedGoals) {
            totalTargetMinor = Math.addExact(totalTargetMinor, goal.targetAmount.amountMinor)
            totalSavedMinor = Math.addExact(totalSavedMinor, goal.savedAmount.amountMinor)
        }

        return BudgetsAndGoalsSummary(
            anchorDate = anchorDate,
            currency = currency,
            overallBudgets = evaluatedBudgets.filter { it.budget.categoryId == null },
            categoryBudgets = evaluatedBudgets.filter { it.budget.categoryId != null },
            allBudgets = evaluatedBudgets,
            approachingCount = evaluatedBudgets.count { it.status == BudgetHealthStatus.APPROACHING_LIMIT },
            exceededCount = evaluatedBudgets.count { it.status == BudgetHealthStatus.EXCEEDED },
            goals = evaluatedGoals,
            totalGoalTarget = Money(totalTargetMinor, currency),
            totalGoalSaved = Money(totalSavedMinor, currency),
        )
    }

    fun evaluateGoal(
        goal: FinancialGoal,
        anchorDate: LocalDate = LocalDate.now(),
    ): GoalProgressSnapshot {
        val target = goal.targetAmount
        val saved = goal.currentAmount
        val remainingMinor = maxOf(0L, Math.subtractExact(target.amountMinor, saved.amountMinor))
        val remaining = Money(remainingMinor, goal.currency)
        val progressPercent = if (target.amountMinor <= 0L) {
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN)
        } else {
            BigDecimal.valueOf(saved.amountMinor)
                .multiply(HUNDRED, MathContext.DECIMAL64)
                .divide(BigDecimal.valueOf(target.amountMinor), 2, RoundingMode.HALF_EVEN)
        }
        val isCompleted = goal.status == FinancialGoalStatus.COMPLETED ||
            saved.amountMinor >= target.amountMinor

        val targetDate = goal.targetDateLocal?.let(::parseLocalDateOrNull)
        val daysRemaining = targetDate?.let { ChronoUnit.DAYS.between(anchorDate, it) }
        val isPastTargetDate = targetDate != null && !isCompleted && daysRemaining != null && daysRemaining < 0L

        val requiredMonthlyPace = when {
            isCompleted -> Money.zero(goal.currency)
            targetDate == null || daysRemaining == null -> null
            daysRemaining <= 0L -> remaining
            else -> {
                val months = BigDecimal.valueOf(daysRemaining)
                    .divide(AVERAGE_DAYS_PER_MONTH, MathContext.DECIMAL64)
                val effectiveMonths = if (months < BigDecimal.ONE) BigDecimal.ONE else months
                val paceMinor = BigDecimal.valueOf(remainingMinor)
                    .divide(effectiveMonths, 0, RoundingMode.HALF_EVEN)
                    .longValueExact()
                Money(paceMinor, goal.currency)
            }
        }

        return GoalProgressSnapshot(
            goal = goal,
            targetAmount = target,
            savedAmount = saved,
            remainingAmount = remaining,
            progressPercent = progressPercent,
            isCompleted = isCompleted,
            daysRemaining = daysRemaining,
            requiredMonthlyPace = requiredMonthlyPace,
            isPastTargetDate = isPastTargetDate,
        )
    }

    private fun resolveBudgetRange(
        budget: Budget,
        anchorDate: LocalDate,
    ): Triple<LocalDate, LocalDate, String> {
        if (!budget.isRecurringTemplate && !budget.periodKey.isNullOrBlank()) {
            runCatching { YearMonth.parse(budget.periodKey) }.getOrNull()?.let { ym ->
                return Triple(ym.atDay(1), ym.atEndOfMonth(), ym.toString())
            }
        }
        return when (budget.periodType) {
            BudgetPeriodType.MONTHLY -> {
                val ym = YearMonth.from(anchorDate)
                Triple(ym.atDay(1), ym.atEndOfMonth(), ym.toString())
            }
            BudgetPeriodType.QUARTERLY -> {
                val quarter = ((anchorDate.monthValue - 1) / 3) + 1
                val startMonth = ((quarter - 1) * 3) + 1
                val start = LocalDate.of(anchorDate.year, startMonth, 1)
                val end = YearMonth.of(anchorDate.year, startMonth + 2).atEndOfMonth()
                Triple(start, end, "Q$quarter ${anchorDate.year}")
            }
            BudgetPeriodType.YEARLY -> {
                val start = LocalDate.of(anchorDate.year, 1, 1)
                val end = LocalDate.of(anchorDate.year, 12, 31)
                Triple(start, end, anchorDate.year.toString())
            }
        }
    }

    private fun parseLocalDateOrNull(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw) }.getOrNull()
}
