package com.cashflow.feature.clarification.notification

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.feature.clarification.domain.ClarificationResolutionUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ValidatedClarificationAction {
    data class QuickCategorize(
        val clarificationId: String,
        val categoryId: String,
        val notificationId: Int,
    ) : ValidatedClarificationAction

    data class RemindLater(
        val clarificationId: String,
        val notificationId: Int,
    ) : ValidatedClarificationAction

    data class IgnoreTransaction(
        val clarificationId: String,
        val notificationId: Int,
    ) : ValidatedClarificationAction

    data class Rejected(val reason: String) : ValidatedClarificationAction
}

/**
 * Pure intent validation for [ClarificationActionReceiver].
 * Prevents forged actions, malformed IDs, path-traversal payloads, or invalid category IDs.
 */
object ClarificationActionIntentValidator {
    const val ACTION_QUICK_CATEGORIZE = "com.cashflow.feature.clarification.ACTION_QUICK_CATEGORIZE"
    const val ACTION_REMIND_LATER = "com.cashflow.feature.clarification.ACTION_REMIND_LATER"
    const val ACTION_IGNORE = "com.cashflow.feature.clarification.ACTION_IGNORE"

    const val EXTRA_CLARIFICATION_ID = "extra_clarification_id"
    const val EXTRA_CATEGORY_ID = "extra_category_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val SAFE_CATEGORY_ID_REGEX = Regex("^cat_[a-z0-9_]{1,48}$")

    fun validate(intent: Intent?): ValidatedClarificationAction {
        if (intent == null) return ValidatedClarificationAction.Rejected("Null intent")
        val action = intent.action ?: return ValidatedClarificationAction.Rejected("Missing action")
        val clarificationId = intent.getStringExtra(EXTRA_CLARIFICATION_ID)
            ?.takeIf { SAFE_ID_REGEX.matches(it) }
            ?: return ValidatedClarificationAction.Rejected("Invalid or missing clarificationId")
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        return when (action) {
            ACTION_QUICK_CATEGORIZE -> {
                val categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID)
                    ?.takeIf { SAFE_CATEGORY_ID_REGEX.matches(it) }
                    ?: return ValidatedClarificationAction.Rejected("Invalid or missing categoryId")
                ValidatedClarificationAction.QuickCategorize(
                    clarificationId = clarificationId,
                    categoryId = categoryId,
                    notificationId = notificationId,
                )
            }
            ACTION_REMIND_LATER -> ValidatedClarificationAction.RemindLater(
                clarificationId = clarificationId,
                notificationId = notificationId,
            )
            ACTION_IGNORE -> ValidatedClarificationAction.IgnoreTransaction(
                clarificationId = clarificationId,
                notificationId = notificationId,
            )
            else -> ValidatedClarificationAction.Rejected("Disallowed action: $action")
        }
    }
}

/**
 * Hardened non-exported BroadcastReceiver (`android:exported="false"`) handling quick actions
 * from Smart Transaction Assistant heads-up notifications.
 */
@AndroidEntryPoint
class ClarificationActionReceiver : BroadcastReceiver() {

    @Inject
    lateinit var resolutionUseCase: ClarificationResolutionUseCase

    @Inject
    lateinit var vaultSessionManager: VaultSessionManager

    @Inject
    lateinit var safeLogger: SafeLogger

    override fun onReceive(context: Context, intent: Intent?) {
        val validated = ClarificationActionIntentValidator.validate(intent)
        if (validated is ValidatedClarificationAction.Rejected) {
            if (::safeLogger.isInitialized) {
                safeLogger.warn("ClarificationAction", "Rejected action intent: ${validated.reason}")
            }
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                executeValidatedAction(
                    context = context,
                    action = validated,
                    resolutionUseCase = resolutionUseCase,
                    vaultSessionManager = vaultSessionManager,
                    safeLogger = safeLogger,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal suspend fun executeValidatedAction(
        context: Context,
        action: ValidatedClarificationAction,
        resolutionUseCase: ClarificationResolutionUseCase,
        vaultSessionManager: VaultSessionManager,
        safeLogger: SafeLogger,
    ): Boolean {
        if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
            // Never mutate encrypted DB while vault is locked; item remains safely in PendingClarifications.
            safeLogger.info("ClarificationAction", "Vault locked; keeping clarification queued")
            cancelNotificationIfPresent(context, action)
            return false
        }

        val handled = when (action) {
            is ValidatedClarificationAction.QuickCategorize -> {
                resolutionUseCase.resolveClarification(
                    clarificationId = action.clarificationId,
                    selectedCategoryId = action.categoryId,
                    rememberLocally = false,
                ).resolved
            }
            is ValidatedClarificationAction.RemindLater -> {
                resolutionUseCase.remindLater(action.clarificationId)
            }
            is ValidatedClarificationAction.IgnoreTransaction -> {
                resolutionUseCase.ignoreTransaction(action.clarificationId)
            }
            is ValidatedClarificationAction.Rejected -> false
        }

        cancelNotificationIfPresent(context, action)
        return handled
    }

    private fun cancelNotificationIfPresent(context: Context, action: ValidatedClarificationAction) {
        val notificationId = when (action) {
            is ValidatedClarificationAction.QuickCategorize -> action.notificationId
            is ValidatedClarificationAction.RemindLater -> action.notificationId
            is ValidatedClarificationAction.IgnoreTransaction -> action.notificationId
            is ValidatedClarificationAction.Rejected -> -1
        }
        if (notificationId > 0) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(notificationId)
        }
    }

    companion object {
        fun buildQuickCategorizeIntent(
            context: Context,
            clarificationId: String,
            categoryId: String,
            notificationId: Int,
        ): Intent = Intent(context, ClarificationActionReceiver::class.java).apply {
            action = ClarificationActionIntentValidator.ACTION_QUICK_CATEGORIZE
            putExtra(ClarificationActionIntentValidator.EXTRA_CLARIFICATION_ID, clarificationId)
            putExtra(ClarificationActionIntentValidator.EXTRA_CATEGORY_ID, categoryId)
            putExtra(ClarificationActionIntentValidator.EXTRA_NOTIFICATION_ID, notificationId)
        }

        fun buildRemindLaterIntent(
            context: Context,
            clarificationId: String,
            notificationId: Int,
        ): Intent = Intent(context, ClarificationActionReceiver::class.java).apply {
            action = ClarificationActionIntentValidator.ACTION_REMIND_LATER
            putExtra(ClarificationActionIntentValidator.EXTRA_CLARIFICATION_ID, clarificationId)
            putExtra(ClarificationActionIntentValidator.EXTRA_NOTIFICATION_ID, notificationId)
        }

        fun buildIgnoreIntent(
            context: Context,
            clarificationId: String,
            notificationId: Int,
        ): Intent = Intent(context, ClarificationActionReceiver::class.java).apply {
            action = ClarificationActionIntentValidator.ACTION_IGNORE
            putExtra(ClarificationActionIntentValidator.EXTRA_CLARIFICATION_ID, clarificationId)
            putExtra(ClarificationActionIntentValidator.EXTRA_NOTIFICATION_ID, notificationId)
        }
    }
}
