package com.cashflow.core.security.preferences

import android.content.Context
import android.content.SharedPreferences
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodPreferences
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.settings.AppearancePreferences
import com.cashflow.core.settings.NotificationPreferencesState
import com.cashflow.core.settings.SmartAssistantMode
import com.cashflow.core.settings.ThemeMode
import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationSourceCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SharedPrefsAppPreferencesStore @Inject constructor(
    @ApplicationContext context: Context,
) : AppPreferencesStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val clarificationPrefs: SharedPreferences =
        context.getSharedPreferences(CLARIFICATION_PREFS_NAME, Context.MODE_PRIVATE)

    private val _appearance = MutableStateFlow(readAppearance())
    override val appearance: StateFlow<AppearancePreferences> = _appearance.asStateFlow()

    private val _notifications = MutableStateFlow(readNotifications())
    override val notifications: StateFlow<NotificationPreferencesState> = _notifications.asStateFlow()

    private val _notificationCapture = MutableStateFlow(readNotificationCapture())
    override val notificationCapture: StateFlow<NotificationCapturePreferences> = _notificationCapture.asStateFlow()

    private val _contactMatchingEnabled = MutableStateFlow(prefs.getBoolean(KEY_CONTACT_MATCHING_ENABLED, false))
    override val contactMatchingEnabled: StateFlow<Boolean> = _contactMatchingEnabled.asStateFlow()

    private val _allowScreenCapture = MutableStateFlow(prefs.getBoolean(KEY_ALLOW_SCREEN_CAPTURE, false))
    override val allowScreenCapture: StateFlow<Boolean> = _allowScreenCapture.asStateFlow()

    private val _financialPeriod = MutableStateFlow(readFinancialPeriod())
    override val financialPeriod: StateFlow<FinancialPeriodPreferences> = _financialPeriod.asStateFlow()

    override fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _appearance.value = _appearance.value.copy(themeMode = mode)
    }

    override fun setDynamicColorEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
        _appearance.value = _appearance.value.copy(dynamicColorEnabled = enabled)
    }

    override fun setSmartAssistantMode(mode: SmartAssistantMode) {
        prefs.edit().putString(KEY_SMART_MODE, mode.name).apply()
        // Keep clarification assistant SharedPreferences synchronized
        clarificationPrefs.edit().putString(KEY_CLARIFICATION_MODE, mode.name).apply()
        _notifications.value = _notifications.value.copy(smartAssistantMode = mode)
    }

    override fun updateNotifications(
        transform: (NotificationPreferencesState) -> NotificationPreferencesState,
    ) {
        val updated = transform(_notifications.value)
        prefs.edit()
            .putString(KEY_SMART_MODE, updated.smartAssistantMode.name)
            .putBoolean(KEY_NEW_TXN, updated.newTransactionAlerts)
            .putBoolean(KEY_PENDING_CLAR, updated.pendingClarificationAlerts)
            .putBoolean(KEY_UPCOMING_SUB, updated.upcomingSubscriptionAlerts)
            .putBoolean(KEY_EMI_REMINDER, updated.emiReminderAlerts)
            .putBoolean(KEY_BUDGET_WARN, updated.budgetWarningAlerts)
            .putBoolean(KEY_MONTHLY_SUMMARY, updated.monthlySummaryAlerts)
            .apply()
        clarificationPrefs.edit().putString(KEY_CLARIFICATION_MODE, updated.smartAssistantMode.name).apply()
        _notifications.value = updated
    }

    override fun setNotificationCategoryEnabled(
        category: NotificationSourceCategory,
        enabled: Boolean,
    ) {
        val current = _notificationCapture.value
        val updatedCategories = if (enabled) {
            current.enabledCategories + category
        } else {
            current.enabledCategories - category
        }
        val updated = current.copy(enabledCategories = updatedCategories)
        persistNotificationCapture(updated)
        _notificationCapture.value = updated
    }

    override fun setNotificationPackageEnabled(
        packageName: String,
        enabled: Boolean,
    ) {
        val current = _notificationCapture.value
        val updatedDisabled = if (enabled) {
            current.disabledPackages - packageName
        } else {
            current.disabledPackages + packageName
        }
        val updated = current.copy(disabledPackages = updatedDisabled)
        persistNotificationCapture(updated)
        _notificationCapture.value = updated
    }

    override fun resetNotificationCaptureDefaults() {
        val defaults = NotificationCapturePreferences()
        persistNotificationCapture(defaults)
        _notificationCapture.value = defaults
    }

    override fun setContactMatchingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONTACT_MATCHING_ENABLED, enabled).apply()
        _contactMatchingEnabled.value = enabled
    }

    override fun setAllowScreenCapture(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_SCREEN_CAPTURE, enabled).apply()
        _allowScreenCapture.value = enabled
    }

    override fun setFinancialPeriod(preferences: FinancialPeriodPreferences) {
        persistFinancialPeriod(preferences)
        _financialPeriod.value = preferences
    }

    override fun updateFinancialPeriod(transform: (FinancialPeriodPreferences) -> FinancialPeriodPreferences) {
        setFinancialPeriod(transform(_financialPeriod.value))
    }

    private fun persistFinancialPeriod(state: FinancialPeriodPreferences) {
        prefs.edit()
            .putString(KEY_PERIOD_KIND, state.kind.name)
            .putInt(KEY_SALARY_CYCLE_DAY, state.salaryCycleStartDay)
            .putString(KEY_CUSTOM_START, state.customStartIso)
            .putString(KEY_CUSTOM_END, state.customEndIso)
            .putBoolean(KEY_SNAP_WORKING_DAY, state.snapToLastWorkingDay)
            .putStringSet(
                KEY_EXCLUDED_WEEKDAYS,
                state.excludedWeekdays.map { it.toString() }.toSet(),
            )
            .putStringSet(KEY_HOLIDAYS, state.holidayIsos.toSet())
            .apply()
    }

    private fun readFinancialPeriod(): FinancialPeriodPreferences {
        val kind = runCatching {
            FinancialPeriodKind.valueOf(prefs.getString(KEY_PERIOD_KIND, null).orEmpty())
        }.getOrDefault(FinancialPeriodKind.SALARY_CYCLE)
        val day = prefs.getInt(KEY_SALARY_CYCLE_DAY, 1).coerceIn(1, 28)
        val excluded = prefs.getStringSet(KEY_EXCLUDED_WEEKDAYS, emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull()?.takeIf { d -> d in 1..7 } }
            .toSet()
        val holidays = prefs.getStringSet(KEY_HOLIDAYS, emptySet()).orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sorted()
        return FinancialPeriodPreferences(
            kind = kind,
            salaryCycleStartDay = day,
            customStartIso = prefs.getString(KEY_CUSTOM_START, null),
            customEndIso = prefs.getString(KEY_CUSTOM_END, null),
            snapToLastWorkingDay = prefs.getBoolean(KEY_SNAP_WORKING_DAY, false),
            excludedWeekdays = excluded,
            holidayIsos = holidays,
        )
    }

    private fun persistNotificationCapture(state: NotificationCapturePreferences) {
        prefs.edit()
            .putStringSet(
                KEY_CAPTURE_DISABLED_CATEGORIES,
                (NotificationSourceCategory.entries.toSet() - state.enabledCategories)
                    .map { it.name }
                    .toSet(),
            )
            .putStringSet(KEY_CAPTURE_DISABLED_PACKAGES, state.disabledPackages.toSet())
            .apply()
    }

    private fun readNotificationCapture(): NotificationCapturePreferences {
        val disabledCategoryNames = prefs.getStringSet(KEY_CAPTURE_DISABLED_CATEGORIES, emptySet()).orEmpty()
        val disabledCategories = disabledCategoryNames.mapNotNull { name ->
            runCatching { NotificationSourceCategory.valueOf(name) }.getOrNull()
        }.toSet()
        val enabledCategories = NotificationSourceCategory.entries.toSet() - disabledCategories
        val disabledPackages = prefs.getStringSet(KEY_CAPTURE_DISABLED_PACKAGES, emptySet()).orEmpty().toSet()
        return NotificationCapturePreferences(
            enabledCategories = enabledCategories,
            disabledPackages = disabledPackages,
        )
    }

    private fun readAppearance(): AppearancePreferences {
        val modeName = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        val themeMode = runCatching { ThemeMode.valueOf(modeName.orEmpty()) }.getOrDefault(ThemeMode.SYSTEM)
        val dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        return AppearancePreferences(themeMode = themeMode, dynamicColorEnabled = dynamicColor)
    }

    private fun readNotifications(): NotificationPreferencesState {
        val modeName = prefs.getString(KEY_SMART_MODE, null)
            ?: clarificationPrefs.getString(KEY_CLARIFICATION_MODE, SmartAssistantMode.SMART_NOTIFICATION.name)
        val smartMode = runCatching { SmartAssistantMode.valueOf(modeName.orEmpty()) }
            .getOrDefault(SmartAssistantMode.SMART_NOTIFICATION)
        return NotificationPreferencesState(
            smartAssistantMode = smartMode,
            newTransactionAlerts = prefs.getBoolean(KEY_NEW_TXN, true),
            pendingClarificationAlerts = prefs.getBoolean(KEY_PENDING_CLAR, true),
            upcomingSubscriptionAlerts = prefs.getBoolean(KEY_UPCOMING_SUB, true),
            emiReminderAlerts = prefs.getBoolean(KEY_EMI_REMINDER, true),
            budgetWarningAlerts = prefs.getBoolean(KEY_BUDGET_WARN, true),
            monthlySummaryAlerts = prefs.getBoolean(KEY_MONTHLY_SUMMARY, true),
        )
    }

    companion object {
        private const val PREFS_NAME = "cashflow_app_preferences"
        private const val CLARIFICATION_PREFS_NAME = "cashflow_clarification_prefs"
        private const val KEY_CLARIFICATION_MODE = "interaction_mode"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_SMART_MODE = "smart_assistant_mode"
        private const val KEY_NEW_TXN = "notif_new_txn"
        private const val KEY_PENDING_CLAR = "notif_pending_clar"
        private const val KEY_UPCOMING_SUB = "notif_upcoming_sub"
        private const val KEY_EMI_REMINDER = "notif_emi_reminder"
        private const val KEY_BUDGET_WARN = "notif_budget_warn"
        private const val KEY_MONTHLY_SUMMARY = "notif_monthly_summary"
        private const val KEY_CAPTURE_DISABLED_CATEGORIES = "notif_capture_disabled_categories"
        private const val KEY_CAPTURE_DISABLED_PACKAGES = "notif_capture_disabled_packages"
        private const val KEY_CONTACT_MATCHING_ENABLED = "privacy_contact_matching_enabled"
        private const val KEY_ALLOW_SCREEN_CAPTURE = "privacy_allow_screen_capture"
        private const val KEY_PERIOD_KIND = "financial_period_kind"
        private const val KEY_SALARY_CYCLE_DAY = "financial_salary_cycle_day"
        private const val KEY_CUSTOM_START = "financial_custom_start"
        private const val KEY_CUSTOM_END = "financial_custom_end"
        private const val KEY_SNAP_WORKING_DAY = "financial_snap_working_day"
        private const val KEY_EXCLUDED_WEEKDAYS = "financial_excluded_weekdays"
        private const val KEY_HOLIDAYS = "financial_holidays"
    }
}
