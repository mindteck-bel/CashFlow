package com.cashflow.core.logging

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SafeLoggerTest {

    @Test
    fun `SensitiveRedactor scrubs PINs, amounts, account numbers, UPI VPAs, and hex keys`() {
        val raw = "Failed auth pin=12345678 for ₹1,25,000.50 acct 987654321098 vpa swiggy@axisbank key=0123456789abcdef0123456789abcdef"
        val sanitized = SensitiveRedactor.sanitize(raw)

        assertThat(sanitized).doesNotContain("12345678")
        assertThat(sanitized).doesNotContain("1,25,000.50")
        assertThat(sanitized).doesNotContain("987654321098")
        assertThat(sanitized).doesNotContain("swiggy@axisbank")
        assertThat(sanitized).doesNotContain("0123456789abcdef")
        assertThat(sanitized).contains("[REDACTED]")
        assertThat(sanitized).contains("[AMOUNT_REDACTED]")
        assertThat(sanitized).contains("[VPA_REDACTED]")
    }

    @Test
    fun `RedactingSafeLogger honors minimum log level and truncates tag and payload`() {
        val captured = mutableListOf<Triple<LogLevel, String, String>>()
        val logger = RedactingSafeLogger(
            sink = { level, tag, msg -> captured += Triple(level, tag, msg) },
            minLevel = LogLevel.WARN,
        )

        logger.debug("CashFlowDebug", "ignored")
        logger.info("CashFlowInfo", "ignored")
        logger.warn("VeryLongAndroidLoggerTagName12345", "OTP=998877 for Rs. 450.00", errorCode = "PARSE_WARN")

        assertThat(captured).hasSize(1)
        val (level, tag, msg) = captured.single()
        assertThat(level).isEqualTo(LogLevel.WARN)
        assertThat(tag.length).isAtMost(23)
        assertThat(msg).doesNotContain("998877")
        assertThat(msg).doesNotContain("450.00")
        assertThat(msg).contains("PARSE_WARN")
    }
}
