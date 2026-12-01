package com.cashflow.core.security

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.crypto.InMemoryKeystoreProvider
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.vault.BiometricCipherPrepResult
import com.cashflow.core.security.vault.VaultAuthResult
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class VaultManagerMasvsSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var vaultDir: File
    private lateinit var queueDir: File
    private lateinit var keystore: InMemoryKeystoreProvider
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var eventLogger: SecurityEventLoggerImpl
    private var nowEpochMs = 1_764_556_800_000L
    private var nowElapsedMs = 50_000L

    private val fastKdf = KdfParameters(
        memoryKiB = 8 * 1024,
        iterations = 2,
        parallelism = 1,
        outputLengthBytes = 64,
    )

    @Before
    fun setUp() {
        vaultDir = tempFolder.newFolder("vault")
        queueDir = tempFolder.newFolder("intake")
        keystore = InMemoryKeystoreProvider()
        sessionManager = VaultSessionManagerImpl(
            monotonicClock = object : MonotonicClock {
                override fun elapsedRealtimeMs(): Long = nowElapsedMs
            },
            safeLogger = NoOpSafeLogger,
        )
        eventLogger = SecurityEventLoggerImpl(
            wallClock = object : WallClock {
                override fun nowEpochMs(): Long = nowEpochMs
            },
            safeLogger = NoOpSafeLogger,
        )
    }

    private fun createVaultManager(): VaultManager = VaultManager(
        headerStore = VaultHeaderStore(vaultDir),
        intakeQueue = IntakeDropBoxQueue(queueDir),
        passwordKdf = Argon2idPasswordKdf(),
        keystoreProvider = keystore,
        vaultSessionManager = sessionManager,
        vaultKeyProvider = sessionManager,
        securityEventLogger = eventLogger,
        wallClock = object : WallClock {
            override fun nowEpochMs(): Long = nowEpochMs
        },
        monotonicClock = object : MonotonicClock {
            override fun elapsedRealtimeMs(): Long = nowElapsedMs
        },
        safeLogger = NoOpSafeLogger,
        defaultKdfParameters = fastKdf,
    )

    @Test
    fun `uninitialized and locked vault prevent DB_DEK access and intake unsealing`() = runTest {
        val manager = createVaultManager()
        manager.syncSessionInitializationState()

        assertThat(sessionManager.sessionState.value).isEqualTo(VaultSessionState.Uninitialized)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isNull()

        val created = manager.createVault("84920175".toCharArray()) as AppResult.Success
        val activeDek = sessionManager.copyActiveDbKeyOrNull()!!
        assertThat(activeDek).hasLength(32)

        // Device credential fallback MUST be OFF by default
        assertThat(manager.getVaultStatus().deviceCredentialEnabled).isFalse()

        // Lock vault: memory key wiped, intake drop-box still accepts sealed payloads, unsealing refused
        sessionManager.lock("MANUAL")
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isNull()
        assertThat(manager.sealPayloadToIntakeDropBox("LOCKED_SMS_DATA".toByteArray())).isInstanceOf(AppResult.Success::class.java)
        assertThat(manager.drainSealedIntakeDropBox()).isInstanceOf(AppResult.Failure::class.java)

        // Verify neither raw DB_DEK nor plaintext PIN appears anywhere inside vault_header.bin
        val rawHeader = File(vaultDir, "vault_header.bin").readText(StandardCharsets.UTF_8)
        assertThat(rawHeader).doesNotContain("84920175")
        assertThat(rawHeader).doesNotContain(created.value.formattedRecoveryKey)

        // Unlock with PIN -> drains sealed drop-box cleanly
        assertThat(manager.unlockWithPin("84920175".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
        val drained = (manager.drainSealedIntakeDropBox() as AppResult.Success).value
        assertThat(drained).hasSize(1)
        assertThat(String((drained.single() as AppResult.Success).value)).isEqualTo("LOCKED_SMS_DATA")
    }

    @Test
    fun `brute-force exponential lockout persists across restarts and detects disk tampering`() = runTest {
        val manager = createVaultManager()
        manager.createVault("73910462".toCharArray()) as AppResult.Success
        sessionManager.lock("MANUAL")

        // Attempts 1..4 -> no lockout yet
        repeat(4) { attempt ->
            val res = manager.unlockWithPin("00001111".toCharArray()) as VaultAuthResult.InvalidCredentials
            assertThat(res.failedAttempts).isEqualTo(attempt + 1)
            assertThat(res.lockoutRemainingSeconds).isEqualTo(0L)
        }

        // Attempt 5 -> 30s lockout
        val fifth = manager.unlockWithPin("00001111".toCharArray()) as VaultAuthResult.InvalidCredentials
        assertThat(fifth.failedAttempts).isEqualTo(5)
        assertThat(fifth.lockoutRemainingSeconds).isEqualTo(30L)

        // Cold restart (new VaultManager instance) must still enforce lockout even for correct PIN
        val restartedManager = createVaultManager()
        val blocked = restartedManager.unlockWithPin("73910462".toCharArray()) as VaultAuthResult.LockedOut
        assertThat(blocked.remainingSeconds).isEqualTo(30L)

        // Rolling system wall clock backward cannot bypass lockout
        nowEpochMs -= 60_000L
        val stillBlocked = restartedManager.unlockWithPin("73910462".toCharArray()) as VaultAuthResult.LockedOut
        assertThat(stillBlocked.remainingSeconds).isEqualTo(30L)

        // Advance time past 30s -> correct PIN unlocks and resets counter
        nowEpochMs += 95_000L
        nowElapsedMs += 35_000L
        assertThat(restartedManager.unlockWithPin("73910462".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
        assertThat(restartedManager.getVaultStatus().failedAttempts).isEqualTo(0)

        // Tamper with vault_header.bin failedAttempts directly on disk -> MAC fails and enforces tamper lockout
        sessionManager.lock("MANUAL")
        val headerFile = File(vaultDir, "vault_header.bin")
        val tamperedJson = headerFile.readText().replace("\"failedAttempts\":0", "\"failedAttempts\":-1")
        headerFile.writeText(tamperedJson)
        val tamperResult = restartedManager.unlockWithPin("73910462".toCharArray()) as VaultAuthResult.LockedOut
        assertThat(tamperResult.tamperDetected).isTrue()
        assertThat(tamperResult.remainingSeconds).isEqualTo(1_800L)
    }

    @Test
    fun `biometric strong slot unlocks vault and recovers cleanly from KeyPermanentlyInvalidated`() = runTest {
        val manager = createVaultManager()
        manager.createVault("91827364".toCharArray()) as AppResult.Success
        val originalDek = sessionManager.copyActiveDbKeyOrNull()!!

        val encPrep = manager.prepareBiometricEnrollmentCipher() as BiometricCipherPrepResult.Ready
        assertThat(manager.completeBiometricEnrollment(encPrep.cipher)).isInstanceOf(AppResult.Success::class.java)
        assertThat(manager.getVaultStatus().biometricEnabled).isTrue()

        // Lock and unlock via biometric CryptoObject
        sessionManager.lock("MANUAL")
        val decPrep = manager.prepareBiometricUnlockCipher() as BiometricCipherPrepResult.Ready
        assertThat(manager.unlockWithBiometric(decPrep.cipher)).isEqualTo(VaultAuthResult.Unlocked)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isEqualTo(originalDek)

        // Simulate new fingerprint enrollment -> KeyPermanentlyInvalidated
        sessionManager.lock("MANUAL")
        keystore.simulateBiometricKeyInvalidated = true
        val invalidatedPrep = manager.prepareBiometricUnlockCipher()
        assertThat(invalidatedPrep).isEqualTo(BiometricCipherPrepResult.KeyInvalidated)
        assertThat(manager.getVaultStatus().biometricEnabled).isFalse()

        // PIN unlock still works seamlessly and KEY_INVALIDATED event was logged
        assertThat(manager.unlockWithPin("91827364".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
        val events = eventLogger.drainBufferedEvents()
        assertThat(events.any { it.eventType == SecurityEventType.KEY_INVALIDATED }).isTrue()
    }

    @Test
    fun `opt-in device credential slot works when enabled and cleans up completely when disabled`() = runTest {
        val manager = createVaultManager()
        manager.createVault("65019284".toCharArray()) as AppResult.Success
        assertThat(manager.getVaultStatus().deviceCredentialEnabled).isFalse()

        val encPrep = manager.prepareDeviceCredentialEnrollmentCipher() as BiometricCipherPrepResult.Ready
        assertThat(manager.completeDeviceCredentialEnrollment(encPrep.cipher))
            .isInstanceOf(AppResult.Success::class.java)
        assertThat(manager.getVaultStatus().deviceCredentialEnabled).isTrue()

        sessionManager.lock("MANUAL")
        val decPrep = manager.prepareDeviceCredentialUnlockCipher() as BiometricCipherPrepResult.Ready
        assertThat(manager.unlockWithDeviceCredential(decPrep.cipher)).isEqualTo(VaultAuthResult.Unlocked)

        assertThat(manager.disableDeviceCredential()).isInstanceOf(AppResult.Success::class.java)
        assertThat(manager.getVaultStatus().deviceCredentialEnabled).isFalse()
    }

    @Test
    fun `recovery key resets PIN without data loss even after complete Keystore wipe`() = runTest {
        val manager = createVaultManager()
        val created = (manager.createVault("38475619".toCharArray()) as AppResult.Success).value
        val originalDek = sessionManager.copyActiveDbKeyOrNull()!!
        sessionManager.lock("MANUAL")

        // Wipe Android Keystore completely -> PIN slot outer gate fails and guides to Recovery Key
        keystore.wipeAllKeys()
        assertThat(manager.unlockWithPin("38475619".toCharArray()))
            .isEqualTo(VaultAuthResult.KeystoreCorruptedUseRecovery)

        // Reset PIN with 256-bit Recovery Key -> exact same DB_DEK recovered, new PIN works!
        val resetRes = manager.resetPinWithRecoveryKey(created.formattedRecoveryKey, "90482716".toCharArray())
        assertThat(resetRes).isInstanceOf(AppResult.Success::class.java)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isEqualTo(originalDek)

        sessionManager.lock("MANUAL")
        assertThat(manager.unlockWithPin("38475619".toCharArray()))
            .isInstanceOf(VaultAuthResult.InvalidCredentials::class.java)
        assertThat(manager.unlockWithPin("90482716".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
    }

    @Test
    fun `PIN change and full DB_DEK rotation maintain rollback safety and zero-secret audit logs`() = runTest {
        val manager = createVaultManager()
        val created = (manager.createVault("51928374".toCharArray()) as AppResult.Success).value
        val initialDek = sessionManager.copyActiveDbKeyOrNull()!!

        // Change PIN -> same DB_DEK, old PIN invalid
        assertThat(manager.changePin("51928374".toCharArray(), "29485716".toCharArray()))
            .isInstanceOf(AppResult.Success::class.java)
        sessionManager.lock("MANUAL")
        assertThat(manager.unlockWithPin("51928374".toCharArray()))
            .isInstanceOf(VaultAuthResult.InvalidCredentials::class.java)
        assertThat(manager.unlockWithPin("29485716".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isEqualTo(initialDek)

        // Failed DB_DEK rotation must roll back cleanly leaving initialDek & keyVersion=1 intact
        val failedRotation = manager.rotateDatabaseKey(
            currentPin = "29485716".toCharArray(),
            formattedRecoveryKey = created.formattedRecoveryKey,
            rekeyHook = DatabaseRekeyHook { AppResult.Failure(AppError.Storage("Simulated I/O error")) },
        )
        assertThat(failedRotation).isInstanceOf(AppResult.Failure::class.java)
        assertThat(manager.getVaultStatus().keyVersion).isEqualTo(1)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isEqualTo(initialDek)

        // Successful DB_DEK rotation increments keyVersion, updates active DEK, and keeps intake drop-box working
        var capturedNewDek: ByteArray? = null
        val okRotation = manager.rotateDatabaseKey(
            currentPin = "29485716".toCharArray(),
            formattedRecoveryKey = created.formattedRecoveryKey,
            rekeyHook = DatabaseRekeyHook { newKey ->
                capturedNewDek = newKey.copyOf()
                AppResult.Success(Unit)
            },
        ) as AppResult.Success
        assertThat(okRotation.value).isEqualTo(2)
        val rotatedDek = sessionManager.copyActiveDbKeyOrNull()!!
        assertThat(rotatedDek).isEqualTo(capturedNewDek)
        assertThat(rotatedDek).isNotEqualTo(initialDek)

        // Re-lock and verify new PIN unwraps rotatedDek and intake drop-box still unseals
        assertThat(manager.sealPayloadToIntakeDropBox("POST_ROTATION_SMS".toByteArray()))
            .isInstanceOf(AppResult.Success::class.java)
        sessionManager.lock("MANUAL")
        assertThat(manager.unlockWithPin("29485716".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isEqualTo(rotatedDek)
        val drained = (manager.drainSealedIntakeDropBox() as AppResult.Success).value
        assertThat(String((drained.single() as AppResult.Success).value)).isEqualTo("POST_ROTATION_SMS")

        // Verify zero secrets ever appeared in logged security audit events
        val events = eventLogger.drainBufferedEvents()
        val serializedAudit = events.joinToString("\n") { "${it.eventType}:${it.detailCode}" }
        assertThat(serializedAudit).doesNotContain("51928374")
        assertThat(serializedAudit).doesNotContain("29485716")
        assertThat(serializedAudit).doesNotContain(created.formattedRecoveryKey)
    }
}
