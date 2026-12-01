package com.cashflow.feature.sms.notification

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.sms.IncomingNotificationEvent
import com.cashflow.core.sms.NotificationAlertNormalizer
import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationFilterDecision
import com.cashflow.feature.sms.ingestion.IntakeDropBoxDrainCoordinator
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
        fun intakeDropBoxDrainCoordinator(): IntakeDropBoxDrainCoordinator
        fun appPreferencesStore(): AppPreferencesStore
        fun safeLogger(): SafeLogger
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isListenerConnected.value = true
    }

    override fun onListenerDisconnected() {
        _isListenerConnected.value = false
        super.onListenerDisconnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                requestRebind(ComponentName(this, CashFlowNotificationListenerService::class.java))
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val event = sbn?.let(::extractNotificationEvent) ?: return
        val appContext = applicationContext
        val entryPoint = runCatching {
            EntryPointAccessors.fromApplication(appContext, ListenerEntryPoint::class.java)
        }.getOrNull() ?: return

        val preferences = entryPoint.appPreferencesStore().notificationCapture.value
        val defaultSmsPkg = resolveDefaultSmsPackageName(appContext)
        val decision = NotificationAlertNormalizer.evaluate(
            event = event,
            selfPackageName = appContext.packageName,
            preferences = preferences,
            defaultSmsPackageName = defaultSmsPkg,
        )
        if (decision !is NotificationFilterDecision.Accepted) {
            return
        }

        serviceScope.launch {
            sealAndDispatchCandidateSuspend(
                context = appContext,
                accepted = decision,
                vaultManager = entryPoint.vaultManager(),
                vaultSessionManager = entryPoint.vaultSessionManager(),
                safeLogger = entryPoint.safeLogger(),
                onUnlockedDispatch = { ctx ->
                    val drained = runCatching {
                        entryPoint.intakeDropBoxDrainCoordinator().drainIfUnlocked(
                            triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
                        )
                    }.getOrNull()
                    if (drained == null || (drained.unsealedCount == 0 && drained.failures > 0)) {
                        enqueueExpeditedIngestion(ctx)
                    }
                },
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

    private suspend fun sealAndDispatchCandidateSuspend(
        context: Context,
        accepted: NotificationFilterDecision.Accepted,
        vaultManager: VaultManager,
        vaultSessionManager: VaultSessionManager,
        safeLogger: SafeLogger,
        onUnlockedDispatch: suspend (Context) -> Unit,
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
                onUnlockedDispatch(context)
            }
            return true
        }
        return false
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
        private fun resolveDefaultSmsPackageName(context: Context): String? {
            val fromSetting = runCatching {
                Settings.Secure.getString(context.contentResolver, "sms_default_application")
            }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            if (fromSetting != null) return fromSetting
            return runCatching {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.resolveActivity(
                        intent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                }
                resolved?.activityInfo?.packageName?.takeIf { it.isNotBlank() && it != "android" }
            }.getOrNull()
        }

        private val _isListenerConnected = MutableStateFlow(false)
        val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

        @Suppress("DEPRECATION")
        fun extractNotificationEvent(sbn: StatusBarNotification): IncomingNotificationEvent? {
            val notification = sbn.notification ?: return null
            val extras = notification.extras
            val flags = notification.flags
            val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isForegroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
            val postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()

            var title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            var bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

            // Extract MessagingStyle (EXTRA_MESSAGES) used by Google Messages & modern OEM SMS apps,
            // where EXTRA_TEXT may be truncated or show a multi-message summary while the full SMS
            // body lives inside the latest message Bundle.
            val messagingLatest = extractLatestMessagingStyleEntry(extras)
            if (messagingLatest != null) {
                if (title.isNullOrBlank() && !messagingLatest.first.isNullOrBlank()) {
                    title = messagingLatest.first
                }
                val msgBody = messagingLatest.second
                if (!msgBody.isNullOrBlank() && (bigText.isNullOrBlank() || msgBody.length > bigText.length)) {
                    bigText = msgBody
                }
            }

            // Fallback to InboxStyle (EXTRA_TEXT_LINES) when bigText is absent
            if (bigText.isNullOrBlank()) {
                val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotEmpty() } }
                val latestLine = lines?.lastOrNull()
                if (!latestLine.isNullOrBlank() && latestLine.length > (text?.length ?: 0)) {
                    bigText = latestLine
                }
            }

            return IncomingNotificationEvent(
                packageName = sbn.packageName.orEmpty(),
                postTimeEpochMs = postTime,
                title = title,
                text = text,
                bigText = bigText,
                subText = subText,
                isOngoing = isOngoing,
                isForegroundService = isForegroundService,
                isGroupSummary = isGroupSummary,
            )
        }

        @Suppress("DEPRECATION")
        private fun extractLatestMessagingStyleEntry(extras: Bundle?): Pair<String?, String?>? {
            if (extras == null) return null
            val rawMessages: Array<out Parcelable>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            } else {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            }
            if (rawMessages.isNullOrEmpty()) return null
            val latestBundle = rawMessages.lastOrNull() as? Bundle ?: return null
            val msgText = latestBundle.getCharSequence("text")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val senderName = latestBundle.getCharSequence("sender")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        latestBundle.getParcelable("sender_person", android.app.Person::class.java)
                    } else {
                        latestBundle.getParcelable("sender_person") as? android.app.Person
                    }
                    person?.name?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            if (msgText == null && senderName == null) return null
            return senderName to msgText
        }
    }
}
