package com.cashflow.core.logging

/**
 * Redacting logger contract. Call sites MUST NOT log PINs, passwords, SMS text,
 * transaction amounts, account numbers, or cryptographic keys; [SensitiveRedactor]
 * enforces defense-in-depth scrubbing before any log sink is invoked.
 */
interface SafeLogger {
    fun debug(tag: String, message: String)
    fun info(tag: String, message: String)
    fun warn(tag: String, message: String, errorCode: String? = null)
    fun error(tag: String, message: String, errorCode: String? = null)
}

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

fun interface LogSink {
    fun write(level: LogLevel, tag: String, sanitizedMessage: String)
}

object SensitiveRedactor {
    private val currencyAmountRegex = Regex(
        pattern = """(?i)(?:₹|rs\.?|inr|usd|\$|€|£)\s*\d[\d,]*(?:\.\d{1,4})?""",
    )
    private val keyValueSecretRegex = Regex(
        pattern = """(?i)\b(pin|password|passphrase|passcode|otp|cvv|secret|key|token|dek|kek|salt|recovery|sms|body|message)\s*[:=]\s*[^\s,;]+""",
    )
    private val upiVpaRegex = Regex(
        pattern = """\b[a-zA-Z0-9._-]{2,}@[a-zA-Z0-9]{2,}\b""",
    )
    private val longHexOrBase64Regex = Regex(
        pattern = """\b(?:[0-9a-fA-F]{16,}|[A-Za-z0-9+/]{24,}={0,2})\b""",
    )
    private val digitRunRegex = Regex(
        pattern = """\b\d{4,}\b""",
    )

    fun sanitize(input: String): String {
        if (input.isEmpty()) return input
        var output = input
        output = keyValueSecretRegex.replace(output) { "${it.groupValues[1]}=[REDACTED]" }
        output = currencyAmountRegex.replace(output, "[AMOUNT_REDACTED]")
        output = upiVpaRegex.replace(output, "[VPA_REDACTED]")
        output = longHexOrBase64Regex.replace(output, "[SECRET_REDACTED]")
        output = digitRunRegex.replace(output, "[NUM_REDACTED]")
        return output.take(MAX_LOG_LENGTH)
    }

    private const val MAX_LOG_LENGTH = 256
}

class RedactingSafeLogger(
    private val sink: LogSink,
    private val minLevel: LogLevel = LogLevel.DEBUG,
) : SafeLogger {

    override fun debug(tag: String, message: String) = emit(LogLevel.DEBUG, tag, message)

    override fun info(tag: String, message: String) = emit(LogLevel.INFO, tag, message)

    override fun warn(tag: String, message: String, errorCode: String?) {
        val full = if (errorCode != null) "$message (code=$errorCode)" else message
        emit(LogLevel.WARN, tag, full)
    }

    override fun error(tag: String, message: String, errorCode: String?) {
        val full = if (errorCode != null) "$message (code=$errorCode)" else message
        emit(LogLevel.ERROR, tag, full)
    }

    private fun emit(level: LogLevel, tag: String, rawMessage: String) {
        if (level.ordinal < minLevel.ordinal) return
        sink.write(level, tag.take(23), SensitiveRedactor.sanitize(rawMessage))
    }
}

object NoOpSafeLogger : SafeLogger {
    override fun debug(tag: String, message: String) = Unit
    override fun info(tag: String, message: String) = Unit
    override fun warn(tag: String, message: String, errorCode: String?) = Unit
    override fun error(tag: String, message: String, errorCode: String?) = Unit
}
