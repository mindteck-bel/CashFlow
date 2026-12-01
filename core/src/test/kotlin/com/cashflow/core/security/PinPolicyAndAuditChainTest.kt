package com.cashflow.core.security

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PinPolicyAndAuditChainTest {

    @Test
    fun `PinPolicy enforces min 8 chars and rejects trivial repeating or sequential PINs`() {
        assertThat(PinPolicy.validate("1234567".toCharArray()))
            .isEqualTo(PinValidationResult.Invalid(PinValidationFailure.TOO_SHORT))
        assertThat(PinPolicy.validate("00000000".toCharArray()))
            .isEqualTo(PinValidationResult.Invalid(PinValidationFailure.ALL_CHARACTERS_IDENTICAL))
        assertThat(PinPolicy.validate("12345678".toCharArray()))
            .isEqualTo(PinValidationResult.Invalid(PinValidationFailure.SIMPLE_NUMERIC_SEQUENCE))
        assertThat(PinPolicy.validate("87654321".toCharArray()))
            .isEqualTo(PinValidationResult.Invalid(PinValidationFailure.SIMPLE_NUMERIC_SEQUENCE))
        assertThat(PinPolicy.validate("        ".toCharArray()))
            .isEqualTo(PinValidationResult.Invalid(PinValidationFailure.BLANK_OR_WHITESPACE_ONLY))
        assertThat(PinPolicy.validate("a".repeat(65).toCharArray()))
            .isEqualTo(PinValidationResult.Invalid(PinValidationFailure.TOO_LONG))

        assertThat(PinPolicy.validate("48291057".toCharArray())).isEqualTo(PinValidationResult.Valid)
        assertThat(PinPolicy.validate("Correct-Horse-42!".toCharArray())).isEqualTo(PinValidationResult.Valid)
    }

    @Test
    fun `SecurityAuditHashChain verifies intact chain and detects tampering, deletion, or reordering`() {
        val e1Hash = SecurityAuditHashChain.computeHash(
            prevEventHash = SecurityAuditHashChain.GENESIS_HASH,
            seqId = 1L,
            eventId = "e1",
            eventType = SecurityEventType.RECOVERY_KEY_CREATED,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            occurredAtEpochMs = 1_000L,
            detailCode = "KV_1",
        )
        val e1 = ChainedSecurityEvent(
            seqId = 1L,
            eventId = "e1",
            eventType = SecurityEventType.RECOVERY_KEY_CREATED,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            detailCode = "KV_1",
            prevEventHash = SecurityAuditHashChain.GENESIS_HASH,
            eventHash = e1Hash,
            occurredAtEpochMs = 1_000L,
        )
        val e2Hash = SecurityAuditHashChain.computeHash(
            prevEventHash = e1Hash,
            seqId = 2L,
            eventId = "e2",
            eventType = SecurityEventType.AUTH_FAILURE_PIN,
            severity = SecurityEventSeverity.WARNING,
            actorContext = "FOREGROUND_UI",
            occurredAtEpochMs = 2_000L,
            detailCode = "ATTEMPT_1",
        )
        val e2 = ChainedSecurityEvent(
            seqId = 2L,
            eventId = "e2",
            eventType = SecurityEventType.AUTH_FAILURE_PIN,
            severity = SecurityEventSeverity.WARNING,
            actorContext = "FOREGROUND_UI",
            detailCode = "ATTEMPT_1",
            prevEventHash = e1Hash,
            eventHash = e2Hash,
            occurredAtEpochMs = 2_000L,
        )

        assertThat(SecurityAuditHashChain.verify(listOf(e1, e2)))
            .isEqualTo(SecurityAuditHashChain.VerificationResult.Valid(2))

        // Tamper with detailCode
        val modified = e2.copy(detailCode = "ATTEMPT_0")
        assertThat(SecurityAuditHashChain.verify(listOf(e1, modified)))
            .isInstanceOf(SecurityAuditHashChain.VerificationResult.Tampered::class.java)

        // Delete first row
        assertThat(SecurityAuditHashChain.verify(listOf(e2)))
            .isInstanceOf(SecurityAuditHashChain.VerificationResult.Tampered::class.java)

        // Reorder rows
        assertThat(SecurityAuditHashChain.verify(listOf(e2, e1)))
            .isInstanceOf(SecurityAuditHashChain.VerificationResult.Tampered::class.java)
    }
}
