package com.cashflow.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Shared date formatting and parsing utility.
 *
 * Dates are stored canonically in ISO-8601 (`yyyy-MM-dd`) for reliable sorting,
 * Room range queries, and backups, and displayed to users in `dd/MM/yyyy` format.
 */
object CashFlowDateFormatter {

    const val DISPLAY_PATTERN = "dd/MM/yyyy"

    private val displayFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern(DISPLAY_PATTERN, Locale.ENGLISH)

    private val strictIsoFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT)

    private val acceptedInputFormatters: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("d/M/uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("d-M-uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT),
        strictIsoFormatter,
    )

    fun formatDisplay(date: LocalDate): String = date.format(displayFormatter)

    fun formatDisplay(rawDate: String): String {
        val parsed = parseLocalDate(rawDate) ?: return rawDate
        return parsed.format(displayFormatter)
    }

    fun formatRelativeOrDisplay(
        rawDate: String,
        today: LocalDate = LocalDate.now(),
    ): String {
        val parsed = parseLocalDate(rawDate) ?: return rawDate
        return when (parsed) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> parsed.format(displayFormatter)
        }
    }

    fun parseLocalDate(rawDate: String): LocalDate? {
        val cleaned = rawDate.trim()
        if (cleaned.isEmpty()) return null
        for (formatter in acceptedInputFormatters) {
            try {
                return LocalDate.parse(cleaned, formatter)
            } catch (_: DateTimeParseException) {
                // Try next accepted pattern
            }
        }
        return null
    }

    fun parseToIso(rawDate: String): String? = parseLocalDate(rawDate)?.toString()

    /**
     * Converts an ISO or `dd/MM/yyyy` date string to UTC midnight epoch millis
     * as expected by Material 3 `DatePicker`.
     */
    fun toUtcMillis(rawDate: String): Long? =
        parseLocalDate(rawDate)
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()

    /**
     * Converts Material 3 `DatePicker` UTC selection millis back to canonical `yyyy-MM-dd`.
     */
    fun utcMillisToIso(utcMillis: Long): String =
        Instant.ofEpochMilli(utcMillis)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .toString()
}
