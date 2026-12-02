package com.cashflow.core.finance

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

data class FinancialPeriodPreferences(
    val kind: FinancialPeriodKind = FinancialPeriodKind.SALARY_CYCLE,
    /** 1–28 inclusive; day-of-month the salary cycle starts. Days 29–31 clamp per month. */
    val salaryCycleStartDay: Int = 1,
    /** Inclusive ISO start for [FinancialPeriodKind.CUSTOM_RANGE]. */
    val customStartIso: String? = null,
    /** Inclusive ISO end for [FinancialPeriodKind.CUSTOM_RANGE]. */
    val customEndIso: String? = null,
) {
    init {
        require(salaryCycleStartDay in 1..28) { "salaryCycleStartDay must be in 1..28" }
    }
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
    val rangeLabel: String
        get() = formatRangeLabel(start, end, dayCount)

    companion object {
        private val SHORT_DAY: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        fun formatRangeLabel(start: LocalDate, end: LocalDate, dayCount: Int): String {
            val sameYear = start.year == end.year
            val startLabel = if (sameYear) {
                start.format(SHORT_DAY)
            } else {
                start.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
            }
            val endLabel = if (sameYear) {
                end.format(SHORT_DAY)
            } else {
                end.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
            }
            val daysLabel = if (dayCount == 1) "1 day" else "$dayCount days"
            return "$startLabel – $endLabel, $daysLabel"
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
            FinancialPeriodKind.SALARY_CYCLE ->
                resolveSalaryCycle(anchorDate, offset, preferences.salaryCycleStartDay)
            FinancialPeriodKind.CUSTOM_RANGE ->
                resolveCustom(preferences, anchorDate, offset)
        }
    }

    fun kindLabel(kind: FinancialPeriodKind): String = when (kind) {
        FinancialPeriodKind.SALARY_CYCLE -> "Salary cycle"
        FinancialPeriodKind.CALENDAR_MONTH -> "Calendar month"
        FinancialPeriodKind.CUSTOM_RANGE -> "Custom range"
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
        anchor: LocalDate,
        offset: Int,
        cycleStartDay: Int,
    ): ResolvedFinancialPeriod {
        val start = shiftSalaryCycle(
            salaryCycleStartContaining(anchor, cycleStartDay),
            offset,
            cycleStartDay,
        )
        val nextStart = shiftSalaryCycle(start, 1, cycleStartDay)
        val end = nextStart.minusDays(1)
        val prevStart = shiftSalaryCycle(start, -1, cycleStartDay)
        val prevEnd = start.minusDays(1)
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

    /** First day of the salary cycle that contains [anchor]. */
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
