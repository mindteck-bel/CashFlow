package com.cashflow.core.finance

import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.intelligence.SubscriptionPortfolioSummary
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialMessageCategory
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
    MERCHANT_TOP,
    SAVINGS_OPPORTUNITY,
    INCOMPLETE_DATA,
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
    val transactionCount: Int = 0,
)

data class MerchantSpendBreakdown(
    val merchantKey: String,
    val displayName: String,
    val spent: Money,
    val sharePercent: BigDecimal,
    val transactionCount: Int,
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
    val merchantSpending: List<MerchantSpendBreakdown> = emptyList(),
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

    /** Expense categories treated as discretionary for savings-opportunity insights. */
    private val DISCRETIONARY_CATEGORY_IDS = setOf(
        "cat_food_dining",
        "cat_shopping",
        "cat_entertainment",
        "cat_travel",
        "cat_subscriptions",
        "cat_other_expense",
    )

    /** Minimum categorized expense share before category/merchant conclusions are considered reliable. */
    private val MIN_CATEGORIZED_SHARE_PERCENT = BigDecimal("40.00")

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

        val categoryTxnCounts = mutableMapOf<String, Int>()
        for (txn in currentPeriodTxns) {
            if (txn.currency != currency) continue
            if (isExcludedFromInsights(txn, accountsById)) continue
            val catId = txn.categoryId ?: continue
            if ((currentSummary.categoryExpenseTotals[catId]?.amountMinor ?: 0L) <= 0L) continue
            if (txn.direction != TransactionDirection.DEBIT &&
                txn.transactionType != TransactionType.EXPENSE
            ) {
                continue
            }
            categoryTxnCounts[catId] = (categoryTxnCounts[catId] ?: 0) + 1
        }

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
                    transactionCount = categoryTxnCounts[catId] ?: 0,
                )
            }

        val merchantBreakdown = buildMerchantSpendBreakdown(
            transactions = currentPeriodTxns,
            accountsById = accountsById,
            currency = currency,
        )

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
            merchantBreakdown = merchantBreakdown,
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
            merchantSpending = merchantBreakdown,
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
        merchantBreakdown: List<MerchantSpendBreakdown>,
        monthlyTrends: List<MonthlyTrendPoint>,
        subPortfolio: SubscriptionPortfolioSummary,
        upcomingRecurring: List<Subscription>,
        pendingClarificationsCount: Int,
        anchorDate: LocalDate,
        currency: CurrencyCode,
    ): List<DeterministicInsight> {
        val list = mutableListOf<DeterministicInsight>()
        val hasIncompleteData = hasInsufficientCategorizedData(summary, categoryBreakdown)

        if (hasIncompleteData) {
            list += DeterministicInsight(
                kind = InsightKind.INCOMPLETE_DATA,
                severity = InsightSeverity.INFO,
                title = "Not enough categorized spending for firm conclusions",
                detail = "Categorize more expenses to unlock reliable category, merchant, and savings insights. " +
                    "Uncategorized spend: ${summary.uncategorizedExpenseTotal.formatDisplay()} " +
                    "(${summary.uncategorizedTransactionCount} txn).",
            )
        }

        // 1. Expenses exceeding income (safe even with incomplete categories)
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

        if (!hasIncompleteData) {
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

            // 3b. Top merchant / contact spend
            merchantBreakdown.firstOrNull()?.let { top ->
                list += DeterministicInsight(
                    kind = InsightKind.MERCHANT_TOP,
                    severity = InsightSeverity.INFO,
                    title = "${top.displayName} is your top merchant / contact",
                    detail = "${top.spent.formatDisplay()} across ${top.transactionCount} transaction(s) " +
                        "(${top.sharePercent.toPlainString()}% of merchant-tagged spend).",
                )
            }

            // 3c. Savings opportunity from top discretionary category (surfaces savings-rate context)
            categoryBreakdown
                .firstOrNull { it.categoryId in DISCRETIONARY_CATEGORY_IDS && it.spent.amountMinor > 0L }
                ?.let { discretionary ->
                    val savingsPct = summary.savingsRatePercent.stripTrailingZeros().toPlainString()
                    list += DeterministicInsight(
                        kind = InsightKind.SAVINGS_OPPORTUNITY,
                        severity = InsightSeverity.POSITIVE,
                        title = "Potential savings in ${discretionary.categoryName}",
                        detail = "Current savings rate is $savingsPct%. Trimming ${discretionary.categoryName} " +
                            "(${discretionary.spent.formatDisplay()}, ${discretionary.sharePercent.toPlainString()}% of categorized spend) " +
                            "is the clearest discretionary lever this period.",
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

    private fun hasInsufficientCategorizedData(
        summary: FinancialSummary,
        categoryBreakdown: List<CategorySpendBreakdown>,
    ): Boolean {
        if (summary.netExpenses.amountMinor <= 0L && summary.grossIncome.amountMinor <= 0L) {
            return summary.includedTransactionCount == 0
        }
        if (summary.netExpenses.amountMinor <= 0L) return false
        if (categoryBreakdown.isEmpty()) return true
        val categorizedMinor = categoryBreakdown.fold(0L) { acc, row ->
            Math.addExact(acc, row.spent.amountMinor)
        }
        val categorizedShare = percentOf(categorizedMinor, summary.netExpenses.amountMinor)
        return categorizedShare < MIN_CATEGORIZED_SHARE_PERCENT
    }

    private fun buildMerchantSpendBreakdown(
        transactions: List<FinancialTransaction>,
        accountsById: Map<String, Account>,
        currency: CurrencyCode,
    ): List<MerchantSpendBreakdown> {
        data class Acc(var minor: Long = 0L, var count: Int = 0, var displayName: String = "")

        val byKey = linkedMapOf<String, Acc>()
        for (txn in transactions) {
            if (txn.currency != currency) continue
            if (isExcludedFromInsights(txn, accountsById)) continue
            if (txn.direction != TransactionDirection.DEBIT) continue
            if (txn.transactionType != TransactionType.EXPENSE &&
                txn.transactionType != TransactionType.OTHER
            ) {
                continue
            }
            val label = resolveMerchantLabel(txn) ?: continue
            val key = label.lowercase()
            val acc = byKey.getOrPut(key) { Acc(displayName = label) }
            acc.minor = Math.addExact(acc.minor, txn.amountMinor)
            acc.count += 1
        }
        val totalMinor = byKey.values.fold(0L) { acc, row -> Math.addExact(acc, row.minor) }
        return byKey.entries
            .sortedByDescending { it.value.minor }
            .map { (key, acc) ->
                MerchantSpendBreakdown(
                    merchantKey = key,
                    displayName = acc.displayName,
                    spent = Money(acc.minor, currency),
                    sharePercent = percentOf(acc.minor, totalMinor),
                    transactionCount = acc.count,
                )
            }
    }

    private fun resolveMerchantLabel(txn: FinancialTransaction): String? {
        val raw = txn.matchedContactName?.trim()?.takeIf { it.isNotEmpty() }
            ?: txn.counterpartyName?.trim()?.takeIf { it.isNotEmpty() }
            ?: txn.rawMerchantText?.trim()?.takeIf { it.isNotEmpty() }
            ?: txn.merchantId?.trim()?.takeIf { it.isNotEmpty() }
        return raw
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
        if (txn.verificationStatus == VerificationStatus.IGNORED) return true
        if (txn.transactionType == TransactionType.INTERNAL_TRANSFER) return true
        if (txn.transactionType == TransactionType.LOAN_DISBURSEMENT) return true
        if (txn.transactionType == TransactionType.EMPLOYER_BENEFIT) return true
        if (isBillReminderOrNonTransactional(txn)) return true
        if (FinancialSummaryCalculator.isCreditCardPaymentExcluded(txn, accountsById)) return true
        if (FinancialSummaryCalculator.isLoanLedgerCreditLeg(txn, accountsById)) return true
        return false
    }

    /** Insights-level exclusions mirror totals exclusions plus ignored / bill-reminder noise. */
    private fun isExcludedFromInsights(txn: FinancialTransaction, accountsById: Map<String, Account>): Boolean =
        isExcludedMovement(txn, accountsById)

    private fun isBillReminderOrNonTransactional(txn: FinancialTransaction): Boolean {
        val category = txn.messageCategory ?: return false
        return category == FinancialMessageCategory.BILL_REMINDER ||
            category == FinancialMessageCategory.OTP_AUTH ||
            category == FinancialMessageCategory.PROMOTIONAL_MARKETING ||
            category == FinancialMessageCategory.LOAN_ADVERTISEMENT ||
            category == FinancialMessageCategory.MANDATE_OR_INFO_NOTICE ||
            category == FinancialMessageCategory.NON_FINANCIAL_INFO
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
