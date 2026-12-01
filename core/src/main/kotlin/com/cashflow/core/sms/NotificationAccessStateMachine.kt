package com.cashflow.core.sms

enum class NotificationAccessGuidanceState {
    ENABLED,
    NOT_ENABLED,
    RETURNED_STILL_DISABLED_RESTRICTED_SETTINGS,
    RETURNED_STILL_DISABLED_STANDARD,
    RETURNED_FROM_APP_INFO_READY_TO_ENABLE,
}

data class NotificationAccessUiState(
    val isEnabled: Boolean,
    val guidanceState: NotificationAccessGuidanceState,
    val openedNotificationSettings: Boolean = false,
    val openedAppInfoSettings: Boolean = false,
) {
    val showRestrictedSettingsCard: Boolean
        get() = !isEnabled && (
            guidanceState == NotificationAccessGuidanceState.RETURNED_STILL_DISABLED_RESTRICTED_SETTINGS ||
                guidanceState == NotificationAccessGuidanceState.RETURNED_FROM_APP_INFO_READY_TO_ENABLE
            )

    val returnedFromAppInfoStillDisabled: Boolean
        get() = !isEnabled &&
            guidanceState == NotificationAccessGuidanceState.RETURNED_FROM_APP_INFO_READY_TO_ENABLE
}

/**
 * Pure-Kotlin state machine for Android Notification Access (`NotificationListenerService`)
 * including Android 13+ (API 33+) sideloaded Restricted Settings detection and recovery.
 *
 * When a user opens `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS` on a sideloaded Android 13+
 * install, Android grays out the toggle until Restricted Settings are allowed in App Info.
 * Returning with Notification Access still disabled surfaces a clear recovery card linking
 * directly to `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`.
 */
object NotificationAccessStateReducer {

    const val ANDROID_13_API_LEVEL: Int = 33

    fun initial(isEnabled: Boolean): NotificationAccessUiState = NotificationAccessUiState(
        isEnabled = isEnabled,
        guidanceState = if (isEnabled) {
            NotificationAccessGuidanceState.ENABLED
        } else {
            NotificationAccessGuidanceState.NOT_ENABLED
        },
    )

    fun onOpenedNotificationSettings(state: NotificationAccessUiState): NotificationAccessUiState {
        if (state.isEnabled) return state
        return state.copy(
            openedNotificationSettings = true,
            openedAppInfoSettings = false,
        )
    }

    fun onOpenedAppInfoSettings(state: NotificationAccessUiState): NotificationAccessUiState {
        if (state.isEnabled) return state
        return state.copy(openedAppInfoSettings = true)
    }

    fun onLifecycleResume(
        state: NotificationAccessUiState,
        isEnabled: Boolean,
        sdkInt: Int,
    ): NotificationAccessUiState {
        if (isEnabled) {
            return NotificationAccessUiState(
                isEnabled = true,
                guidanceState = NotificationAccessGuidanceState.ENABLED,
                openedNotificationSettings = false,
                openedAppInfoSettings = false,
            )
        }

        if (state.openedAppInfoSettings) {
            return state.copy(
                isEnabled = false,
                guidanceState = NotificationAccessGuidanceState.RETURNED_FROM_APP_INFO_READY_TO_ENABLE,
                openedAppInfoSettings = false,
            )
        }

        if (state.openedNotificationSettings) {
            val nextGuidance = if (sdkInt >= ANDROID_13_API_LEVEL) {
                NotificationAccessGuidanceState.RETURNED_STILL_DISABLED_RESTRICTED_SETTINGS
            } else {
                NotificationAccessGuidanceState.RETURNED_STILL_DISABLED_STANDARD
            }
            return state.copy(
                isEnabled = false,
                guidanceState = nextGuidance,
                openedNotificationSettings = false,
            )
        }

        return state.copy(
            isEnabled = false,
            guidanceState = if (state.guidanceState == NotificationAccessGuidanceState.ENABLED) {
                NotificationAccessGuidanceState.NOT_ENABLED
            } else {
                state.guidanceState
            },
        )
    }
}
