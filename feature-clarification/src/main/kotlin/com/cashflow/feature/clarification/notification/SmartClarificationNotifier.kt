package com.cashflow.feature.clarification.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.TransactionClassificationEngine
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.money.Money
import com.cashflow.core.security.hardening.NotificationPrivacyHelper
import com.cashflow.feature.clarification.policy.ClarificationInteractionMode
import com.cashflow.feature.clarification.policy.ClarificationRateLimiter
import com.cashflow.feature.clarification.policy.ClarificationSettingsStore
import com.cashflow.feature.clarification.policy.RateLimitDecision
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class ClarificationNotificationDispatchResult(
    val posted: Boolean,
    val notificationId: Int? = null,
    val redactedForLockScreen: Boolean = false,
    val suppressedReason: String? = null,
    val notification: Notification? = null,
)

/**
 * Approved Smart Transaction Assistant notification engine:
 * - Strictly ZERO `SYSTEM_ALERT_WINDOW` overlays.
 * - Supports `SMART_NOTIFICATION` (actionable heads-up with quick actions),
 *   `NOTIFICATION_ONLY` (silent standard alert opening in-app sheet), and
 *   `SILENT_REVIEW` (badge/queue only, zero notifications).
 * - Enforces lock-screen privacy (`VISIBILITY_SECRET` + full content redaction whenever the
 *   device keyguard is locked) and `FLAG_IMMUTABLE` on every `PendingIntent`.
 * - Enforces [ClarificationRateLimiter] while preserving all throttled items in `PendingClarifications`.
 */
