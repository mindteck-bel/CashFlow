package com.cashflow.core.finance

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Dashboard / reporting period modes driven by user Financial Period settings.
 * Distinct from [InsightsPeriod] (monthly/quarterly/yearly analytics filters).
 */
enum class FinancialPeriodKind {
    SALARY_CYCLE,
    CALENDAR_MONTH,
    CUSTOM_RANGE,
}

/**
 * Local-only financial period configuration for the Home dashboard.
 *
 * [excludedWeekdays] uses ISO day-of-week values (1 = Monday … 7 = Sunday).
 * [holidayIsos] are optional `yyyy-MM-dd` holiday dates treated as non-working
 * when [snapToLastWorkingDay] is enabled.
 */
data class FinancialPeriodPreferences(
    val kind: FinancialPeriodKind = FinancialPeriodKind.SALARY_CYCLE,
    /** 1–28 inclusive; day-of-month the salary cycle starts. Days clamp per month length. */
    val salaryCycleStartDay: Int = 1,
    /** Inclusive ISO start for [FinancialPeriodKind.CUSTOM_RANGE]. */
    val customStartIso: String? = null,
    /** Inclusive ISO end for [FinancialPeriodKind.CUSTOM_RANGE]. */
    val customEndIso: String? = null,
    /**
     * When true, salary-cycle boundary dates that land on an excluded weekday or
     * holiday snap to the previous working day.
     */
    val snapToLastWorkingDay: Boolean = false,
    /** ISO day-of-week integers treated as non-working (1=Mon … 7=Sun). */
    val excludedWeekdays: Set<Int> = emptySet(),
    /** Optional holiday dates (`yyyy-MM-dd`). */
    val holidayIsos: List<String> = emptyList(),
) {
    init {
        require(salaryCycleStartDay in 1..28) { "salaryCycleStartDay must be in 1..28" }
        require(excludedWeekdays.all { it in 1..7 }) { "excludedWeekdays must be ISO 1..7" }
    }

    val excludedDayOfWeek: Set<DayOfWeek>
        get() = excludedWeekdays.mapNotNull { runCatching { DayOfWeek.of(it) }.getOrNull() }.toSet()

    val holidayDates: Set<LocalDate>
        get() = holidayIsos.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
}

data class ResolvedFinancialPeriod(
    val kind: FinancialPeriodKind,
    val start: LocalDate,
    val end: LocalDate,
    val previousStart: LocalDate,
    val previousEnd: LocalDate,
    val dayCount: Int,
    val offset: Int,
) {
    /** Compact range for tight toolbars: `30 Nov – 28 Dec`. */
    val compactRangeLabel: String
        get() = formatCompactRange(start, end)

    /** Longer label including day count. Prefer [compactRangeLabel] on Home. */
    val rangeLabel: String
        get() = formatRangeLabel(start, end, dayCount)

    companion object {
        private val SHORT_DAY: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        private val SHORT_DAY_YEAR: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

        fun formatCompactRange(start: LocalDate, end: LocalDate): String {
            val sameYear = start.year == end.year
            val startLabel = start.format(if (sameYear) SHORT_DAY else SHORT_DAY_YEAR)
            val endLabel = end.format(if (sameYear) SHORT_DAY else SHORT_DAY_YEAR)
            return "$startLabel – $endLabel"
        }

        fun formatRangeLabel(start: LocalDate, end: LocalDate, dayCount: Int): String {
            val daysLabel = if (dayCount == 1) "1 day" else "$dayCount days"
            return "${formatCompactRange(start, end)} · $daysLabel"
        }
    }
}

/**
 * Pure period-window resolver for the Home dashboard.
 * Never invents balances; only computes calendar windows from prefs + anchor + offset.
 */
object FinancialPeriodResolver {

    fun resolve(
        preferences: FinancialPeriodPreferences,
        anchorDate: LocalDate = LocalDate.now(),
        offset: Int = 0,
    ): ResolvedFinancialPeriod {
        return when (preferences.kind) {
            FinancialPeriodKind.CALENDAR_MONTH -> resolveCalendarMonth(anchorDate, offset)
            FinancialPeriodKind.SALARY_CYCLE -> resolveSalaryCycle(preferences, anchorDate, offset)
            FinancialPeriodKind.CUSTOM_RANGE -> resolveCustom(preferences, anchorDate, offset)
        }
    }

    fun kindLabel(kind: FinancialPeriodKind): String = when (kind) {
        FinancialPeriodKind.SALARY_CYCLE -> "Salary cycle"
        FinancialPeriodKind.CALENDAR_MONTH -> "Calendar month"
        FinancialPeriodKind.CUSTOM_RANGE -> "Custom range"
    }

    fun shortKindLabel(kind: FinancialPeriodKind): String = when (kind) {
        FinancialPeriodKind.SALARY_CYCLE -> "Salary"
        FinancialPeriodKind.CALENDAR_MONTH -> "Month"
        FinancialPeriodKind.CUSTOM_RANGE -> "Custom"
    }

