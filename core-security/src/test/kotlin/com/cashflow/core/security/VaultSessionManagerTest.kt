package com.cashflow.core.security

import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.time.MonotonicClock
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VaultSessionManagerTest {

    private var elapsedMs = 1_000L
    private val fakeClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
    }

    @Test
    fun `unlock stores copy of key, zeros caller buffer, and lock wipes key from memory`() {
        val manager = VaultSessionManagerImpl(fakeClock, NoOpSafeLogger)
        assertThat(manager.sessionState.value).isEqualTo(VaultSessionState.Locked)
        assertThat(manager.copyActiveDbKeyOrNull()).isNull()

        val callerKey = ByteArray(32) { 0x5A }
        manager.unlock(callerKey)

        // Caller buffer wiped immediately
        assertThat(callerKey.all { it == 0.toByte() }).isTrue()
        assertThat(manager.sessionState.value).isInstanceOf(VaultSessionState.Unlocked::class.java)
        assertThat(manager.copyActiveDbKeyOrNull()).hasLength(32)

        manager.lock("USER_REQUEST")
        assertThat(manager.sessionState.value).isEqualTo(VaultSessionState.Locked)
        assertThat(manager.copyActiveDbKeyOrNull()).isNull()
    }

    @Test
    fun `inactivity timeout locks vault monotonically after background duration elapses`() {
        val manager = VaultSessionManagerImpl(fakeClock, NoOpSafeLogger)
        manager.setInactivityTimeoutSeconds(60L)
        manager.unlock(ByteArray(32) { 1 })

        manager.onAppBackgrounded()
        elapsedMs += 30_000L
        manager.onAppForegrounded()
        assertThat(manager.sessionState.value).isInstanceOf(VaultSessionState.Unlocked::class.java)

        manager.onAppBackgrounded()
        elapsedMs += 60_000L
        manager.onAppForegrounded()
        assertThat(manager.sessionState.value).isEqualTo(VaultSessionState.Locked)
        assertThat(manager.copyActiveDbKeyOrNull()).isNull()
    }
}
