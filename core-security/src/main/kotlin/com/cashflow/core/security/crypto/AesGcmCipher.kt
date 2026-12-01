package com.cashflow.core.security.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class AesGcmEnvelope(
    val iv: ByteArray,
    val ciphertextWithTag: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AesGcmEnvelope) return false
        return iv.contentEquals(other.iv) && ciphertextWithTag.contentEquals(other.ciphertextWithTag)
    }

    override fun hashCode(): Int = 31 * iv.contentHashCode() + ciphertextWithTag.contentHashCode()
}

/**
 * Standard JCA AES-256-GCM AEAD wrapper with fresh 96-bit IVs, 128-bit auth tags,
 * and mandatory Associated Authenticated Data (AAD) binding.
 */
object AesGcmCipher {
    const val KEY_LENGTH_BYTES = 32
    const val IV_LENGTH_BYTES = 12
    const val TAG_LENGTH_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    fun randomBytes(length: Int): ByteArray {
        require(length > 0) { "Length must be positive" }
        return ByteArray(length).also { secureRandom.nextBytes(it) }
    }

    fun encrypt(
        key: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
        iv: ByteArray = randomBytes(IV_LENGTH_BYTES),
    ): AesGcmEnvelope {
        require(key.size == KEY_LENGTH_BYTES) { "AES-256 requires a 32-byte key" }
        require(iv.size == IV_LENGTH_BYTES) { "GCM requires a 96-bit (12-byte) IV" }
        require(aad.isNotEmpty()) { "AAD must be non-empty for domain binding" }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        val keySpec = SecretKeySpec(key, "AES")
        val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return AesGcmEnvelope(iv = iv.copyOf(), ciphertextWithTag = ciphertext)
    }

    fun decrypt(
        key: ByteArray,
        envelope: AesGcmEnvelope,
        aad: ByteArray,
    ): ByteArray {
        require(key.size == KEY_LENGTH_BYTES) { "AES-256 requires a 32-byte key" }
        require(envelope.iv.size == IV_LENGTH_BYTES) { "GCM requires a 96-bit (12-byte) IV" }
        require(aad.isNotEmpty()) { "AAD must be non-empty for domain binding" }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        val keySpec = SecretKeySpec(key, "AES")
        val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, envelope.iv)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
        cipher.updateAAD(aad)
        return cipher.doFinal(envelope.ciphertextWithTag)
    }
}
