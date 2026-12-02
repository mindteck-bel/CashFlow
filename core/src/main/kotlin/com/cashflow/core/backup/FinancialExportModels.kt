package com.cashflow.core.backup

import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.FinancialSummary
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.model.Account
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import java.math.BigDecimal
import java.time.LocalDate

data class FinancialExportFilter(
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val accountId: String? = null,
    val categoryId: String? = null,
)

data class FinancialExportCategoryRow(
    val categoryId: String,
    val categoryName: String,
    val spent: Money,
)

data class FinancialExportAccountRow(
    val accountId: String,
    val accountName: String,
    val accountType: String,
    val calculatedBalance: Money,
    val includedTransactionCount: Int,
)

data class FinancialExportReport(
    val currency: CurrencyCode,
    val startDate: String,
    val endDate: String,
    val summary: FinancialSummary,
    val categoryRows: List<FinancialExportCategoryRow>,
    val accountRows: List<FinancialExportAccountRow>,
    val transactions: List<FinancialTransaction>,
    val accountsById: Map<String, Account>,
    val categoriesById: Map<String, TransactionCategory>,
)

/**
 * Builds a date/account/category-filtered export report whose totals always come from
 * [FinancialSummaryCalculator] so PDF/Excel/CSV stay consistent with in-app summaries.
 */
object FinancialExportReportBuilder {

    fun build(
        transactions: List<FinancialTransaction>,
        accounts: List<Account>,
        categories: List<TransactionCategory>,
        filter: FinancialExportFilter = FinancialExportFilter(),
        currency: CurrencyCode = CurrencyCode.INR,
    ): FinancialExportReport {
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }
        val filtered = transactions.filter { txn ->
            if (txn.verificationStatus == VerificationStatus.IGNORED) return@filter false
            if (filter.accountId != null && txn.accountId != filter.accountId) return@filter false
            if (filter.categoryId != null && txn.categoryId != filter.categoryId) return@filter false
            val date = runCatching { LocalDate.parse(txn.localDate.trim()) }.getOrNull()
            if (date != null) {
                if (filter.startDate != null && date.isBefore(filter.startDate)) return@filter false
                if (filter.endDate != null && date.isAfter(filter.endDate)) return@filter false
            } else if (filter.startDate != null || filter.endDate != null) {
                return@filter false
            }
            true
        }

        val summary = FinancialSummaryCalculator.summarize(filtered, currency, accountsById)
        val categoryRows = summary.categoryExpenseTotals
            .filterValues { it.amountMinor > 0L }
            .entries
            .sortedByDescending { it.value.amountMinor }
            .map { (id, money) ->
                FinancialExportCategoryRow(
                    categoryId = id,
                    categoryName = categoriesById[id]?.name ?: id,
                    spent = money,
                )
            }

        val scopedAccounts = if (filter.accountId != null) {
            accounts.filter { it.id == filter.accountId }
        } else {
            accounts
        }
        val accountRows = scopedAccounts.map { account ->
            val recon = AccountBalanceReconciler.reconcile(
                account = account,
                transactions = filtered.filter { it.accountId == account.id },
            )
            FinancialExportAccountRow(
                accountId = account.id,
                accountName = account.name,
                accountType = account.accountType.name,
                calculatedBalance = recon.calculatedBalance,
                includedTransactionCount = recon.includedTransactionCount,
            )
        }

        val start = filter.startDate?.toString()
            ?: filtered.minOfOrNull { it.localDate }.orEmpty().ifBlank { "—" }
        val end = filter.endDate?.toString()
            ?: filtered.maxOfOrNull { it.localDate }.orEmpty().ifBlank { "—" }

        return FinancialExportReport(
            currency = currency,
            startDate = start,
            endDate = end,
            summary = summary,
            categoryRows = categoryRows,
            accountRows = accountRows,
            transactions = filtered.sortedWith(
                compareByDescending<FinancialTransaction> { it.localDate }
                    .thenByDescending { it.occurredAtEpochMs },
            ),
            accountsById = accountsById,
            categoriesById = categoriesById,
        )
    }
}

object FinancialWorkbookExporter {

    fun exportXlsx(report: FinancialExportReport): ByteArray {
        val txnHeader = listOf(
            "Transaction ID", "Date", "Type", "Direction", "Amount", "Currency",
            "Account", "Category", "Merchant / Contact", "Description", "Verification",
        )
        val txnRows = buildList {
            add(txnHeader)
            for (txn in report.transactions) {
                val amount = BigDecimal.valueOf(txn.amountMinor, txn.currency.fractionDigits).toPlainString()
                val merchant = txn.matchedContactName
                    ?: txn.counterpartyName
                    ?: txn.rawMerchantText
                    ?: txn.merchantId
                    ?: ""
                add(
                    listOf(
                        txn.id,
                        txn.localDate,
                        txn.transactionType.name,
                        txn.direction.name,
                        amount,
                        txn.currency.name,
                        report.accountsById[txn.accountId]?.name ?: txn.accountId,
                        txn.categoryId?.let { report.categoriesById[it]?.name ?: it }.orEmpty(),
                        merchant,
                        txn.description.orEmpty(),
                        txn.verificationStatus.name,
                    ),
                )
            }
        }

        val incomeExpenseRows = listOf(
            listOf("Metric", "Amount"),
            listOf("Gross Income", report.summary.grossIncome.formatDisplay()),
            listOf("Net Expenses", report.summary.netExpenses.formatDisplay()),
            listOf("Net Cash Flow", report.summary.netCashFlow.formatDisplay()),
            listOf("Savings Rate %", report.summary.savingsRatePercent.toPlainString()),
            listOf("Refunds & Reversals", report.summary.totalRefundsAndReversals.formatDisplay()),
            listOf("Excluded Transfers", report.summary.excludedTransferVolume.formatDisplay()),
            listOf("Excluded Card Settlements", report.summary.excludedCardSettlementVolume.formatDisplay()),
            listOf("Included Transactions", report.summary.includedTransactionCount.toString()),
            listOf("Excluded Transactions", report.summary.excludedTransactionCount.toString()),
            listOf("Period Start", report.startDate),
            listOf("Period End", report.endDate),
            listOf("Currency", report.currency.name),
        )

        val accountRows = buildList {
            add(listOf("Account", "Type", "Calculated Balance", "Txn Count"))
            for (row in report.accountRows) {
                add(
                    listOf(
                        row.accountName,
                        row.accountType,
                        row.calculatedBalance.formatDisplay(),
                        row.includedTransactionCount.toString(),
                    ),
                )
            }
        }

        val categoryRows = buildList {
            add(listOf("Category", "Spent"))
            for (row in report.categoryRows) {
                add(listOf(row.categoryName, row.spent.formatDisplay()))
            }
        }

        return SimpleXlsxWriter.write(
            listOf(
                SimpleXlsxWriter.Sheet("Transactions", txnRows),
                SimpleXlsxWriter.Sheet("IncomeExpenses", incomeExpenseRows),
                SimpleXlsxWriter.Sheet("Accounts", accountRows),
                SimpleXlsxWriter.Sheet("CategorySummaries", categoryRows),
            ),
        )
    }
}
