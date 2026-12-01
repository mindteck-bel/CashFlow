package com.cashflow.core.security

import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.InMemoryKeystoreProvider
import com.cashflow.core.security.crypto.IntakeDropBox
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.RecoveryKeyCodec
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

/**
 * OWASP MASVS Phase 17 security hardening regression suite proving each audit fix remains enforced.
 */
class Phase17SecurityHardeningRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var vaultDir: File
    private lateinit var queueDir: File
    private lateinit var keystore: InMemoryKeystoreProvider
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var eventLogger: SecurityEventLoggerImpl
    private var nowEpochMs = 1_764_556_800_000L
    private var nowElapsedMs = 100_000L

    private val fastKdf = KdfParameters(
        memoryKiB = 8 * 1024,
        iterations = 2,
        parallelism = 1,
        outputLengthBytes = 64,
    )

    @Before
    fun setUp() {
        vaultDir = tempFolder.newFolder("vault_p17")
        queueDir = tempFolder.newFolder("intake_p17")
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
    fun `changePin and rotateDatabaseKey enforce unlocked state and brute-force lockout`() = runTest {
        val manager = createVaultManager()
        val created = (manager.createVault("84920175".toCharArray()) as AppResult.Success).value

        // Locked vault must refuse PIN change, security setting mutations, and key rotation
        sessionManager.lock("MANUAL")
        assertThat(manager.changePin("84920175".toCharArray(), "29485716".toCharArray()))
            .isInstanceOf(AppResult.Failure::class.java)
        assertThat(manager.disableBiometric()).isInstanceOf(AppResult.Failure::class.java)
        assertThat(manager.disableDeviceCredential()).isInstanceOf(AppResult.Failure::class.java)
        assertThat(manager.updateInactivityTimeout(300L)).isInstanceOf(AppResult.Failure::class.java)

        // Unlock vault and attempt 5 wrong current PINs via changePin -> lockout must trigger
        assertThat(manager.unlockWithPin("84920175".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
        repeat(5) {
            val res = manager.changePin("11223344".toCharArray(), "29485716".toCharArray())
            assertThat(res).isInstanceOf(AppResult.Failure::class.java)
        }
        assertThat(manager.getVaultStatus().failedAttempts).isEqualTo(5)
        assertThat(manager.getVaultStatus().lockoutRemainingSeconds).isEqualTo(30L)

        // Even with the CORRECT current PIN, both changePin and rotateDatabaseKey must refuse during lockout
        val blockedChange = manager.changePin("84920175".toCharArray(), "29485716".toCharArray())
        assertThat(blockedChange).isInstanceOf(AppResult.Failure::class.java)
        val blockedRotate = manager.rotateDatabaseKey(
            currentPin = "84920175".toCharArray(),
            formattedRecoveryKey = created.formattedRecoveryKey,
            rekeyHook = DatabaseRekeyHook { AppResult.Success(Unit) },
        )
        assertThat(blockedRotate).isInstanceOf(AppResult.Failure::class.java)
    }

    @Test
    fun `biometric and device credential unlock refuse tampered lockout state and log audit event`() = runTest {
        val manager = createVaultManager()
        manager.createVault("91827364".toCharArray()) as AppResult.Success

        // Enroll both strong biometric and opt-in device credential slots
        val bioEnc = manager.prepareBiometricEnrollmentCipher() as BiometricCipherPrepResult.Ready
        assertThat(manager.completeBiometricEnrollment(bioEnc.cipher)).isInstanceOf(AppResult.Success::class.java)
        val devEnc = manager.prepareDeviceCredentialEnrollmentCipher() as BiometricCipherPrepResult.Ready
        assertThat(manager.completeDeviceCredentialEnrollment(devEnc.cipher)).isInstanceOf(AppResult.Success::class.java)

        sessionManager.lock("MANUAL")

        // Tamper with persisted lockout state on disk
        val headerFile = File(vaultDir, "vault_header.bin")
        headerFile.writeText(headerFile.readText().replace("\"failedAttempts\":0", "\"failedAttempts\":-9"))

        val bioDec = manager.prepareBiometricUnlockCipher() as BiometricCipherPrepResult.Ready
        val bioRes = manager.unlockWithBiometric(bioDec.cipher) as VaultAuthResult.LockedOut
        assertThat(bioRes.tamperDetected).isTrue()
        assertThat(bioRes.remainingSeconds).isEqualTo(1_800L)

        val devDec = manager.prepareDeviceCredentialUnlockCipher() as BiometricCipherPrepResult.Ready
        val devRes = manager.unlockWithDeviceCredential(devDec.cipher) as VaultAuthResult.LockedOut
        assertThat(devRes.tamperDetected).isTrue()
        assertThat(devRes.remainingSeconds).isEqualTo(1_800L)

        val events = eventLogger.drainBufferedEvents()
        assertThat(events.count { it.eventType == SecurityEventType.LOCKOUT_TAMPER_DETECTED }).isAtLeast(2)
    }

    @Test
    fun `monotonic clock rollback fails closed for reauth freshness, user activity, and foreground resume`() {
        sessionManager.unlock(ByteArray(32) { 0x42 })
        assertThat(sessionManager.isReauthFresh()).isTrue()

        // Monotonic clock rolls backward -> reauth must fail closed (false), NOT coerceAtLeast(0)
        nowElapsedMs -= 5_000L
        assertThat(sessionManager.isReauthFresh()).isFalse()

        // Activity check on backward clock must lock immediately with CLOCK_ANOMALY
        sessionManager.recordUserActivity()
        assertThat(sessionManager.sessionState.value).isEqualTo(VaultSessionState.Locked)
        assertThat(sessionManager.copyActiveDbKeyOrNull()).isNull()

        // Same fail-closed check on background -> foreground with clock rollback
        nowElapsedMs = 200_000L
        sessionManager.unlock(ByteArray(32) { 0x24 })
        sessionManager.onAppBackgrounded()
        nowElapsedMs -= 1_000L
        sessionManager.onAppForegrounded()
        assertThat(sessionManager.sessionState.value).isEqualTo(VaultSessionState.Locked)
    }

    @Test
    fun `KdfParameters rejects untrusted DoS-inflated parameters and sub-minimum weak parameters`() {
        // Upper bounds protect backup restore against OOM / CPU freeze DoS
        assertThat(runCatching { KdfParameters(memoryKiB = 512 * 1024) }.isFailure).isTrue()
        assertThat(runCatching { KdfParameters(iterations = 100) }.isFailure).isTrue()
        assertThat(runCatching { KdfParameters(parallelism = 64) }.isFailure).isTrue()
        assertThat(runCatching { KdfParameters(outputLengthBytes = 512) }.isFailure).isTrue()

        // Lower bounds prevent KDF downgrade
        assertThat(runCatching { KdfParameters(memoryKiB = 1024) }.isFailure).isTrue()
        assertThat(runCatching { KdfParameters(iterations = 1) }.isFailure).isTrue()
        assertThat(runCatching { KdfParameters(outputLengthBytes = 16) }.isFailure).isTrue()
    }

    @Test
    fun `secret-bearing security data classes redact sensitive fields in toString`() = runTest {
        val manager = createVaultManager()
        val created = (manager.createVault("73910462".toCharArray()) as AppResult.Success).value
        assertThat(created.toString()).doesNotContain(created.formattedRecoveryKey)
        assertThat(created.toString()).contains("REDACTED")

        val generatedKey = RecoveryKeyCodec.generate()
        assertThat(generatedKey.toString()).doesNotContain(generatedKey.formattedCode)
        assertThat(generatedKey.toString()).contains("REDACTED")
        generatedKey.wipeRawBytes()

        val keyPair = IntakeDropBox.generateKeyPair()
        assertThat(keyPair.toString()).contains("REDACTED")
        keyPair.wipePrivateKey()

        val header = (VaultHeaderStore(vaultDir).read() as AppResult.Success).value
        assertThat(header.toString()).doesNotContain(header.pinSlot.verifyKeyBase64)
        assertThat(header.pinSlot.toString()).doesNotContain(header.pinSlot.saltBase64)
        assertThat(header.recoverySlot.toString()).doesNotContain(header.recoverySlot.ciphertextBase64)

        val backupDerivation = BackupKeyDerivation(Argon2idPasswordKdf())
        val dek = backupDerivation.generateBackupDek()
        val slots = (
            backupDerivation.wrapBackupDek(
                backupDek = dek,
                backupPassword = "StrongBackupPass#2026".toCharArray(),
                headerAad = "aad".toByteArray(StandardCharsets.UTF_8),
                kdfParameters = fastKdf,
            ) as AppResult.Success
        ).value
        assertThat(slots.toString()).contains("REDACTED")
    }

    @Test
    fun `VaultHeaderStore and IntakeDropBoxQueue write atomically with no leftover temp files`() = runTest {
        val manager = createVaultManager()
        manager.createVault("65019284".toCharArray()) as AppResult.Success

        val sealRes = manager.sealPayloadToIntakeDropBox("TEST_SMS_PAYLOAD".toByteArray(StandardCharsets.UTF_8))
        assertThat(sealRes).isInstanceOf(AppResult.Success::class.java)

        // Verify zero leftover .tmp files in either vault or intake queue directories
        val vaultFiles = vaultDir.listFiles()?.map { it.name }.orEmpty()
        assertThat(vaultFiles.any { it.endsWith(".tmp") }).isFalse()
        assertThat(vaultFiles).contains("vault_header.bin")

        val queueFiles = queueDir.listFiles()?.map { it.name }.orEmpty()
        assertThat(queueFiles.any { it.endsWith(".tmp") }).isFalse()
        assertThat(queueFiles.count { it.endsWith(".enc") }).isEqualTo(1)
    }
}
