package com.cashflow.core.security.vault

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.DatabaseRekeyHook
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.PinPolicy
import com.cashflow.core.security.PinValidationFailure
import com.cashflow.core.security.PinValidationResult
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.AesGcmEnvelope
import com.cashflow.core.security.crypto.HkdfSha256
import com.cashflow.core.security.crypto.IntakeDropBox
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.KeystoreProvider
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.cashflow.core.security.crypto.AndroidKeystoreKeyManager
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher

data class VaultStatus(
    val isInitialized: Boolean,
    val biometricEnabled: Boolean,
    val deviceCredentialEnabled: Boolean,
    val keyVersion: Int,
    val failedAttempts: Int,
    val lockoutRemainingSeconds: Long,
    val tamperDetected: Boolean,
    val inactivityTimeoutSeconds: Long,
)

data class VaultCreationResult(
    val formattedRecoveryKey: String,
    val recoveryGroups: List<String>,
    val keyVersion: Int,
) {
    override fun toString(): String =
        "VaultCreationResult(keyVersion=$keyVersion, recoveryKey=[REDACTED])"
}

sealed interface VaultAuthResult {
    data object Unlocked : VaultAuthResult
    data class InvalidCredentials(
        val failedAttempts: Int,
        val lockoutRemainingSeconds: Long,
    ) : VaultAuthResult
    data class LockedOut(
        val remainingSeconds: Long,
        val tamperDetected: Boolean = false,
    ) : VaultAuthResult
    data object KeystoreCorruptedUseRecovery : VaultAuthResult
    data object BiometricKeyInvalidated : VaultAuthResult
    data class Error(val message: String) : VaultAuthResult
}

sealed interface BiometricCipherPrepResult {
    data class Ready(val cipher: Cipher) : BiometricCipherPrepResult
    data object KeyInvalidated : BiometricCipherPrepResult
    data object NotEnrolled : BiometricCipherPrepResult
    data class Error(val message: String) : BiometricCipherPrepResult
}

/**
 * Central cryptographic vault manager implementing CashFlow's 4-slot DB_DEK hierarchy,
 * Argon2id + StrongBox/TEE Slot 1 double-wrapping, BIOMETRIC_STRONG Slot 2,
 * opt-in Device Credential Slot 3 (OFF by default), hardware-independent 256-bit
 * Recovery Key Slot 4, EC P-256 Sealed Drop-Box, and atomic DB_DEK rotation.
 */
