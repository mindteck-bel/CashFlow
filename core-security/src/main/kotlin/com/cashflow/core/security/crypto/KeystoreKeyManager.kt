package com.cashflow.core.security.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Abstraction over Android Keystore StrongBox/TEE hardware-backed keys so production code
 * uses real AndroidKeyStore while JVM/Robolectric tests can run deterministic key lifecycle
 * and invalidation tests without mocking cryptography.
 */
interface KeystoreProvider {
    val isHardwareBacked: Boolean

    fun hasPinGateKey(): Boolean
    fun wrapWithPinGate(plaintext: ByteArray, aad: ByteArray): AppResult<AesGcmEnvelope>
    fun unwrapWithPinGate(envelope: AesGcmEnvelope, aad: ByteArray): AppResult<ByteArray>
    fun regeneratePinGateKey(): AppResult<Unit>

    fun computeStateMac(data: ByteArray): ByteArray
    fun verifyStateMac(data: ByteArray, expectedMac: ByteArray): Boolean

    fun createBiometricEncryptCipher(): AppResult<Cipher>
    fun createBiometricDecryptCipher(iv: ByteArray): AppResult<Cipher>
    fun deleteBiometricKey()

    fun createDeviceCredentialEncryptCipher(): AppResult<Cipher>
    fun createDeviceCredentialDecryptCipher(iv: ByteArray): AppResult<Cipher>
    fun deleteDeviceCredentialKey()
}

sealed interface KeystoreCipherError {
    data object KeyInvalidated : KeystoreCipherError
    data object KeyMissing : KeystoreCipherError
}

/**
 * Production Android Keystore implementation with StrongBox (API 28+) and graceful TEE fallback.
 */
class AndroidKeystoreKeyManager : KeystoreProvider {

    override val isHardwareBacked: Boolean = true

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun hasPinGateKey(): Boolean = runCatching {
        keyStore().containsAlias(ALIAS_PIN_GATE)
    }.getOrDefault(false)

    override fun wrapWithPinGate(plaintext: ByteArray, aad: ByteArray): AppResult<AesGcmEnvelope> = try {
        val key = getOrCreateAesKey(ALIAS_PIN_GATE, authMode = AuthMode.NONE)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        AppResult.Success(AesGcmEnvelope(iv = cipher.iv.copyOf(), ciphertextWithTag = ciphertext))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Keystore PIN gate wrap failed", t))
    }

