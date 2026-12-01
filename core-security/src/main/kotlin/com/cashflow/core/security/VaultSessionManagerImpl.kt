package com.cashflow.core.security

import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.time.MonotonicClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide coordinator for the CashFlow cryptographic vault lifecycle.
 * Uses a monotonic clock for inactivity timeout enforcement so manual system
 * clock manipulation cannot extend an unlocked session.
 */
@Singleton
class VaultSessionManagerImpl @Inject constructor(
    private val monotonicClock: MonotonicClock,
    private val safeLogger: SafeLogger,
) : VaultSessionManager, VaultKeyProvider {

    private val _sessionState = MutableStateFlow<VaultSessionState>(VaultSessionState.Locked)
    override val sessionState: StateFlow<VaultSessionState> = _sessionState.asStateFlow()

    private val _inactivityTimeoutSeconds = MutableStateFlow(DEFAULT_TIMEOUT_SECONDS)
    override val inactivityTimeoutSeconds: StateFlow<Long> = _inactivityTimeoutSeconds.asStateFlow()

    private var activeDbKey: ClearableSecret? = null
    private var backgroundedAtElapsedMs: Long? = null

    @Synchronized
    override fun markInitializedAndUnlock(dbPassphrase: ByteArray) {
        unlock(dbPassphrase)
    }

    @Synchronized
    override fun unlock(dbPassphrase: ByteArray) {
        activeDbKey?.wipe()
        activeDbKey = ClearableSecret(dbPassphrase)
        Arrays.fill(dbPassphrase, 0.toByte())
        val now = monotonicClock.elapsedRealtimeMs()
        backgroundedAtElapsedMs = null
        _sessionState.value = VaultSessionState.Unlocked(
            unlockedAtElapsedMs = now,
            lastActiveElapsedMs = now,
        )
        safeLogger.info(TAG, "Vault unlocked")
    }

    @Synchronized
    override fun lock(reason: String) {
        activeDbKey?.wipe()
        activeDbKey = null
        backgroundedAtElapsedMs = null
        if (_sessionState.value !is VaultSessionState.Uninitialized) {
            _sessionState.value = VaultSessionState.Locked
        }
        safeLogger.info(TAG, "Vault locked (reason=$reason)")
    }

    @Synchronized
    override fun recordUserActivity() {
        val current = _sessionState.value
        if (current is VaultSessionState.Unlocked) {
            _sessionState.value = current.copy(lastActiveElapsedMs = monotonicClock.elapsedRealtimeMs())
        }
    }

    @Synchronized
    override fun onAppBackgrounded() {
        if (_sessionState.value !is VaultSessionState.Unlocked) return
        if (_inactivityTimeoutSeconds.value <= 0L) {
            lock(reason = "BACKGROUND_IMMEDIATE")
        } else {
            backgroundedAtElapsedMs = monotonicClock.elapsedRealtimeMs()
        }
    }

    @Synchronized
    override fun onAppForegrounded() {
        val bgAt = backgroundedAtElapsedMs ?: return
        backgroundedAtElapsedMs = null
        val elapsedSeconds = (monotonicClock.elapsedRealtimeMs() - bgAt) / 1_000L
        if (elapsedSeconds >= _inactivityTimeoutSeconds.value) {
            lock(reason = "INACTIVITY_TIMEOUT")
        } else {
            recordUserActivity()
        }
    }

    override fun setInactivityTimeoutSeconds(seconds: Long) {
        _inactivityTimeoutSeconds.value = seconds.coerceIn(0L, MAX_TIMEOUT_SECONDS)
    }

    @Synchronized
    override fun copyActiveDbKeyOrNull(): ByteArray? = activeDbKey?.copyBytesOrNull()

    companion object {
        private const val TAG = "VaultSession"
        const val DEFAULT_TIMEOUT_SECONDS = 60L
        const val MAX_TIMEOUT_SECONDS = 900L
    }
}
