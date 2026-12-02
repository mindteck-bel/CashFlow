package com.cashflow.core.security

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class Argon2idPasswordKdfTest {

    private val kdf = Argon2idPasswordKdf()
    private val fastTestParams = KdfParameters(
        memoryKiB = KdfParameters.MIN_MEMORY_KIB,
        iterations = 2,
        parallelism = 1,
        outputLengthBytes = 64,
    )

    @Test
    fun `deriveKey produces deterministic output for identical PIN and salt and differs on salt change`() {
        val saltA = ByteArray(32) { it.toByte() }
        val saltB = ByteArray(32) { (it + 1).toByte() }

        val first = kdf.deriveKey("12345678".toCharArray(), saltA, fastTestParams).getOrNull()!!
        val second = kdf.deriveKey("12345678".toCharArray(), saltA, fastTestParams).getOrNull()!!
        val differentSalt = kdf.deriveKey("12345678".toCharArray(), saltB, fastTestParams).getOrNull()!!
        val differentPin = kdf.deriveKey("87654321".toCharArray(), saltA, fastTestParams).getOrNull()!!

        assertThat(first).hasLength(64)
        assertThat(kdf.constantTimeEquals(first, second)).isTrue()
        assertThat(kdf.constantTimeEquals(first, differentSalt)).isFalse()
        assertThat(kdf.constantTimeEquals(first, differentPin)).isFalse()
    }

    @Test
    fun `deriveKey accepts 6-digit mPIN and rejects PINs shorter than 6 characters and short salts`() {
        val validSalt = ByteArray(32) { 7 }
        val validMpin = kdf.deriveKey("482910".toCharArray(), validSalt, fastTestParams)
        assertThat(validMpin.isSuccess).isTrue()

        val shortPin = kdf.deriveKey("12345".toCharArray(), validSalt, fastTestParams)
        assertThat(shortPin.isFailure).isTrue()
        assertThat(shortPin.errorOrNull()?.code).isEqualTo("PIN_TOO_SHORT")

        val shortSalt = kdf.deriveKey("12345678".toCharArray(), ByteArray(8), fastTestParams)
        assertThat(shortSalt.isFailure).isTrue()
        assertThat(shortSalt.errorOrNull()?.code).isEqualTo("INVALID_SALT")
    }
}
