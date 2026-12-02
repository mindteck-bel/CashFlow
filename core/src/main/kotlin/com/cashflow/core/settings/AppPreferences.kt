package com.cashflow.core.settings

import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationSourceCategory
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

data class AppearancePreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = false,
)

enum class SmartAssistantMode(
    val title: String,
    val description: String,
) {
    SMART_NOTIFICATION(
        title = "Smart Notification",
        description = "Actionable heads-up alerts with quick category buttons when unlocked.",
    ),
    NOTIFICATION_ONLY(
        title = "Notification Only",
        description = "Standard alert that opens the in-app clarification sheet when tapped.",
    ),
    SILENT_REVIEW(
        title = "Silent Review",
        description = "No alerts. Review uncategorized transactions quietly in Pending Clarifications.",
    ),
}

data class NotificationPreferencesState(
    val smartAssistantMode: SmartAssistantMode = SmartAssistantMode.SMART_NOTIFICATION,
    val newTransactionAlerts: Boolean = true,
    val pendingClarificationAlerts: Boolean = true,
    val upcomingSubscriptionAlerts: Boolean = true,
    val emiReminderAlerts: Boolean = true,
    val budgetWarningAlerts: Boolean = true,
    val monthlySummaryAlerts: Boolean = true,
)

/**
 * Local-only store for non-sensitive appearance & notification preferences.
 * Never persists PINs, keys, amounts, or transaction details.
 */
interface AppPreferencesStore {
    val appearance: StateFlow<AppearancePreferences>
    val notifications: StateFlow<NotificationPreferencesState>
    val notificationCapture: StateFlow<NotificationCapturePreferences>
    val contactMatchingEnabled: StateFlow<Boolean>
    /** Off by default. When false, FLAG_SECURE blocks screenshots and Recents thumbnails. */
    val allowScreenCapture: StateFlow<Boolean>

    fun setThemeMode(mode: ThemeMode)
    fun setDynamicColorEnabled(enabled: Boolean)
    fun setSmartAssistantMode(mode: SmartAssistantMode)
    fun updateNotifications(transform: (NotificationPreferencesState) -> NotificationPreferencesState)
    fun setNotificationCategoryEnabled(category: NotificationSourceCategory, enabled: Boolean)
    fun setNotificationPackageEnabled(packageName: String, enabled: Boolean)
    fun resetNotificationCaptureDefaults()
    fun setContactMatchingEnabled(enabled: Boolean)
    fun setAllowScreenCapture(enabled: Boolean)
}
