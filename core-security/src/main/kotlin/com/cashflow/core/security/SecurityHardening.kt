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
 *
 * @param allowScreenCapture when true, clears [WindowManager.LayoutParams.FLAG_SECURE]
 * and enables Recents screenshots. Defaults to hardened (false).
 */
object ActivitySecurityHardening {
    @JvmOverloads
    fun applyWindowSecurity(activity: Activity, allowScreenCapture: Boolean = false) {
        if (allowScreenCapture) {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(true)
            }
        } else {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(false)
            }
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

/**
 * Security event audit logger that sanitizes every `detailCode` (never storing PINs,
 * passwords, amounts, SMS bodies, or keys), persists directly into the encrypted
 * hash-chained `security_events` table via [SecurityEventSink] when the vault is open,
 * and buffers events in RAM while locked for immediate flush on unlock.
 */
@Singleton
class SecurityEventLoggerImpl @Inject constructor(
    private val wallClock: WallClock,
    private val safeLogger: SafeLogger,
) : SecurityEventLogger {

    private val lock = Any()
    private val pendingEvents = ArrayDeque<SecurityEventRecord>(MAX_BUFFERED_EVENTS)

    @Volatile
    private var persistentSink: SecurityEventSink? = null

    fun attachPersistentSink(sink: SecurityEventSink) {
        persistentSink = sink
    }

    override suspend fun log(
        eventType: SecurityEventType,
        severity: SecurityEventSeverity,
        actorContext: String,
        detailCode: String?,
    ) {
        val sanitizedDetail = detailCode?.let { sanitizeDetailCode(it) }
        val record = SecurityEventRecord(
            eventId = UUID.randomUUID().toString(),
            eventType = eventType,
            severity = severity,
            actorContext = actorContext.take(32),
            detailCode = sanitizedDetail,
            occurredAtEpochMs = wallClock.nowEpochMs(),
        )

        val persisted = persistentSink?.let { sink ->
            runCatching { sink.appendEvent(record) }.getOrDefault(false)
        } ?: false

        if (!persisted) {
            synchronized(lock) {
                if (pendingEvents.size >= MAX_BUFFERED_EVENTS) {
                    pendingEvents.removeFirst()
                }
                pendingEvents.addLast(record)
            }
        }
        safeLogger.info(TAG, "SecurityEvent type=${record.eventType} severity=${record.severity}")
    }

    override suspend fun flushToPersistentSink() {
        val sink = persistentSink ?: return
        val snapshot = synchronized(lock) { pendingEvents.toList() }
        if (snapshot.isEmpty()) return
        val flushed = runCatching { sink.flushBuffered(snapshot) }.getOrDefault(false)
        if (flushed) {
            synchronized(lock) {
                repeat(snapshot.size.coerceAtMost(pendingEvents.size)) {
                    pendingEvents.removeFirst()
                }
            }
        }
    }

    fun drainBufferedEvents(): List<SecurityEventRecord> = synchronized(lock) {
        val copy = pendingEvents.toList()
        pendingEvents.clear()
        copy
    }

    private fun sanitizeDetailCode(raw: String): String {
        val redacted = SensitiveRedactor.sanitize(raw)
        val allowed = redacted.replace(Regex("[^A-Za-z0-9_.: -]"), "_")
        return allowed.take(64)
    }

    companion object {
        private const val TAG = "SecurityAudit"
        private const val MAX_BUFFERED_EVENTS = 128
    }
}
