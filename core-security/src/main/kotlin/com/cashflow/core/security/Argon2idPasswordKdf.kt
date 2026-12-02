package com.cashflow.core.security

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-JVM RFC 9106 Argon2id implementation backed by BouncyCastle.
 * Avoids native JNI / 16 KB ELF page-size alignment risks on Android 15+ while
 * remaining 100% deterministic and directly testable on JVM hosts.
 */
@Singleton
class Argon2idPasswordKdf @Inject constructor() : PasswordKdf {

    override val algorithmName: String = "ARGON2ID"

    override fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        parameters: KdfParameters,
    ): AppResult<ByteArray> {
        if (password.size < MIN_PIN_LENGTH) {
            return AppResult.Failure(
                AppError.ValidationError(
                    code = "PIN_TOO_SHORT",
                    userMessage = "PIN must be at least $MIN_PIN_LENGTH characters.",
                ),
            )
        }
        if (salt.size < MIN_SALT_BYTES) {
            return AppResult.Failure(
                AppError.CryptoFailure(code = "INVALID_SALT"),
            )
        }

        val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password))
        val passwordBytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(passwordBytes)
        if (byteBuffer.hasArray()) {
            Arrays.fill(byteBuffer.array(), 0.toByte())
        }

        return try {
            val argonParams = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt)
                .withMemoryAsKB(parameters.memoryKiB)
                .withIterations(parameters.iterations)
                .withParallelism(parameters.parallelism)
                .build()

            val generator = Argon2BytesGenerator()
            generator.init(argonParams)

            val output = ByteArray(parameters.outputLengthBytes)
            generator.generateBytes(passwordBytes, output, 0, output.size)
            AppResult.Success(output)
        } catch (_: Throwable) {
            AppResult.Failure(AppError.CryptoFailure(code = "ARGON2ID_FAILURE"))
        } finally {
            Arrays.fill(passwordBytes, 0.toByte())
        }
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    companion object {
        const val MIN_PIN_LENGTH = PinPolicy.MIN_LENGTH
        const val MIN_SALT_BYTES = 16
    }
}
