package com.cashflow.core.finance

import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.intelligence.SubscriptionPortfolioSummary
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class InsightsPeriod {
    MONTHLY,
    QUARTERLY,
    YEARLY,
}

enum class InsightSeverity {
    INFO,
    POSITIVE,
    WARNING,
}

enum class InsightKind {
    EXPENSES_EXCEED_INCOME,
    TOP_CATEGORY,
    CATEGORY_CHANGE,
    UNUSUALLY_HIGH_SPEND,
    SUBSCRIPTION_SUMMARY,
    UPCOMING_RECURRING,
    PENDING_CLARIFICATIONS,
}

data class DeterministicInsight(
    val kind: InsightKind,
    val severity: InsightSeverity,
    val title: String,
    val detail: String,
)

data class CategorySpendBreakdown(
    val categoryId: String,
    val categoryName: String,
    val spent: Money,
    val sharePercent: BigDecimal,
    val previousPeriodSpent: Money,
    val changePercent: BigDecimal?,
)

data class MonthlyTrendPoint(
    val yearMonth: String,
    val income: Money,
    val expenses: Money,
    val savings: Money,
)

data class DailySpendPoint(
    val localDate: String,
    val spent: Money,
)

data class WeeklySpendingSummary(
    val fromDate: String,
    val toDate: String,
    val totalIncome: Money,
    val totalExpenses: Money,
    val transactionCount: Int,
)

data class MonthOverMonthComparison(
    val currentMonth: String,
    val previousMonth: String,
    val currentExpenses: Money,
    val previousExpenses: Money,
    val expenseDelta: Money,
    val expenseChangePercent: BigDecimal?,
    val currentIncome: Money,
    val previousIncome: Money,
    val currentSavings: Money,
    val previousSavings: Money,
)

data class SubscriptionBreakdownItem(
    val subscriptionId: String,
    val name: String,
    val monthlyNormalized: Money,
    val sharePercent: BigDecimal,
)

data class FinancialInsightsSnapshot(
    val period: InsightsPeriod,
    val startDate: String,
    val endDate: String,
    val currency: CurrencyCode,
    val summary: FinancialSummary,
    val totalCredits: Money,
    val totalDebits: Money,
    val categorySpending: List<CategorySpendBreakdown>,
    val highestSpendingCategories: List<CategorySpendBreakdown>,
    val monthlyTrends: List<MonthlyTrendPoint>,
    val dailySpendingTrend: List<DailySpendPoint>,
    val weeklySummary: WeeklySpendingSummary,
    val subscriptionPortfolio: SubscriptionPortfolioSummary,
    val subscriptionBreakdown: List<SubscriptionBreakdownItem>,
    val upcomingRecurringPayments: List<Subscription>,
    val monthOverMonth: MonthOverMonthComparison,
    val pendingClarificationsCount: Int,
    val insights: List<DeterministicInsight>,
    val portfolio: PortfolioNetWorthSummary = PortfolioNetWorthSummary(currency = currency),
    val pendingAccountConfirmationsCount: Int = 0,
)

/**
 * Pure-Kotlin, strictly decimal-safe financial insights engine derived exclusively from stored
 * local records. Never speculates and never double-counts internal transfers or tracked credit
 * card bill settlements.
 */
object FinancialInsightsEngine {

    private val HUNDRED = BigDecimal.valueOf(100)

    fun compute(
        transactions: List<FinancialTransaction>,
        accounts: List<Account> = emptyList(),
        categories: List<TransactionCategory> = emptyList(),
        subscriptions: List<Subscription> = emptyList(),
        pendingClarificationsCount: Int = 0,
        period: InsightsPeriod = InsightsPeriod.MONTHLY,
        anchorDate: LocalDate = LocalDate.now(),
        currency: CurrencyCode = CurrencyCode.INR,
    ): FinancialInsightsSnapshot {
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }

        val (periodStart, periodEnd, prevStart, prevEnd) = resolvePeriodWindows(period, anchorDate)

        val datedTxns = transactions.mapNotNull { txn ->
            parseDate(txn.localDate)?.let { d -> txn to d }
        }

        val currentPeriodTxns = datedTxns
            .filter { (_, d) -> !d.isBefore(periodStart) && !d.isAfter(periodEnd) }
            .map { it.first }
        val previousPeriodTxns = datedTxns
            .filter { (_, d) -> !d.isBefore(prevStart) && !d.isAfter(prevEnd) }
            .map { it.first }

