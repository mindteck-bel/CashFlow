package com.cashflow.feature.backup

import com.cashflow.core.backup.BackupSnapshotStore
import com.cashflow.core.backup.CsvTransactionExporter
import com.cashflow.core.backup.FinancialExportFilter
import com.cashflow.core.backup.FinancialExportReportBuilder
import com.cashflow.core.backup.FinancialWorkbookExporter
import com.cashflow.core.backup.MonthlyFinancialReportGenerator
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.model.BackupMetadataRecord
import com.cashflow.core.model.BackupOperationType
import com.cashflow.core.model.BackupVerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.repository.BackupMetadataRepository
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.security.backup.DecryptedBackupResult
import com.cashflow.core.security.backup.EncryptedBackupArtifact
import com.cashflow.core.security.backup.EncryptedBackupEngine
import com.cashflow.core.security.backup.SecureFileWiper
import com.cashflow.core.time.WallClock
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class VerifiedBackupPreview(
    val createdAtEpochMs: Long,
    val formatVersion: Int,
    val fileSha256Hex: String,
    val recordCounts: Map<String, Int>,
    val includesSmsHistory: Boolean,
    val hasRecoverySlot: Boolean,
)

data class ExportedTextArtifact(
    val content: String,
    val fileSha256Hex: String,
    val recordCount: Int,
)

data class ExportedBinaryArtifact(
    val bytes: ByteArray,
    val fileSha256Hex: String,
    val recordCount: Int,
    val mimeType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExportedBinaryArtifact) return false
        return fileSha256Hex == other.fileSha256Hex &&
            recordCount == other.recordCount &&
            mimeType == other.mimeType &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = fileSha256Hex.hashCode()
        result = 31 * result + recordCount
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

