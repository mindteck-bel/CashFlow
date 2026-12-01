package com.cashflow.core.security

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.WindowManager
import com.cashflow.core.logging.LogLevel
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.logging.RedactingSafeLogger
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.logging.SensitiveRedactor
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Applies screen capture and Recents thumbnail hardening to sensitive Activities.
 */
object ActivitySecurityHardening {
    fun applyWindowSecurity(activity: Activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(false)
        }
    }
}

/**
 * Creates a release-safe logger. In release builds logging is completely disabled;
 * in debug builds every message passes through [SensitiveRedactor].
 */
object SensitiveLogGuard {
    fun createLogger(isDebugBuild: Boolean): SafeLogger {
        if (!isDebugBuild) return NoOpSafeLogger
        return RedactingSafeLogger(
            sink = { level, tag, sanitized ->
                when (level) {
                    LogLevel.DEBUG -> Log.d(tag, sanitized)
                    LogLevel.INFO -> Log.i(tag, sanitized)
                    LogLevel.WARN -> Log.w(tag, sanitized)
                    LogLevel.ERROR -> Log.e(tag, sanitized)
                }
            },
            minLevel = LogLevel.DEBUG,
        )
    }
}

@Singleton
class SecurityEventLoggerImpl @Inject constructor(
    private val wallClock: WallClock,
    private val safeLogger: SafeLogger,
) : SecurityEventLogger {

    private val lock = Any()
    private val pendingEvents = ArrayDeque<SecurityEventRecord>(MAX_BUFFERED_EVENTS)

    override suspend fun log(
        eventType: SecurityEventType,
        severity: SecurityEventSeverity,
        actorContext: String,
        detailCode: String?,
    ) {
        val sanitizedDetail = detailCode?.let { SensitiveRedactor.sanitize(it).take(64) }
        val record = SecurityEventRecord(
            eventId = UUID.randomUUID().toString(),
            eventType = eventType,
            severity = severity,
            actorContext = actorContext.take(32),
            detailCode = sanitizedDetail,
            occurredAtEpochMs = wallClock.nowEpochMs(),
        )
        synchronized(lock) {
            if (pendingEvents.size >= MAX_BUFFERED_EVENTS) {
                pendingEvents.removeFirst()
            }
            pendingEvents.addLast(record)
        }
        safeLogger.info(TAG, "SecurityEvent type=${record.eventType} severity=${record.severity}")
    }

    fun drainBufferedEvents(): List<SecurityEventRecord> = synchronized(lock) {
        val copy = pendingEvents.toList()
        pendingEvents.clear()
        copy
    }

    companion object {
        private const val TAG = "SecurityAudit"
        private const val MAX_BUFFERED_EVENTS = 128
    }
}
