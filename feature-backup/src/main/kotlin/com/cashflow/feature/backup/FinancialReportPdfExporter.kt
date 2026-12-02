package com.cashflow.feature.backup

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.cashflow.core.backup.FinancialExportReport
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

/**
 * Local-only financial PDF exporter using Android [PdfDocument]. No cloud APIs.
 */
object FinancialReportPdfExporter {

    private const val PAGE_WIDTH = 595 // A4 points
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val LINE_HEIGHT = 14f

    fun export(report: FinancialExportReport): ByteArray {
        val document = PdfDocument()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f
            typeface = Typeface.MONOSPACE
        }

        var pageNumber = 1
        var page = document.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
        )
        var canvas = page.canvas
        var y = MARGIN

        fun newPage() {
            document.finishPage(page)
            pageNumber += 1
            page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
            )
            canvas = page.canvas
            y = MARGIN
        }

        fun ensureSpace(lines: Int = 1) {
            if (y + lines * LINE_HEIGHT > PAGE_HEIGHT - MARGIN) {
                newPage()
            }
        }

        fun drawLine(text: String, paint: Paint = bodyPaint) {
            ensureSpace()
            canvas.drawText(text, MARGIN, y + paint.textSize, paint)
            y += LINE_HEIGHT
        }

        fun drawBlank() {
            y += LINE_HEIGHT / 2f
        }

        drawLine("CashFlow Financial Report", titlePaint)
        drawLine("Period: ${report.startDate} to ${report.endDate}")
        drawLine("Currency: ${report.currency.name}")
        drawBlank()

        drawLine("Income & Expenses", headingPaint)
        val summary = report.summary
        drawLine("Gross income: ${summary.grossIncome.formatDisplay()}")
        drawLine("Net expenses: ${summary.netExpenses.formatDisplay()}")
        drawLine("Net cash flow: ${summary.netCashFlow.formatDisplay()}")
        drawLine("Savings rate: ${summary.savingsRatePercent.toPlainString()}%")
        drawLine("Refunds & reversals: ${summary.totalRefundsAndReversals.formatDisplay()}")
        drawLine("Excluded transfers: ${summary.excludedTransferVolume.formatDisplay()}")
        drawLine("Excluded card settlements: ${summary.excludedCardSettlementVolume.formatDisplay()}")
        drawLine("Included transactions: ${summary.includedTransactionCount}")
        drawBlank()

        drawLine("Category Breakdown", headingPaint)
        if (report.categoryRows.isEmpty()) {
            drawLine("(No categorized expenses in range)")
        } else {
            for (row in report.categoryRows) {
                drawLine("${row.categoryName}: ${row.spent.formatDisplay()}")
            }
        }
        drawBlank()

        drawLine("Account Summaries", headingPaint)
        if (report.accountRows.isEmpty()) {
            drawLine("(No accounts)")
        } else {
            for (row in report.accountRows) {
                drawLine(
                    "${row.accountName} (${row.accountType}): ${row.calculatedBalance.formatDisplay()} · ${row.includedTransactionCount} txn",
                )
            }
        }
        drawBlank()

        drawLine("Transactions", headingPaint)
        if (report.transactions.isEmpty()) {
            drawLine("(No transactions in range)")
        } else {
            for (txn in report.transactions) {
                val amount = BigDecimal.valueOf(txn.amountMinor, txn.currency.fractionDigits).toPlainString()
                val account = report.accountsById[txn.accountId]?.name ?: txn.accountId
                val category = txn.categoryId?.let { report.categoriesById[it]?.name ?: it } ?: "-"
                val merchant = txn.matchedContactName
                    ?: txn.counterpartyName
                    ?: txn.rawMerchantText
                    ?: "-"
                val line = "${txn.localDate} ${txn.direction.name.take(1)} $amount $account | $category | $merchant"
                // Soft wrap long lines
                val maxChars = 92
                if (line.length <= maxChars) {
                    drawLine(line)
                } else {
                    var remaining = line
                    while (remaining.isNotEmpty()) {
                        val chunk = remaining.take(maxChars)
                        drawLine(chunk)
                        remaining = remaining.drop(maxChars)
                    }
                }
            }
        }

        document.finishPage(page)
        val bytes = ByteArrayOutputStream().use { out ->
            document.writeTo(out)
            out.toByteArray()
        }
        document.close()
        return bytes
    }
}
