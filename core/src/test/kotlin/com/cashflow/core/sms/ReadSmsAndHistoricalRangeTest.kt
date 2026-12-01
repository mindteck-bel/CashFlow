package com.cashflow.core.sms

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ReadSmsAndHistoricalRangeTest {

    private val zone = ZoneOffset.UTC
    private val nowEpochMs = LocalDate.of(2026, 12, 1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `historical import range resolver computes accurate bounds for presets and custom dates`() {
        val thirty = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.LAST_30_DAYS,
            nowEpochMs = nowEpochMs,
            zoneId = zone,
        ) as HistoricalImportRangeResolution.Valid
        assertThat(thirty.bounds.startEpochMs).isEqualTo(nowEpochMs - 30L * 86_400_000L)
        assertThat(thirty.bounds.endEpochMs).isNull()

        val ninety = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.LAST_90_DAYS,
            nowEpochMs = nowEpochMs,
            zoneId = zone,
        ) as HistoricalImportRangeResolution.Valid
        assertThat(ninety.bounds.startEpochMs).isEqualTo(nowEpochMs - 90L * 86_400_000L)
        assertThat(ninety.bounds.endEpochMs).isNull()

        val year = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.LAST_1_YEAR,
            nowEpochMs = nowEpochMs,
            zoneId = zone,
        ) as HistoricalImportRangeResolution.Valid
        assertThat(year.bounds.startEpochMs).isEqualTo(nowEpochMs - 365L * 86_400_000L)

        val all = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.ALL_MESSAGES,
            nowEpochMs = nowEpochMs,
            zoneId = zone,
        ) as HistoricalImportRangeResolution.Valid
        assertThat(all.bounds.startEpochMs).isNull()
        assertThat(all.bounds.endEpochMs).isNull()

        val custom = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.CUSTOM,
            nowEpochMs = nowEpochMs,
            customFromIso = "2026-10-01",
            customToIso = "2026-10-31",
            zoneId = zone,
        ) as HistoricalImportRangeResolution.Valid
        assertThat(custom.bounds.startEpochMs).isEqualTo(
            LocalDate.of(2026, 10, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
        assertThat(custom.bounds.endEpochMs).isEqualTo(
            LocalDate.of(2026, 11, 1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L,
        )
    }

    @Test
    fun `historical import range resolver rejects empty or inverted custom ranges`() {
        val empty = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.CUSTOM,
            nowEpochMs = nowEpochMs,
            customFromIso = "",
            customToIso = "",
            zoneId = zone,
        )
        assertThat(empty).isInstanceOf(HistoricalImportRangeResolution.Invalid::class.java)

        val inverted = HistoricalImportRangeResolver.resolveBounds(
            range = HistoricalImportRange.CUSTOM,
            nowEpochMs = nowEpochMs,
            customFromIso = "2026-11-15",
            customToIso = "2026-11-01",
            zoneId = zone,
        )
        assertThat(inverted).isInstanceOf(HistoricalImportRangeResolution.Invalid::class.java)
    }

    @Test
    fun `READ_SMS state machine detects Android 13+ Restricted Settings block and recovers on resume`() {
        var state = ReadSmsPermissionStateReducer.initial(isGranted = false)
        assertThat(state.guidanceState).isEqualTo(ReadSmsGuidanceState.NOT_REQUESTED)
        assertThat(state.showRestrictedSettingsCard).isFalse()

        // Android 13+ sideload immediate silent denial without dialog / rationale
        state = ReadSmsPermissionStateReducer.onPermissionResult(
            state = state,
            isGranted = false,
            shouldShowRationale = false,
            sdkInt = 35,
            elapsedSinceLaunchMs = 80L,
        )
        assertThat(state.guidanceState).isEqualTo(ReadSmsGuidanceState.BLOCKED_RESTRICTED_SETTINGS)
        assertThat(state.showRestrictedSettingsCard).isTrue()

        // User opens App Info, returns still denied -> keeps guidance visible with retry prompt
        state = ReadSmsPermissionStateReducer.onOpenedAppInfoSettings(state)
        state = ReadSmsPermissionStateReducer.onLifecycleResume(state, isGranted = false)
        assertThat(state.guidanceState).isEqualTo(ReadSmsGuidanceState.RETURNED_FROM_SETTINGS_STILL_DENIED)
        assertThat(state.showRestrictedSettingsCard).isTrue()
        assertThat(state.returnedFromSettingsStillDenied).isTrue()

        // User enables Restricted Settings and grants READ_SMS -> granted cleanly
        state = ReadSmsPermissionStateReducer.onLifecycleResume(state, isGranted = true)
        assertThat(state.isGranted).isTrue()
        assertThat(state.guidanceState).isEqualTo(ReadSmsGuidanceState.GRANTED)
        assertThat(state.showRestrictedSettingsCard).isFalse()
    }

    @Test
    fun `READ_SMS state machine distinguishes rationale retry and pre-Android-13 permanent denial`() {
        val initial = ReadSmsPermissionStateReducer.initial(isGranted = false)

        val retryable = ReadSmsPermissionStateReducer.onPermissionResult(
            state = initial,
            isGranted = false,
            shouldShowRationale = true,
            sdkInt = 34,
            elapsedSinceLaunchMs = 2_000L,
        )
        assertThat(retryable.guidanceState).isEqualTo(ReadSmsGuidanceState.DENIED_CAN_RETRY)
        assertThat(retryable.showRestrictedSettingsCard).isFalse()

        val legacyDenied = ReadSmsPermissionStateReducer.onPermissionResult(
            state = retryable,
            isGranted = false,
            shouldShowRationale = false,
            sdkInt = 31,
            elapsedSinceLaunchMs = 1_500L,
        )
        assertThat(legacyDenied.guidanceState).isEqualTo(ReadSmsGuidanceState.PERMANENTLY_DENIED)
        assertThat(legacyDenied.showRestrictedSettingsCard).isTrue()

        // External permission revocation on resume resets GRANTED cleanly
        val granted = ReadSmsPermissionStateReducer.initial(isGranted = true)
        val revoked = ReadSmsPermissionStateReducer.onLifecycleResume(granted, isGranted = false)
        assertThat(revoked.isGranted).isFalse()
        assertThat(revoked.guidanceState).isEqualTo(ReadSmsGuidanceState.NOT_REQUESTED)
    }
}
