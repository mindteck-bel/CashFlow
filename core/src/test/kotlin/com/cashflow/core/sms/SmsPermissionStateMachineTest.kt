package com.cashflow.core.sms

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmsPermissionStateMachineTest {

    private val bothDenied = SmsPermissionSnapshot(receiveSmsGranted = false, readSmsGranted = false)
    private val bothGranted = SmsPermissionSnapshot(receiveSmsGranted = true, readSmsGranted = true)
    private val partialReceiveOnly = SmsPermissionSnapshot(receiveSmsGranted = true, readSmsGranted = false)

    @Test
    fun `initial state maps denied, partial, and granted snapshots accurately`() {
        val denied = SmsPermissionStateReducer.initial(bothDenied)
        assertThat(denied.guidanceState).isEqualTo(SmsPermissionGuidanceState.NOT_GRANTED)
        assertThat(denied.isFullyGranted).isFalse()
        assertThat(denied.snapshot.manualOnlyMode).isTrue()
        assertThat(denied.showRestrictedSettingsCard).isFalse()
        assertThat(denied.showAppInfoRecoveryCard).isFalse()

        val partial = SmsPermissionStateReducer.initial(partialReceiveOnly)
        assertThat(partial.guidanceState).isEqualTo(SmsPermissionGuidanceState.NOT_GRANTED)
        assertThat(partial.snapshot.partiallyGranted).isTrue()
        assertThat(partial.snapshot.manualOnlyMode).isFalse()
        assertThat(partial.isFullyGranted).isFalse()

        val granted = SmsPermissionStateReducer.initial(bothGranted)
        assertThat(granted.guidanceState).isEqualTo(SmsPermissionGuidanceState.GRANTED)
        assertThat(granted.isFullyGranted).isTrue()
        assertThat(granted.showAppInfoRecoveryCard).isFalse()
    }

    @Test
    fun `Android 13 plus detects restricted settings when request returns immediately without dialog`() {
        val initial = SmsPermissionStateReducer.initial(bothDenied)
        val launched = SmsPermissionStateReducer.onRequestLaunched(
            state = initial,
            nowElapsedMs = 10_000L,
            shouldShowRationaleBefore = false,
        )

        // System auto-denies in 45ms without displaying a runtime permission dialog
        val blocked = SmsPermissionStateReducer.onRequestResult(
            state = launched,
            snapshot = bothDenied,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 10_045L,
            sdkInt = 35,
        )

        assertThat(blocked.guidanceState).isEqualTo(SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED)
        assertThat(blocked.showRestrictedSettingsCard).isTrue()
        assertThat(blocked.showAppInfoRecoveryCard).isTrue()
        assertThat(blocked.requestAttemptCount).isEqualTo(1)
        assertThat(blocked.pendingRequest).isNull()
    }

    @Test
    fun `Android 13 plus detects restricted settings when denied without rationale even after user dismisses system sheet`() {
        val launched = SmsPermissionStateReducer.onRequestLaunched(
            state = SmsPermissionStateReducer.initial(bothDenied),
            nowElapsedMs = 20_000L,
            shouldShowRationaleBefore = false,
        )

        // User took 2.5s reading Android's "Restricted setting" sheet and tapping OK:
        // permissions remain denied and shouldShowRationale remains false.
        val blocked = SmsPermissionStateReducer.onRequestResult(
            state = launched,
            snapshot = bothDenied,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 22_500L,
            sdkInt = 33,
        )

        assertThat(blocked.guidanceState).isEqualTo(SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED)
        assertThat(blocked.showRestrictedSettingsCard).isTrue()
    }

    @Test
    fun `Android 13 plus distinguishes normal user decline and second decline from restricted settings`() {
        // 1st decline after normal dialog -> rationale becomes true -> DENIED_CAN_RETRY
        val firstLaunch = SmsPermissionStateReducer.onRequestLaunched(
            state = SmsPermissionStateReducer.initial(bothDenied),
            nowElapsedMs = 1_000L,
            shouldShowRationaleBefore = false,
        )
        val firstDecline = SmsPermissionStateReducer.onRequestResult(
            state = firstLaunch,
            snapshot = bothDenied,
            shouldShowRationaleAfter = true,
            nowElapsedMs = 2_800L,
            sdkInt = 35,
        )
        assertThat(firstDecline.guidanceState).isEqualTo(SmsPermissionGuidanceState.DENIED_CAN_RETRY)
        assertThat(firstDecline.showRestrictedSettingsCard).isFalse()
        assertThat(firstDecline.showAppInfoRecoveryCard).isFalse()

        // 2nd decline ("Don't ask again") -> rationale transitions true -> false -> PERMANENTLY_DENIED
        val secondLaunch = SmsPermissionStateReducer.onRequestLaunched(
            state = firstDecline,
            nowElapsedMs = 5_000L,
            shouldShowRationaleBefore = true,
        )
        val secondDecline = SmsPermissionStateReducer.onRequestResult(
            state = secondLaunch,
            snapshot = bothDenied,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 6_400L,
            sdkInt = 35,
        )
        assertThat(secondDecline.guidanceState).isEqualTo(SmsPermissionGuidanceState.PERMANENTLY_DENIED)
        assertThat(secondDecline.showRestrictedSettingsCard).isFalse()
        assertThat(secondDecline.showPermanentlyDeniedCard).isTrue()
        assertThat(secondDecline.showAppInfoRecoveryCard).isTrue()
    }

    @Test
    fun `pre-Android 13 never reports restricted settings and falls back to retry or permanently denied`() {
        val launched = SmsPermissionStateReducer.onRequestLaunched(
            state = SmsPermissionStateReducer.initial(bothDenied),
            nowElapsedMs = 1_000L,
            shouldShowRationaleBefore = false,
        )

        val deniedNoRationale = SmsPermissionStateReducer.onRequestResult(
            state = launched,
            snapshot = bothDenied,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 1_020L,
            sdkInt = 32,
        )
        assertThat(deniedNoRationale.guidanceState).isEqualTo(SmsPermissionGuidanceState.PERMANENTLY_DENIED)
        assertThat(deniedNoRationale.showRestrictedSettingsCard).isFalse()
        assertThat(deniedNoRationale.showPermanentlyDeniedCard).isTrue()

        val deniedWithRationale = SmsPermissionStateReducer.onRequestResult(
            state = launched,
            snapshot = bothDenied,
            shouldShowRationaleAfter = true,
            nowElapsedMs = 2_000L,
            sdkInt = 32,
        )
        assertThat(deniedWithRationale.guidanceState).isEqualTo(SmsPermissionGuidanceState.DENIED_CAN_RETRY)
    }

    @Test
    fun `App Info recovery flow transitions cleanly on return and subsequent grant or direct grant`() {
        val blocked = SmsPermissionStateReducer.onRequestResult(
            state = SmsPermissionStateReducer.onRequestLaunched(
                state = SmsPermissionStateReducer.initial(bothDenied),
                nowElapsedMs = 1_000L,
                shouldShowRationaleBefore = false,
            ),
            snapshot = bothDenied,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 1_030L,
            sdkInt = 34,
        )
        assertThat(blocked.guidanceState).isEqualTo(SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED)

        // User opens App Info, taps "Allow restricted settings", and returns before toggling SMS
        val openedSettings = SmsPermissionStateReducer.onOpenedAppSettings(blocked)
        assertThat(openedSettings.awaitingReturnFromAppSettings).isTrue()

        val returnedReady = SmsPermissionStateReducer.onLifecycleResume(openedSettings, bothDenied)
        assertThat(returnedReady.guidanceState)
            .isEqualTo(SmsPermissionGuidanceState.RETURNED_FROM_SETTINGS_READY_TO_GRANT)
        assertThat(returnedReady.returnedFromSettingsStillDenied).isTrue()
        assertThat(returnedReady.showRestrictedSettingsCard).isTrue()
        assertThat(returnedReady.awaitingReturnFromAppSettings).isFalse()

        // User taps Grant SMS Permissions and allows them
        val retryLaunch = SmsPermissionStateReducer.onRequestLaunched(
            state = returnedReady,
            nowElapsedMs = 20_000L,
            shouldShowRationaleBefore = false,
        )
        val granted = SmsPermissionStateReducer.onRequestResult(
            state = retryLaunch,
            snapshot = bothGranted,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 21_500L,
            sdkInt = 34,
        )
        assertThat(granted.guidanceState).isEqualTo(SmsPermissionGuidanceState.GRANTED)
        assertThat(granted.isFullyGranted).isTrue()
        assertThat(granted.showAppInfoRecoveryCard).isFalse()

        // Direct grant path: user enables SMS directly inside App Info -> Permissions -> SMS
        val directGrant = SmsPermissionStateReducer.onLifecycleResume(
            SmsPermissionStateReducer.onOpenedAppSettings(blocked),
            bothGranted,
        )
        assertThat(directGrant.guidanceState).isEqualTo(SmsPermissionGuidanceState.GRANTED)
        assertThat(directGrant.isFullyGranted).isTrue()
        assertThat(directGrant.awaitingReturnFromAppSettings).isFalse()
    }

    @Test
    fun `partial grant and external revocation on resume update state safely`() {
        val granted = SmsPermissionStateReducer.initial(bothGranted)
        assertThat(granted.guidanceState).isEqualTo(SmsPermissionGuidanceState.GRANTED)

        // User revokes READ_SMS externally in Android Settings and returns to app
        val revokedPartial = SmsPermissionStateReducer.onLifecycleResume(granted, partialReceiveOnly)
        assertThat(revokedPartial.guidanceState).isEqualTo(SmsPermissionGuidanceState.NOT_GRANTED)
        assertThat(revokedPartial.isFullyGranted).isFalse()
        assertThat(revokedPartial.snapshot.partiallyGranted).isTrue()

        // Requesting again when system blocks READ_SMS immediately surfaces restricted settings card
        val blockedPartial = SmsPermissionStateReducer.onRequestResult(
            state = SmsPermissionStateReducer.onRequestLaunched(
                state = revokedPartial,
                nowElapsedMs = 3_000L,
                shouldShowRationaleBefore = false,
            ),
            snapshot = partialReceiveOnly,
            shouldShowRationaleAfter = false,
            nowElapsedMs = 3_040L,
            sdkInt = 35,
        )
        assertThat(blockedPartial.guidanceState)
            .isEqualTo(SmsPermissionGuidanceState.RESTRICTED_SETTINGS_BLOCKED)
        assertThat(blockedPartial.showRestrictedSettingsCard).isTrue()
    }
}