        val currentSummary = FinancialSummaryCalculator.summarize(currentPeriodTxns, currency, accountsById)
        val previousSummary = FinancialSummaryCalculator.summarize(previousPeriodTxns, currency, accountsById)

        var totalCreditsMinor = 0L
        var totalDebitsMinor = 0L
        for (txn in currentPeriodTxns) {
            if (txn.currency != currency) continue
            if (txn.verificationStatus == VerificationStatus.IGNORED) continue
            if (isExcludedMovement(txn, accountsById)) continue
            when (txn.direction) {
                TransactionDirection.CREDIT -> totalCreditsMinor = Math.addExact(totalCreditsMinor, txn.amountMinor)
                TransactionDirection.DEBIT -> totalDebitsMinor = Math.addExact(totalDebitsMinor, txn.amountMinor)
            }
        }

        // Category breakdown (positive net expenses only)
        val totalPositiveCategoryMinor = currentSummary.categoryExpenseTotals.values
            .filter { it.amountMinor > 0L }
            .fold(0L) { acc, m -> Math.addExact(acc, m.amountMinor) }

        val categoryBreakdown = currentSummary.categoryExpenseTotals
            .filterValues { it.amountMinor > 0L }
            .entries
            .sortedByDescending { it.value.amountMinor }
            .map { (catId, spentMoney) ->
                val prevMinor = previousSummary.categoryExpenseTotals[catId]?.amountMinor ?: 0L
                val share = percentOf(spentMoney.amountMinor, totalPositiveCategoryMinor)
                val change = percentChange(spentMoney.amountMinor, prevMinor)
                CategorySpendBreakdown(
                    categoryId = catId,
                    categoryName = categoriesById[catId]?.name ?: catId,
                    spent = spentMoney,
                    sharePercent = share,
                    previousPeriodSpent = Money(prevMinor, currency),
                    changePercent = change,
                )
            }

        // Monthly trends (6 months for Monthly/Quarterly, 12 months for Yearly)
        val trendMonthCount = if (period == InsightsPeriod.YEARLY) 12 else 6
        val anchorYm = YearMonth.from(anchorDate)
        val monthlyTrends = (trendMonthCount - 1 downTo 0).map { offset ->
            val ym = anchorYm.minusMonths(offset.toLong())
            val mStart = ym.atDay(1)
            val mEnd = ym.atEndOfMonth()
            val mTxns = datedTxns.filter { (_, d) -> !d.isBefore(mStart) && !d.isAfter(mEnd) }.map { it.first }
            val mSummary = FinancialSummaryCalculator.summarize(mTxns, currency, accountsById)
            MonthlyTrendPoint(
                yearMonth = ym.toString(),
                income = mSummary.grossIncome,
                expenses = mSummary.netExpenses,
                savings = mSummary.netCashFlow,
            )
        }

        // Daily spending trend within period
        val dailyTrend = datedTxns
            .filter { (_, d) -> !d.isBefore(periodStart) && !d.isAfter(periodEnd) }
            .groupBy { it.second }
            .entries
            .sortedBy { it.key }
            .map { (date, list) ->
                val daySummary = FinancialSummaryCalculator.summarize(list.map { it.first }, currency, accountsById)
                DailySpendPoint(
                    localDate = date.toString(),
                    spent = daySummary.netExpenses,
                )
            }

        // Weekly summary (trailing 7 days inclusive of anchorDate)
        val weekStart = anchorDate.minusDays(6)
        val weekTxns = datedTxns
            .filter { (_, d) -> !d.isBefore(weekStart) && !d.isAfter(anchorDate) }
            .map { it.first }
        val weekSummaryCalc = FinancialSummaryCalculator.summarize(weekTxns, currency, accountsById)
        val weeklySummary = WeeklySpendingSummary(
            fromDate = weekStart.toString(),
            toDate = anchorDate.toString(),
            totalIncome = weekSummaryCalc.grossIncome,
            totalExpenses = weekSummaryCalc.netExpenses,
            transactionCount = weekSummaryCalc.includedTransactionCount,
        )