@Singleton
class SmartClarificationNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: ClarificationSettingsStore,
    private val rateLimiter: ClarificationRateLimiter,
    private val safeLogger: SafeLogger,
) : ClarificationNotificationDispatcher {

    override suspend fun onClarificationCreated(
        clarification: PendingClarification,
        transaction: FinancialTransaction,
        account: Account,
    ) {
        dispatchClarification(clarification, transaction, account)
    }

    fun dispatchClarification(
        clarification: PendingClarification,
        transaction: FinancialTransaction,
        account: Account,
        keyguardLockedOverride: Boolean? = null,
    ): ClarificationNotificationDispatchResult {
        val currentSettings = settingsStore.settings.value

        if (currentSettings.interactionMode == ClarificationInteractionMode.SILENT_REVIEW) {
            return ClarificationNotificationDispatchResult(
                posted = false,
                suppressedReason = "SILENT_REVIEW_MODE",
            )
        }

        when (val decision = rateLimiter.tryAcquire(currentSettings)) {
            is RateLimitDecision.Throttled -> {
                safeLogger.info("SmartClarification", "Notification throttled; kept in queue: ${decision.reason}")
                return ClarificationNotificationDispatchResult(
                    posted = false,
                    suppressedReason = decision.reason,
                )
            }
            RateLimitDecision.Allowed -> Unit
        }

        ensureChannels()

        val keyguardLocked = keyguardLockedOverride ?: NotificationPrivacyHelper.isDeviceKeyguardLocked(context)
        val notificationId = notificationIdFor(clarification.id)
        val notification = buildNotification(
            clarification = clarification,
            transaction = transaction,
            account = account,
            mode = currentSettings.interactionMode,
            keyguardLocked = keyguardLocked,
        )

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching {
            manager?.notify(notificationId, notification)
        }.onFailure { err ->
            safeLogger.warn("SmartClarification", "Could not post clarification notification: ${err.javaClass.simpleName}")
            return ClarificationNotificationDispatchResult(
                posted = false,
                suppressedReason = "NOTIFICATION_PERMISSION_OR_SYSTEM_ERROR",
            )
        }

        return ClarificationNotificationDispatchResult(
            posted = true,
            notificationId = notificationId,
            redactedForLockScreen = keyguardLocked,
            notification = notification,
        )
    }

    fun buildNotification(
        clarification: PendingClarification,
        transaction: FinancialTransaction,
        account: Account,
        mode: ClarificationInteractionMode,
        keyguardLocked: Boolean,
    ): Notification {
        val isSmartHeadsUp = mode == ClarificationInteractionMode.SMART_NOTIFICATION
        val channelId = if (isSmartHeadsUp && !keyguardLocked) {
            CHANNEL_SMART_HEADS_UP
        } else {
            CHANNEL_QUIET_REVIEW
        }

        val openSheetIntent = Intent(Intent.ACTION_VIEW).apply {
            `package` = context.packageName
            data = Uri.parse("cashflow://clarification/${clarification.id}")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = NotificationPrivacyHelper.immutableActivityPendingIntent(
            context = context,
            requestCode = notificationIdFor(clarification.id),
            intent = openSheetIntent,
        )

        val title: String
        val body: String
        if (keyguardLocked) {
            // Never leak financial amounts, bank names, masked accounts, or merchants when locked
            title = "CashFlow"
            body = "New transaction awaiting review"
        } else {
            val formattedAmount = Money(transaction.amountMinor, transaction.currency).formatDisplay()
            val verb = if (transaction.direction == TransactionDirection.DEBIT) "debited" else "credited"
            val bankLabel = account.institutionName?.takeIf { it.isNotBlank() } ?: account.name
            val maskLabel = account.maskedNumber?.takeIf { it.isNotBlank() }?.let { " ••••$it" }.orEmpty()
            title = "$formattedAmount $verb"
            body = "$bankLabel$maskLabel — What was this payment for?"
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(
                if (isSmartHeadsUp && !keyguardLocked) {
                    NotificationCompat.PRIORITY_HIGH
                } else {
                    NotificationCompat.PRIORITY_DEFAULT
                },
            )
            .setContentIntent(contentPendingIntent)

        // Enforce strict VISIBILITY_SECRET so lock screen reveals zero financial details
        NotificationPrivacyHelper.applyLockScreenPrivacy(
            builder = builder,
            context = context,
            channelId = channelId,
            smallIconRes = android.R.drawable.ic_dialog_info,
            hideCompletelyOnLockScreen = true,
        )

        // Add quick actions ONLY in SMART_NOTIFICATION mode AND ONLY while device is unlocked
        if (isSmartHeadsUp && !keyguardLocked) {
            val quickCategories = resolveTopQuickCategories(clarification.suggestedCategoryIds)
            quickCategories.forEachIndexed { index, (catId, label) ->
                val actionIntent = ClarificationActionReceiver.buildQuickCategorizeIntent(
                    context = context,
                    clarificationId = clarification.id,
                    categoryId = catId,
                    notificationId = notificationIdFor(clarification.id),
                )
                val pi = NotificationPrivacyHelper.immutableBroadcastPendingIntent(
                    context = context,
                    requestCode = notificationIdFor("${clarification.id}_cat_$index"),
                    intent = actionIntent,
                )
                builder.addAction(0, label, pi)
            }

            val remindIntent = ClarificationActionReceiver.buildRemindLaterIntent(
                context = context,
                clarificationId = clarification.id,
                notificationId = notificationIdFor(clarification.id),
            )
            val remindPi = NotificationPrivacyHelper.immutableBroadcastPendingIntent(
                context = context,
                requestCode = notificationIdFor("${clarification.id}_remind"),
                intent = remindIntent,
            )
            builder.addAction(0, "Remind Later", remindPi)
        }

        return builder.build()
    }

    fun cancelNotification(clarificationId: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.cancel(notificationIdFor(clarificationId))
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val headsUp = NotificationChannel(
            CHANNEL_SMART_HEADS_UP,
            "Smart Transaction Assistant",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Actionable transaction clarification alerts with lock-screen privacy"
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        val quiet = NotificationChannel(
            CHANNEL_QUIET_REVIEW,
            "Transaction Review Alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Quiet transaction review alerts"
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        manager.createNotificationChannel(headsUp)
        manager.createNotificationChannel(quiet)
    }

    private fun resolveTopQuickCategories(suggestedIds: List<String>): List<Pair<String, String>> {
        val defaults = listOf(
            TransactionClassificationEngine.CAT_FOOD_DINING,
            TransactionClassificationEngine.CAT_SHOPPING,
        )
        val chosen = (suggestedIds + defaults)
            .distinct()
            .filter { it in QUICK_LABELS }
            .take(2)
        return chosen.map { it to (QUICK_LABELS[it] ?: "Other") }
    }

    companion object {
        const val CHANNEL_SMART_HEADS_UP = "cashflow_smart_clarifications"
        const val CHANNEL_QUIET_REVIEW = "cashflow_quiet_clarifications"

        private val QUICK_LABELS: Map<String, String> = mapOf(
            TransactionClassificationEngine.CAT_FOOD_DINING to "Food & Dining",
            TransactionClassificationEngine.CAT_SHOPPING to "Shopping",
            TransactionClassificationEngine.CAT_TRANSPORTATION to "Transportation",
            TransactionClassificationEngine.CAT_BILLS_UTILITIES to "Bills & Utilities",
            TransactionClassificationEngine.CAT_ENTERTAINMENT to "Entertainment",
            TransactionClassificationEngine.CAT_HEALTHCARE to "Healthcare",
            TransactionClassificationEngine.CAT_PERSONAL_TRANSFER to "Personal Transfer",
            TransactionClassificationEngine.CAT_OTHER_EXPENSE to "Other",
        )

        fun notificationIdFor(key: String): Int = (key.hashCode() and 0x7FFFFFFF).coerceAtLeast(1001)
    }
}
