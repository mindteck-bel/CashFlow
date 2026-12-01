package com.cashflow.core.security.crypto

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays

/**
 * Hardware-independent 256-bit Recovery Key codec using Crockford Base32
 * (zero ambiguous 0/O/1/I/L characters) plus a 20-bit SHA-256 checksum.
 *
 * Format: 52 data chars (256 bits + 4 zero pad bits) + 4 checksum chars = 56 chars,
 * grouped into 8 groups of 7 characters (`XXXXXXX-XXXXXXX-...`).
 */
object RecoveryKeyCodec {
    const val KEY_BYTES = 32
    const val GROUP_COUNT = 8
    const val GROUP_LENGTH = 7
    private const val DATA_CHARS = 52
    private const val CHECKSUM_CHARS = 4
    private const val TOTAL_CHARS = DATA_CHARS + CHECKSUM_CHARS

    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val CHECKSUM_DOMAIN = "cashflow-recovery-chk-v1".toByteArray(StandardCharsets.UTF_8)
    private val DECODE_MAP = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { index, c ->
            this[c.code] = index
            this[c.lowercaseChar().code] = index
        }
        this['O'.code] = 0; this['o'.code] = 0
        this['I'.code] = 1; this['i'.code] = 1
        this['L'.code] = 1; this['l'.code] = 1
    }

    data class GeneratedRecoveryKey(
        val rawKeyBytes: ByteArray,
        val formattedCode: String,
        val groups: List<String>,
    ) {
        fun wipeRawBytes() {
            Arrays.fill(rawKeyBytes, 0.toByte())
        }

        override fun toString(): String =
            "GeneratedRecoveryKey(groupCount=${groups.size}, secret=[REDACTED])"
    }

    fun generate(): GeneratedRecoveryKey {
        val raw = AesGcmCipher.randomBytes(KEY_BYTES)
        val formatted = encode(raw)
        return GeneratedRecoveryKey(
            rawKeyBytes = raw,
            formattedCode = formatted,
            groups = formatted.split('-'),
        )
    }

    fun encode(rawKeyBytes: ByteArray): String {
        require(rawKeyBytes.size == KEY_BYTES) { "Recovery key must be exactly 32 bytes (256 bits)" }
        val dataPart = encodeBitsToBase32(rawKeyBytes, DATA_CHARS)
        val checksumPart = computeChecksumChars(rawKeyBytes)
        val combined = dataPart + checksumPart
        return combined.chunked(GROUP_LENGTH).joinToString("-")
    }

    fun decode(formattedInput: String): AppResult<ByteArray> {
        val cleaned = buildString(TOTAL_CHARS) {
            for (ch in formattedInput) {
                if (ch == '-' || ch.isWhitespace()) continue
                append(ch)
            }
        }
        if (cleaned.length != TOTAL_CHARS) {
            return AppResult.Failure(
                AppError.Validation("Recovery key must contain $TOTAL_CHARS characters across $GROUP_COUNT groups"),
            )
        }

        val values = IntArray(TOTAL_CHARS)
        for (i in 0 until TOTAL_CHARS) {
            val code = cleaned[i].code
            val mapped = if (code in DECODE_MAP.indices) DECODE_MAP[code] else -1
            if (mapped < 0) {
                return AppResult.Failure(
                    AppError.Validation("Recovery key contains an invalid character"),
                )
            }
            values[i] = mapped
        }

        val rawBytes = ByteArray(KEY_BYTES)
        var bitBuffer = 0
        var bitsInBuffer = 0
        var outIndex = 0
        for (i in 0 until DATA_CHARS) {
            bitBuffer = (bitBuffer shl 5) or values[i]
            bitsInBuffer += 5
            while (bitsInBuffer >= 8 && outIndex < KEY_BYTES) {
                bitsInBuffer -= 8
                rawBytes[outIndex++] = ((bitBuffer ushr bitsInBuffer) and 0xFF).toByte()
            }
        }
        val remainingMask = (1 shl bitsInBuffer) - 1
        if ((bitBuffer and remainingMask) != 0) {
            Arrays.fill(rawBytes, 0.toByte())
            return AppResult.Failure(AppError.Validation("Recovery key checksum verification failed"))
        }

        val expectedChecksum = computeChecksumChars(rawBytes)
        val providedChecksum = buildString(CHECKSUM_CHARS) {
            for (i in DATA_CHARS until TOTAL_CHARS) {
                append(ALPHABET[values[i]])
            }
        }
        val matches = MessageDigest.isEqual(
            expectedChecksum.toByteArray(StandardCharsets.US_ASCII),
            providedChecksum.toByteArray(StandardCharsets.US_ASCII),
        )
        if (!matches) {
            Arrays.fill(rawBytes, 0.toByte())
            return AppResult.Failure(AppError.Validation("Recovery key checksum verification failed"))
        }

        return AppResult.Success(rawBytes)
    }

    fun normalizeGroup(input: String): String = buildString {
        for (ch in input.trim()) {
            if (ch == '-' || ch.isWhitespace()) continue
            val code = ch.code
            val mapped = if (code in DECODE_MAP.indices) DECODE_MAP[code] else -1
            if (mapped >= 0) {
                append(ALPHABET[mapped])
            } else {
                append(ch.uppercaseChar())
            }
        }
    }

    fun pickVerificationGroupIndices(count: Int = 2, random: SecureRandom = SecureRandom()): List<Int> {
        require(count in 1..GROUP_COUNT)
        val pool = (0 until GROUP_COUNT).toMutableList()
        val selected = mutableListOf<Int>()
        repeat(count) {
            val pick = random.nextInt(pool.size)
            selected += pool.removeAt(pick)
        }
        return selected.sorted()
    }

    private fun computeChecksumChars(rawKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(CHECKSUM_DOMAIN)
            update(rawKeyBytes)
        }.digest()
        // Take top 20 bits -> 4 Crockford Base32 characters
        val top20Bits = ((digest[0].toInt() and 0xFF) shl 12) or
            ((digest[1].toInt() and 0xFF) shl 4) or
            ((digest[2].toInt() and 0xF0) ushr 4)
        return buildString(CHECKSUM_CHARS) {
            append(ALPHABET[(top20Bits ushr 15) and 0x1F])
            append(ALPHABET[(top20Bits ushr 10) and 0x1F])
            append(ALPHABET[(top20Bits ushr 5) and 0x1F])
            append(ALPHABET[top20Bits and 0x1F])
        }
    }

    private fun encodeBitsToBase32(bytes: ByteArray, targetChars: Int): String {
        val out = StringBuilder(targetChars)
        var bitBuffer = 0
        var bitsInBuffer = 0
        for (b in bytes) {
            bitBuffer = (bitBuffer shl 8) or (b.toInt() and 0xFF)
            bitsInBuffer += 8
            while (bitsInBuffer >= 5) {
                bitsInBuffer -= 5
                out.append(ALPHABET[(bitBuffer ushr bitsInBuffer) and 0x1F])
            }
        }
        if (bitsInBuffer > 0) {
            out.append(ALPHABET[(bitBuffer shl (5 - bitsInBuffer)) and 0x1F])
        }
        return out.toString()
    }
}
