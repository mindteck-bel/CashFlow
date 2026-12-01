package com.cashflow.core.security.vault

import com.cashflow.core.security.crypto.KeystoreProvider
import java.nio.charset.StandardCharsets
import java.util.Base64

data class LockoutEvaluation(
    val isLockedOut: Boolean,
    val remainingSeconds: Long,
    val failedAttempts: Int,
    val tamperDetected: Boolean,
)

/**
 * Exponential brute-force lockout policy persisted across restarts and authenticated
 * with Keystore HMAC-SHA256 (`KS_STATE_MAC`) to detect tampering of `vault_header.bin`.
 *
 * Progression:
 * - Attempts 1..4: 0s extra delay (Argon2id latency applies)
 * - Attempt 5: 30s
 * - Attempt 6: 2m (120s)
 * - Attempt 7: 5m (300s)
 * - Attempt 8: 15m (900s)
 * - Attempt 9+: 30m (1800s)
 */
object BruteForceLockoutPolicy {

    fun lockoutDurationMsForAttempt(failedAttempts: Int): Long = when {
        failedAttempts <= 4 -> 0L
        failedAttempts == 5 -> 30_000L
        failedAttempts == 6 -> 120_000L
        failedAttempts == 7 -> 300_000L
        failedAttempts == 8 -> 900_000L
        else -> 1_800_000L
    }

    fun signState(state: PersistedLockoutState, keystoreProvider: KeystoreProvider): PersistedLockoutState {
        val mac = keystoreProvider.computeStateMac(
            state.canonicalPayload().toByteArray(StandardCharsets.UTF_8),
        )
        return state.copy(stateMacBase64 = Base64.getEncoder().encodeToString(mac))
    }

    fun verifyStateMac(state: PersistedLockoutState, keystoreProvider: KeystoreProvider): Boolean {
        if (state.stateMacBase64.isBlank()) return false
        val expectedMac = runCatching { Base64.getDecoder().decode(state.stateMacBase64) }
            .getOrNull() ?: return false
        return keystoreProvider.verifyStateMac(
            state.canonicalPayload().toByteArray(StandardCharsets.UTF_8),
            expectedMac,
        )
    }

    fun evaluate(
        state: PersistedLockoutState,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        keystoreProvider: KeystoreProvider,
    ): LockoutEvaluation {
        val macValid = verifyStateMac(state, keystoreProvider)
        if (!macValid) {
            // Disk tampering detected: impose protective 30-minute lockout penalty
            return LockoutEvaluation(
                isLockedOut = true,
                remainingSeconds = 1_800L,
                failedAttempts = maxOf(state.failedAttempts, 9),
                tamperDetected = true,
            )
        }

        if (state.lockoutDurationMs <= 0L) {
            return LockoutEvaluation(
                isLockedOut = false,
                remainingSeconds = 0L,
                failedAttempts = state.failedAttempts,
                tamperDetected = false,
            )
        }

        // Guard against manual wall-clock rollback: if wall clock moved backward before lastFailure,
        // enforce the full lockout duration.
        if (nowEpochMs < state.lastFailureEpochMs) {
            val fullSec = (state.lockoutDurationMs + 999L) / 1_000L
            return LockoutEvaluation(
                isLockedOut = true,
                remainingSeconds = fullSec,
                failedAttempts = state.failedAttempts,
                tamperDetected = false,
            )
        }

        val remainingFromEpochMs = (state.lockoutUntilEpochMs - nowEpochMs).coerceAtLeast(0L)
        // If elapsedRealtime is from the same boot (>= last failure elapsed), use monotonic delta too
        val remainingFromElapsedMs = if (state.lockoutUntilElapsedMs > 0L && nowElapsedMs <= state.lockoutUntilElapsedMs) {
            val delta = state.lockoutUntilElapsedMs - nowElapsedMs
            if (delta <= state.lockoutDurationMs) delta else remainingFromEpochMs
        } else {
            0L
        }

        val effectiveRemainingMs = maxOf(remainingFromEpochMs, remainingFromElapsedMs)
        val remainingSec = if (effectiveRemainingMs > 0L) (effectiveRemainingMs + 999L) / 1_000L else 0L
        return LockoutEvaluation(
            isLockedOut = remainingSec > 0L,
            remainingSeconds = remainingSec,
            failedAttempts = state.failedAttempts,
            tamperDetected = false,
        )
    }

    fun recordFailure(
        previous: PersistedLockoutState,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        keystoreProvider: KeystoreProvider,
    ): PersistedLockoutState {
        val nextAttempts = previous.failedAttempts + 1
        val durationMs = lockoutDurationMsForAttempt(nextAttempts)
        val unsigned = PersistedLockoutState(
            failedAttempts = nextAttempts,
            lockoutUntilEpochMs = if (durationMs > 0L) nowEpochMs + durationMs else 0L,
            lockoutUntilElapsedMs = if (durationMs > 0L) nowElapsedMs + durationMs else 0L,
            lastFailureEpochMs = nowEpochMs,
            lockoutDurationMs = durationMs,
        )
        return signState(unsigned, keystoreProvider)
    }

    fun reset(keystoreProvider: KeystoreProvider): PersistedLockoutState =
        signState(PersistedLockoutState(), keystoreProvider)
}