    /**
     * Snaps [date] to the previous working day when it falls on an excluded weekday
     * or holiday. If [snap] is false, returns [date] unchanged.
     */
    fun adjustToLastWorkingDay(
        date: LocalDate,
        snap: Boolean,
        excluded: Set<DayOfWeek>,
        holidays: Set<LocalDate>,
    ): LocalDate {
        if (!snap) return date
        if (excluded.isEmpty() && holidays.isEmpty()) return date
        var cursor = date
        var guard = 0
        while (guard < 14 && (cursor.dayOfWeek in excluded || cursor in holidays)) {
            cursor = cursor.minusDays(1)
            guard++
        }
        return cursor
    }

    private fun resolveCalendarMonth(anchor: LocalDate, offset: Int): ResolvedFinancialPeriod {
        val ym = YearMonth.from(anchor).plusMonths(offset.toLong())
        val start = ym.atDay(1)
        val end = ym.atEndOfMonth()
        val prevYm = ym.minusMonths(1)
        return ResolvedFinancialPeriod(
            kind = FinancialPeriodKind.CALENDAR_MONTH,
            start = start,
            end = end,
            previousStart = prevYm.atDay(1),
            previousEnd = prevYm.atEndOfMonth(),
            dayCount = ChronoUnit.DAYS.between(start, end).toInt() + 1,
            offset = offset,
        )
    }

    private fun resolveSalaryCycle(
        preferences: FinancialPeriodPreferences,
        anchor: LocalDate,
        offset: Int,
    ): ResolvedFinancialPeriod {
        val cycleDay = preferences.salaryCycleStartDay
        val excluded = preferences.excludedDayOfWeek
        val holidays = preferences.holidayDates
        val snap = preferences.snapToLastWorkingDay

        val rawStart = shiftSalaryCycle(
            salaryCycleStartContaining(anchor, cycleDay),
            offset,
            cycleDay,
        )
        val start = adjustToLastWorkingDay(rawStart, snap, excluded, holidays)
        val rawNextStart = shiftSalaryCycle(rawStart, 1, cycleDay)
        val nextStart = adjustToLastWorkingDay(rawNextStart, snap, excluded, holidays)
        // Period ends the day before the next cycle start (after working-day snap).
        val end = nextStart.minusDays(1).let { candidate ->
            if (candidate.isBefore(start)) start else candidate
        }
        val rawPrevStart = shiftSalaryCycle(rawStart, -1, cycleDay)
        val prevStart = adjustToLastWorkingDay(rawPrevStart, snap, excluded, holidays)
        val prevEnd = start.minusDays(1).let { candidate ->
            if (candidate.isBefore(prevStart)) prevStart else candidate
        }
        return ResolvedFinancialPeriod(
            kind = FinancialPeriodKind.SALARY_CYCLE,
            start = start,
            end = end,
            previousStart = prevStart,
            previousEnd = prevEnd,
            dayCount = ChronoUnit.DAYS.between(start, end).toInt() + 1,
            offset = offset,
        )
    }

    private fun resolveCustom(
        preferences: FinancialPeriodPreferences,
        anchor: LocalDate,
        offset: Int,
    ): ResolvedFinancialPeriod {
        val rawStart = preferences.customStartIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val rawEnd = preferences.customEndIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val baseStart = rawStart ?: YearMonth.from(anchor).atDay(1)
        val baseEnd = rawEnd ?: YearMonth.from(anchor).atEndOfMonth()
        val (orderedStart, orderedEnd) = if (baseEnd.isBefore(baseStart)) {
            baseEnd to baseStart
        } else {
            baseStart to baseEnd
        }
        val periodLength = ChronoUnit.DAYS.between(orderedStart, orderedEnd).toInt() + 1
        val start = orderedStart.plusDays((periodLength * offset).toLong())
        val end = orderedEnd.plusDays((periodLength * offset).toLong())
        val prevEnd = start.minusDays(1)
        val prevStart = prevEnd.minusDays((periodLength - 1).toLong())
        return ResolvedFinancialPeriod(
            kind = FinancialPeriodKind.CUSTOM_RANGE,
            start = start,
            end = end,
            previousStart = prevStart,
            previousEnd = prevEnd,
            dayCount = ChronoUnit.DAYS.between(start, end).toInt() + 1,
            offset = offset,
        )
    }

    /** First day of the salary cycle that contains [anchor] (before working-day snap). */
    fun salaryCycleStartContaining(anchor: LocalDate, cycleStartDay: Int): LocalDate {
        val day = clampDay(YearMonth.from(anchor), cycleStartDay)
        val thisMonthStart = YearMonth.from(anchor).atDay(day)
        return if (!anchor.isBefore(thisMonthStart)) {
            thisMonthStart
        } else {
            val prevYm = YearMonth.from(anchor).minusMonths(1)
            prevYm.atDay(clampDay(prevYm, cycleStartDay))
        }
    }

    private fun shiftSalaryCycle(start: LocalDate, months: Int, cycleStartDay: Int): LocalDate {
        val ym = YearMonth.from(start).plusMonths(months.toLong())
        return ym.atDay(clampDay(ym, cycleStartDay))
    }

    private fun clampDay(ym: YearMonth, preferredDay: Int): Int =
        preferredDay.coerceIn(1, ym.lengthOfMonth())
}
