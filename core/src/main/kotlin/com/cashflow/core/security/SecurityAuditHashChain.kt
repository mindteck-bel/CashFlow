package com.cashflow.core.security

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Pure-JVM deterministic SHA-256 hash chain for tamper-evident security audit logs.
 *
 * Each entry binds:
 * `SHA-256(prevEventHash || "|" || seqId || "|" || eventId || "|" || eventType || "|" ||
 *          severity || "|" || actorContext || "|" || occurredAtEpochMs || "|" || detailCode)`
 */
object SecurityAuditHashChain {

    const val GENESIS_HASH = "GENESIS"

    sealed interface VerificationResult {
        data class Valid(val checkedCount: Int) : VerificationResult
        data class Tampered(val brokenSeqId: Long, val reason: String) : VerificationResult
    }

    fun computeHash(
        prevEventHash: String,
        seqId: Long,
        eventId: String,
        eventType: SecurityEventType,
        severity: SecurityEventSeverity,
        actorContext: String,
        occurredAtEpochMs: Long,
        detailCode: String?,
    ): String {
        val canonical = buildString {
            append(prevEventHash)
            append('|')
            append(seqId)
            append('|')
            append(eventId)
            append('|')
            append(eventType.name)
            append('|')
            append(severity.name)
            append('|')
            append(actorContext)
            append('|')
            append(occurredAtEpochMs)
            append('|')
            append(detailCode.orEmpty())
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    fun verify(eventsAscending: List<ChainedSecurityEvent>): VerificationResult {
        var expectedPrevHash = GENESIS_HASH
        var previousSeqId = 0L
        for (event in eventsAscending) {
            if (event.seqId <= previousSeqId) {
                return VerificationResult.Tampered(
                    brokenSeqId = event.seqId,
                    reason = "Non-monotonic seqId (expected > $previousSeqId)",
                )
            }
            if (event.prevEventHash != expectedPrevHash) {
                return VerificationResult.Tampered(
                    brokenSeqId = event.seqId,
                    reason = "prevEventHash mismatch (possible deletion or reordering)",
                )
            }
            val recomputed = computeHash(
                prevEventHash = event.prevEventHash,
                seqId = event.seqId,
                eventId = event.eventId,
                eventType = event.eventType,
                severity = event.severity,
                actorContext = event.actorContext,
                occurredAtEpochMs = event.occurredAtEpochMs,
                detailCode = event.detailCode,
            )
            if (!MessageDigest.isEqual(
                    recomputed.toByteArray(StandardCharsets.UTF_8),
                    event.eventHash.toByteArray(StandardCharsets.UTF_8),
                )
            ) {
                return VerificationResult.Tampered(
                    brokenSeqId = event.seqId,
                    reason = "eventHash mismatch (row payload modified)",
                )
            }
            expectedPrevHash = event.eventHash
            previousSeqId = event.seqId
        }
        return VerificationResult.Valid(checkedCount = eventsAscending.size)
    }
}
