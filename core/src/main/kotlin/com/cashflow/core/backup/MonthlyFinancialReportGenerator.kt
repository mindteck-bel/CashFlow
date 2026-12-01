package com.cashflow.core.backup

import com.cashflow.core.finance.BudgetAndGoalCalculator
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.Account
import com.cashflow.core.model.Budget
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.money.CurrencyCode
import java.time.LocalDate
import java.time.YearMonth

/**
 * Deterministic local Monthly Financial Report generator.
 * Produces a formatted Markdown summary from exact minor-unit ledger records.
 */
object MonthlyFinancialReportGenerator {

    fun generate(
        yearMonth: YearMonth,
        transactions: List<FinancialTransaction>,
        accounts: List<Account> = emptyList(),
        categories: List<TransactionCategory> = emptyList(),
        subscriptions: List<Subscription> = emptyList(),
        budgets: List<Budget> = emptyList(),
        goals: List<FinancialGoal> = emptyList(),
        currency: CurrencyCode = CurrencyCode.INR,
        generatedDate: LocalDate = LocalDate.now(),
    ): String {
        val anchorDate = yearMonth.atEndOfMonth()
        val insights = FinancialInsightsEngine.compute(
            transactions = transactions,
            accounts = accounts,
            categories = categories,
            subscriptions = subscriptions,
            pendingClarificationsCount = 0,
            period = InsightsPeriod.MONTHLY,
            currency = currency,
            anchorDate = anchorDate,
        )
        val planning = BudgetAndGoalCalculator.evaluate(
            budgets = budgets,
            goals = goals,
            transactions = transactions,
            accounts = accounts,
            categories = categories,
            currency = currency,
            anchorDate = anchorDate,
        )
        val summary = insights.summary

        return buildString {
            appendLine("# CashFlow Monthly Financial Report — $yearMonth")
            appendLine()
            appendLine("- **Period:** ${insights.startDate} to ${insights.endDate}")
            appendLine("- **Generated On:** $generatedDate")
            appendLine("- **Currency:** ${currency.name}")
            appendLine("- **Transactions Included:** ${summary.includedTransactionCount} (Excluded Transfers/Settlements/Ignored: ${summary.excludedTransactionCount})")
            appendLine()

            appendLine("## Cash Flow Summary")
            appendLine("| Metric | Value |")
            appendLine("| --- | ---: |")
            appendLine("| Total Income | ${summary.grossIncome.formatDisplay()} |")
            appendLine("| Total Expenses (Net) | ${summary.netExpenses.formatDisplay()} |")
            appendLine("| Refunds & Reversals | ${summary.totalRefundsAndReversals.formatDisplay()} |")
            appendLine("| Net Savings | ${summary.netCashFlow.formatDisplay()} |")
            appendLine("| Savings Rate | ${summary.savingsRatePercent}% |")
            appendLine("| Total Credits | ${insights.totalCredits.formatDisplay()} |")
            appendLine("| Total Debits | ${insights.totalDebits.formatDisplay()} |")
            appendLine("| Excluded Internal Transfers | ${summary.excludedTransferVolume.formatDisplay()} |")
            appendLine("| Excluded CC Bill Settlements | ${summary.excludedCardSettlementVolume.formatDisplay()} |")
            appendLine()

            appendLine("## Category Breakdown")
            if (insights.categorySpending.isEmpty()) {
                appendLine("_No categorized expenses recorded for this month._")
            } else {
                appendLine("| Category | Amount | Share |")
                appendLine("| --- | ---: | ---: |")
                for (cat in insights.categorySpending) {
                    appendLine("| ${cat.categoryName} | ${cat.spent.formatDisplay()} | ${cat.sharePercent}% |")
                }
            }
            appendLine()

            appendLine("## Active Subscriptions")
            appendLine("- **Active Count:** ${insights.subscriptionPortfolio.activeCount}")
            appendLine("- **Monthly Normalized Total:** ${insights.subscriptionPortfolio.monthlyNormalizedTotal.formatDisplay()}")
            appendLine("- **Yearly Normalized Total:** ${insights.subscriptionPortfolio.yearlyNormalizedTotal.formatDisplay()}")
            if (insights.subscriptionBreakdown.isNotEmpty()) {
                appendLine()
                appendLine("| Subscription | Monthly Normalized | Share |")
                appendLine("| --- | ---: | ---: |")
                for (sub in insights.subscriptionBreakdown) {
                    appendLine("| ${sub.name} | ${sub.monthlyNormalized.formatDisplay()} | ${sub.sharePercent}% |")
                }
            }
            appendLine()

            appendLine("## Budget Utilization")
            if (planning.allBudgets.isEmpty()) {
                appendLine("_No active budgets configured._")
            } else {
                appendLine("| Budget | Planned | Spent | Remaining | Used % | Status |")
                appendLine("| --- | ---: | ---: | ---: | ---: | --- |")
                for (b in planning.allBudgets) {
                    appendLine(
                        "| ${b.budget.name} | ${b.plannedLimit.formatDisplay()} | ${b.actualSpent.formatDisplay()} | " +
                            "${b.remaining.formatDisplay()} | ${b.percentUsed}% | ${b.status.name} |",
                    )
                }
            }
            appendLine()

            if (planning.goals.isNotEmpty()) {
                appendLine("## Savings Goals")
                appendLine("| Goal | Saved | Target | Progress |")
                appendLine("| --- | ---: | ---: | ---: |")
                for (g in planning.goals) {
                    appendLine("| ${g.goal.name} | ${g.savedAmount.formatDisplay()} | ${g.targetAmount.formatDisplay()} | ${g.progressPercent}% |")
                }
                appendLine()
            }

            if (insights.insights.isNotEmpty()) {
                appendLine("## Local Insights")
                for (item in insights.insights) {
                    appendLine("- **${item.title}:** ${item.detail}")
                }
            }
        }
    }
}