class VaultManager(
    private val headerStore: VaultHeaderStore,
    private val intakeQueue: IntakeDropBoxQueue,
    private val passwordKdf: PasswordKdf,
    private val keystoreProvider: KeystoreProvider,
    private val vaultSessionManager: VaultSessionManager,
    private val vaultKeyProvider: VaultKeyProvider,
    private val securityEventLogger: SecurityEventLogger,
    private val wallClock: WallClock,
    private val monotonicClock: MonotonicClock,
    private val safeLogger: SafeLogger,
    private val defaultKdfParameters: KdfParameters = KdfParameters(),
) {
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    fun isVaultInitialized(): Boolean = headerStore.exists()

    fun syncSessionInitializationState() {
        val initialized = headerStore.exists()
        vaultSessionManager.initializeFromVaultStatus(initialized)
        if (initialized) {
            val header = (headerStore.read() as? AppResult.Success)?.value
            if (header != null) {
                vaultSessionManager.setInactivityTimeoutSeconds(header.inactivityTimeoutSeconds)
            }
        }
    }

    fun getVaultStatus(): VaultStatus {
        val header = (headerStore.read() as? AppResult.Success)?.value
            ?: return VaultStatus(
                isInitialized = false,
                biometricEnabled = false,
                deviceCredentialEnabled = false,
                keyVersion = 0,
                failedAttempts = 0,
                lockoutRemainingSeconds = 0L,
                tamperDetected = false,
                inactivityTimeoutSeconds = 60L,
            )

        val lockout = BruteForceLockoutPolicy.evaluate(
            state = header.lockoutState,
            nowEpochMs = wallClock.nowEpochMs(),
            nowElapsedMs = monotonicClock.elapsedRealtimeMs(),
            keystoreProvider = keystoreProvider,
        )
        return VaultStatus(
            isInitialized = true,
            biometricEnabled = header.biometricSlot != null,
            deviceCredentialEnabled = header.deviceCredentialSlot != null,
            keyVersion = header.keyVersion,
            failedAttempts = lockout.failedAttempts,
            lockoutRemainingSeconds = lockout.remainingSeconds,
            tamperDetected = lockout.tamperDetected,
            inactivityTimeoutSeconds = header.inactivityTimeoutSeconds,
        )
    }

    suspend fun createVault(
        pin: CharArray,
        inactivityTimeoutSeconds: Long = 60L,
    ): AppResult<VaultCreationResult> {
        val pinCopy = pin.copyOf()
        val dbDek = AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES)
        val generatedRecovery = RecoveryKeyCodec.generate()
        val intakeKeyPair = IntakeDropBox.generateKeyPair()

        return try {
            when (val validation = PinPolicy.validate(pinCopy)) {
                is PinValidationResult.Invalid -> {
                    return AppResult.Failure(AppError.Validation(pinFailureMessage(validation.reason)))
                }
                PinValidationResult.Valid -> Unit
            }

            val keyVersion = 1
            val pinSlotResult = wrapPinSlot(
                pin = pinCopy,
                dbDek = dbDek,
                keyVersion = keyVersion,
                kdfParameters = defaultKdfParameters,
            )
            val pinSlot = when (pinSlotResult) {
                is AppResult.Success -> pinSlotResult.value
                is AppResult.Failure -> return pinSlotResult
            }

            val now = wallClock.nowEpochMs()
            val recoverySlot = wrapRecoverySlot(
                recoveryKeyBytes = generatedRecovery.rawKeyBytes,
                dbDek = dbDek,
                keyVersion = keyVersion,
                createdAtEpochMs = now,
            )

            val wrappedIntakePriv = AesGcmCipher.encrypt(
                key = dbDek,
                plaintext = intakeKeyPair.privateKeyPkcs8,
                aad = intakePrivateKeyAad(keyVersion),
            )

            val header = VaultHeader(
                formatVersion = VaultHeader.CURRENT_FORMAT_VERSION,
                keyVersion = keyVersion,
                kdfParameters = StoredKdfParameters.fromDomain(defaultKdfParameters),
                pinSlot = pinSlot,
                biometricSlot = null,
                deviceCredentialSlot = null, // Explicitly OFF by default
                recoverySlot = recoverySlot,
                intakePublicKeyBase64 = encoder.encodeToString(intakeKeyPair.publicKeyX509),
                wrappedIntakePrivateKey = wrappedIntakePriv.toBlob(),
                lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                inactivityTimeoutSeconds = inactivityTimeoutSeconds.coerceIn(0L, 900L),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )

            val writeResult = headerStore.writeAtomic(header)
            if (writeResult is AppResult.Failure) return writeResult

            vaultSessionManager.setInactivityTimeoutSeconds(header.inactivityTimeoutSeconds)
            vaultSessionManager.markInitializedAndUnlock(dbDek.copyOf())
            securityEventLogger.log(
                eventType = SecurityEventType.RECOVERY_KEY_CREATED,
                severity = SecurityEventSeverity.INFO,
                detailCode = "KV_$keyVersion",
            )
            securityEventLogger.log(
                eventType = SecurityEventType.AUTH_SUCCESS_PIN,
                severity = SecurityEventSeverity.INFO,
                detailCode = "VAULT_CREATED",
            )
            AppResult.Success(
                VaultCreationResult(
                    formattedRecoveryKey = generatedRecovery.formattedCode,
                    recoveryGroups = generatedRecovery.groups,
                    keyVersion = keyVersion,
                ),
            )
        } finally {
            Arrays.fill(pinCopy, '\u0000')
            Arrays.fill(dbDek, 0.toByte())
            generatedRecovery.wipeRawBytes()
            intakeKeyPair.wipePrivateKey()
        }
    }

    suspend fun unlockWithPin(pin: CharArray): VaultAuthResult {
        val pinCopy = pin.copyOf()
        try {
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return VaultAuthResult.Error("Vault is not initialized")
            }

            if (!keystoreProvider.hasPinGateKey()) {
                securityEventLogger.log(
                    eventType = SecurityEventType.KEY_INVALIDATED,
                    severity = SecurityEventSeverity.CRITICAL,
                    detailCode = "PIN_GATE_UNAVAILABLE",
                )
                return VaultAuthResult.KeystoreCorruptedUseRecovery
            }

            val nowEpoch = wallClock.nowEpochMs()
            val nowElapsed = monotonicClock.elapsedRealtimeMs()
            val lockoutEval = BruteForceLockoutPolicy.evaluate(
                state = header.lockoutState,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                keystoreProvider = keystoreProvider,
            )
            if (lockoutEval.tamperDetected) {
                securityEventLogger.log(
                    eventType = SecurityEventType.LOCKOUT_TAMPER_DETECTED,
                    severity = SecurityEventSeverity.CRITICAL,
                    detailCode = "STATE_MAC_INVALID",
                )
            }
            if (lockoutEval.isLockedOut) {
                return VaultAuthResult.LockedOut(
                    remainingSeconds = lockoutEval.remainingSeconds,
                    tamperDetected = lockoutEval.tamperDetected,
                )
            }

            val unwrapResult = unwrapPinSlot(pinCopy, header)
            return when (unwrapResult) {
                is PinUnwrapOutcome.Success -> {
                    try {
                        val resetHeader = header.copy(
                            lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                            updatedAtEpochMs = nowEpoch,
                        )
                        headerStore.writeAtomic(resetHeader)
                        vaultSessionManager.setInactivityTimeoutSeconds(header.inactivityTimeoutSeconds)
                        vaultSessionManager.unlock(unwrapResult.dbDek.copyOf())
                        securityEventLogger.log(
                            eventType = SecurityEventType.AUTH_SUCCESS_PIN,
                            severity = SecurityEventSeverity.INFO,
                            detailCode = "KV_${header.keyVersion}",
                        )
                        VaultAuthResult.Unlocked
                    } finally {
                        Arrays.fill(unwrapResult.dbDek, 0.toByte())
                    }
                }
                PinUnwrapOutcome.WrongPin -> {
                    val updatedLockout = BruteForceLockoutPolicy.recordFailure(
                        previous = header.lockoutState,
                        nowEpochMs = nowEpoch,
                        nowElapsedMs = nowElapsed,
                        keystoreProvider = keystoreProvider,
                    )
                    headerStore.writeAtomic(header.copy(lockoutState = updatedLockout, updatedAtEpochMs = nowEpoch))
                    val lockoutSec = (updatedLockout.lockoutDurationMs + 999L) / 1_000L
                    securityEventLogger.log(
                        eventType = SecurityEventType.AUTH_FAILURE_PIN,
                        severity = if (lockoutSec > 0L) SecurityEventSeverity.WARNING else SecurityEventSeverity.INFO,
                        detailCode = "ATTEMPT_${updatedLockout.failedAttempts}",
                    )
                    if (lockoutSec > 0L) {
                        securityEventLogger.log(
                            eventType = SecurityEventType.AUTH_LOCKOUT,
                            severity = SecurityEventSeverity.WARNING,
                            detailCode = "LOCKOUT_${lockoutSec}S",
                        )
                    }
                    VaultAuthResult.InvalidCredentials(
                        failedAttempts = updatedLockout.failedAttempts,
                        lockoutRemainingSeconds = lockoutSec,
                    )
                }
                PinUnwrapOutcome.KeystoreCorrupted -> {
                    securityEventLogger.log(
                        eventType = SecurityEventType.KEY_INVALIDATED,
                        severity = SecurityEventSeverity.CRITICAL,
                        detailCode = "PIN_GATE_UNAVAILABLE",
                    )
                    VaultAuthResult.KeystoreCorruptedUseRecovery
                }
                is PinUnwrapOutcome.Failure -> VaultAuthResult.Error(unwrapResult.message)
            }
        } finally {
            Arrays.fill(pinCopy, '\u0000')
        }
    }

    suspend fun verifyPinForReauth(pin: CharArray): VaultAuthResult {
        val pinCopy = pin.copyOf()
        try {
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return VaultAuthResult.Error("Vault is not initialized")
            }
            if (!keystoreProvider.hasPinGateKey()) {
                securityEventLogger.log(
                    eventType = SecurityEventType.KEY_INVALIDATED,
                    severity = SecurityEventSeverity.CRITICAL,
                    detailCode = "PIN_GATE_UNAVAILABLE",
                )
                return VaultAuthResult.KeystoreCorruptedUseRecovery
            }
            val nowEpoch = wallClock.nowEpochMs()
            val nowElapsed = monotonicClock.elapsedRealtimeMs()
            val lockoutEval = BruteForceLockoutPolicy.evaluate(
                state = header.lockoutState,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                keystoreProvider = keystoreProvider,
            )
            if (lockoutEval.isLockedOut) {
                if (lockoutEval.tamperDetected) {
                    securityEventLogger.log(
                        eventType = SecurityEventType.LOCKOUT_TAMPER_DETECTED,
                        severity = SecurityEventSeverity.CRITICAL,
                        detailCode = "REAUTH_LOCKOUT_MAC_MISMATCH",
                    )
                }
                return VaultAuthResult.LockedOut(lockoutEval.remainingSeconds, lockoutEval.tamperDetected)
            }

            return when (val outcome = unwrapPinSlot(pinCopy, header)) {
                is PinUnwrapOutcome.Success -> {
                    Arrays.fill(outcome.dbDek, 0.toByte())
                    if (header.lockoutState.failedAttempts > 0 || header.lockoutState.lockoutDurationMs > 0L) {
                        headerStore.writeAtomic(
                            header.copy(
                                lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                                updatedAtEpochMs = nowEpoch,
                            ),
                        )
                    }
                    vaultSessionManager.markReauthenticated()
                    securityEventLogger.log(
                        eventType = SecurityEventType.REAUTH_SUCCESS,
                        severity = SecurityEventSeverity.INFO,
                        detailCode = "PIN_REAUTH",
                    )
                    VaultAuthResult.Unlocked
                }
                PinUnwrapOutcome.WrongPin -> {
                    val updatedLockout = BruteForceLockoutPolicy.recordFailure(
                        previous = header.lockoutState,
                        nowEpochMs = nowEpoch,
                        nowElapsedMs = nowElapsed,
                        keystoreProvider = keystoreProvider,
                    )
                    headerStore.writeAtomic(header.copy(lockoutState = updatedLockout, updatedAtEpochMs = nowEpoch))
                    val lockoutSec = (updatedLockout.lockoutDurationMs + 999L) / 1_000L
                    securityEventLogger.log(
                        eventType = SecurityEventType.REAUTH_FAILURE,
                        severity = SecurityEventSeverity.WARNING,
                        detailCode = "ATTEMPT_${updatedLockout.failedAttempts}",
                    )
                    VaultAuthResult.InvalidCredentials(updatedLockout.failedAttempts, lockoutSec)
                }
                PinUnwrapOutcome.KeystoreCorrupted -> VaultAuthResult.KeystoreCorruptedUseRecovery
                is PinUnwrapOutcome.Failure -> VaultAuthResult.Error(outcome.message)
            }
        } finally {
            Arrays.fill(pinCopy, '\u0000')
        }
    }

    // --- Slot 2: BIOMETRIC_STRONG ---

    private fun isVaultUnlocked(): Boolean {
        val copy = vaultKeyProvider.copyActiveDbKeyOrNull() ?: return false
        Arrays.fill(copy, 0.toByte())
        return true
    }

    fun prepareBiometricEnrollmentCipher(): BiometricCipherPrepResult {
        if (!isVaultUnlocked()) {
            return BiometricCipherPrepResult.Error("Vault must be unlocked to enroll biometrics")
        }
        return when (val res = keystoreProvider.createBiometricEncryptCipher()) {
            is AppResult.Success -> BiometricCipherPrepResult.Ready(res.value)
            is AppResult.Failure -> BiometricCipherPrepResult.Error(res.error.message)
        }
    }

    suspend fun completeBiometricEnrollment(authenticatedEncryptCipher: Cipher): AppResult<Unit> {
        val dbDek = vaultKeyProvider.copyActiveDbKeyOrNull()
            ?: return AppResult.Failure(AppError.Security("Vault must be unlocked to enroll biometrics"))
        return try {
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }
            val ciphertext = authenticatedEncryptCipher.doFinal(dbDek)
            val iv = authenticatedEncryptCipher.iv
            val now = wallClock.nowEpochMs()
            val updatedHeader = header.copy(
                biometricSlot = KeystoreWrappedSlot(
                    ivBase64 = encoder.encodeToString(iv),
                    ciphertextBase64 = encoder.encodeToString(ciphertext),
                    enrolledAtEpochMs = now,
                ),
                updatedAtEpochMs = now,
            )
            val writeRes = headerStore.writeAtomic(updatedHeader)
            if (writeRes is AppResult.Success) {
                securityEventLogger.log(
                    eventType = SecurityEventType.BIOMETRIC_TOGGLED,
                    severity = SecurityEventSeverity.INFO,
                    detailCode = "ENABLED",
                )
            }
            writeRes
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Biometric key wrapping failed", t))
        } finally {
            Arrays.fill(dbDek, 0.toByte())
        }
    }

    suspend fun prepareBiometricUnlockCipher(): BiometricCipherPrepResult {
        val header = (headerStore.read() as? AppResult.Success)?.value
            ?: return BiometricCipherPrepResult.NotEnrolled
        val slot = header.biometricSlot ?: return BiometricCipherPrepResult.NotEnrolled
        val iv = runCatching { decoder.decode(slot.ivBase64) }.getOrNull()
            ?: return BiometricCipherPrepResult.Error("Corrupted biometric slot")

        return when (val res = keystoreProvider.createBiometricDecryptCipher(iv)) {
            is AppResult.Success -> BiometricCipherPrepResult.Ready(res.value)
            is AppResult.Failure -> {
                if (res.error.message == AndroidKeystoreKeyManager.KEY_INVALIDATED_CODE ||
                    res.error.message == AndroidKeystoreKeyManager.KEY_MISSING_CODE
                ) {
                    handleBiometricKeyInvalidated()
                    BiometricCipherPrepResult.KeyInvalidated
                } else {
                    BiometricCipherPrepResult.Error(res.error.message)
                }
            }
        }
    }

    suspend fun unlockWithBiometric(authenticatedDecryptCipher: Cipher): VaultAuthResult {
        val header = (headerStore.read() as? AppResult.Success)?.value
            ?: return VaultAuthResult.Error("Vault is not initialized")
        val slot = header.biometricSlot ?: return VaultAuthResult.Error("Biometrics not enabled")
        val nowEpoch = wallClock.nowEpochMs()
        val nowElapsed = monotonicClock.elapsedRealtimeMs()
        val lockoutEval = BruteForceLockoutPolicy.evaluate(
            state = header.lockoutState,
            nowEpochMs = nowEpoch,
            nowElapsedMs = nowElapsed,
            keystoreProvider = keystoreProvider,
        )
        if (lockoutEval.tamperDetected) {
            securityEventLogger.log(
                eventType = SecurityEventType.LOCKOUT_TAMPER_DETECTED,
                severity = SecurityEventSeverity.CRITICAL,
                detailCode = "BIOMETRIC_UNLOCK_LOCKOUT_MAC_MISMATCH",
            )
            return VaultAuthResult.LockedOut(lockoutEval.remainingSeconds, tamperDetected = true)
        }
        return try {
            val ciphertext = decoder.decode(slot.ciphertextBase64)
            val dbDek = authenticatedDecryptCipher.doFinal(ciphertext)
            try {
                headerStore.writeAtomic(
                    header.copy(
                        lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                        updatedAtEpochMs = nowEpoch,
                    ),
                )
                vaultSessionManager.setInactivityTimeoutSeconds(header.inactivityTimeoutSeconds)
                vaultSessionManager.unlock(dbDek.copyOf())
                securityEventLogger.log(
                    eventType = SecurityEventType.AUTH_SUCCESS_BIOMETRIC,
                    severity = SecurityEventSeverity.INFO,
                    detailCode = "KV_${header.keyVersion}",
                )
                VaultAuthResult.Unlocked
            } finally {
                Arrays.fill(dbDek, 0.toByte())
            }
        } catch (t: Throwable) {
            safeLogger.warn(TAG, "Biometric unwrap failed", t.javaClass.simpleName)
            handleBiometricKeyInvalidated()
            VaultAuthResult.BiometricKeyInvalidated
        }
    }

    suspend fun handleBiometricKeyInvalidated() {
        keystoreProvider.deleteBiometricKey()
        val header = (headerStore.read() as? AppResult.Success)?.value
        if (header != null && header.biometricSlot != null) {
            headerStore.writeAtomic(
                header.copy(
                    biometricSlot = null,
                    updatedAtEpochMs = wallClock.nowEpochMs(),
                ),
            )
        }
        securityEventLogger.log(
            eventType = SecurityEventType.KEY_INVALIDATED,
            severity = SecurityEventSeverity.WARNING,
            detailCode = "BIOMETRIC_KEY_INVALIDATED",
        )
    }

    suspend fun disableBiometric(): AppResult<Unit> {
        if (!isVaultUnlocked()) {
            return AppResult.Failure(AppError.Security("Vault must be unlocked to disable biometrics"))
        }
        keystoreProvider.deleteBiometricKey()
        val header = when (val readRes = headerStore.read()) {
            is AppResult.Success -> readRes.value
            is AppResult.Failure -> return readRes
        }
        val res = headerStore.writeAtomic(
            header.copy(biometricSlot = null, updatedAtEpochMs = wallClock.nowEpochMs()),
        )
        if (res is AppResult.Success) {
            securityEventLogger.log(
                eventType = SecurityEventType.BIOMETRIC_TOGGLED,
                severity = SecurityEventSeverity.INFO,
                detailCode = "DISABLED",
            )
        }
        return res
    }

    // --- Slot 3: Opt-In Device Credential Fallback (OFF by default) ---

    fun prepareDeviceCredentialEnrollmentCipher(): BiometricCipherPrepResult {
        if (!isVaultUnlocked()) {
            return BiometricCipherPrepResult.Error("Vault must be unlocked to enable device credential fallback")
        }
        return when (val res = keystoreProvider.createDeviceCredentialEncryptCipher()) {
            is AppResult.Success -> BiometricCipherPrepResult.Ready(res.value)
            is AppResult.Failure -> BiometricCipherPrepResult.Error(res.error.message)
        }
    }

    suspend fun completeDeviceCredentialEnrollment(authenticatedEncryptCipher: Cipher): AppResult<Unit> {
        val dbDek = vaultKeyProvider.copyActiveDbKeyOrNull()
            ?: return AppResult.Failure(AppError.Security("Vault must be unlocked"))
        return try {
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }
            val ciphertext = authenticatedEncryptCipher.doFinal(dbDek)
            val iv = authenticatedEncryptCipher.iv
            val now = wallClock.nowEpochMs()
            val updated = header.copy(
                deviceCredentialSlot = KeystoreWrappedSlot(
                    ivBase64 = encoder.encodeToString(iv),
                    ciphertextBase64 = encoder.encodeToString(ciphertext),
                    enrolledAtEpochMs = now,
                ),
                updatedAtEpochMs = now,
            )
            val writeRes = headerStore.writeAtomic(updated)
            if (writeRes is AppResult.Success) {
                securityEventLogger.log(
                    eventType = SecurityEventType.DEVICE_CREDENTIAL_TOGGLED,
                    severity = SecurityEventSeverity.WARNING,
                    detailCode = "OPT_IN_ENABLED",
                )
            }
            writeRes
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Device credential wrapping failed", t))
        } finally {
            Arrays.fill(dbDek, 0.toByte())
        }
    }

    fun prepareDeviceCredentialUnlockCipher(): BiometricCipherPrepResult {
        val header = (headerStore.read() as? AppResult.Success)?.value
            ?: return BiometricCipherPrepResult.NotEnrolled
        val slot = header.deviceCredentialSlot ?: return BiometricCipherPrepResult.NotEnrolled
        val iv = runCatching { decoder.decode(slot.ivBase64) }.getOrNull()
            ?: return BiometricCipherPrepResult.Error("Corrupted device credential slot")
        return when (val res = keystoreProvider.createDeviceCredentialDecryptCipher(iv)) {
            is AppResult.Success -> BiometricCipherPrepResult.Ready(res.value)
            is AppResult.Failure -> BiometricCipherPrepResult.Error(res.error.message)
        }
    }

    suspend fun unlockWithDeviceCredential(authenticatedDecryptCipher: Cipher): VaultAuthResult {
        val header = (headerStore.read() as? AppResult.Success)?.value
            ?: return VaultAuthResult.Error("Vault is not initialized")
        val slot = header.deviceCredentialSlot
            ?: return VaultAuthResult.Error("Device credential fallback is disabled")
        val nowEpoch = wallClock.nowEpochMs()
        val nowElapsed = monotonicClock.elapsedRealtimeMs()
        val lockoutEval = BruteForceLockoutPolicy.evaluate(
            state = header.lockoutState,
            nowEpochMs = nowEpoch,
            nowElapsedMs = nowElapsed,
            keystoreProvider = keystoreProvider,
        )
        if (lockoutEval.tamperDetected) {
            securityEventLogger.log(
                eventType = SecurityEventType.LOCKOUT_TAMPER_DETECTED,
                severity = SecurityEventSeverity.CRITICAL,
                detailCode = "DEVICE_CRED_UNLOCK_LOCKOUT_MAC_MISMATCH",
            )
            return VaultAuthResult.LockedOut(lockoutEval.remainingSeconds, tamperDetected = true)
        }
        return try {
            val ciphertext = decoder.decode(slot.ciphertextBase64)
            val dbDek = authenticatedDecryptCipher.doFinal(ciphertext)
            try {
                headerStore.writeAtomic(
                    header.copy(
                        lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                        updatedAtEpochMs = nowEpoch,
                    ),
                )
                vaultSessionManager.setInactivityTimeoutSeconds(header.inactivityTimeoutSeconds)
                vaultSessionManager.unlock(dbDek.copyOf())
                securityEventLogger.log(
                    eventType = SecurityEventType.AUTH_SUCCESS_DEVICE_CREDENTIAL,
                    severity = SecurityEventSeverity.INFO,
                    detailCode = "KV_${header.keyVersion}",
                )
                VaultAuthResult.Unlocked
            } finally {
                Arrays.fill(dbDek, 0.toByte())
            }
        } catch (t: Throwable) {
            VaultAuthResult.Error("Device credential unlock failed")
        }
    }

    suspend fun disableDeviceCredential(): AppResult<Unit> {
        if (!isVaultUnlocked()) {
            return AppResult.Failure(AppError.Security("Vault must be unlocked to disable device credential fallback"))
        }
        keystoreProvider.deleteDeviceCredentialKey()
        val header = when (val readRes = headerStore.read()) {
            is AppResult.Success -> readRes.value
            is AppResult.Failure -> return readRes
        }
        val res = headerStore.writeAtomic(
            header.copy(deviceCredentialSlot = null, updatedAtEpochMs = wallClock.nowEpochMs()),
        )
        if (res is AppResult.Success) {
            securityEventLogger.log(
                eventType = SecurityEventType.DEVICE_CREDENTIAL_TOGGLED,
                severity = SecurityEventSeverity.INFO,
                detailCode = "DISABLED",
            )
        }
        return res
    }

    // --- Slot 4: Hardware-Independent Recovery Key & PIN Reset ---

    suspend fun resetPinWithRecoveryKey(
        formattedRecoveryKey: String,
        newPin: CharArray,
    ): AppResult<Unit> {
        val newPinCopy = newPin.copyOf()
        var recoveryBytes: ByteArray? = null
        var dbDek: ByteArray? = null
        return try {
            when (val validation = PinPolicy.validate(newPinCopy)) {
                is PinValidationResult.Invalid -> {
                    return AppResult.Failure(AppError.Validation(pinFailureMessage(validation.reason)))
                }
                PinValidationResult.Valid -> Unit
            }

            val decoded = RecoveryKeyCodec.decode(formattedRecoveryKey)
            recoveryBytes = when (decoded) {
                is AppResult.Success -> decoded.value
                is AppResult.Failure -> return decoded
            }

            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }

            val unwrappedDek = unwrapRecoverySlot(recoveryBytes, header)
            dbDek = when (unwrappedDek) {
                is AppResult.Success -> unwrappedDek.value
                is AppResult.Failure -> return unwrappedDek
            }

            // Regenerate Keystore PIN gate in case Keystore was reset or corrupted
            keystoreProvider.regeneratePinGateKey()

            val newPinSlotResult = wrapPinSlot(
                pin = newPinCopy,
                dbDek = dbDek,
                keyVersion = header.keyVersion,
                kdfParameters = header.kdfParameters.toDomain(),
            )
            val newPinSlot = when (newPinSlotResult) {
                is AppResult.Success -> newPinSlotResult.value
                is AppResult.Failure -> return newPinSlotResult
            }

            val now = wallClock.nowEpochMs()
            val updatedHeader = header.copy(
                pinSlot = newPinSlot,
                lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                updatedAtEpochMs = now,
            )
            val writeRes = headerStore.writeAtomic(updatedHeader)
            if (writeRes is AppResult.Failure) return writeRes

            vaultSessionManager.setInactivityTimeoutSeconds(updatedHeader.inactivityTimeoutSeconds)
            vaultSessionManager.unlock(dbDek.copyOf())
            securityEventLogger.log(
                eventType = SecurityEventType.RECOVERY_KEY_USED,
                severity = SecurityEventSeverity.WARNING,
                detailCode = "PIN_RESET_SUCCESS",
            )
            securityEventLogger.log(
                eventType = SecurityEventType.PIN_CHANGED,
                severity = SecurityEventSeverity.INFO,
                detailCode = "VIA_RECOVERY_KEY",
            )
            AppResult.Success(Unit)
        } finally {
            Arrays.fill(newPinCopy, '\u0000')
            recoveryBytes?.let { Arrays.fill(it, 0.toByte()) }
            dbDek?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    // --- PIN Change & Full DB_DEK Rotation ---

    suspend fun changePin(
        currentPin: CharArray,
        newPin: CharArray,
    ): AppResult<Unit> {
        val currentCopy = currentPin.copyOf()
        val newCopy = newPin.copyOf()
        var dbDek: ByteArray? = null
        return try {
            if (!isVaultUnlocked()) {
                return AppResult.Failure(AppError.Security("Vault must be unlocked to change PIN"))
            }
            when (val validation = PinPolicy.validate(newCopy)) {
                is PinValidationResult.Invalid -> {
                    return AppResult.Failure(AppError.Validation(pinFailureMessage(validation.reason)))
                }
                PinValidationResult.Valid -> Unit
            }

            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }

            val nowEpoch = wallClock.nowEpochMs()
            val nowElapsed = monotonicClock.elapsedRealtimeMs()
            val lockoutEval = BruteForceLockoutPolicy.evaluate(
                state = header.lockoutState,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                keystoreProvider = keystoreProvider,
            )
            if (lockoutEval.isLockedOut) {
                if (lockoutEval.tamperDetected) {
                    securityEventLogger.log(
                        eventType = SecurityEventType.LOCKOUT_TAMPER_DETECTED,
                        severity = SecurityEventSeverity.CRITICAL,
                        detailCode = "PIN_CHANGE_LOCKOUT_MAC_MISMATCH",
                    )
                }
                return AppResult.Failure(
                    AppError.Security("PIN verification temporarily locked (${lockoutEval.remainingSeconds}s remaining)"),
                )
            }

            val unwrapOutcome = unwrapPinSlot(currentCopy, header)
            dbDek = when (unwrapOutcome) {
                is PinUnwrapOutcome.Success -> unwrapOutcome.dbDek
                PinUnwrapOutcome.WrongPin -> {
                    val updatedLockout = BruteForceLockoutPolicy.recordFailure(
                        previous = header.lockoutState,
                        nowEpochMs = nowEpoch,
                        nowElapsedMs = nowElapsed,
                        keystoreProvider = keystoreProvider,
                    )
                    headerStore.writeAtomic(
                        header.copy(lockoutState = updatedLockout, updatedAtEpochMs = nowEpoch),
                    )
                    securityEventLogger.log(
                        eventType = SecurityEventType.AUTH_FAILURE_PIN,
                        severity = SecurityEventSeverity.WARNING,
                        detailCode = "PIN_CHANGE_ATTEMPT_${updatedLockout.failedAttempts}",
                    )
                    if (updatedLockout.lockoutDurationMs > 0L) {
                        securityEventLogger.log(
                            eventType = SecurityEventType.AUTH_LOCKOUT,
                            severity = SecurityEventSeverity.CRITICAL,
                            detailCode = "PIN_CHANGE_LOCKOUT_${updatedLockout.lockoutDurationMs / 1000L}S",
                        )
                    }
                    return AppResult.Failure(AppError.Security("Current PIN is incorrect"))
                }
                PinUnwrapOutcome.KeystoreCorrupted -> {
                    return AppResult.Failure(AppError.Security("Keystore unavailable; use Recovery Key"))
                }
                is PinUnwrapOutcome.Failure -> {
                    return AppResult.Failure(AppError.Security(unwrapOutcome.message))
                }
            }

            val newSlotResult = wrapPinSlot(
                pin = newCopy,
                dbDek = dbDek,
                keyVersion = header.keyVersion,
                kdfParameters = header.kdfParameters.toDomain(),
            )
            val newSlot = when (newSlotResult) {
                is AppResult.Success -> newSlotResult.value
                is AppResult.Failure -> return newSlotResult
            }

            val updatedHeader = header.copy(
                pinSlot = newSlot,
                lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                updatedAtEpochMs = wallClock.nowEpochMs(),
            )
            val writeRes = headerStore.writeAtomic(updatedHeader)
            if (writeRes is AppResult.Success) {
                securityEventLogger.log(
                    eventType = SecurityEventType.PIN_CHANGED,
                    severity = SecurityEventSeverity.INFO,
                    detailCode = "USER_INITIATED",
                )
            }
            writeRes
        } finally {
            Arrays.fill(currentCopy, '\u0000')
            Arrays.fill(newCopy, '\u0000')
            dbDek?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    /**
     * Rotates the underlying 256-bit `DB_DEK` with rollback safety:
     * 1. Verifies unlocked vault, brute-force lockout integrity, current PIN, and Recovery Key.
     * 2. Generates new `DB_DEK`, re-encrypts intake private key, prepares Slots 1 & 4.
     * 3. Writes rekey journal and runs SQLCipher `PRAGMA rekey` via [rekeyHook].
     * 4. If rekey fails, rolls back cleanly leaving existing header & DEK intact.
     * 5. If rekey succeeds, atomically writes new header, clears journal, updates active session DEK,
     *    and deletes biometric/device-credential slots (prompting fresh re-enrollment).
     */
    suspend fun rotateDatabaseKey(
        currentPin: CharArray,
        formattedRecoveryKey: String,
        rekeyHook: DatabaseRekeyHook,
    ): AppResult<Int> {
        val pinCopy = currentPin.copyOf()
        var oldDbDek: ByteArray? = null
        var newDbDek: ByteArray? = null
        var recoveryBytes: ByteArray? = null
        var intakePrivateKey: ByteArray? = null

        return try {
            oldDbDek = vaultKeyProvider.copyActiveDbKeyOrNull()
                ?: return AppResult.Failure(AppError.Security("Vault must be unlocked to rotate DB key"))
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }

            val nowEpoch = wallClock.nowEpochMs()
            val nowElapsed = monotonicClock.elapsedRealtimeMs()
            val lockoutEval = BruteForceLockoutPolicy.evaluate(
                state = header.lockoutState,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                keystoreProvider = keystoreProvider,
            )
            if (lockoutEval.isLockedOut) {
                if (lockoutEval.tamperDetected) {
                    securityEventLogger.log(
                        eventType = SecurityEventType.LOCKOUT_TAMPER_DETECTED,
                        severity = SecurityEventSeverity.CRITICAL,
                        detailCode = "KEY_ROTATION_LOCKOUT_MAC_MISMATCH",
                    )
                }
                return AppResult.Failure(
                    AppError.Security("PIN verification temporarily locked (${lockoutEval.remainingSeconds}s remaining)"),
                )
            }

            when (val pinCheck = unwrapPinSlot(pinCopy, header)) {
                is PinUnwrapOutcome.Success -> Arrays.fill(pinCheck.dbDek, 0.toByte())
                PinUnwrapOutcome.WrongPin -> {
                    val updatedLockout = BruteForceLockoutPolicy.recordFailure(
                        previous = header.lockoutState,
                        nowEpochMs = nowEpoch,
                        nowElapsedMs = nowElapsed,
                        keystoreProvider = keystoreProvider,
                    )
                    headerStore.writeAtomic(
                        header.copy(lockoutState = updatedLockout, updatedAtEpochMs = nowEpoch),
                    )
                    securityEventLogger.log(
                        eventType = SecurityEventType.AUTH_FAILURE_PIN,
                        severity = SecurityEventSeverity.WARNING,
                        detailCode = "KEY_ROTATION_ATTEMPT_${updatedLockout.failedAttempts}",
                    )
                    if (updatedLockout.lockoutDurationMs > 0L) {
                        securityEventLogger.log(
                            eventType = SecurityEventType.AUTH_LOCKOUT,
                            severity = SecurityEventSeverity.CRITICAL,
                            detailCode = "KEY_ROTATION_LOCKOUT_${updatedLockout.lockoutDurationMs / 1000L}S",
                        )
                    }
                    return AppResult.Failure(AppError.Security("Current PIN verification failed"))
                }
                PinUnwrapOutcome.KeystoreCorrupted -> {
                    return AppResult.Failure(AppError.Security("Keystore unavailable; use Recovery Key"))
                }
                is PinUnwrapOutcome.Failure -> {
                    return AppResult.Failure(AppError.Security(pinCheck.message))
                }
            }

            val recDecoded = RecoveryKeyCodec.decode(formattedRecoveryKey)
            recoveryBytes = when (recDecoded) {
                is AppResult.Success -> recDecoded.value
                is AppResult.Failure -> return recDecoded
            }
            val recCheck = unwrapRecoverySlot(recoveryBytes, header)
            when (recCheck) {
                is AppResult.Success -> Arrays.fill(recCheck.value, 0.toByte())
                is AppResult.Failure -> return recCheck
            }

            val candidateNewDek = AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES).also {
                newDbDek = it
            }

            intakePrivateKey = AesGcmCipher.decrypt(
                key = oldDbDek,
                envelope = header.wrappedIntakePrivateKey.toEnvelope(),
                aad = intakePrivateKeyAad(header.keyVersion),
            )

            val nextKeyVersion = header.keyVersion + 1
            val newPinSlot = when (
                val res = wrapPinSlot(pinCopy, candidateNewDek, nextKeyVersion, header.kdfParameters.toDomain())
            ) {
                is AppResult.Success -> res.value
                is AppResult.Failure -> return res
            }
            val now = wallClock.nowEpochMs()
            val newRecoverySlot = wrapRecoverySlot(recoveryBytes, candidateNewDek, nextKeyVersion, now)
            val newWrappedIntakePriv = AesGcmCipher.encrypt(
                key = candidateNewDek,
                plaintext = intakePrivateKey,
                aad = intakePrivateKeyAad(nextKeyVersion),
            )

            val candidateHeader = header.copy(
                keyVersion = nextKeyVersion,
                pinSlot = newPinSlot,
                biometricSlot = null,
                deviceCredentialSlot = null,
                recoverySlot = newRecoverySlot,
                wrappedIntakePrivateKey = newWrappedIntakePriv.toBlob(),
                lockoutState = BruteForceLockoutPolicy.reset(keystoreProvider),
                updatedAtEpochMs = now,
            )

            val journalRes = headerStore.writeRekeyJournal(nextKeyVersion)
            if (journalRes is AppResult.Failure) return journalRes

            val rekeyResult = rekeyHook.rekeyActiveDatabase(candidateNewDek.copyOf())
            if (rekeyResult is AppResult.Failure) {
                headerStore.clearRekeyJournal()
                return rekeyResult
            }

            val writeRes = headerStore.writeAtomic(candidateHeader)
            if (writeRes is AppResult.Failure) {
                // Attempt rollback to old DB_DEK if header write failed
                rekeyHook.rekeyActiveDatabase(oldDbDek.copyOf())
                headerStore.clearRekeyJournal()
                return writeRes
            }

            keystoreProvider.deleteBiometricKey()
            keystoreProvider.deleteDeviceCredentialKey()
            headerStore.clearRekeyJournal()
            vaultSessionManager.replaceActiveDbKey(candidateNewDek.copyOf())
            securityEventLogger.log(
                eventType = SecurityEventType.KEY_ROTATED,
                severity = SecurityEventSeverity.INFO,
                detailCode = "KV_$nextKeyVersion",
            )
            AppResult.Success(nextKeyVersion)
        } catch (t: Throwable) {
            headerStore.clearRekeyJournal()
            AppResult.Failure(AppError.Security("Database key rotation failed", t))
        } finally {
            Arrays.fill(pinCopy, '\u0000')
            oldDbDek?.let { Arrays.fill(it, 0.toByte()) }
            newDbDek?.let { Arrays.fill(it, 0.toByte()) }
            recoveryBytes?.let { Arrays.fill(it, 0.toByte()) }
            intakePrivateKey?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    /**
     * Generates a brand-new 256-bit Recovery Key and atomically replaces Slot 4 while keeping
     * the existing `DB_DEK` and all other slots intact. Requires an unlocked vault with fresh re-auth.
     */
    suspend fun regenerateRecoveryKey(): AppResult<RecoveryKeyCodec.GeneratedRecoveryKey> {
        if (!vaultSessionManager.isReauthFresh()) {
            return AppResult.Failure(AppError.Security("Recent identity verification is required to regenerate the Recovery Key"))
        }
        val dbDek = vaultKeyProvider.copyActiveDbKeyOrNull()
            ?: return AppResult.Failure(AppError.Security("Vault must be unlocked to regenerate the Recovery Key"))
        val generated = RecoveryKeyCodec.generate()
        var succeeded = false
        return try {
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }
            val now = wallClock.nowEpochMs()
            val newRecoverySlot = wrapRecoverySlot(generated.rawKeyBytes, dbDek, header.keyVersion, now)
            val updatedHeader = header.copy(
                recoverySlot = newRecoverySlot,
                updatedAtEpochMs = now,
            )
            when (val writeRes = headerStore.writeAtomic(updatedHeader)) {
                is AppResult.Success -> {
                    succeeded = true
                    securityEventLogger.log(
                        eventType = SecurityEventType.RECOVERY_KEY_CREATED,
                        severity = SecurityEventSeverity.INFO,
                        detailCode = "REGENERATED",
                    )
                    AppResult.Success(generated)
                }
                is AppResult.Failure -> writeRes
            }
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Recovery Key regeneration failed", t))
        } finally {
            Arrays.fill(dbDek, 0.toByte())
            if (!succeeded) {
                generated.wipeRawBytes()
            }
        }
    }

    suspend fun updateInactivityTimeout(seconds: Long): AppResult<Unit> {
        if (!isVaultUnlocked()) {
            return AppResult.Failure(AppError.Security("Vault must be unlocked to update auto-lock timeout"))
        }
        val clamped = seconds.coerceIn(0L, 900L)
        val header = when (val readRes = headerStore.read()) {
            is AppResult.Success -> readRes.value
            is AppResult.Failure -> return readRes
        }
        val res = headerStore.writeAtomic(
            header.copy(
                inactivityTimeoutSeconds = clamped,
                updatedAtEpochMs = wallClock.nowEpochMs(),
            ),
        )
        if (res is AppResult.Success) {
            vaultSessionManager.setInactivityTimeoutSeconds(clamped)
        }
        return res
    }

    // --- EC P-256 Sealed Drop-Box (Works Locked -> Drains Unlocked) ---

    fun sealPayloadToIntakeDropBox(
        plaintextPayload: ByteArray,
        contextTag: String = "SMS_INTAKE_V1",
    ): AppResult<Unit> {
        val header = when (val readRes = headerStore.read()) {
            is AppResult.Success -> readRes.value
            is AppResult.Failure -> return readRes
        }
        val publicKeyBytes = runCatching { decoder.decode(header.intakePublicKeyBase64) }
            .getOrElse { return AppResult.Failure(AppError.Security("Invalid intake public key", it)) }
        val sealed = IntakeDropBox.seal(
            recipientPublicKeyX509 = publicKeyBytes,
            plaintextPayload = plaintextPayload,
            contextTag = contextTag,
            createdAtEpochMs = wallClock.nowEpochMs(),
        )
        return when (sealed) {
            is AppResult.Success -> when (val enq = intakeQueue.enqueueSealed(sealed.value)) {
                is AppResult.Success -> AppResult.Success(Unit)
                is AppResult.Failure -> enq
            }
            is AppResult.Failure -> sealed
        }
    }

    fun drainSealedIntakeDropBox(
        expectedContextTag: String = "SMS_INTAKE_V1",
    ): AppResult<List<AppResult<ByteArray>>> {
        val dbDek = vaultKeyProvider.copyActiveDbKeyOrNull()
            ?: return AppResult.Failure(AppError.Security("Cannot unseal intake drop-box while vault is locked"))
        var privateKey: ByteArray? = null
        return try {
            val header = when (val readRes = headerStore.read()) {
                is AppResult.Success -> readRes.value
                is AppResult.Failure -> return readRes
            }
            privateKey = AesGcmCipher.decrypt(
                key = dbDek,
                envelope = header.wrappedIntakePrivateKey.toEnvelope(),
                aad = intakePrivateKeyAad(header.keyVersion),
            )
            AppResult.Success(intakeQueue.drainAndUnsealAll(privateKey, expectedContextTag))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Failed decrypting intake private key", t))
        } finally {
            Arrays.fill(dbDek, 0.toByte())
            privateKey?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    // --- Internal Slot Wrapping Helpers ---

    private sealed interface PinUnwrapOutcome {
        data class Success(val dbDek: ByteArray) : PinUnwrapOutcome
        data object WrongPin : PinUnwrapOutcome
        data object KeystoreCorrupted : PinUnwrapOutcome
        data class Failure(val message: String) : PinUnwrapOutcome
    }

    private fun wrapPinSlot(
        pin: CharArray,
        dbDek: ByteArray,
        keyVersion: Int,
        kdfParameters: KdfParameters,
    ): AppResult<PinWrappedSlot> {
        val salt = AesGcmCipher.randomBytes(SALT_BYTES)
        val rawKdf = when (val res = passwordKdf.deriveKey(pin, salt, kdfParameters)) {
            is AppResult.Success -> res.value
            is AppResult.Failure -> return res
        }
        val verifyKey = HkdfSha256.deriveKey(rawKdf, salt, PIN_VERIFY_DOMAIN, 32)
        val pinKek = HkdfSha256.deriveKey(rawKdf, salt, PIN_KEK_DOMAIN, 32)
        return try {
            val innerEnv = AesGcmCipher.encrypt(
                key = pinKek,
                plaintext = dbDek,
                aad = pinInnerAad(keyVersion),
            )
            val packedInner = ByteArray(innerEnv.iv.size + innerEnv.ciphertextWithTag.size).apply {
                System.arraycopy(innerEnv.iv, 0, this, 0, innerEnv.iv.size)
                System.arraycopy(innerEnv.ciphertextWithTag, 0, this, innerEnv.iv.size, innerEnv.ciphertextWithTag.size)
            }
            val outerResult = keystoreProvider.wrapWithPinGate(packedInner, pinOuterAad(keyVersion))
            Arrays.fill(packedInner, 0.toByte())

            when (outerResult) {
                is AppResult.Success -> AppResult.Success(
                    PinWrappedSlot(
                        saltBase64 = encoder.encodeToString(salt),
                        verifyKeyBase64 = encoder.encodeToString(verifyKey),
                        innerBlob = null,
                        outerBlob = outerResult.value.toBlob(),
                        hardwareBackedOuterWrap = true,
                    ),
                )
                is AppResult.Failure -> AppResult.Success(
                    PinWrappedSlot(
                        saltBase64 = encoder.encodeToString(salt),
                        verifyKeyBase64 = encoder.encodeToString(verifyKey),
                        innerBlob = innerEnv.toBlob(),
                        outerBlob = null,
                        hardwareBackedOuterWrap = false,
                    ),
                )
            }
        } finally {
            Arrays.fill(rawKdf, 0.toByte())
            Arrays.fill(verifyKey, 0.toByte())
            Arrays.fill(pinKek, 0.toByte())
        }
    }

    private fun unwrapPinSlot(
        pin: CharArray,
        header: VaultHeader,
    ): PinUnwrapOutcome {
        val slot = header.pinSlot
        val salt = runCatching { decoder.decode(slot.saltBase64) }.getOrNull()
            ?: return PinUnwrapOutcome.Failure("Corrupted PIN salt")
        val expectedVerifyKey = runCatching { decoder.decode(slot.verifyKeyBase64) }.getOrNull()
            ?: return PinUnwrapOutcome.Failure("Corrupted PIN verifier")

        val rawKdf = when (val res = passwordKdf.deriveKey(pin, salt, header.kdfParameters.toDomain())) {
            is AppResult.Success -> res.value
            is AppResult.Failure -> return PinUnwrapOutcome.Failure(res.error.message)
        }
        val actualVerifyKey = HkdfSha256.deriveKey(rawKdf, salt, PIN_VERIFY_DOMAIN, 32)
        val pinKek = HkdfSha256.deriveKey(rawKdf, salt, PIN_KEK_DOMAIN, 32)

        return try {
            if (!MessageDigest.isEqual(actualVerifyKey, expectedVerifyKey)) {
                return PinUnwrapOutcome.WrongPin
            }

            val innerEnvelope = if (slot.hardwareBackedOuterWrap && slot.outerBlob != null) {
                val outerUnwrapped = keystoreProvider.unwrapWithPinGate(
                    envelope = slot.outerBlob.toEnvelope(),
                    aad = pinOuterAad(header.keyVersion),
                )
                val packed = when (outerUnwrapped) {
                    is AppResult.Success -> outerUnwrapped.value
                    is AppResult.Failure -> return PinUnwrapOutcome.KeystoreCorrupted
                }
                if (packed.size <= AesGcmCipher.IV_LENGTH_BYTES) {
                    return PinUnwrapOutcome.KeystoreCorrupted
                }
                val iv = packed.copyOfRange(0, AesGcmCipher.IV_LENGTH_BYTES)
                val ct = packed.copyOfRange(AesGcmCipher.IV_LENGTH_BYTES, packed.size)
                Arrays.fill(packed, 0.toByte())
                AesGcmEnvelope(iv = iv, ciphertextWithTag = ct)
            } else {
                slot.innerBlob?.toEnvelope()
                    ?: return PinUnwrapOutcome.KeystoreCorrupted
            }

            val dbDek = AesGcmCipher.decrypt(
                key = pinKek,
                envelope = innerEnvelope,
                aad = pinInnerAad(header.keyVersion),
            )
            PinUnwrapOutcome.Success(dbDek)
        } catch (_: Throwable) {
            PinUnwrapOutcome.WrongPin
        } finally {
            Arrays.fill(rawKdf, 0.toByte())
            Arrays.fill(actualVerifyKey, 0.toByte())
            Arrays.fill(pinKek, 0.toByte())
        }
    }

    private fun wrapRecoverySlot(
        recoveryKeyBytes: ByteArray,
        dbDek: ByteArray,
        keyVersion: Int,
        createdAtEpochMs: Long,
    ): RecoveryWrappedSlot {
        val salt = AesGcmCipher.randomBytes(SALT_BYTES)
        val recoveryKek = HkdfSha256.deriveKey(recoveryKeyBytes, salt, RECOVERY_KEK_DOMAIN, 32)
        return try {
            val env = AesGcmCipher.encrypt(
                key = recoveryKek,
                plaintext = dbDek,
                aad = recoveryAad(keyVersion),
            )
            RecoveryWrappedSlot(
                saltBase64 = encoder.encodeToString(salt),
                ivBase64 = encoder.encodeToString(env.iv),
                ciphertextBase64 = encoder.encodeToString(env.ciphertextWithTag),
                createdAtEpochMs = createdAtEpochMs,
            )
        } finally {
            Arrays.fill(recoveryKek, 0.toByte())
        }
    }

    private fun unwrapRecoverySlot(
        recoveryKeyBytes: ByteArray,
        header: VaultHeader,
    ): AppResult<ByteArray> {
        val slot = header.recoverySlot
        val salt = runCatching { decoder.decode(slot.saltBase64) }.getOrNull()
            ?: return AppResult.Failure(AppError.Security("Corrupted recovery slot"))
        val iv = runCatching { decoder.decode(slot.ivBase64) }.getOrNull()
            ?: return AppResult.Failure(AppError.Security("Corrupted recovery slot"))
        val ct = runCatching { decoder.decode(slot.ciphertextBase64) }.getOrNull()
            ?: return AppResult.Failure(AppError.Security("Corrupted recovery slot"))

        val recoveryKek = HkdfSha256.deriveKey(recoveryKeyBytes, salt, RECOVERY_KEK_DOMAIN, 32)
        return try {
            val dbDek = AesGcmCipher.decrypt(
                key = recoveryKek,
                envelope = AesGcmEnvelope(iv = iv, ciphertextWithTag = ct),
                aad = recoveryAad(header.keyVersion),
            )
            AppResult.Success(dbDek)
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Recovery key does not match this vault", t))
        } finally {
            Arrays.fill(recoveryKek, 0.toByte())
        }
    }

    private fun AesGcmEnvelope.toBlob(): WrappedBlob = WrappedBlob(
        ivBase64 = encoder.encodeToString(iv),
        ciphertextBase64 = encoder.encodeToString(ciphertextWithTag),
    )

    private fun WrappedBlob.toEnvelope(): AesGcmEnvelope = AesGcmEnvelope(
        iv = decoder.decode(ivBase64),
        ciphertextWithTag = decoder.decode(ciphertextBase64),
    )

    private fun pinInnerAad(keyVersion: Int): ByteArray =
        "cashflow-slot1-inner-v1|kv=$keyVersion".toByteArray(StandardCharsets.UTF_8)

    private fun pinOuterAad(keyVersion: Int): ByteArray =
        "cashflow-slot1-outer-v1|kv=$keyVersion".toByteArray(StandardCharsets.UTF_8)

    private fun recoveryAad(keyVersion: Int): ByteArray =
        "cashflow-slot4-recovery-v1|kv=$keyVersion".toByteArray(StandardCharsets.UTF_8)

    private fun intakePrivateKeyAad(keyVersion: Int): ByteArray =
        "cashflow-intake-privkey-v1|kv=$keyVersion".toByteArray(StandardCharsets.UTF_8)

    private fun pinFailureMessage(reason: PinValidationFailure): String = when (reason) {
        PinValidationFailure.TOO_SHORT -> "PIN or passphrase must be at least ${PinPolicy.MIN_LENGTH} characters"
        PinValidationFailure.TOO_LONG -> "Passphrase cannot exceed ${PinPolicy.MAX_LENGTH} characters"
        PinValidationFailure.BLANK_OR_WHITESPACE_ONLY -> "PIN or passphrase cannot be blank"
        PinValidationFailure.ALL_CHARACTERS_IDENTICAL -> "Choose a stronger PIN without all identical characters"
        PinValidationFailure.SIMPLE_NUMERIC_SEQUENCE -> "Choose a stronger PIN without sequential digits like 12345678"
    }

    companion object {
        private const val TAG = "VaultManager"
        private const val SALT_BYTES = 32
        private val PIN_VERIFY_DOMAIN = "cashflow-pin-verify-v1".toByteArray(StandardCharsets.UTF_8)
        private val PIN_KEK_DOMAIN = "cashflow-pin-kek-v1".toByteArray(StandardCharsets.UTF_8)
        private val RECOVERY_KEK_DOMAIN = "cashflow-recovery-v1".toByteArray(StandardCharsets.UTF_8)
    }
}