@Singleton
class BackupAndExportUseCase @Inject constructor(
    private val snapshotStore: BackupSnapshotStore,
    private val backupEngine: EncryptedBackupEngine,
    private val backupMetadataRepository: BackupMetadataRepository,
    private val vaultSessionManager: VaultSessionManager,
    private val securityEventLogger: SecurityEventLogger,
    private val secureFileWiper: SecureFileWiper,
    private val clock: WallClock,
) {

    fun isReauthFresh(maxAgeSeconds: Long = REAUTH_WINDOW_SECONDS): Boolean =
        vaultSessionManager.isReauthFresh(maxAgeSeconds)

    fun requestStepUpReauth(reason: String) {
        vaultSessionManager.requestReauth(reason)
    }

    suspend fun createEncryptedBackup(
        backupPassword: CharArray,
        optionalRecoveryKeyFormatted: String? = null,
        includeSmsHistory: Boolean = false,
        fileDisplayName: String = defaultBackupFileName(),
        kdfParameters: KdfParameters = KdfParameters(),
    ): AppResult<EncryptedBackupArtifact> {
        requireFreshReauth("Confirm your identity before exporting an encrypted backup.")?.let { return it }

        val snapshot = snapshotStore.captureSnapshot(includeSmsHistory = includeSmsHistory)
        val artifact = when (
            val res = backupEngine.createBackup(
                snapshot = snapshot,
                backupPassword = backupPassword,
                optionalRecoveryKeyFormatted = optionalRecoveryKeyFormatted,
                kdfParameters = kdfParameters,
            )
        ) {
            is AppResult.Success -> res.value
            is AppResult.Failure -> return res
        }

        backupMetadataRepository.insert(
            BackupMetadataRecord(
                id = "bkp_${UUID.randomUUID()}",
                operationType = BackupOperationType.ENCRYPTED_BACKUP_EXPORT,
                formatVersion = artifact.formatVersion,
                fileDisplayName = fileDisplayName,
                fileSha256 = artifact.fileSha256Hex,
                kdfParamsJson = artifact.kdfParamsJson,
                includesSmsHistory = artifact.includesSmsHistory,
                recordCountSummaryJson = artifact.recordCountsJson,
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = clock.nowEpochMs(),
            ),
        )
        securityEventLogger.log(
            eventType = SecurityEventType.BACKUP_EXPORTED,
            severity = SecurityEventSeverity.INFO,
            detailCode = if (optionalRecoveryKeyFormatted.isNullOrBlank()) "PW_ONLY" else "PW_AND_RECOVERY",
        )
        return AppResult.Success(artifact)
    }

    /**
     * Verifies a `.cfbk` backup's cryptographic authenticity, header AAD, SHA-256 tamper manifest,
     * and schema validity completely in memory WITHOUT touching live database data.
     */
    fun verifyBackupWithoutModifyingLiveData(
        cfbkBytes: ByteArray,
        credential: BackupCredential,
    ): AppResult<VerifiedBackupPreview> {
        return when (val res = backupEngine.verifyAndDecrypt(cfbkBytes, credential)) {
            is AppResult.Success -> AppResult.Success(
                VerifiedBackupPreview(
                    createdAtEpochMs = res.value.createdAtEpochMs,
                    formatVersion = res.value.formatVersion,
                    fileSha256Hex = res.value.fileSha256Hex,
                    recordCounts = res.value.recordCounts,
                    includesSmsHistory = res.value.includesSmsHistory,
                    hasRecoverySlot = res.value.hasRecoverySlot,
                ),
            )
            is AppResult.Failure -> res
        }
    }

    /**
     * Safe atomic restore:
     * 1. Enforces fresh re-authentication.
     * 2. Decrypts, authenticates, and validates the complete `.cfbk` snapshot in memory FIRST.
     * 3. Replaces live database tables inside a single Room transaction ONLY after 100% validation.
     *    Corrupted, tampered, truncated, or wrong-password files NEVER damage existing live data.
     */
    suspend fun restoreEncryptedBackupAtomically(
        cfbkBytes: ByteArray,
        credential: BackupCredential,
        fileDisplayName: String = "restored.cfbk",
    ): AppResult<DecryptedBackupResult> {
        requireFreshReauth("Confirm your identity before restoring an encrypted backup.")?.let { return it }

        val decrypted = when (val res = backupEngine.verifyAndDecrypt(cfbkBytes, credential)) {
            is AppResult.Success -> res.value
            is AppResult.Failure -> {
                val failureStatus = if (res.error.message.contains("password", ignoreCase = true) ||
                    res.error.message.contains("recovery", ignoreCase = true)
                ) {
                    BackupVerificationStatus.FAILED_AUTH
                } else {
                    BackupVerificationStatus.FAILED_TAMPERED
                }
                backupMetadataRepository.insert(
                    BackupMetadataRecord(
                        id = "bkp_${UUID.randomUUID()}",
                        operationType = BackupOperationType.ENCRYPTED_BACKUP_RESTORE,
                        formatVersion = EncryptedBackupEngine.FORMAT_VERSION,
                        fileDisplayName = fileDisplayName,
                        fileSha256 = EncryptedBackupEngine.sha256Hex(cfbkBytes),
                        includesSmsHistory = false,
                        recordCountSummaryJson = "{}",
                        verificationStatus = failureStatus,
                        createdAtEpochMs = clock.nowEpochMs(),
                    ),
                )
                return res
            }
        }

        // Only replace live data after complete cryptographic & structural validation succeeds
        val replaceError = runCatching {
            snapshotStore.replaceAllDataAtomically(decrypted.snapshot)
        }.exceptionOrNull()
        if (replaceError != null) {
            return AppResult.Failure(
                AppError.Storage("Atomic restore rolled back without modifying live data.", replaceError),
            )
        }

        backupMetadataRepository.insert(
            BackupMetadataRecord(
                id = "bkp_${UUID.randomUUID()}",
                operationType = BackupOperationType.ENCRYPTED_BACKUP_RESTORE,
                formatVersion = decrypted.formatVersion,
                fileDisplayName = fileDisplayName,
                fileSha256 = decrypted.fileSha256Hex,
                includesSmsHistory = decrypted.includesSmsHistory,
                recordCountSummaryJson = decrypted.recordCountsJson,
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = clock.nowEpochMs(),
            ),
        )
        securityEventLogger.log(
            eventType = SecurityEventType.BACKUP_RESTORED,
            severity = SecurityEventSeverity.WARNING,
            detailCode = "RESTORE_VERIFIED",
        )
        return AppResult.Success(decrypted)
    }

    suspend fun exportTransactionsCsv(
        fileDisplayName: String = "cashflow_transactions_${LocalDate.now()}.csv",
    ): AppResult<ExportedTextArtifact> {
        requireFreshReauth("Confirm your identity before exporting CSV transactions.")?.let { return it }

        val snapshot = snapshotStore.captureSnapshot(includeSmsHistory = false)
        val csv = CsvTransactionExporter.export(
            transactions = snapshot.transactions,
            accountsById = snapshot.accounts.associateBy { it.id },
            categoriesById = snapshot.categories.associateBy { it.id },
            merchantsById = snapshot.merchants.associateBy { it.id },
        )
        val sha256 = EncryptedBackupEngine.sha256Hex(csv.toByteArray(StandardCharsets.UTF_8))

        backupMetadataRepository.insert(
            BackupMetadataRecord(
                id = "exp_${UUID.randomUUID()}",
                operationType = BackupOperationType.CSV_EXPORT,
                formatVersion = 1,
                fileDisplayName = fileDisplayName,
                fileSha256 = sha256,
                includesSmsHistory = false,
                recordCountSummaryJson = """{"transactions":${snapshot.transactions.size}}""",
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = clock.nowEpochMs(),
            ),
        )
        securityEventLogger.log(
            eventType = SecurityEventType.CSV_EXPORTED,
            severity = SecurityEventSeverity.INFO,
            detailCode = "TXN_COUNT_${snapshot.transactions.size}",
        )
        return AppResult.Success(
            ExportedTextArtifact(
                content = csv,
                fileSha256Hex = sha256,
                recordCount = snapshot.transactions.size,
            ),
        )
    }

    suspend fun exportMonthlyReport(
        yearMonth: YearMonth = YearMonth.now(),
        currency: CurrencyCode = CurrencyCode.INR,
        fileDisplayName: String = "cashflow_report_$yearMonth.md",
    ): AppResult<ExportedTextArtifact> {
        requireFreshReauth("Confirm your identity before exporting a monthly financial report.")?.let { return it }

        val snapshot = snapshotStore.captureSnapshot(includeSmsHistory = false)
        val report = MonthlyFinancialReportGenerator.generate(
            yearMonth = yearMonth,
            transactions = snapshot.transactions,
            accounts = snapshot.accounts,
            categories = snapshot.categories,
            subscriptions = snapshot.subscriptions,
            budgets = snapshot.budgets,
            goals = snapshot.goals,
            currency = currency,
            generatedDate = LocalDate.now(),
        )
        val sha256 = EncryptedBackupEngine.sha256Hex(report.toByteArray(StandardCharsets.UTF_8))

        backupMetadataRepository.insert(
            BackupMetadataRecord(
                id = "rep_${UUID.randomUUID()}",
                operationType = BackupOperationType.MONTHLY_REPORT_EXPORT,
                formatVersion = 1,
                fileDisplayName = fileDisplayName,
                fileSha256 = sha256,
                includesSmsHistory = false,
                recordCountSummaryJson = """{"transactions":${snapshot.transactions.size},"budgets":${snapshot.budgets.size}}""",
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = clock.nowEpochMs(),
            ),
        )
        return AppResult.Success(
            ExportedTextArtifact(
                content = report,
                fileSha256Hex = sha256,
                recordCount = snapshot.transactions.size,
            ),
        )
    }

    suspend fun exportFinancialReportPdf(
        filter: FinancialExportFilter = FinancialExportFilter(),
        currency: CurrencyCode = CurrencyCode.INR,
        fileDisplayName: String = "cashflow_report_${LocalDate.now()}.pdf",
    ): AppResult<ExportedBinaryArtifact> {
        requireFreshReauth("Confirm your identity before exporting a PDF financial report.")?.let { return it }

        val snapshot = snapshotStore.captureSnapshot(includeSmsHistory = false)
        val report = FinancialExportReportBuilder.build(
            transactions = snapshot.transactions,
            accounts = snapshot.accounts,
            categories = snapshot.categories,
            filter = filter,
            currency = currency,
        )
        val bytes = FinancialReportPdfExporter.export(report)
        val sha256 = EncryptedBackupEngine.sha256Hex(bytes)

        backupMetadataRepository.insert(
            BackupMetadataRecord(
                id = "pdf_${UUID.randomUUID()}",
                operationType = BackupOperationType.PDF_EXPORT,
                formatVersion = 1,
                fileDisplayName = fileDisplayName,
                fileSha256 = sha256,
                includesSmsHistory = false,
                recordCountSummaryJson = """{"transactions":${report.transactions.size},"included":${report.summary.includedTransactionCount}}""",
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = clock.nowEpochMs(),
            ),
        )
        securityEventLogger.log(
            eventType = SecurityEventType.PDF_EXPORTED,
            severity = SecurityEventSeverity.INFO,
            detailCode = "TXN_COUNT_${report.transactions.size}",
        )
        return AppResult.Success(
            ExportedBinaryArtifact(
                bytes = bytes,
                fileSha256Hex = sha256,
                recordCount = report.transactions.size,
                mimeType = "application/pdf",
            ),
        )
    }

    suspend fun exportFinancialWorkbookXlsx(
        filter: FinancialExportFilter = FinancialExportFilter(),
        currency: CurrencyCode = CurrencyCode.INR,
        fileDisplayName: String = "cashflow_export_${LocalDate.now()}.xlsx",
    ): AppResult<ExportedBinaryArtifact> {
        requireFreshReauth("Confirm your identity before exporting an Excel workbook.")?.let { return it }

        val snapshot = snapshotStore.captureSnapshot(includeSmsHistory = false)
        val report = FinancialExportReportBuilder.build(
            transactions = snapshot.transactions,
            accounts = snapshot.accounts,
            categories = snapshot.categories,
            filter = filter,
            currency = currency,
        )
        val bytes = FinancialWorkbookExporter.exportXlsx(report)
        val sha256 = EncryptedBackupEngine.sha256Hex(bytes)

        backupMetadataRepository.insert(
            BackupMetadataRecord(
                id = "xls_${UUID.randomUUID()}",
                operationType = BackupOperationType.XLSX_EXPORT,
                formatVersion = 1,
                fileDisplayName = fileDisplayName,
                fileSha256 = sha256,
                includesSmsHistory = false,
                recordCountSummaryJson = """{"transactions":${report.transactions.size},"included":${report.summary.includedTransactionCount}}""",
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = clock.nowEpochMs(),
            ),
        )
        securityEventLogger.log(
            eventType = SecurityEventType.XLSX_EXPORTED,
            severity = SecurityEventSeverity.INFO,
            detailCode = "TXN_COUNT_${report.transactions.size}",
        )
        return AppResult.Success(
            ExportedBinaryArtifact(
                bytes = bytes,
                fileSha256Hex = sha256,
                recordCount = report.transactions.size,
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            ),
        )
    }

    suspend fun wipeAllFinancialDataConfirmed(confirmationPhrase: String): AppResult<Unit> {
        requireFreshReauth("Confirm your identity before permanently wiping financial data.")?.let { return it }
        if (confirmationPhrase.trim() != WIPE_CONFIRMATION_PHRASE) {
            return AppResult.Failure(
                AppError.Validation("Type \"$WIPE_CONFIRMATION_PHRASE\" to confirm permanent local data deletion."),
            )
        }
        snapshotStore.wipeAllFinancialDataAtomically()
        securityEventLogger.log(
            eventType = SecurityEventType.DATA_WIPED,
            severity = SecurityEventSeverity.CRITICAL,
            detailCode = "USER_CONFIRMED_WIPE",
        )
        return AppResult.Success(Unit)
    }

    fun secureDeleteTempFile(file: File): Boolean = secureFileWiper.secureDelete(file)

    private fun requireFreshReauth(reason: String): AppResult.Failure? {
        if (!vaultSessionManager.isReauthFresh(REAUTH_WINDOW_SECONDS)) {
            vaultSessionManager.requestReauth(reason)
            return AppResult.Failure(AppError.AuthFailed(userMessage = reason))
        }
        return null
    }

    companion object {
        const val REAUTH_WINDOW_SECONDS = 300L
        const val WIPE_CONFIRMATION_PHRASE = "DELETE ALL"

        fun defaultBackupFileName(date: LocalDate = LocalDate.now()): String =
            "cashflow_backup_$date.cfbk"
    }
}
