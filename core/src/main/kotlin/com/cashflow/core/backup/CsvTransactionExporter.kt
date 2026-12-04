package com.cashflow.core.backup

import com.cashflow.core.model.Account
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.TransactionCategory
import java.math.BigDecimal

/**
 * RFC 4180 CSV exporter for transactions with spreadsheet formula-injection neutralization.
 *
 * Any text cell starting with `=`, `+`, `-`, `@`, `\t`, or `\r` (even after leading spaces)
 * is prefixed with a single quote (`'`) to prevent CSV formula execution in Excel / Sheets / Calc.
 */
object CsvTransactionExporter {

    private val FORMULA_TRIGGERS = setOf('=', '+', '-', '@', '\t', '\r')
    private const val CRLF = "\r\n"

    private val HEADERS = listOf(
        "Transaction ID",
        "Date",
        "Type",
        "Direction",
        "Signed Amount",
        "Amount",
        "Currency",
        "Account",
        "Category",
        "Merchant / Recipient",
        "Recipient UPI VPA",
        "Note",
        "Description",
        "Source",
        "Source App",
        "Reference Number",
        "Verification Status",
        "Linked Transaction ID",
        "Excluded From Totals",
    )

    fun export(
        transactions: List<FinancialTransaction>,
        accountsById: Map<String, Account> = emptyMap(),
        categoriesById: Map<String, TransactionCategory> = emptyMap(),
        merchantsById: Map<String, Merchant> = emptyMap(),
    ): String {
        val sb = StringBuilder()
        sb.append(HEADERS.joinToString(",") { formatRfc4180Field(it, neutralizeFormula = false) })
        sb.append(CRLF)

        val ordered = transactions.sortedWith(
            compareByDescending<FinancialTransaction> { it.localDate }
                .thenByDescending { it.occurredAtEpochMs },
        )

        for (txn in ordered) {
            val amountAbs = BigDecimal.valueOf(kotlin.math.abs(txn.amountMinor), txn.currency.fractionDigits).toPlainString()
            val signedMinor = if (txn.direction == com.cashflow.core.model.TransactionDirection.CREDIT) {
                txn.amountMinor
            } else {
                -txn.amountMinor
            }
            val signedAmount = BigDecimal.valueOf(signedMinor, txn.currency.fractionDigits).toPlainString()
            val accountName = accountsById[txn.accountId]?.name ?: txn.accountId
            val categoryName = txn.categoryId?.let { categoriesById[it]?.name ?: it } ?: ""
            val merchantLabel = txn.matchedContactName
                ?: txn.counterpartyName
                ?: txn.merchantId?.let { merchantsById[it]?.canonicalName }
                ?: txn.rawMerchantText
                ?: txn.recipientName
                ?: ""

            val row = listOf(
                formatRfc4180Field(txn.id, neutralizeFormula = true),
                formatRfc4180Field(txn.localDate, neutralizeFormula = false),
                formatRfc4180Field(txn.transactionType.name, neutralizeFormula = false),
                formatRfc4180Field(txn.direction.name, neutralizeFormula = false),
                formatRfc4180Field(signedAmount, neutralizeFormula = false),
                formatRfc4180Field(amountAbs, neutralizeFormula = false),
                formatRfc4180Field(txn.currency.name, neutralizeFormula = false),
                formatRfc4180Field(accountName, neutralizeFormula = true),
                formatRfc4180Field(categoryName, neutralizeFormula = true),
                formatRfc4180Field(merchantLabel, neutralizeFormula = true),
                formatRfc4180Field(txn.recipientUpiVpa.orEmpty(), neutralizeFormula = true),
                formatRfc4180Field(txn.userNote.orEmpty(), neutralizeFormula = true),
                formatRfc4180Field(txn.description.orEmpty(), neutralizeFormula = true),
                formatRfc4180Field(txn.sourceType.name, neutralizeFormula = false),
                formatRfc4180Field(txn.sourceAppCode.orEmpty(), neutralizeFormula = true),
                formatRfc4180Field(txn.referenceNumber.orEmpty(), neutralizeFormula = true),
                formatRfc4180Field(txn.verificationStatus.name, neutralizeFormula = false),
                formatRfc4180Field(txn.linkedTransactionId.orEmpty(), neutralizeFormula = true),
                formatRfc4180Field(txn.isExcludedFromTotals.toString(), neutralizeFormula = false),
            )
            sb.append(row.joinToString(","))
            sb.append(CRLF)
        }
        return sb.toString()
    }

    fun neutralizeFormulaInjection(raw: String): String {
        if (raw.isEmpty()) return raw
        val firstNonSpace = raw.firstOrNull { it != ' ' } ?: return raw
        return if (raw.first() in FORMULA_TRIGGERS || firstNonSpace in FORMULA_TRIGGERS) {
            "'$raw"
        } else {
            raw
        }
    }

    fun formatRfc4180Field(raw: String, neutralizeFormula: Boolean = true): String {
        val safe = if (neutralizeFormula) neutralizeFormulaInjection(raw) else raw
        val needsQuoting = safe.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
        if (!needsQuoting) return safe
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
