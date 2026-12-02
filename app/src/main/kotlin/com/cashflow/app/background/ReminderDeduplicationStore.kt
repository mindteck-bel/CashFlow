package com.cashflow.app.background

import android.content.Context
import android.content.SharedPreferences
import com.cashflow.core.finance.BudgetHealthStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local-only deduplication store preventing duplicate notifications across periodic
 * WorkManager retries, process restarts, and device reboots.
 * Stores opaque key hashes/identifiers and timestamps only — never amounts or merchant names.
 */
@Singleton
class ReminderDeduplicationStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun hasNotified(dedupKey: String): Boolean = prefs.contains(dedupKey)

    @Synchronized
    fun markNotified(dedupKey: String, timestampEpochMs: Long) {
        val editor = prefs.edit().putLong(dedupKey, timestampEpochMs)
        val all = prefs.all
        if (all.size >= MAX_STORED_KEYS) {
            val oldestKeys = all.entries
                .mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }
                .sortedBy { it.second }
                .take((all.size - MAX_STORED_KEYS) + PRUNE_BATCH_SIZE)
                .map { it.first }
            oldestKeys.forEach { editor.remove(it) }
        }
        editor.apply()
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "cashflow_reminder_dedup"
        private const val MAX_STORED_KEYS = 500
        private const val PRUNE_BATCH_SIZE = 50

        fun subscriptionKey(subscriptionId: String, dueDateLocal: String): String =
            "sub:$subscriptionId:$dueDateLocal"

        fun emiKey(identifier: String, dueDateLocal: String): String =
            "emi:$identifier:$dueDateLocal"

        fun obligationKey(obligationId: String, dueDateLocal: String): String =
            "obl:$obligationId:$dueDateLocal"

        fun budgetThresholdKey(
            budgetId: String,
            periodKey: String,
            status: BudgetHealthStatus,
        ): String = "budget:$budgetId:$periodKey:${status.name}"

        fun monthlySummaryKey(yearMonth: YearMonth): String =
            "monthly_summary:$yearMonth"
    }
}
