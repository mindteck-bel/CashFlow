package com.cashflow.feature.sms.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsPreFilter
import com.cashflow.feature.sms.ingestion.SealedSmsPayload
import com.cashflow.feature.sms.worker.SmsIngestionWorker
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Strictly event-driven incoming SMS receiver guarded in the app manifest by
 * `android:permission="android.permission.BROADCAST_SMS"`.
 *
 * Execution guarantees:
 * - Zero persistent background services, zero wake locks.
 * - Reassembles multipart PDUs in RAM and runs stateless [SmsPreFilter.isLikelyFinancialCandidate]
 *   so obvious OTPs, personal texts, and promos are dropped immediately in memory.
 * - Seals candidate payloads with the EC P-256 Intake Public Key (`IntakeDropBoxQueue`) so
 *   plaintext SMS bodies NEVER touch unencrypted disk or WorkManager's unencrypted SQLite DB.
 * - Enqueues expedited [SmsIngestionWorker] when unlocked; leaves sealed in drop-box when locked
 *   until vault unlock triggers `IntakeDropBoxDrainCoordinator`.
 */
class SmsBroadcastReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun vaultManager(): VaultManager
        fun vaultSessionManager(): VaultSessionManager
        fun safeLogger(): SafeLogger
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = extractAndReassembleMessages(intent)
        if (messages.isEmpty()) return

        // Fast stateless RAM pre-filter: drop non-financial / OTP / promo immediately
        val financialCandidates = messages.filter { msg ->
            SmsPreFilter.isLikelyFinancialCandidate(msg.senderAddress, msg.body)
        }
        if (financialCandidates.isEmpty()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(appContext, ReceiverEntryPoint::class.java)
        }.getOrNull()

        if (entryPoint == null) {
            pendingResult.finish()
            return
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                handleCandidates(
                    context = appContext,
                    candidates = financialCandidates,
                    vaultManager = entryPoint.vaultManager(),
                    vaultSessionManager = entryPoint.vaultSessionManager(),
                    safeLogger = entryPoint.safeLogger(),
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal fun handleCandidates(
        context: Context,
        candidates: List<RawSmsInput>,
        vaultManager: VaultManager,
        vaultSessionManager: VaultSessionManager,
        safeLogger: SafeLogger,
        enqueueWork: (Context) -> Unit = ::enqueueExpeditedIngestion,
    ): Int {
        if (!vaultManager.isVaultInitialized()) {
            return 0
        }
        var sealedCount = 0
        for (candidate in candidates) {
            val payloadBytes = SealedSmsPayload.encode(
                SealedSmsPayload(
                    senderAddress = candidate.senderAddress,
                    body = candidate.body,
                    receivedAtEpochMs = candidate.receivedAtEpochMs,
                    androidSmsId = candidate.androidSmsId,
                ),
            )
            val result = try {
                vaultManager.sealPayloadToIntakeDropBox(
                    plaintextPayload = payloadBytes,
                    contextTag = SealedSmsPayload.CONTEXT_TAG,
                )
            } finally {
                java.util.Arrays.fill(payloadBytes, 0.toByte())
            }
            if (result.isSuccess) {
                sealedCount++
            }
        }
        if (sealedCount > 0) {
            val isUnlocked = vaultSessionManager.sessionState.value is VaultSessionState.Unlocked
            safeLogger.info(
                "SmsBroadcastReceiver",
                "Sealed $sealedCount financial SMS candidate(s) (vaultUnlocked=$isUnlocked)",
            )
            if (isUnlocked) {
                enqueueWork(context)
            }
        }
        return sealedCount
    }

    private fun enqueueExpeditedIngestion(context: Context) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<SmsIngestionWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                SmsIngestionWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }
    }

    companion object {
        /**
         * Extracts PDUs from an `SMS_RECEIVED` broadcast and reassembles multi-part SMS messages
         * grouped by sender address in arrival order.
         */
        fun extractAndReassembleMessages(intent: Intent): List<RawSmsInput> {
            val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }
                .getOrNull()
                ?.filterNotNull()
                .orEmpty()
            if (parts.isEmpty()) return emptyList()

            val grouped = LinkedHashMap<String, MutableList<android.telephony.SmsMessage>>()
            for (part in parts) {
                val sender = part.displayOriginatingAddress ?: part.originatingAddress ?: ""
                grouped.getOrPut(sender) { mutableListOf() }.add(part)
            }

            return grouped.mapNotNull { (sender, segments) ->
                val fullBody = segments.joinToString(separator = "") { it.displayMessageBody ?: it.messageBody.orEmpty() }
                if (fullBody.isBlank()) return@mapNotNull null
                val timestamp = segments.minOfOrNull { it.timestampMillis }
                    ?.takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                RawSmsInput(
                    senderAddress = sender,
                    body = fullBody,
                    receivedAtEpochMs = timestamp,
                )
            }
        }
    }
}
