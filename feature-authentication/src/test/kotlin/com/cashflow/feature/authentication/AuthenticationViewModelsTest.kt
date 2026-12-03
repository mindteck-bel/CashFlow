package com.cashflow.feature.authentication

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.biometric.BiometricAuthHelper
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.AesGcmEnvelope
import com.cashflow.core.security.crypto.HkdfSha256
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.KeystoreProvider
import com.cashflow.core.security.hardening.ClipboardSecurityGuard
import com.cashflow.core.security.hardening.EnvironmentIntegrityChecker
import com.cashflow.core.security.hardening.EnvironmentProbe
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuthenticationViewModelsTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var vaultManager: VaultManager
    private lateinit var biometricAuthHelper: BiometricAuthHelper
    private lateinit var clipboardSecurityGuard: ClipboardSecurityGuard
    private lateinit var environmentIntegrityChecker: EnvironmentIntegrityChecker

    private var elapsedMs = 1_000L
    private var wallMs = 1_764_556_800_000L

    private val monotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
    }
    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = wallMs
    }
    private val dispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Default
        override val io: CoroutineDispatcher = Dispatchers.Default
        override val default: CoroutineDispatcher = Dispatchers.Default
    }
    private val fastTestKdf = object : PasswordKdf {
        override val algorithmName: String = "TEST_HKDF_KDF"
        override fun deriveKey(password: CharArray, salt: ByteArray, parameters: KdfParameters): AppResult<ByteArray> {
            val ikm = String(password).toByteArray(StandardCharsets.UTF_8)
            val key = HkdfSha256.deriveKey(ikm, salt, "auth-vm-test".toByteArray(), parameters.outputLengthBytes)
            return AppResult.Success(key)
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "auth_vm_test_${System.nanoTime()}").apply { mkdirs() }
        sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        val eventLogger = SecurityEventLoggerImpl(wallClock, NoOpSafeLogger)
        vaultManager = VaultManager(
            headerStore = VaultHeaderStore(File(tempDir, "vault")),
            intakeQueue = IntakeDropBoxQueue(File(tempDir, "intake")),
            passwordKdf = fastTestKdf,
            keystoreProvider = InMemoryKeystoreProvider(),
            vaultSessionManager = sessionManager,
            vaultKeyProvider = sessionManager,
            securityEventLogger = eventLogger,
            wallClock = wallClock,
            monotonicClock = monotonicClock,
            safeLogger = NoOpSafeLogger,
        )
        biometricAuthHelper = BiometricAuthHelper(context)
        clipboardSecurityGuard = ClipboardSecurityGuard(context)
        environmentIntegrityChecker = EnvironmentIntegrityChecker(
            probe = object : EnvironmentProbe {
                override fun fileExists(path: String): Boolean = false
                override fun isPathWritable(path: String): Boolean = false
                override fun buildTags(): String? = "release-keys"
                override fun isDebuggerConnected(): Boolean = false
            },
            ignoreDebuggerInDebugBuild = true,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        tempDir.deleteRecursively()
    }

    @Test
    fun `OnboardingViewModel enforces PinPolicy creates vault and verifies Recovery Key quiz`(): Unit = runBlocking {
        val vm = OnboardingViewModel(
            vaultManager = vaultManager,
            biometricAuthHelper = biometricAuthHelper,
            clipboardSecurityGuard = clipboardSecurityGuard,
            environmentIntegrityChecker = environmentIntegrityChecker,
            dispatchers = dispatchers,
        )
        try {
            // Weak / invalid PINs rejected before advancing to confirmation step
            assertThat(vm.submitFirstPin("1234".toCharArray())).isFalse()
            assertThat(vm.uiState.value.pinStep).isEqualTo(PinCreationStep.ENTER_NEW)
            assertThat(vm.uiState.value.pinValidationError).contains("6")

            assertThat(vm.submitFirstPin("77777777".toCharArray())).isFalse()
            assertThat(vm.uiState.value.pinValidationError).isNotNull()

            assertThat(vm.submitFirstPin("12345678".toCharArray())).isFalse()
            assertThat(vm.uiState.value.pinValidationError).contains("sequence")

            assertThat(vm.submitFirstPin("   ".toCharArray())).isFalse()

            // Strong PIN advances to CONFIRM_NEW
            assertThat(vm.submitFirstPin("84729163".toCharArray())).isTrue()
            assertThat(vm.uiState.value.pinStep).isEqualTo(PinCreationStep.CONFIRM_NEW)
            assertThat(vm.uiState.value.pinValidationError).isNull()

            // Mismatched confirmation rejected without creating vault
            var callbackInvoked = false
            vm.confirmPinAndCreateVault("99999999".toCharArray()) { callbackInvoked = true }
            assertThat(vm.uiState.value.pinValidationError).contains("match")
            assertThat(callbackInvoked).isFalse()
            assertThat(vm.uiState.value.vaultCreated).isFalse()

            // Matching confirmation creates vault and populates 8-group Recovery Key & 2-group quiz
            vm.confirmPinAndCreateVault("84729163".toCharArray()) { callbackInvoked = true }
            awaitCondition { vm.uiState.value.vaultCreated && !vm.uiState.value.isCreatingVault }
            assertThat(callbackInvoked).isTrue()
            assertThat(vm.uiState.value.recoveryGroups).hasSize(8)
            assertThat(vm.uiState.value.verificationGroupIndices).hasSize(2)
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Unlocked::class.java)

            // Cannot complete quiz without acknowledging permanent data loss
            assertThat(vm.verifyRecoveryKeySetup()).isFalse()
            assertThat(vm.uiState.value.errorMessage).contains("permanent data loss")

            // Acknowledge data loss, supply wrong group answer -> rejected
            vm.setDataLossAcknowledged(true)
            val quizIndices = vm.uiState.value.verificationGroupIndices
            quizIndices.forEach { idx -> vm.updateVerificationInput(idx, "ZZZZZZZ") }
            assertThat(vm.verifyRecoveryKeySetup()).isFalse()
            assertThat(vm.uiState.value.errorMessage).contains("do not match")

            // Supply exact groups (lowercase to test normalization) -> passes and clears secret from UI state
            val expectedGroups = vm.uiState.value.recoveryGroups
            quizIndices.forEach { idx ->
                vm.updateVerificationInput(idx, expectedGroups[idx].lowercase())
            }
            assertThat(vm.verifyRecoveryKeySetup()).isTrue()
            assertThat(vm.uiState.value.formattedRecoveryKey).isEmpty()
            assertThat(vm.uiState.value.recoveryGroups).isEmpty()
            assertThat(vm.uiState.value.errorMessage).isNull()
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `VaultLockViewModel resets failed attempt counter after successful PIN unlock`(): Unit = runBlocking {
        vaultManager.createVault("84729163".toCharArray())
        sessionManager.lock("TEST_LOCK")

        val vm = VaultLockViewModel(
            vaultManager = vaultManager,
            vaultSessionManager = sessionManager,
            biometricAuthHelper = biometricAuthHelper,
            environmentIntegrityChecker = environmentIntegrityChecker,
            dispatchers = dispatchers,
        )
        try {
            vm.unlockWithPin("00000000".toCharArray())
            awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.failedAttempts == 1 }
            assertThat(vm.uiState.value.errorMessage).contains("Incorrect PIN (attempt 1)")

            vm.unlockWithPin("11111111".toCharArray())
            awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.failedAttempts == 2 }
            assertThat(vm.uiState.value.errorMessage).contains("Incorrect PIN (attempt 2)")

            vm.unlockWithPin("84729163".toCharArray())
            awaitCondition {
                !vm.uiState.value.isBusy && sessionManager.sessionState.value is VaultSessionState.Unlocked
            }
            assertThat(vm.uiState.value.failedAttempts).isEqualTo(0)
            assertThat(vm.uiState.value.errorMessage).isNull()

            sessionManager.lock("TEST_LOCK_AGAIN")
            vm.refreshStatus()
            assertThat(vm.uiState.value.failedAttempts).isEqualTo(0)
            assertThat(vm.uiState.value.errorMessage).isNull()
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `VaultLockViewModel enforces exponential lockout and recovers PIN via Recovery Key`(): Unit = runBlocking {
        val created = (vaultManager.createVault("84729163".toCharArray()) as AppResult.Success).value
        sessionManager.lock("TEST_LOCK")
        assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)

        val vm = VaultLockViewModel(
            vaultManager = vaultManager,
            vaultSessionManager = sessionManager,
            biometricAuthHelper = biometricAuthHelper,
            environmentIntegrityChecker = environmentIntegrityChecker,
            dispatchers = dispatchers,
        )
        try {
            // 5 consecutive wrong PIN attempts trigger 30-second exponential lockout
            for (attempt in 1..5) {
                vm.unlockWithPin("11223344".toCharArray())
                awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.failedAttempts == attempt }
            }
            assertThat(vm.uiState.value.failedAttempts).isEqualTo(5)
            assertThat(vm.uiState.value.lockoutRemainingSeconds).isGreaterThan(0L)
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)

            // Recovery Key reset flow: mismatched confirm PIN rejected first
            vm.toggleRecoveryReset(true)
            assertThat(vm.uiState.value.showRecoveryReset).isTrue()
            vm.resetPinWithRecoveryKey(
                recoveryKeyInput = created.formattedRecoveryKey,
                newPinChars = "63918472".toCharArray(),
                confirmPinChars = "00000000".toCharArray(),
            )
            assertThat(vm.uiState.value.recoveryResetError).contains("match")

            // Valid Recovery Key resets PIN cleanly and clears lockout
            vm.resetPinWithRecoveryKey(
                recoveryKeyInput = created.formattedRecoveryKey,
                newPinChars = "63918472".toCharArray(),
                confirmPinChars = "63918472".toCharArray(),
            )
            awaitCondition { !vm.uiState.value.isBusy && !vm.uiState.value.showRecoveryReset }
            assertThat(vm.uiState.value.recoveryResetError).isNull()

            // Lock again and verify new PIN unlocks vault
            vm.lockVault()
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)
            vm.refreshStatus()
            assertThat(vm.uiState.value.lockoutRemainingSeconds).isEqualTo(0L)

            vm.unlockWithPin("63918472".toCharArray())
            awaitCondition {
                !vm.uiState.value.isBusy && sessionManager.sessionState.value is VaultSessionState.Unlocked
            }
            assertThat(vm.uiState.value.failedAttempts).isEqualTo(0)
            assertThat(vm.uiState.value.errorMessage).isNull()
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `ReauthViewModel rejects wrong PIN and refreshes reauth freshness on valid PIN`(): Unit = runBlocking {
        val created = vaultManager.createVault("84729163".toCharArray())
        assertThat(created).isInstanceOf(AppResult.Success::class.java)

        // Advance monotonic clock past the 120s re-auth window so freshness expires
        elapsedMs += 300_000L
        assertThat(sessionManager.isReauthFresh(maxAgeSeconds = 120L)).isFalse()

        val vm = ReauthViewModel(
            vaultManager = vaultManager,
            dispatchers = dispatchers,
        )
        try {
            var authed = false
            vm.verifyPin("99887766".toCharArray()) { authed = true }
            awaitCondition { !vm.isVerifying.value && vm.errorMessage.value != null }
            assertThat(authed).isFalse()
            assertThat(vm.errorMessage.value).contains("Incorrect PIN")
            assertThat(sessionManager.isReauthFresh(maxAgeSeconds = 120L)).isFalse()

            vm.clearError()
            assertThat(vm.errorMessage.value).isNull()

            vm.verifyPin("84729163".toCharArray()) { authed = true }
            awaitCondition { !vm.isVerifying.value && authed }
            assertThat(authed).isTrue()
            assertThat(vm.errorMessage.value).isNull()
            assertThat(sessionManager.isReauthFresh(maxAgeSeconds = 120L)).isTrue()
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(5_000L) {
            while (!condition()) {
                delay(15L)
            }
        }
    }

    private class InMemoryKeystoreProvider : KeystoreProvider {
        private var pinGateKey = AesGcmCipher.randomBytes(32)
        private val lockoutHmacKey = AesGcmCipher.randomBytes(32)
        private var bioKey: ByteArray? = null
        private var devKey: ByteArray? = null

        override val isHardwareBacked: Boolean = false
        override fun hasPinGateKey(): Boolean = true

        override fun wrapWithPinGate(plaintext: ByteArray, aad: ByteArray): AppResult<AesGcmEnvelope> =
            AppResult.Success(AesGcmCipher.encrypt(pinGateKey, plaintext, aad))

        override fun unwrapWithPinGate(envelope: AesGcmEnvelope, aad: ByteArray): AppResult<ByteArray> =
            AppResult.Success(AesGcmCipher.decrypt(pinGateKey, envelope, aad))

        override fun regeneratePinGateKey(): AppResult<Unit> {
            pinGateKey = AesGcmCipher.randomBytes(32)
            return AppResult.Success(Unit)
        }

        override fun computeStateMac(data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(lockoutHmacKey, "HmacSHA256"))
            return mac.doFinal(data)
        }

        override fun verifyStateMac(data: ByteArray, expectedMac: ByteArray): Boolean =
            MessageDigest.isEqual(computeStateMac(data), expectedMac)

        override fun createBiometricEncryptCipher(): AppResult<Cipher> {
            val key = AesGcmCipher.randomBytes(32).also { bioKey = it }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            return AppResult.Success(cipher)
        }

        override fun createBiometricDecryptCipher(iv: ByteArray): AppResult<Cipher> {
            val key = bioKey ?: return AppResult.Failure(AppError.Security("KEY_MISSING"))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return AppResult.Success(cipher)
        }

        override fun deleteBiometricKey() {
            bioKey = null
        }

        override fun createDeviceCredentialEncryptCipher(): AppResult<Cipher> {
            val key = AesGcmCipher.randomBytes(32).also { devKey = it }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            return AppResult.Success(cipher)
        }

        override fun createDeviceCredentialDecryptCipher(iv: ByteArray): AppResult<Cipher> {
            val key = devKey ?: return AppResult.Failure(AppError.Security("KEY_MISSING"))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return AppResult.Success(cipher)
        }

        override fun deleteDeviceCredentialKey() {
            devKey = null
        }
    }
}