        // Month-over-Month comparison (anchor month vs prior month)
        val currentMonthPoint = monthlyTrends.last()
        val prevMonthPoint = monthlyTrends.getOrNull(monthlyTrends.lastIndex - 1) ?: MonthlyTrendPoint(
            yearMonth = anchorYm.minusMonths(1).toString(),
            income = Money.zero(currency),
            expenses = Money.zero(currency),
            savings = Money.zero(currency),
        )
        val momDeltaMinor = Math.subtractExact(
            currentMonthPoint.expenses.amountMinor,
            prevMonthPoint.expenses.amountMinor,
        )
        val monthOverMonth = MonthOverMonthComparison(
            currentMonth = currentMonthPoint.yearMonth,
            previousMonth = prevMonthPoint.yearMonth,
            currentExpenses = currentMonthPoint.expenses,
            previousExpenses = prevMonthPoint.expenses,
            expenseDelta = Money(momDeltaMinor, currency),
            expenseChangePercent = percentChange(
                currentMonthPoint.expenses.amountMinor,
                prevMonthPoint.expenses.amountMinor,
            ),
            currentIncome = currentMonthPoint.income,
            previousIncome = prevMonthPoint.income,
            currentSavings = currentMonthPoint.savings,
            previousSavings = prevMonthPoint.savings,
        )

        // Subscriptions & upcoming recurring within next 30 days
        val subPortfolio = SubscriptionDetectionEngine.summarizePortfolio(subscriptions, currency)
        val activeSubs = subscriptions.filter { it.status == SubscriptionStatus.ACTIVE && it.currency == currency }
        val subBreakdown = activeSubs.map { sub ->
            val monthly = FinancialSummaryCalculator.monthlyNormalizedAmount(sub)
            SubscriptionBreakdownItem(
                subscriptionId = sub.id,
                name = sub.name,
                monthlyNormalized = monthly,
                sharePercent = percentOf(monthly.amountMinor, subPortfolio.monthlyNormalizedTotal.amountMinor),
            )
        }.sortedByDescending { it.monthlyNormalized.amountMinor }

        val upcomingRecurring = activeSubs
            .filter { sub ->
                val due = parseDate(sub.nextDueDateLocal) ?: return@filter false
                val daysUntil = ChronoUnit.DAYS.between(anchorDate, due)
                daysUntil in 0..30
            }
            .sortedBy { it.nextDueDateLocal }

        val portfolio = AccountBalanceReconciler.summarizePortfolio(
            accounts = accounts,
            transactions = transactions,
            currency = currency,
        )
        val stagedAccountIds = accounts
            .filter { it.ownershipStatus == AccountOwnershipStatus.UNASSIGNED_SYSTEM }
            .map { it.id }
            .toSet() + AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID
        val pendingAccountConfirmationsCount = transactions
            .asSequence()
            .filter { it.accountId in stagedAccountIds && it.verificationStatus != VerificationStatus.IGNORED }
            .map { it.detectedAccountHint?.trim()?.lowercase()?.takeIf { h -> h.isNotEmpty() } ?: it.id }
            .distinct()
            .count()

        val deterministicInsights = buildDeterministicInsights(
            summary = currentSummary,
            categoryBreakdown = categoryBreakdown,
            monthlyTrends = monthlyTrends,
            subPortfolio = subPortfolio,
            upcomingRecurring = upcomingRecurring,
            pendingClarificationsCount = pendingClarificationsCount,
            anchorDate = anchorDate,
            currency = currency,
        )

