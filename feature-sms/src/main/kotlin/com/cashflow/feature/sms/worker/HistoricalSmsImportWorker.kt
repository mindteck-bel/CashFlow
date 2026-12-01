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
import com.cashflow.core.sms.HistoricalImportDateBounds
import com.cashflow.core.sms.HistoricalImportRange
import com.cashflow.core.sms.HistoricalImportRangeResolution
import com.cashflow.core.sms.HistoricalImportRangeResolver
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.ingestion.SmsPipelineProcessor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class HistoricalImportProgress(
    val isRunning: Boolean = false,
    val checked: Int = 0,
    val totalEstimate: Int = 0,
    val imported: Int = 0,
    val needsReview: Int = 0,
    val duplicatesSkipped: Int = 0,
    val ignoredNonFinancial: Int = 0,
    val errorMessage: String? = null,
    val completed: Boolean = false,
    val cancelled: Boolean = false,
)

/**
 * Strictly READ-ONLY on-device scanner for `content://sms/inbox` (`Telephony.Sms.Inbox.CONTENT_URI`).
 *
 * Processes messages in 200-message chunks through [SmsPipelineProcessor.processBatch] so catalog
 * lookups are cached and existing 3-layer deduplication prevents duplicate entries across re-scans.
 */
@Singleton
class HistoricalSmsInboxScanner @Inject constructor(
    private val vaultSessionManager: VaultSessionManager,
    private val pipelineProcessor: SmsPipelineProcessor,
    private val wallClock: WallClock,
    private val safeLogger: SafeLogger,
) {

    suspend fun scanInbox(
        context: Context,
        range: HistoricalImportRange,
        customFromIso: String = "",
        customToIso: String = "",
        zoneId: ZoneId = ZoneId.systemDefault(),
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (HistoricalImportProgress) -> Unit = {},
    ): HistoricalImportProgress {
        checkPrecondition(context, vaultSessionManager)?.let { error ->
            return HistoricalImportProgress(errorMessage = error)
        }

        val bounds = when (
            val resolved = HistoricalImportRangeResolver.resolveBounds(
                range = range,
                nowEpochMs = wallClock.nowEpochMs(),
                customFromIso = customFromIso,
                customToIso = customToIso,
                zoneId = zoneId,
            )
        ) {
            is HistoricalImportRangeResolution.Invalid -> {
                return HistoricalImportProgress(errorMessage = resolved.message)
            }
            is HistoricalImportRangeResolution.Valid -> resolved.bounds
        }

        val (selection, selectionArgs) = buildSelection(bounds)
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
        )
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        val cursor = runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )
        }.getOrElse { error ->
            safeLogger.warn("HistoricalSmsImport", "ContentResolver read failed: ${error.javaClass.simpleName}")
            return HistoricalImportProgress(errorMessage = "Could not read SMS inbox.")
        } ?: return HistoricalImportProgress(completed = true)

        val runId = UUID.randomUUID().toString()
        var checked = 0
        var totalEstimate = 0
        var imported = 0
        var needsReview = 0
        var duplicatesSkipped = 0
        var ignoredNonFinancial = 0
        var stoppedByLock = false
        var stoppedByCancel = false

        cursor.use { c ->
            totalEstimate = c.count
            val idIdx = c.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addrIdx = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndexOrThrow(Telephony.Sms.DATE)

            val chunk = ArrayList<RawSmsInput>(IMPORT_BATCH_CHUNK_SIZE)

            suspend fun emitProgress(running: Boolean) {
                onProgress(
                    HistoricalImportProgress(
                        isRunning = running,
                        checked = checked,
                        totalEstimate = totalEstimate,
                        imported = imported,
                        needsReview = needsReview,
                        duplicatesSkipped = duplicatesSkipped,
                        ignoredNonFinancial = ignoredNonFinancial,
                    ),
                )
            }

            suspend fun flushChunk() {
                if (chunk.isEmpty()) return
                pipelineProcessor.processBatch(
                    inputs = chunk,
                    triggerSource = SmsProcessingTriggerSource.HISTORICAL_IMPORT,
                    processingRunId = runId,
                ) { _, res ->
                    checked++
                    when {
                        res.duplicateSkipped -> duplicatesSkipped++
                        res.status == SmsProcessingStatus.PARSED -> {
                            imported += res.createdTransactionIds.size
                            needsReview += res.pendingClarificationIds.size
                            if (res.createdTransactionIds.isEmpty() && res.mergedTransactionIds.isNotEmpty()) {
                                duplicatesSkipped++
                            }
                        }
                        else -> ignoredNonFinancial++
                    }
                    if (checked % PROGRESS_STEP == 0 || checked == totalEstimate) {
                        emitProgress(running = true)
                    }
                    when {
                        isCancelled() -> {
                            stoppedByCancel = true
                            false
                        }
                        vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked -> {
                            stoppedByLock = true
                            false
                        }
                        else -> true
                    }
                }
                chunk.clear()
            }

            emitProgress(running = true)

            while (!stoppedByCancel && !stoppedByLock && c.moveToNext()) {
                if (isCancelled()) {
                    stoppedByCancel = true
                    break
                }
                if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
                    stoppedByLock = true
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
            if (!stoppedByCancel && !stoppedByLock) {
                flushChunk()
            }
        }

        val finalState = when {
            stoppedByLock -> HistoricalImportProgress(
                isRunning = false,
                checked = checked,
                totalEstimate = totalEstimate,
                imported = imported,
                needsReview = needsReview,
                duplicatesSkipped = duplicatesSkipped,
                ignoredNonFinancial = ignoredNonFinancial,
                errorMessage = "App locked during import. Unlock to scan again.",
                completed = false,
            )

            stoppedByCancel -> HistoricalImportProgress(
                isRunning = false,
                checked = checked,
                totalEstimate = totalEstimate,
                imported = imported,
                needsReview = needsReview,
                duplicatesSkipped = duplicatesSkipped,
                ignoredNonFinancial = ignoredNonFinancial,
                completed = false,
                cancelled = true,
            )

            else -> HistoricalImportProgress(
                isRunning = false,
                checked = checked,
                totalEstimate = totalEstimate,
                imported = imported,
                needsReview = needsReview,
                duplicatesSkipped = duplicatesSkipped,
                ignoredNonFinancial = ignoredNonFinancial,
                completed = true,
            )
        }

        safeLogger.info(
            "HistoricalSmsImport",
            "Scan finished: checked=$checked imported=$imported review=$needsReview dupes=$duplicatesSkipped ignored=$ignoredNonFinancial",
        )
        return finalState
    }

    companion object {
        const val IMPORT_BATCH_CHUNK_SIZE: Int = 200
        private const val PROGRESS_STEP: Int = 25

        fun checkPrecondition(
            context: Context,
            vaultSessionManager: VaultSessionManager,
        ): String? {
            if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
                return "Unlock CashFlow before importing SMS."
            }
            val hasReadSms = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_SMS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasReadSms) {
                return "Allow SMS read access to scan past messages."
            }
            return null
        }

        internal fun buildSelection(bounds: HistoricalImportDateBounds): Pair<String?, Array<String>?> {
            val clauses = mutableListOf<String>()
            val args = mutableListOf<String>()
            bounds.startEpochMs?.let { start ->
                clauses += "${Telephony.Sms.DATE} >= ?"
                args += start.toString()
            }
            bounds.endEpochMs?.let { end ->
                clauses += "${Telephony.Sms.DATE} <= ?"
                args += end.toString()
            }
            return if (clauses.isEmpty()) {
                null to null
            } else {
                clauses.joinToString(" AND ") to args.toTypedArray()
            }
        }
    }
}

