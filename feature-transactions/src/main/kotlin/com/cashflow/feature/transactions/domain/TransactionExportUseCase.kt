package com.cashflow.feature.transactions.domain

import com.cashflow.core.backup.CsvTransactionExporter
import com.cashflow.core.backup.FinancialExportFilter
import com.cashflow.core.backup.FinancialExportReportBuilder
import com.cashflow.core.backup.FinancialWorkbookExporter
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.feature.backup.FinancialReportPdfExporter
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

enum class TransactionExportFormat {
    CSV,
    XLSX,
    PDF,
}

enum class TransactionExportScope {
    ALL,
    CURRENT_FILTERS,
}

data class TransactionExportRequest(
    val scope: TransactionExportScope = TransactionExportScope.ALL,
    val format: TransactionExportFormat = TransactionExportFormat.CSV,
    val fromLocalDate: String? = null,
    val toLocalDate: String? = null,
    /** Active list filter when [scope] is [TransactionExportScope.CURRENT_FILTERS]. */
    val activeFilter: TransactionQueryFilter = TransactionQueryFilter(),
)

data class TransactionExportResult(
    val bytes: ByteArray,
    val mimeType: String,
    val suggestedFileName: String,
    val recordCount: Int,
)

@Singleton
class TransactionExportUseCase @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val merchantRepository: MerchantRepository,
) {

    suspend fun export(request: TransactionExportRequest): TransactionExportResult {
        val dateFilter = TransactionQueryFilter(
            fromLocalDate = request.fromLocalDate?.takeIf { it.isNotBlank() }
                ?.let(CashFlowDateFormatter::parseToIso),
            toLocalDate = request.toLocalDate?.takeIf { it.isNotBlank() }
                ?.let(CashFlowDateFormatter::parseToIso),
        )
        val query = when (request.scope) {
            TransactionExportScope.ALL -> dateFilter
            TransactionExportScope.CURRENT_FILTERS -> request.activeFilter.copy(
                fromLocalDate = dateFilter.fromLocalDate ?: request.activeFilter.fromLocalDate,
                toLocalDate = dateFilter.toLocalDate ?: request.activeFilter.toLocalDate,
            )
        }

        val transactions = transactionRepository.getTransactions(query)
        val accounts = accountRepository.getAll()
        val categories = categoryRepository.getAll()
        val merchants = merchantRepository.getAllMerchants()
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }
        val merchantsById = merchants.associateBy { it.id }

        val stamp = LocalDate.now()
        return when (request.format) {
            TransactionExportFormat.CSV -> {
                val csv = CsvTransactionExporter.export(
                    transactions = transactions,
                    accountsById = accountsById,
                    categoriesById = categoriesById,
                    merchantsById = merchantsById,
                )
                TransactionExportResult(
                    bytes = csv.toByteArray(Charsets.UTF_8),
                    mimeType = "text/csv",
                    suggestedFileName = "cashflow_transactions_$stamp.csv",
                    recordCount = transactions.size,
                )
            }
            TransactionExportFormat.XLSX,
            TransactionExportFormat.PDF,
            -> {
                val report = FinancialExportReportBuilder.build(
                    transactions = transactions,
                    accounts = accounts,
                    categories = categories,
                    filter = FinancialExportFilter(
                        startDate = query.fromLocalDate?.let(LocalDate::parse),
                        endDate = query.toLocalDate?.let(LocalDate::parse),
                        accountId = query.accountId,
                        categoryId = query.categoryId,
                    ),
                    currency = CurrencyCode.INR,
                )
                when (request.format) {
                    TransactionExportFormat.XLSX -> TransactionExportResult(
                        bytes = FinancialWorkbookExporter.exportXlsx(report),
                        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        suggestedFileName = "cashflow_transactions_$stamp.xlsx",
                        recordCount = report.transactions.size,
                    )
                    TransactionExportFormat.PDF -> TransactionExportResult(
                        bytes = FinancialReportPdfExporter.export(report),
                        mimeType = "application/pdf",
                        suggestedFileName = "cashflow_transactions_$stamp.pdf",
                        recordCount = report.transactions.size,
                    )
                    TransactionExportFormat.CSV -> error("unreachable")
                }
            }
        }
    }
}
