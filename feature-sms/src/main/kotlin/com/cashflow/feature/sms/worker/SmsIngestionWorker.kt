package com.cashflow.feature.sms.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.feature.sms.ingestion.IntakeDropBoxDrainCoordinator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Expedited Doze-friendly WorkManager worker that drains EC P-256 sealed SMS payloads
 * into the SQLCipher database whenever the vault is unlocked.
 */
@HiltWorker
class SmsIngestionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val vaultSessionManager: VaultSessionManager,
    private val drainCoordinator: IntakeDropBoxDrainCoordinator,
    private val safeLogger: SafeLogger,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
            safeLogger.debug("SmsIngestionWorker", "Vault locked; keeping sealed SMS in encrypted drop-box")
            return Result.success()
        }
        val summary = drainCoordinator.drainIfUnlocked(
            triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        return if (summary.failures > 0 && summary.unsealedCount == 0) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME: String = "cashflow_sms_realtime_ingestion"
    }
}
