package com.cashflow.feature.clarification.policy

import android.content.Context
import com.cashflow.core.time.MonotonicClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Approved Phase 0 Smart Transaction Assistant interaction modes.
 * Strictly zero `SYSTEM_ALERT_WINDOW` overlays anywhere.
 */
enum class ClarificationInteractionMode(
    val displayName: String,
    val subtitle: String,
) {
    SMART_NOTIFICATION(
        displayName = "Smart Notification",
        subtitle = "Actionable heads-up alerts with quick categories and lock-screen redaction",
    ),
    NOTIFICATION_ONLY(
        displayName = "Notification Only",
        subtitle = "Standard silent alerts that open the in-app clarification sheet",
    ),
    SILENT_REVIEW(
        displayName = "Silent Review",
        subtitle = "No notifications; review uncertain transactions inside the app queue",
    ),
}

data class ClarificationAssistantSettings(
    val interactionMode: ClarificationInteractionMode = ClarificationInteractionMode.SMART_NOTIFICATION,
    val minCooldownSeconds: Long = DEFAULT_COOLDOWN_SECONDS,
    val maxBurstNotifications: Int = DEFAULT_MAX_BURST,
    val burstWindowMinutes: Long = DEFAULT_BURST_WINDOW_MINUTES,
    val defaultSnoozeMinutes: Long = DEFAULT_SNOOZE_MINUTES,
) {
    companion object {
        const val DEFAULT_COOLDOWN_SECONDS = 30L
        const val DEFAULT_MAX_BURST = 3
        const val DEFAULT_BURST_WINDOW_MINUTES = 10L
        const val DEFAULT_SNOOZE_MINUTES = 60L
    }
}

interface ClarificationSettingsStore {
    val settings: StateFlow<ClarificationAssistantSettings>
    fun setInteractionMode(mode: ClarificationInteractionMode)
    fun updateSettings(transform: (ClarificationAssistantSettings) -> ClarificationAssistantSettings)
}

@Singleton
class SharedPrefsClarificationSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
) : ClarificationSettingsStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    override val settings: StateFlow<ClarificationAssistantSettings> = _settings.asStateFlow()

    override fun setInteractionMode(mode: ClarificationInteractionMode) {
        updateSettings { it.copy(interactionMode = mode) }
    }

    override fun updateSettings(transform: (ClarificationAssistantSettings) -> ClarificationAssistantSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString(KEY_MODE, next.interactionMode.name)
            .putLong(KEY_COOLDOWN_SEC, next.minCooldownSeconds)
            .putInt(KEY_MAX_BURST, next.maxBurstNotifications)
            .putLong(KEY_BURST_WINDOW_MIN, next.burstWindowMinutes)
            .putLong(KEY_SNOOZE_MIN, next.defaultSnoozeMinutes)
            .apply()
    }

    private fun load(): ClarificationAssistantSettings {
        val modeName = prefs.getString(KEY_MODE, ClarificationInteractionMode.SMART_NOTIFICATION.name)
        val mode = runCatching { ClarificationInteractionMode.valueOf(modeName.orEmpty()) }
            .getOrDefault(ClarificationInteractionMode.SMART_NOTIFICATION)
        return ClarificationAssistantSettings(
            interactionMode = mode,
            minCooldownSeconds = prefs.getLong(KEY_COOLDOWN_SEC, ClarificationAssistantSettings.DEFAULT_COOLDOWN_SECONDS),
            maxBurstNotifications = prefs.getInt(KEY_MAX_BURST, ClarificationAssistantSettings.DEFAULT_MAX_BURST),
            burstWindowMinutes = prefs.getLong(KEY_BURST_WINDOW_MIN, ClarificationAssistantSettings.DEFAULT_BURST_WINDOW_MINUTES),
            defaultSnoozeMinutes = prefs.getLong(KEY_SNOOZE_MIN, ClarificationAssistantSettings.DEFAULT_SNOOZE_MINUTES),
        )
    }

    private companion object {
        const val PREFS_NAME = "cashflow_clarification_prefs"
        const val KEY_MODE = "interaction_mode"
        const val KEY_COOLDOWN_SEC = "min_cooldown_sec"
        const val KEY_MAX_BURST = "max_burst"
        const val KEY_BURST_WINDOW_MIN = "burst_window_min"
        const val KEY_SNOOZE_MIN = "default_snooze_min"
    }
}

sealed interface RateLimitDecision {
    data object Allowed : RateLimitDecision
    data class Throttled(val reason: String) : RateLimitDecision
}

/**
 * Anti-interruption rate limiter using monotonic elapsed time so user notifications never
 * spam during rapid bursts. Throttled transactions remain safely queued in `PendingClarifications`.
 */
@Singleton
class ClarificationRateLimiter @Inject constructor(
    private val monotonicClock: MonotonicClock,
) {
    private val recentPromptTimestamps = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(settings: ClarificationAssistantSettings): RateLimitDecision {
        val now = monotonicClock.elapsedRealtimeMs()
        val windowMs = settings.burstWindowMinutes.coerceAtLeast(1L) * 60_000L
        val cooldownMs = settings.minCooldownSeconds.coerceAtLeast(0L) * 1_000L

        while (recentPromptTimestamps.isNotEmpty() && now - recentPromptTimestamps.first() > windowMs) {
            recentPromptTimestamps.removeFirst()
        }

        val lastPrompt = recentPromptTimestamps.lastOrNull()
        if (lastPrompt != null && now - lastPrompt < cooldownMs) {
            return RateLimitDecision.Throttled("Cooldown active (${settings.minCooldownSeconds}s minimum between alerts)")
        }

        if (recentPromptTimestamps.size >= settings.maxBurstNotifications.coerceAtLeast(1)) {
            return RateLimitDecision.Throttled(
                "Burst cap reached (${settings.maxBurstNotifications} alerts in ${settings.burstWindowMinutes}m)",
            )
        }

        recentPromptTimestamps.addLast(now)
        return RateLimitDecision.Allowed
    }

    @Synchronized
    fun reset() {
        recentPromptTimestamps.clear()
    }
}
