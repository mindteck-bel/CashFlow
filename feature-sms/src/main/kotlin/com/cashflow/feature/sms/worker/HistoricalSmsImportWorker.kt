package com.cashflow.feature.sms.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.ingestion.SmsPipelineProcessor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.UUID

enum class HistoricalImportRange(val label: String, val lookbackDays: Int?) {
    LAST_30_DAYS("Last 30 days", 30),
    LAST_90_DAYS("Last 90 days", 90),
    LAST_1_YEAR("Last 1 year", 365),
    ALL_TIME("All SMS", null),
}

data class HistoricalImportProgress(
    val isRunning: Boolean = false,
    val scanned: Int = 0,
    val totalEstimate: Int = 0,
    val financialFound: Int = 0,
    val imported: Int = 0,
    val duplicatesSkipped: Int = 0,
    val ignored: Int = 0,
    val pendingClarifications: Int = 0,
    val errorMessage: String? = null,
    val completed: Boolean = false,
)

/**
 * Strictly READ-ONLY historical SMS inbox importer running via WorkManager.
 *
 * Guarantees:
 * - Only runs when explicitly triggered by the user.
 * - Queries `Telephony.Sms.Inbox.CONTENT_URI` with strict read-only projection `[_ID, ADDRESS, BODY, DATE]`.
 * - NEVER writes, modifies, or deletes any SMS in the device's Telephony provider.
 * - Gracefully exits with a clear status if `READ_SMS` permission is revoked or vault is locked.
 */
