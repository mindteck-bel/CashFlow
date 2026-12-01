package com.cashflow.core.security.crypto

import java.util.Arrays
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ceil

/**
 * RFC 5869 HKDF-SHA256 key derivation for strict domain separation across
 * PIN verification keys, PIN KEKs, Recovery KEKs, Intake Drop-Box keys, and Backup KEKs.
 */
object HkdfSha256 {
    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val HASH_LEN = 32

    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(HASH_LEN) else salt
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(effectiveSalt, HMAC_ALGORITHM))
        return mac.doFinal(ikm)
    }

    fun expand(prk: ByteArray, info: ByteArray, outputLengthBytes: Int): ByteArray {
        require(outputLengthBytes in 1..(255 * HASH_LEN)) {
            "HKDF output length must be in 1..${255 * HASH_LEN}"
        }
        val blocks = ceil(outputLengthBytes.toDouble() / HASH_LEN).toInt()
        val okm = ByteArray(outputLengthBytes)
        var previousBlock = ByteArray(0)
        var offset = 0

        try {
            for (counter in 1..blocks) {
                val mac = Mac.getInstance(HMAC_ALGORITHM)
                mac.init(SecretKeySpec(prk, HMAC_ALGORITHM))
                if (previousBlock.isNotEmpty()) {
                    mac.update(previousBlock)
                }
                if (info.isNotEmpty()) {
                    mac.update(info)
                }
                mac.update(counter.toByte())
                val currentBlock = mac.doFinal()
                val copyLen = minOf(HASH_LEN, outputLengthBytes - offset)
                System.arraycopy(currentBlock, 0, okm, offset, copyLen)
                offset += copyLen
                Arrays.fill(previousBlock, 0.toByte())
                previousBlock = currentBlock
            }
            return okm
        } finally {
            Arrays.fill(previousBlock, 0.toByte())
        }
    }

    fun deriveKey(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        outputLengthBytes: Int = 32,
    ): ByteArray {
        val prk = extract(salt = salt, ikm = ikm)
        return try {
            expand(prk = prk, info = info, outputLengthBytes = outputLengthBytes)
        } finally {
            Arrays.fill(prk, 0.toByte())
        }
    }
}