/**
 * Strictly READ-ONLY WorkManager worker for user-triggered past SMS inbox import.
 */
@HiltWorker
class HistoricalSmsImportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val scanner: HistoricalSmsInboxScanner,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val rangeName = inputData.getString(KEY_RANGE) ?: HistoricalImportRange.LAST_90_DAYS.name
        val range = runCatching { HistoricalImportRange.valueOf(rangeName) }
            .getOrDefault(HistoricalImportRange.LAST_90_DAYS)
        val customFromIso = inputData.getString(KEY_CUSTOM_FROM_ISO).orEmpty()
        val customToIso = inputData.getString(KEY_CUSTOM_TO_ISO).orEmpty()

        val outcome = scanner.scanInbox(
            context = applicationContext,
            range = range,
            customFromIso = customFromIso,
            customToIso = customToIso,
            isCancelled = { isStopped },
            onProgress = { progress ->
                setProgress(toData(progress))
            },
        )

        return if (outcome.errorMessage != null) {
            Result.failure(toData(outcome))
        } else {
            Result.success(toData(outcome))
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME: String = "cashflow_historical_sms_import"
        const val KEY_RANGE: String = "import_range"
        const val KEY_CUSTOM_FROM_ISO: String = "custom_from_iso"
        const val KEY_CUSTOM_TO_ISO: String = "custom_to_iso"
        const val KEY_CHECKED: String = "checked"
        const val KEY_TOTAL: String = "total"
        const val KEY_IMPORTED: String = "imported"
        const val KEY_NEEDS_REVIEW: String = "needs_review"
        const val KEY_DUPLICATES: String = "duplicates_skipped"
        const val KEY_IGNORED: String = "ignored_non_financial"
        const val KEY_ERROR: String = "error_message"

        fun inputData(
            range: HistoricalImportRange,
            customFromIso: String = "",
            customToIso: String = "",
        ): Data = workDataOf(
            KEY_RANGE to range.name,
            KEY_CUSTOM_FROM_ISO to customFromIso,
            KEY_CUSTOM_TO_ISO to customToIso,
        )

        fun toData(progress: HistoricalImportProgress): Data = workDataOf(
            KEY_CHECKED to progress.checked,
            KEY_TOTAL to progress.totalEstimate,
            KEY_IMPORTED to progress.imported,
            KEY_NEEDS_REVIEW to progress.needsReview,
            KEY_DUPLICATES to progress.duplicatesSkipped,
            KEY_IGNORED to progress.ignoredNonFinancial,
            KEY_ERROR to progress.errorMessage,
        )

        fun parseProgress(
            data: Data,
            isRunning: Boolean,
            completed: Boolean,
            cancelled: Boolean = false,
        ): HistoricalImportProgress = HistoricalImportProgress(
            isRunning = isRunning,
            checked = data.getInt(KEY_CHECKED, 0),
            totalEstimate = data.getInt(KEY_TOTAL, 0),
            imported = data.getInt(KEY_IMPORTED, 0),
            needsReview = data.getInt(KEY_NEEDS_REVIEW, 0),
            duplicatesSkipped = data.getInt(KEY_DUPLICATES, 0),
            ignoredNonFinancial = data.getInt(KEY_IGNORED, 0),
            errorMessage = data.getString(KEY_ERROR),
            completed = completed,
            cancelled = cancelled,
        )
    }
}
