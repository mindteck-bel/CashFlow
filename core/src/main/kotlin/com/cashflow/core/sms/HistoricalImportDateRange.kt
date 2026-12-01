package com.cashflow.core.sms

import com.cashflow.core.time.CashFlowDateFormatter
import java.time.ZoneId

enum class HistoricalImportRange(val label: String, val lookbackDays: Int?) {
    LAST_30_DAYS("Last 30 days", 30),
    LAST_90_DAYS("Last 90 days", 90),
    LAST_1_YEAR("Last 1 year", 365),
    ALL_MESSAGES("All messages", null),
    CUSTOM("Custom", null),
}

data class HistoricalImportDateBounds(
    val startEpochMs: Long? = null,
    val endEpochMs: Long? = null,
)

sealed interface HistoricalImportRangeResolution {
    data class Valid(val bounds: HistoricalImportDateBounds) : HistoricalImportRangeResolution
    data class Invalid(val message: String) : HistoricalImportRangeResolution
}

object HistoricalImportRangeResolver {

    private const val MILLIS_PER_DAY: Long = 86_400_000L

    fun resolveBounds(
        range: HistoricalImportRange,
        nowEpochMs: Long,
        customFromIso: String = "",
        customToIso: String = "",
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): HistoricalImportRangeResolution {
        return when (range) {
            HistoricalImportRange.LAST_30_DAYS,
            HistoricalImportRange.LAST_90_DAYS,
            HistoricalImportRange.LAST_1_YEAR,
            -> {
                val days = range.lookbackDays ?: 0
                val startMs = (nowEpochMs - days.toLong() * MILLIS_PER_DAY).coerceAtLeast(0L)
                HistoricalImportRangeResolution.Valid(
                    HistoricalImportDateBounds(startEpochMs = startMs, endEpochMs = null),
                )
            }

            HistoricalImportRange.ALL_MESSAGES -> {
                HistoricalImportRangeResolution.Valid(
                    HistoricalImportDateBounds(startEpochMs = null, endEpochMs = null),
                )
            }

            HistoricalImportRange.CUSTOM -> {
                val fromDate = if (customFromIso.isBlank()) {
                    null
                } else {
                    CashFlowDateFormatter.parseLocalDate(customFromIso)
                        ?: return HistoricalImportRangeResolution.Invalid("Pick a valid From date.")
                }
                val toDate = if (customToIso.isBlank()) {
                    null
                } else {
                    CashFlowDateFormatter.parseLocalDate(customToIso)
                        ?: return HistoricalImportRangeResolution.Invalid("Pick a valid To date.")
                }
                if (fromDate == null && toDate == null) {
                    return HistoricalImportRangeResolution.Invalid("Pick a From or To date.")
                }
                if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
                    return HistoricalImportRangeResolution.Invalid("From date must be on or before To date.")
                }
                val startMs = fromDate?.atStartOfDay(zoneId)?.toInstant()?.toEpochMilli()
                val endMs = toDate?.plusDays(1)?.atStartOfDay(zoneId)?.toInstant()?.toEpochMilli()?.minus(1L)
                HistoricalImportRangeResolution.Valid(
                    HistoricalImportDateBounds(startEpochMs = startMs, endEpochMs = endMs),
                )
            }
        }
    }
}
