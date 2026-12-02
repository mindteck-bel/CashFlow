package com.cashflow.core.finance

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class FinancialPeriodResolverTest {

    @Test
    fun salaryCycle_containsAnchorAndSpansToDayBeforeNextStart() {
        // Day-28 cycle containing 2 Dec: 28 Nov – 27 Dec
        val resolved = FinancialPeriodResolver.resolve(
            preferences = FinancialPeriodPreferences(
                kind = FinancialPeriodKind.SALARY_CYCLE,
                salaryCycleStartDay = 28,
            ),
            anchorDate = LocalDate.of(2026, 12, 2),
            offset = 0,
        )
        assertThat(resolved.start).isEqualTo(LocalDate.of(2026, 11, 28))
        assertThat(resolved.end).isEqualTo(LocalDate.of(2026, 12, 27))
        assertThat(resolved.dayCount).isEqualTo(30)
        assertThat(resolved.previousStart).isEqualTo(LocalDate.of(2026, 10, 28))
        assertThat(resolved.previousEnd).isEqualTo(LocalDate.of(2026, 11, 27))
    }

    @Test
    fun salaryCycle_beforeStartDay_usesPreviousMonthStart() {
        val resolved = FinancialPeriodResolver.resolve(
            preferences = FinancialPeriodPreferences(
                kind = FinancialPeriodKind.SALARY_CYCLE,
                salaryCycleStartDay = 25,
            ),
            anchorDate = LocalDate.of(2026, 12, 10),
            offset = 0,
        )
        assertThat(resolved.start).isEqualTo(LocalDate.of(2026, 11, 25))
        assertThat(resolved.end).isEqualTo(LocalDate.of(2026, 12, 24))
    }

    @Test
    fun calendarMonth_respectsOffset() {
        val resolved = FinancialPeriodResolver.resolve(
            preferences = FinancialPeriodPreferences(kind = FinancialPeriodKind.CALENDAR_MONTH),
            anchorDate = LocalDate.of(2026, 12, 15),
            offset = -1,
        )
        assertThat(resolved.start).isEqualTo(LocalDate.of(2026, 11, 1))
        assertThat(resolved.end).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(resolved.dayCount).isEqualTo(30)
    }

    @Test
    fun customRange_shiftsByLengthOnOffset() {
        val resolved = FinancialPeriodResolver.resolve(
            preferences = FinancialPeriodPreferences(
                kind = FinancialPeriodKind.CUSTOM_RANGE,
                customStartIso = "2026-12-01",
                customEndIso = "2026-12-10",
            ),
            anchorDate = LocalDate.of(2026, 12, 5),
            offset = -1,
        )
        assertThat(resolved.start).isEqualTo(LocalDate.of(2026, 11, 21))
        assertThat(resolved.end).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(resolved.dayCount).isEqualTo(10)
    }

    @Test
    fun rangeLabel_includesDayCount() {
        val label = ResolvedFinancialPeriod.formatRangeLabel(
            start = LocalDate.of(2026, 12, 31),
            end = LocalDate.of(2027, 1, 28),
            dayCount = 29,
        )
        assertThat(label).contains("31 Dec")
        assertThat(label).contains("28 Jan")
        assertThat(label).contains("29 days")
    }

    @Test
    fun compactRange_omitsDayCount() {
        val label = ResolvedFinancialPeriod.formatCompactRange(
            start = LocalDate.of(2026, 11, 30),
            end = LocalDate.of(2026, 12, 28),
        )
        assertThat(label).isEqualTo("30 Nov – 28 Dec")
    }

    @Test
    fun salaryCycle_snapsStartToLastWorkingDay() {
        // 1 Nov 2026 is Sunday → snap to Friday 30 Oct when Sat/Sun excluded.
        val resolved = FinancialPeriodResolver.resolve(
            preferences = FinancialPeriodPreferences(
                kind = FinancialPeriodKind.SALARY_CYCLE,
                salaryCycleStartDay = 1,
                snapToLastWorkingDay = true,
                excludedWeekdays = setOf(6, 7),
            ),
            anchorDate = LocalDate.of(2026, 11, 10),
            offset = 0,
        )
        assertThat(resolved.start).isEqualTo(LocalDate.of(2026, 10, 30))
    }
}