        return FinancialInsightsSnapshot(
            period = period,
            startDate = periodStart.toString(),
            endDate = periodEnd.toString(),
            currency = currency,
            summary = currentSummary,
            totalCredits = Money(totalCreditsMinor, currency),
            totalDebits = Money(totalDebitsMinor, currency),
            categorySpending = categoryBreakdown,
            highestSpendingCategories = categoryBreakdown.take(5),
            monthlyTrends = monthlyTrends,
            dailySpendingTrend = dailyTrend,
            weeklySummary = weeklySummary,
            subscriptionPortfolio = subPortfolio,
            subscriptionBreakdown = subBreakdown,
            upcomingRecurringPayments = upcomingRecurring,
            monthOverMonth = monthOverMonth,
            pendingClarificationsCount = pendingClarificationsCount,
            insights = deterministicInsights,
            portfolio = portfolio,
            pendingAccountConfirmationsCount = pendingAccountConfirmationsCount,
        )
    }

    private fun buildDeterministicInsights(
        summary: FinancialSummary,
        categoryBreakdown: List<CategorySpendBreakdown>,
        monthlyTrends: List<MonthlyTrendPoint>,
        subPortfolio: SubscriptionPortfolioSummary,
        upcomingRecurring: List<Subscription>,
        pendingClarificationsCount: Int,
        anchorDate: LocalDate,
        currency: CurrencyCode,
    ): List<DeterministicInsight> {
        val list = mutableListOf<DeterministicInsight>()

        // 1. Expenses exceeding income
        if (summary.netExpenses.amountMinor > summary.grossIncome.amountMinor && summary.netExpenses.amountMinor > 0L) {
            val deficit = Money(
                Math.subtractExact(summary.netExpenses.amountMinor, summary.grossIncome.amountMinor),
                currency,
            )
            list += DeterministicInsight(
                kind = InsightKind.EXPENSES_EXCEED_INCOME,
                severity = InsightSeverity.WARNING,
                title = "Expenses exceed income by ${deficit.formatDisplay()}",
                detail = "Net expenses (${summary.netExpenses.formatDisplay()}) are higher than recorded income (${summary.grossIncome.formatDisplay()}) in this period.",
            )
        }

        // 2. Top spending category
        categoryBreakdown.firstOrNull()?.let { top ->
            list += DeterministicInsight(
                kind = InsightKind.TOP_CATEGORY,
                severity = InsightSeverity.INFO,
                title = "${top.categoryName} is your highest spending category",
                detail = "${top.spent.formatDisplay()} (${top.sharePercent.toPlainString()}% of categorized expenses).",
            )
        }

        // 3. Notable category spend change (>= 20% change vs previous period)
        categoryBreakdown
            .filter { it.previousPeriodSpent.amountMinor > 0L && it.changePercent != null }
            .maxByOrNull { it.changePercent!!.abs() }
            ?.let { changed ->
                val pct = changed.changePercent!!
                if (pct.abs() >= BigDecimal("20.00")) {
                    val directionWord = if (pct > BigDecimal.ZERO) "higher" else "lower"
                    list += DeterministicInsight(
                        kind = InsightKind.CATEGORY_CHANGE,
                        severity = if (pct > BigDecimal.ZERO) InsightSeverity.WARNING else InsightSeverity.POSITIVE,
                        title = "${changed.categoryName} spending is ${pct.abs().toPlainString()}% $directionWord",
                        detail = "${changed.spent.formatDisplay()} vs ${changed.previousPeriodSpent.formatDisplay()} in the previous period.",
                    )
                }
            }

        // 4. Unusually high spend compared to prior 3-month average (>= 25% above baseline)
        if (monthlyTrends.size >= 4) {
            val currentExp = monthlyTrends.last().expenses.amountMinor
            val priorMonths = monthlyTrends.subList(monthlyTrends.size - 4, monthlyTrends.size - 1)
                .filter { it.expenses.amountMinor > 0L }
            if (priorMonths.isNotEmpty() && currentExp > 0L) {
                val avgPriorMinor = priorMonths.fold(0L) { acc, pt -> Math.addExact(acc, pt.expenses.amountMinor) } / priorMonths.size
                if (avgPriorMinor > 0L) {
                    val vsAvgPct = percentChange(currentExp, avgPriorMinor)
                    if (vsAvgPct != null && vsAvgPct >= BigDecimal("25.00")) {
                        list += DeterministicInsight(
                            kind = InsightKind.UNUSUALLY_HIGH_SPEND,
                            severity = InsightSeverity.WARNING,
                            title = "Current month spend is ${vsAvgPct.toPlainString()}% above prior average",
                            detail = "${Money(currentExp, currency).formatDisplay()} compared to prior average of ${Money(avgPriorMinor, currency).formatDisplay()}.",
                        )
                    }
                }
            }
        }

        // 5. Subscription cost summary
        if (subPortfolio.activeCount > 0) {
            list += DeterministicInsight(
                kind = InsightKind.SUBSCRIPTION_SUMMARY,
                severity = InsightSeverity.INFO,
                title = "Active subscriptions total ${subPortfolio.monthlyNormalizedTotal.formatDisplay()}/month",
                detail = "${subPortfolio.activeCount} active subscription(s) normalize to ${subPortfolio.yearlyNormalizedTotal.formatDisplay()}/year.",
            )
        }

        // 6. Upcoming recurring payments in next 14 days
        val dueSoon = upcomingRecurring.filter { sub ->
            val due = parseDate(sub.nextDueDateLocal) ?: return@filter false
            ChronoUnit.DAYS.between(anchorDate, due) in 0..14
        }
        if (dueSoon.isNotEmpty()) {
            val dueTotal = dueSoon.fold(0L) { acc, s -> Math.addExact(acc, s.amountMinor) }
            list += DeterministicInsight(
                kind = InsightKind.UPCOMING_RECURRING,
                severity = InsightSeverity.INFO,
                title = "${dueSoon.size} recurring payment(s) due in the next 14 days",
                detail = "Scheduled total: ${Money(dueTotal, currency).formatDisplay()}.",
            )
        }

        // 7. Pending clarifications reminder
        if (pendingClarificationsCount > 0) {
            list += DeterministicInsight(
                kind = InsightKind.PENDING_CLARIFICATIONS,
                severity = InsightSeverity.INFO,
                title = "$pendingClarificationsCount transaction(s) awaiting clarification",
                detail = "Reviewing uncertain transactions improves category accuracy.",
            )
        }

        return list
    }

    private fun resolvePeriodWindows(
        period: InsightsPeriod,
        anchor: LocalDate,
    ): PeriodWindows = when (period) {
        InsightsPeriod.MONTHLY -> {
            val ym = YearMonth.from(anchor)
            val prevYm = ym.minusMonths(1)
            PeriodWindows(ym.atDay(1), ym.atEndOfMonth(), prevYm.atDay(1), prevYm.atEndOfMonth())
        }
        InsightsPeriod.QUARTERLY -> {
            val qStartMonth = ((anchor.monthValue - 1) / 3) * 3 + 1
            val start = LocalDate.of(anchor.year, qStartMonth, 1)
            val end = start.plusMonths(3).minusDays(1)
            val prevStart = start.minusMonths(3)
            val prevEnd = start.minusDays(1)
            PeriodWindows(start, end, prevStart, prevEnd)
        }
        InsightsPeriod.YEARLY -> {
            val start = LocalDate.of(anchor.year, 1, 1)
            val end = LocalDate.of(anchor.year, 12, 31)
            val prevStart = LocalDate.of(anchor.year - 1, 1, 1)
            val prevEnd = LocalDate.of(anchor.year - 1, 12, 31)
            PeriodWindows(start, end, prevStart, prevEnd)
        }
    }

    private fun isExcludedMovement(txn: FinancialTransaction, accountsById: Map<String, Account>): Boolean {
        if (txn.isExcludedFromTotals) return true
        if (txn.transactionType == TransactionType.INTERNAL_TRANSFER) return true
        if (txn.transactionType == TransactionType.LOAN_DISBURSEMENT) return true
        if (txn.transactionType == TransactionType.EMPLOYER_BENEFIT) return true
        if (FinancialSummaryCalculator.isCreditCardPaymentExcluded(txn, accountsById)) return true
        if (FinancialSummaryCalculator.isLoanLedgerCreditLeg(txn, accountsById)) return true
        return false
    }

    private fun percentOf(partMinor: Long, totalMinor: Long): BigDecimal {
        if (totalMinor <= 0L) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN)
        return BigDecimal.valueOf(partMinor)
            .multiply(HUNDRED, MathContext.DECIMAL64)
            .divide(BigDecimal.valueOf(totalMinor), 2, RoundingMode.HALF_EVEN)
    }

    private fun percentChange(currentMinor: Long, previousMinor: Long): BigDecimal? {
        if (previousMinor <= 0L) return null
        val diff = Math.subtractExact(currentMinor, previousMinor)
        return BigDecimal.valueOf(diff)
            .multiply(HUNDRED, MathContext.DECIMAL64)
            .divide(BigDecimal.valueOf(previousMinor), 2, RoundingMode.HALF_EVEN)
    }

    private fun parseDate(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw.trim()) }.getOrNull()

    private data class PeriodWindows(
        val start: LocalDate,
        val end: LocalDate,
        val prevStart: LocalDate,
        val prevEnd: LocalDate,
    )
}
