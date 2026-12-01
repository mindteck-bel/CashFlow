package com.cashflow.feature.sms.notification

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.sms.IncomingNotificationEvent
import com.cashflow.core.sms.NotificationAlertNormalizer
import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationFilterDecision
import com.cashflow.feature.sms.ingestion.SealedSmsPayload
import com.cashflow.feature.sms.worker.SmsIngestionWorker
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Arrays

/**
 * Privacy-first, user-enabled [NotificationListenerService] that replaces `RECEIVE_SMS` / `READ_SMS`.
 *
 * Security & privacy guardrails:
 * - Zero SMS permissions, zero foreground service, zero network permissions.
 * - Immediately ignores self notifications, ongoing/foreground-service notifications, and group summaries.
 * - Inspects only curated financial & standard SMS app packages enabled locally by the user;
 *   personal chat/social apps are never inspected.
 * - Discards non-financial notifications, OTPs, payment requests, and promos in memory without
 *   persisting or logging their contents.
 * - Seals financial alert candidates into the EC P-256 `IntakeDropBoxQueue` so plaintext bodies
 *   never touch unencrypted storage or WorkManager's SQLite database.
 */
class CashFlowNotificationListenerService : NotificationListenerService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ListenerEntryPoint {
        fun vaultManager(): VaultManager
        fun vaultSessionManager(): VaultSessionManager
        fun appPreferencesStore(): AppPreferencesStore
        fun safeLogger(): SafeLogger
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val event = sbn?.let(::extractNotificationEvent) ?: return
        val appContext = applicationContext
        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(appContext, ListenerEntryPoint::class.java)
        }.getOrNull() ?: return

        val preferences = entryPoint.appPreferencesStore().notificationCapture.value
        val decision = NotificationAlertNormalizer.evaluate(
            event = event,
            selfPackageName = appContext.packageName,
            preferences = preferences,
        )
        if (decision !is NotificationFilterDecision.Accepted) {
            return
        }

        serviceScope.launch {
            sealAndDispatchCandidate(
                context = appContext,
                accepted = decision,
                vaultManager = entryPoint.vaultManager(),
                vaultSessionManager = entryPoint.vaultSessionManager(),
                safeLogger = entryPoint.safeLogger(),
            )
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    internal fun handleIncomingNotification(
        context: Context,
        event: IncomingNotificationEvent,
        vaultManager: VaultManager,
        vaultSessionManager: VaultSessionManager,
        preferences: NotificationCapturePreferences = NotificationCapturePreferences(),
        safeLogger: SafeLogger,
        enqueueWork: (Context) -> Unit = ::enqueueExpeditedIngestion,
    ): NotificationFilterDecision {
        val decision = NotificationAlertNormalizer.evaluate(
            event = event,
            selfPackageName = context.packageName,
            preferences = preferences,
        )
        if (decision is NotificationFilterDecision.Accepted) {
            sealAndDispatchCandidate(
                context = context,
                accepted = decision,
                vaultManager = vaultManager,
                vaultSessionManager = vaultSessionManager,
                safeLogger = safeLogger,
                enqueueWork = enqueueWork,
            )
        }
        return decision
    }

    private fun sealAndDispatchCandidate(
        context: Context,
        accepted: NotificationFilterDecision.Accepted,
        vaultManager: VaultManager,
        vaultSessionManager: VaultSessionManager,
        safeLogger: SafeLogger,
        enqueueWork: (Context) -> Unit = ::enqueueExpeditedIngestion,
    ): Boolean {
        if (!vaultManager.isVaultInitialized()) {
            return false
        }
        val raw = accepted.rawInput
        val payloadBytes = SealedSmsPayload.encode(
            SealedSmsPayload(
                senderAddress = raw.senderAddress,
                body = raw.body,
                receivedAtEpochMs = raw.receivedAtEpochMs,
                androidSmsId = null,
                sourceChannelName = raw.sourceChannel.name,
            ),
        )
        val sealedResult = try {
            vaultManager.sealPayloadToIntakeDropBox(
                plaintextPayload = payloadBytes,
                contextTag = SealedSmsPayload.CONTEXT_TAG,
            )
        } finally {
            Arrays.fill(payloadBytes, 0.toByte())
        }

        if (sealedResult.isSuccess) {
            val isUnlocked = vaultSessionManager.sessionState.value is VaultSessionState.Unlocked
            safeLogger.info(
                "CashFlowNotificationListener",
                "Sealed financial notification from category=${accepted.source.category.name} (vaultUnlocked=$isUnlocked)",
            )
            if (isUnlocked) {
                enqueueWork(context)
            }
            return true
        }
        return false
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
        fun extractNotificationEvent(sbn: StatusBarNotification): IncomingNotificationEvent? {
            val notification = sbn.notification ?: return null
            val extras = notification.extras
            val flags = notification.flags
            val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isForegroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
            val postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
            return IncomingNotificationEvent(
                packageName = sbn.packageName.orEmpty(),
                postTimeEpochMs = postTime,
                title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
                isOngoing = isOngoing,
                isForegroundService = isForegroundService,
                isGroupSummary = isGroupSummary,
            )
        }
    }
}