@HiltWorker
class HistoricalSmsImportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val vaultSessionManager: VaultSessionManager,
    private val pipelineProcessor: SmsPipelineProcessor,
    private val wallClock: WallClock,
    private val safeLogger: SafeLogger,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        checkImportPrecondition(applicationContext, vaultSessionManager)?.let { error ->
            return Result.failure(workDataOf(KEY_ERROR to error))
        }

        val rangeName = inputData.getString(KEY_RANGE) ?: HistoricalImportRange.LAST_90_DAYS.name
        val range = runCatching { HistoricalImportRange.valueOf(rangeName) }
            .getOrDefault(HistoricalImportRange.LAST_90_DAYS)
        val cutoffEpochMs = range.lookbackDays?.let { days ->
            wallClock.nowEpochMs() - days.toLong() * 86_400_000L
        }

        val runId = UUID.randomUUID().toString()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val selection = if (cutoffEpochMs != null) "${Telephony.Sms.DATE} >= ?" else null
        val selectionArgs = if (cutoffEpochMs != null) arrayOf(cutoffEpochMs.toString()) else null
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        var scanned = 0
        var totalEstimate = 0
        var financialFound = 0
        var imported = 0
        var duplicatesSkipped = 0
        var ignored = 0
        var pendingClarifications = 0

        val cursor = runCatching {
            applicationContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )
        }.getOrElse { error ->
            safeLogger.warn("HistoricalSmsImport", "ContentResolver read failed: ${error.javaClass.simpleName}")
            return Result.failure(workDataOf(KEY_ERROR to "Unable to read SMS inbox safely."))
        } ?: return Result.success(buildOutputData(0, 0, 0, 0, 0, 0, 0))

        cursor.use { c ->
            totalEstimate = c.count
            val idIdx = c.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addrIdx = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndexOrThrow(Telephony.Sms.DATE)

            val chunk = ArrayList<RawSmsInput>(IMPORT_BATCH_CHUNK_SIZE)
            var aborted = false

            suspend fun flushChunk() {
                if (chunk.isEmpty()) return
                pipelineProcessor.processBatch(
                    inputs = chunk,
                    triggerSource = SmsProcessingTriggerSource.HISTORICAL_IMPORT,
                    processingRunId = runId,
                ) { _, res ->
                    scanned++
                    when {
                        res.duplicateSkipped -> duplicatesSkipped++
                        res.status == SmsProcessingStatus.PARSED -> {
                            financialFound++
                            imported += res.createdTransactionIds.size
                            pendingClarifications += res.pendingClarificationIds.size
                        }
                        else -> ignored++
                    }
                    if (scanned % 25 == 0 || scanned == totalEstimate) {
                        setProgress(
                            buildOutputData(
                                scanned = scanned,
                                total = totalEstimate,
                                financialFound = financialFound,
                                imported = imported,
                                duplicatesSkipped = duplicatesSkipped,
                                ignored = ignored,
                                pendingClarifications = pendingClarifications,
                            ),
                        )
                    }
                    val keepGoing = !isStopped && vaultSessionManager.sessionState.value is VaultSessionState.Unlocked
                    if (!keepGoing) aborted = true
                    keepGoing
                }
                chunk.clear()
            }

            while (!aborted && c.moveToNext()) {
                if (isStopped || vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
                    aborted = true
                    break
                }
                chunk += RawSmsInput(
                    senderAddress = c.getString(addrIdx).orEmpty(),
                    body = c.getString(bodyIdx).orEmpty(),
                    receivedAtEpochMs = c.getLong(dateIdx),
                    androidSmsId = c.getLong(idIdx),
                )
                if (chunk.size >= IMPORT_BATCH_CHUNK_SIZE) {
                    flushChunk()
                }
            }
            if (!aborted) {
                flushChunk()
            }
        }

        safeLogger.info(
            "HistoricalSmsImport",
            "Completed import: scanned=$scanned financial=$financialFound imported=$imported dupes=$duplicatesSkipped ignored=$ignored",
        )
        return Result.success(
            buildOutputData(
                scanned = scanned,
                total = totalEstimate,
                financialFound = financialFound,
                imported = imported,
                duplicatesSkipped = duplicatesSkipped,
                ignored = ignored,
                pendingClarifications = pendingClarifications,
            ),
        )
    }

    companion object {
        private const val IMPORT_BATCH_CHUNK_SIZE: Int = 200
        const val UNIQUE_WORK_NAME: String = "cashflow_historical_sms_import"
        const val KEY_RANGE: String = "import_range"
        const val KEY_SCANNED: String = "scanned"
        const val KEY_TOTAL: String = "total"
        const val KEY_FINANCIAL: String = "financial_found"
        const val KEY_IMPORTED: String = "imported"
        const val KEY_DUPLICATES: String = "duplicates_skipped"
        const val KEY_IGNORED: String = "ignored"
        const val KEY_PENDING: String = "pending_clarifications"
        const val KEY_ERROR: String = "error_message"

        fun inputData(range: HistoricalImportRange): Data = workDataOf(KEY_RANGE to range.name)

        fun checkImportPrecondition(
            context: Context,
            vaultSessionManager: VaultSessionManager,
        ): String? {
            if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
                return "Vault must be unlocked to import historical SMS."
            }
            val hasReadSms = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_SMS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasReadSms) {
                return "READ_SMS permission is required for historical import."
            }
            return null
        }

        fun buildOutputData(
            scanned: Int,
            total: Int,
            financialFound: Int,
            imported: Int,
            duplicatesSkipped: Int,
            ignored: Int,
            pendingClarifications: Int,
        ): Data = workDataOf(
            KEY_SCANNED to scanned,
            KEY_TOTAL to total,
            KEY_FINANCIAL to financialFound,
            KEY_IMPORTED to imported,
            KEY_DUPLICATES to duplicatesSkipped,
            KEY_IGNORED to ignored,
            KEY_PENDING to pendingClarifications,
        )

        fun parseProgress(data: Data, isRunning: Boolean, completed: Boolean): HistoricalImportProgress =
            HistoricalImportProgress(
                isRunning = isRunning,
                scanned = data.getInt(KEY_SCANNED, 0),
                totalEstimate = data.getInt(KEY_TOTAL, 0),
                financialFound = data.getInt(KEY_FINANCIAL, 0),
                imported = data.getInt(KEY_IMPORTED, 0),
                duplicatesSkipped = data.getInt(KEY_DUPLICATES, 0),
                ignored = data.getInt(KEY_IGNORED, 0),
                pendingClarifications = data.getInt(KEY_PENDING, 0),
                errorMessage = data.getString(KEY_ERROR),
                completed = completed,
            )
    }
}
