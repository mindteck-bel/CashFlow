package com.cashflow.core.sms

enum class ReadSmsGuidanceState {
    GRANTED,
    NOT_REQUESTED,
    DENIED_CAN_RETRY,
    BLOCKED_RESTRICTED_SETTINGS,
    PERMANENTLY_DENIED,
    RETURNED_FROM_SETTINGS_STILL_DENIED,
}

data class ReadSmsPermissionUiState(
    val isGranted: Boolean,
    val guidanceState: ReadSmsGuidanceState,
    val hasRequestedOnce: Boolean = false,
    val openedAppSettings: Boolean = false,
) {
    val showRestrictedSettingsCard: Boolean
        get() = !isGranted && (
            guidanceState == ReadSmsGuidanceState.BLOCKED_RESTRICTED_SETTINGS ||
                guidanceState == ReadSmsGuidanceState.PERMANENTLY_DENIED ||
                guidanceState == ReadSmsGuidanceState.RETURNED_FROM_SETTINGS_STILL_DENIED
            )

    val returnedFromSettingsStillDenied: Boolean
        get() = !isGranted &&
            guidanceState == ReadSmsGuidanceState.RETURNED_FROM_SETTINGS_STILL_DENIED
}

/**
 * Pure-Kotlin state machine for on-demand `android.permission.READ_SMS` requests,
 * including Android 13+ (API 33+) sideloaded Restricted Settings detection and recovery.
 */
object ReadSmsPermissionStateReducer {

    const val ANDROID_13_API_LEVEL: Int = 33
    const val IMMEDIATE_DENIAL_THRESHOLD_MS: Long = 450L

    fun initial(isGranted: Boolean): ReadSmsPermissionUiState = ReadSmsPermissionUiState(
        isGranted = isGranted,
        guidanceState = if (isGranted) {
            ReadSmsGuidanceState.GRANTED
        } else {
            ReadSmsGuidanceState.NOT_REQUESTED
        },
    )

    fun onPermissionResult(
        state: ReadSmsPermissionUiState,
        isGranted: Boolean,
        shouldShowRationale: Boolean,
        sdkInt: Int,
        elapsedSinceLaunchMs: Long = Long.MAX_VALUE,
    ): ReadSmsPermissionUiState {
        if (isGranted) {
            return ReadSmsPermissionUiState(
                isGranted = true,
                guidanceState = ReadSmsGuidanceState.GRANTED,
                hasRequestedOnce = true,
                openedAppSettings = false,
            )
        }

        val immediateSilentDenial = !shouldShowRationale &&
            (!state.hasRequestedOnce || elapsedSinceLaunchMs in 0L until IMMEDIATE_DENIAL_THRESHOLD_MS)

        val nextGuidance = when {
            shouldShowRationale -> ReadSmsGuidanceState.DENIED_CAN_RETRY
            sdkInt >= ANDROID_13_API_LEVEL && (immediateSilentDenial || !shouldShowRationale) ->
                ReadSmsGuidanceState.BLOCKED_RESTRICTED_SETTINGS
            else -> ReadSmsGuidanceState.PERMANENTLY_DENIED
        }

        return state.copy(
            isGranted = false,
            guidanceState = nextGuidance,
            hasRequestedOnce = true,
            openedAppSettings = false,
        )
    }

    fun onOpenedAppInfoSettings(state: ReadSmsPermissionUiState): ReadSmsPermissionUiState {
        if (state.isGranted) return state
        return state.copy(openedAppSettings = true)
    }

    fun onLifecycleResume(
        state: ReadSmsPermissionUiState,
        isGranted: Boolean,
    ): ReadSmsPermissionUiState {
        if (isGranted) {
            return ReadSmsPermissionUiState(
                isGranted = true,
                guidanceState = ReadSmsGuidanceState.GRANTED,
                hasRequestedOnce = state.hasRequestedOnce,
                openedAppSettings = false,
            )
        }

        if (state.openedAppSettings) {
            return state.copy(
                isGranted = false,
                guidanceState = ReadSmsGuidanceState.RETURNED_FROM_SETTINGS_STILL_DENIED,
                openedAppSettings = false,
            )
        }

        return state.copy(
            isGranted = false,
            guidanceState = if (state.guidanceState == ReadSmsGuidanceState.GRANTED) {
                ReadSmsGuidanceState.NOT_REQUESTED
            } else {
                state.guidanceState
            },
        )
    }
}
