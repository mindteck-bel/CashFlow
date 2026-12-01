package com.cashflow.core.sms

data class SmsPermissionSnapshot(
    val receiveSmsGranted: Boolean,
    val readSmsGranted: Boolean,
) {
    val fullyGranted: Boolean get() = receiveSmsGranted && readSmsGranted
    val manualOnlyMode: Boolean get() = !receiveSmsGranted && !readSmsGranted
    val partiallyGranted: Boolean get() = receiveSmsGranted != readSmsGranted
}

enum class SmsPermissionGuidanceState {
    GRANTED,
    NOT_GRANTED,
    DENIED_CAN_RETRY,
    RESTRICTED_SETTINGS_BLOCKED,
    PERMANENTLY_DENIED,
    RETURNED_FROM_SETTINGS_READY_TO_GRANT,
}

data class SmsPermissionPendingRequest(
    val launchedAtElapsedMs: Long,
    val shouldShowRationaleBefore: Boolean,
)

data class SmsPermissionUiState(
    val snapshot: SmsPermissionSnapshot = SmsPermissionSnapshot(
        receiveSmsGranted = false,
        readSmsGranted = false,
    ),
    val guidanceState: SmsPermissionGuidanceState = if (snapshot.fullyGranted) {
        SmsPermissionGuidanceState.GRANTED
    } else {
        SmsPermissionGuidanceState.NOT_GRANTED
    },
    val pendingRequest: SmsPermissionPendingRequest? = null,
    val awaitingReturnFromAppSettings: Boolean = false,
    val requestAttemptCount: Int = 0,
) {
    val isFullyGranted: Boolean
        get() = snapshot.fullyGranted

    val showRestrictedSettingsCard: Boolean
        get() = !snapshot.fullyGranted && (
            guidanceState == SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED ||
                guidanceState == SmsPermissionGuidanceState.RETURNED_FROM_SETTINGS_READY_TO_GRANT
            )

    val showPermanentlyDeniedCard: Boolean
        get() = !snapshot.fullyGranted && guidanceState == SmsPermissionGuidanceState.PERMANENTLY_DENIED

    val showAppInfoRecoveryCard: Boolean
        get() = showRestrictedSettingsCard || showPermanentlyDeniedCard

    val returnedFromSettingsStillDenied: Boolean
        get() = !snapshot.fullyGranted &&
            guidanceState == SmsPermissionGuidanceState.RETURNED_FROM_SETTINGS_READY_TO_GRANT
}

/**
 * Pure deterministic reducer tracking runtime RECEIVE_SMS / READ_SMS permission requests
 * and detecting Android 13+ (API 33+) Restricted Settings blocks on sideloaded builds.
 */
object SmsPermissionStateReducer {
    const val ANDROID_13_API_LEVEL: Int = 33
    const val DEFAULT_INSTANT_RETURN_THRESHOLD_MS: Long = 500L

    fun initial(snapshot: SmsPermissionSnapshot): SmsPermissionUiState = SmsPermissionUiState(
        snapshot = snapshot,
        guidanceState = if (snapshot.fullyGranted) {
            SmsPermissionGuidanceState.GRANTED
        } else {
            SmsPermissionGuidanceState.NOT_GRANTED
        },
    )

    fun onRequestLaunched(
        state: SmsPermissionUiState,
        nowElapsedMs: Long,
        shouldShowRationaleBefore: Boolean,
    ): SmsPermissionUiState = state.copy(
        pendingRequest = SmsPermissionPendingRequest(
            launchedAtElapsedMs = nowElapsedMs,
            shouldShowRationaleBefore = shouldShowRationaleBefore,
        ),
        awaitingReturnFromAppSettings = false,
    )

    fun onRequestResult(
        state: SmsPermissionUiState,
        snapshot: SmsPermissionSnapshot,
        shouldShowRationaleAfter: Boolean,
        nowElapsedMs: Long,
        sdkInt: Int,
        instantReturnThresholdMs: Long = DEFAULT_INSTANT_RETURN_THRESHOLD_MS,
    ): SmsPermissionUiState {
        val nextAttemptCount = state.requestAttemptCount + 1
        if (snapshot.fullyGranted) {
            return state.copy(
                snapshot = snapshot,
                guidanceState = SmsPermissionGuidanceState.GRANTED,
                pendingRequest = null,
                awaitingReturnFromAppSettings = false,
                requestAttemptCount = nextAttemptCount,
            )
        }

        val pending = state.pendingRequest
        val rationaleBefore = pending?.shouldShowRationaleBefore ?: false
        val returnedImmediately = pending != null &&
            (nowElapsedMs - pending.launchedAtElapsedMs).coerceAtLeast(0L) < instantReturnThresholdMs

        val nextGuidance = if (sdkInt >= ANDROID_13_API_LEVEL) {
            when {
                !rationaleBefore && (returnedImmediately || !shouldShowRationaleAfter) ->
                    SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED
                shouldShowRationaleAfter ->
                    SmsPermissionGuidanceState.DENIED_CAN_RETRY
                else ->
                    SmsPermissionGuidanceState.PERMANENTLY_DENIED
            }
        } else {
            if (shouldShowRationaleAfter) {
                SmsPermissionGuidanceState.DENIED_CAN_RETRY
            } else {
                SmsPermissionGuidanceState.PERMANENTLY_DENIED
            }
        }

        return state.copy(
            snapshot = snapshot,
            guidanceState = nextGuidance,
            pendingRequest = null,
            awaitingReturnFromAppSettings = false,
            requestAttemptCount = nextAttemptCount,
        )
    }

    fun onOpenedAppSettings(state: SmsPermissionUiState): SmsPermissionUiState {
        if (state.snapshot.fullyGranted) return state
        return state.copy(awaitingReturnFromAppSettings = true)
    }

    fun onLifecycleResume(
        state: SmsPermissionUiState,
        snapshot: SmsPermissionSnapshot,
    ): SmsPermissionUiState {
        if (snapshot.fullyGranted) {
            return state.copy(
                snapshot = snapshot,
                guidanceState = SmsPermissionGuidanceState.GRANTED,
                pendingRequest = null,
                awaitingReturnFromAppSettings = false,
            )
        }

        val nextGuidance = when {
            state.awaitingReturnFromAppSettings &&
                (
                    state.guidanceState == SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED ||
                        state.guidanceState == SmsPermissionGuidanceState.RETURNED_FROM_SETTINGS_READY_TO_GRANT
                    ) -> SmsPermissionGuidanceState.RETURNED_FROM_SETTINGS_READY_TO_GRANT

            state.guidanceState == SmsPermissionGuidanceState.GRANTED ->
                SmsPermissionGuidanceState.NOT_GRANTED

            else -> state.guidanceState
        }

        return state.copy(
            snapshot = snapshot,
            guidanceState = nextGuidance,
            awaitingReturnFromAppSettings = false,
        )
    }
}