    override fun unwrapWithPinGate(envelope: AesGcmEnvelope, aad: ByteArray): AppResult<ByteArray> = try {
        val ks = keyStore()
        val key = ks.getKey(ALIAS_PIN_GATE, null) as? SecretKey
            ?: return AppResult.Failure(AppError.Security("Keystore PIN gate key missing"))
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmCipher.TAG_LENGTH_BITS, envelope.iv))
        cipher.updateAAD(aad)
        AppResult.Success(cipher.doFinal(envelope.ciphertextWithTag))
    } catch (t: KeyPermanentlyInvalidatedException) {
        AppResult.Failure(AppError.Security("KEY_INVALIDATED", t))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Keystore PIN gate unwrap failed", t))
    }

    override fun regeneratePinGateKey(): AppResult<Unit> = try {
        deleteAlias(ALIAS_PIN_GATE)
        getOrCreateAesKey(ALIAS_PIN_GATE, authMode = AuthMode.NONE)
        AppResult.Success(Unit)
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Failed regenerating Keystore PIN gate key", t))
    }

    override fun computeStateMac(data: ByteArray): ByteArray {
        val key = getOrCreateHmacKey(ALIAS_STATE_MAC)
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(key)
        return mac.doFinal(data)
    }

    override fun verifyStateMac(data: ByteArray, expectedMac: ByteArray): Boolean = try {
        val actual = computeStateMac(data)
        java.security.MessageDigest.isEqual(actual, expectedMac)
    } catch (_: Throwable) {
        false
    }

    override fun createBiometricEncryptCipher(): AppResult<Cipher> = try {
        deleteAlias(ALIAS_BIO_KEK)
        val key = getOrCreateAesKey(ALIAS_BIO_KEK, authMode = AuthMode.BIOMETRIC_STRONG)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        AppResult.Success(cipher)
    } catch (t: KeyPermanentlyInvalidatedException) {
        deleteAlias(ALIAS_BIO_KEK)
        AppResult.Failure(AppError.Security(KEY_INVALIDATED_CODE, t))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Failed initializing biometric encrypt cipher", t))
    }

    override fun createBiometricDecryptCipher(iv: ByteArray): AppResult<Cipher> = try {
        val key = keyStore().getKey(ALIAS_BIO_KEK, null) as? SecretKey
            ?: return AppResult.Failure(AppError.Security(KEY_MISSING_CODE))
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmCipher.TAG_LENGTH_BITS, iv))
        AppResult.Success(cipher)
    } catch (t: KeyPermanentlyInvalidatedException) {
        deleteAlias(ALIAS_BIO_KEK)
        AppResult.Failure(AppError.Security(KEY_INVALIDATED_CODE, t))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Failed initializing biometric decrypt cipher", t))
    }

    override fun deleteBiometricKey() {
        deleteAlias(ALIAS_BIO_KEK)
    }

    override fun createDeviceCredentialEncryptCipher(): AppResult<Cipher> = try {
        deleteAlias(ALIAS_DEVCRED_KEK)
        val key = getOrCreateAesKey(ALIAS_DEVCRED_KEK, authMode = AuthMode.DEVICE_CREDENTIAL)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        AppResult.Success(cipher)
    } catch (t: KeyPermanentlyInvalidatedException) {
        deleteAlias(ALIAS_DEVCRED_KEK)
        AppResult.Failure(AppError.Security(KEY_INVALIDATED_CODE, t))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Failed initializing device credential encrypt cipher", t))
    }

    override fun createDeviceCredentialDecryptCipher(iv: ByteArray): AppResult<Cipher> = try {
        val key = keyStore().getKey(ALIAS_DEVCRED_KEK, null) as? SecretKey
            ?: return AppResult.Failure(AppError.Security(KEY_MISSING_CODE))
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AesGcmCipher.TAG_LENGTH_BITS, iv))
        AppResult.Success(cipher)
    } catch (t: KeyPermanentlyInvalidatedException) {
        deleteAlias(ALIAS_DEVCRED_KEK)
        AppResult.Failure(AppError.Security(KEY_INVALIDATED_CODE, t))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Failed initializing device credential decrypt cipher", t))
    }

    override fun deleteDeviceCredentialKey() {
        deleteAlias(ALIAS_DEVCRED_KEK)
    }

    private enum class AuthMode { NONE, BIOMETRIC_STRONG, DEVICE_CREDENTIAL }

    private fun getOrCreateAesKey(alias: String, authMode: AuthMode): SecretKey {
        val ks = keyStore()
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return generateAesKey(alias, authMode, useStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
    }

    private fun generateAesKey(alias: String, authMode: AuthMode, useStrongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)

        when (authMode) {
            AuthMode.NONE -> Unit
            AuthMode.BIOMETRIC_STRONG -> {
                builder.setUserAuthenticationRequired(true)
                builder.setInvalidatedByBiometricEnrollment(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                } else {
                    @Suppress("DEPRECATION")
                    builder.setUserAuthenticationValidityDurationSeconds(-1)
                }
            }
            AuthMode.DEVICE_CREDENTIAL -> {
                builder.setUserAuthenticationRequired(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.setUserAuthenticationParameters(
                        0,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    builder.setUserAuthenticationValidityDurationSeconds(30)
                }
            }
        }

        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }

        return try {
            generator.init(builder.build())
            generator.generateKey()
        } catch (e: Throwable) {
            if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                e is StrongBoxUnavailableException
            ) {
                generateAesKey(alias, authMode, useStrongBox = false)
            } else {
                throw e
            }
        }
    }

    private fun getOrCreateHmacKey(alias: String): SecretKey {
        val ks = keyStore()
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun deleteAlias(alias: String) {
        runCatching {
            val ks = keyStore()
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val HMAC_SHA256 = "HmacSHA256"

        const val ALIAS_PIN_GATE = "cashflow_ks_pin_gate"
        const val ALIAS_BIO_KEK = "cashflow_ks_bio_kek"
        const val ALIAS_DEVCRED_KEK = "cashflow_ks_devcred_kek"
        const val ALIAS_STATE_MAC = "cashflow_ks_state_mac"

        const val KEY_INVALIDATED_CODE = "KEY_PERMANENTLY_INVALIDATED"
        const val KEY_MISSING_CODE = "KEY_MISSING"
    }
}

/**
 * Software-backed [KeystoreProvider] using real JCA AES-256-GCM and HmacSHA256 keys,
 * intended for JVM/Robolectric security tests (including simulated biometric key invalidation
 * and Keystore wipe recovery).
 */
class InMemoryKeystoreProvider : KeystoreProvider {
    override val isHardwareBacked: Boolean = false

    private val keys = ConcurrentHashMap<String, ByteArray>()
    @Volatile
    var simulateBiometricKeyInvalidated: Boolean = false
    @Volatile
    var simulatePinGateWiped: Boolean = false

    override fun hasPinGateKey(): Boolean =
        !simulatePinGateWiped && keys.containsKey(AndroidKeystoreKeyManager.ALIAS_PIN_GATE)

    override fun wrapWithPinGate(plaintext: ByteArray, aad: ByteArray): AppResult<AesGcmEnvelope> {
        val key = keys.computeIfAbsent(AndroidKeystoreKeyManager.ALIAS_PIN_GATE) {
            AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES)
        }
        return AppResult.Success(AesGcmCipher.encrypt(key, plaintext, aad))
    }

    override fun unwrapWithPinGate(envelope: AesGcmEnvelope, aad: ByteArray): AppResult<ByteArray> {
        if (simulatePinGateWiped) {
            return AppResult.Failure(AppError.Security("Keystore PIN gate key missing"))
        }
        val key = keys[AndroidKeystoreKeyManager.ALIAS_PIN_GATE]
            ?: return AppResult.Failure(AppError.Security("Keystore PIN gate key missing"))
        return try {
            AppResult.Success(AesGcmCipher.decrypt(key, envelope, aad))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Keystore PIN gate unwrap failed", t))
        }
    }

    override fun regeneratePinGateKey(): AppResult<Unit> {
        simulatePinGateWiped = false
        keys[AndroidKeystoreKeyManager.ALIAS_PIN_GATE] = AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES)
        return AppResult.Success(Unit)
    }

    override fun computeStateMac(data: ByteArray): ByteArray {
        val key = keys.computeIfAbsent(AndroidKeystoreKeyManager.ALIAS_STATE_MAC) {
            AesGcmCipher.randomBytes(32)
        }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    override fun verifyStateMac(data: ByteArray, expectedMac: ByteArray): Boolean {
        val actual = computeStateMac(data)
        return java.security.MessageDigest.isEqual(actual, expectedMac)
    }

    override fun createBiometricEncryptCipher(): AppResult<Cipher> {
        simulateBiometricKeyInvalidated = false
        val rawKey = AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES)
        keys[AndroidKeystoreKeyManager.ALIAS_BIO_KEK] = rawKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"))
        return AppResult.Success(cipher)
    }

    override fun createBiometricDecryptCipher(iv: ByteArray): AppResult<Cipher> {
        if (simulateBiometricKeyInvalidated) {
            keys.remove(AndroidKeystoreKeyManager.ALIAS_BIO_KEK)
            return AppResult.Failure(AppError.Security(AndroidKeystoreKeyManager.KEY_INVALIDATED_CODE))
        }
        val rawKey = keys[AndroidKeystoreKeyManager.ALIAS_BIO_KEK]
            ?: return AppResult.Failure(AppError.Security(AndroidKeystoreKeyManager.KEY_MISSING_CODE))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(rawKey, "AES"),
            GCMParameterSpec(AesGcmCipher.TAG_LENGTH_BITS, iv),
        )
        return AppResult.Success(cipher)
    }

    override fun deleteBiometricKey() {
        keys.remove(AndroidKeystoreKeyManager.ALIAS_BIO_KEK)
    }

    override fun createDeviceCredentialEncryptCipher(): AppResult<Cipher> {
        val rawKey = AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES)
        keys[AndroidKeystoreKeyManager.ALIAS_DEVCRED_KEK] = rawKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"))
        return AppResult.Success(cipher)
    }

    override fun createDeviceCredentialDecryptCipher(iv: ByteArray): AppResult<Cipher> {
        val rawKey = keys[AndroidKeystoreKeyManager.ALIAS_DEVCRED_KEK]
            ?: return AppResult.Failure(AppError.Security(AndroidKeystoreKeyManager.KEY_MISSING_CODE))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(rawKey, "AES"),
            GCMParameterSpec(AesGcmCipher.TAG_LENGTH_BITS, iv),
        )
        return AppResult.Success(cipher)
    }

    override fun deleteDeviceCredentialKey() {
        keys.remove(AndroidKeystoreKeyManager.ALIAS_DEVCRED_KEK)
    }

    fun wipeAllKeys() {
        keys.clear()
        simulatePinGateWiped = true
    }
}
