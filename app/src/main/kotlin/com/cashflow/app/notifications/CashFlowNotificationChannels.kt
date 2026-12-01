package com.cashflow.app.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cashflow.app.MainActivity
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.hardening.NotificationPrivacyHelper
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.settings.NotificationPreferencesState
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class CashFlowNotificationCategory(
    val channelId: String,
    val channelName: String,
    val channelDescription: String,
    val importance: Int,
    val deepLinkUri: String,
) {
    NEW_TRANSACTIONS(
        channelId = "cashflow_new_transactions",
        channelName = "New Transactions",
        channelDescription = "Local alerts when a new SMS financial transaction is recorded.",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
        deepLinkUri = "cashflow://transactions",
    ),
    PENDING_CLARIFICATIONS(
        channelId = "cashflow_pending_clarifications",
        channelName = "Pending Clarifications",
        channelDescription = "Smart prompts when a transaction needs category confirmation.",
        importance = NotificationManager.IMPORTANCE_HIGH,
        deepLinkUri = "cashflow://clarification",
    ),
    UPCOMING_SUBSCRIPTIONS(
        channelId = "cashflow_upcoming_subscriptions",
        channelName = "Upcoming Subscriptions",
        channelDescription = "Advance reminders before active recurring subscriptions renew.",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
        deepLinkUri = "cashflow://subscriptions",
    ),
    EMI_REMINDERS(
        channelId = "cashflow_emi_reminders",
        channelName = "EMI & Mandate Reminders",
        channelDescription = "Advance reminders for upcoming loan EMIs and recurring mandates.",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
        deepLinkUri = "cashflow://subscriptions",
    ),
    BUDGET_WARNINGS(
        channelId = "cashflow_budget_warnings",
        channelName = "Budget Warnings",
        channelDescription = "Single alert when a monthly budget approaches or exceeds its limit.",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
        deepLinkUri = "cashflow://settings",
    ),
    MONTHLY_SUMMARIES(
        channelId = "cashflow_monthly_summaries",
        channelName = "Monthly Financial Summaries",
        channelDescription = "Deterministic local monthly cash flow recap.",
        importance = NotificationManager.IMPORTANCE_LOW,
        deepLinkUri = "cashflow://settings",
    ),
}

sealed interface NotificationDispatchResult {
    data class Posted(val notificationId: Int, val redacted: Boolean) : NotificationDispatchResult
    data object DisabledByPreference : NotificationDispatchResult
    data object PermissionDenied : NotificationDispatchResult
    data object SuppressedWhileLocked : NotificationDispatchResult
}

object CashFlowNotificationChannels {

    fun ensureAllRegistered(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        CashFlowNotificationCategory.entries.forEach { category ->
            val channel = NotificationChannel(
                category.channelId,
                category.channelName,
                category.importance,
            ).apply {
                description = category.channelDescription
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(category == CashFlowNotificationCategory.PENDING_CLARIFICATIONS)
            }
            manager.createNotificationChannel(channel)
        }
    }
}

/**
 * Unified, lock-screen-safe local notification dispatcher.
 *
 * Security invariants:
 * - Every channel & notification uses `VISIBILITY_SECRET` + a redacted `publicVersion`.
 * - Never leaks amounts, merchants, banks, or account details when the vault or keyguard is locked.
 * - Gracefully returns [NotificationDispatchResult.PermissionDenied] on Android 13+ if
 *   `POST_NOTIFICATIONS` is denied, without crashing.
 * - Every [PendingIntent] is `FLAG_IMMUTABLE` targeting allowlisted internal `cashflow://` URIs.
 */
@Singleton
class CashFlowNotificationCenter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferencesStore: AppPreferencesStore,
    private val vaultSessionManager: VaultSessionManager,
) {

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isCategoryEnabled(
        category: CashFlowNotificationCategory,
        prefs: NotificationPreferencesState = appPreferencesStore.notifications.value,
    ): Boolean = when (category) {
        CashFlowNotificationCategory.NEW_TRANSACTIONS -> prefs.newTransactionAlerts
        CashFlowNotificationCategory.PENDING_CLARIFICATIONS -> prefs.pendingClarificationAlerts
        CashFlowNotificationCategory.UPCOMING_SUBSCRIPTIONS -> prefs.upcomingSubscriptionAlerts
        CashFlowNotificationCategory.EMI_REMINDERS -> prefs.emiReminderAlerts
        CashFlowNotificationCategory.BUDGET_WARNINGS -> prefs.budgetWarningAlerts
        CashFlowNotificationCategory.MONTHLY_SUMMARIES -> prefs.monthlySummaryAlerts
    }

    fun postNotification(
        category: CashFlowNotificationCategory,
        notificationId: Int,
        unlockedTitle: String,
        unlockedBody: String,
        redactedPublicText: String = DEFAULT_REDACTED_TEXT,
        allowRedactedWhenVaultLocked: Boolean = false,
    ): NotificationDispatchResult {
        if (!isCategoryEnabled(category)) {
            return NotificationDispatchResult.DisabledByPreference
        }
        if (!hasNotificationPermission()) {
            return NotificationDispatchResult.PermissionDenied
        }

        val vaultUnlocked = vaultSessionManager.sessionState.value is VaultSessionState.Unlocked
        if (!vaultUnlocked && !allowRedactedWhenVaultLocked) {
            return NotificationDispatchResult.SuppressedWhileLocked
        }

        val deviceLocked = NotificationPrivacyHelper.isDeviceKeyguardLocked(context)
        val shouldRedactContent = !vaultUnlocked || deviceLocked

        CashFlowNotificationChannels.ensureAllRegistered(context)

        val contentIntent = buildImmutableLaunchIntent(category.deepLinkUri, notificationId)
        val publicNotification = NotificationCompat.Builder(context, category.channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(PUBLIC_TITLE)
            .setContentText(redactedPublicText)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        val notification = NotificationCompat.Builder(context, category.channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (shouldRedactContent) PUBLIC_TITLE else unlockedTitle)
            .setContentText(if (shouldRedactContent) redactedPublicText else unlockedBody)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    if (shouldRedactContent) redactedPublicText else unlockedBody,
                ),
            )
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(publicNotification)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            NotificationDispatchResult.Posted(
                notificationId = notificationId,
                redacted = shouldRedactContent,
            )
        } catch (_: SecurityException) {
            NotificationDispatchResult.PermissionDenied
        }
    }

    private fun buildImmutableLaunchIntent(deepLinkUri: String, requestCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepLinkUri), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val PUBLIC_TITLE = "CashFlow"
        const val DEFAULT_REDACTED_TEXT = "Unlock CashFlow to view your private financial update."
    }
}
