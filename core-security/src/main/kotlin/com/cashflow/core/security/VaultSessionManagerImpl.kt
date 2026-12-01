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
 * Uses a monotonic clock for inactivity timeout and re-authentication freshness
 * so manual system clock manipulation cannot extend an unlocked session.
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
    override fun initializeFromVaultStatus(isInitialized: Boolean) {
        if (!isInitialized) {
            activeDbKey?.wipe()
            activeDbKey = null
            _sessionState.value = VaultSessionState.Uninitialized
        } else if (_sessionState.value is VaultSessionState.Uninitialized) {
            _sessionState.value = VaultSessionState.Locked
        }
    }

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
            lastReauthElapsedMs = now,
        )
        safeLogger.info(TAG, "Vault unlocked")
    }

    @Synchronized
    override fun replaceActiveDbKey(newDbPassphrase: ByteArray) {
        if (_sessionState.value !is VaultSessionState.Unlocked) {
            Arrays.fill(newDbPassphrase, 0.toByte())
            error("Cannot replace active DB key while vault is locked")
        }
        activeDbKey?.wipe()
        activeDbKey = ClearableSecret(newDbPassphrase)
        Arrays.fill(newDbPassphrase, 0.toByte())
        safeLogger.info(TAG, "Active DB key rotated in memory")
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
    override fun requestReauth(reason: String) {
        if (_sessionState.value is VaultSessionState.Unlocked) {
            _sessionState.value = VaultSessionState.ReauthRequired(reason)
        }
    }

    @Synchronized
    override fun markReauthenticated() {
        val now = monotonicClock.elapsedRealtimeMs()
        when (val current = _sessionState.value) {
            is VaultSessionState.Unlocked -> {
                _sessionState.value = current.copy(
                    lastActiveElapsedMs = now,
                    lastReauthElapsedMs = now,
                )
            }
            is VaultSessionState.ReauthRequired -> {
                if (activeDbKey?.isCleared() == false) {
                    _sessionState.value = VaultSessionState.Unlocked(
                        unlockedAtElapsedMs = now,
                        lastActiveElapsedMs = now,
                        lastReauthElapsedMs = now,
                    )
                }
            }
            else -> Unit
        }
    }

    @Synchronized
    override fun isReauthFresh(maxAgeSeconds: Long): Boolean {
        val current = _sessionState.value as? VaultSessionState.Unlocked ?: return false
        val now = monotonicClock.elapsedRealtimeMs()
        if (now < current.lastReauthElapsedMs) {
            return false
        }
        val ageMs = now - current.lastReauthElapsedMs
        return ageMs <= maxAgeSeconds * 1_000L
    }

    @Synchronized
    override fun recordUserActivity() {
        val current = _sessionState.value
        if (current is VaultSessionState.Unlocked) {
            val now = monotonicClock.elapsedRealtimeMs()
            if (now < current.lastActiveElapsedMs) {
                lock(reason = "CLOCK_ANOMALY")
                return
            }
            val timeoutSeconds = _inactivityTimeoutSeconds.value
            if (timeoutSeconds > 0L && (now - current.lastActiveElapsedMs) / 1_000L >= timeoutSeconds) {
                lock(reason = "INACTIVITY_TIMEOUT")
            } else {
                _sessionState.value = current.copy(lastActiveElapsedMs = now)
            }
        }
    }

    @Synchronized
    override fun onAppBackgrounded() {
        if (_sessionState.value !is VaultSessionState.Unlocked &&
            _sessionState.value !is VaultSessionState.ReauthRequired
        ) {
            return
        }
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
        val now = monotonicClock.elapsedRealtimeMs()
        if (now < bgAt) {
            lock(reason = "CLOCK_ANOMALY")
            return
        }
        val elapsedSeconds = (now - bgAt) / 1_000L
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
