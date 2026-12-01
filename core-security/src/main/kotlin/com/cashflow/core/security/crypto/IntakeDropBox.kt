package com.cashflow.core.security.crypto

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import java.util.Base64
import java.util.UUID
import javax.crypto.KeyAgreement

data class IntakeKeyPairMaterial(
    val publicKeyX509: ByteArray,
    val privateKeyPkcs8: ByteArray,
) {
    fun wipePrivateKey() {
        Arrays.fill(privateKeyPkcs8, 0.toByte())
    }

    override fun toString(): String =
        "IntakeKeyPairMaterial(publicKeyBytes=${publicKeyX509.size}, privateKey=[REDACTED])"
}

@Serializable
data class SealedDropBoxEnvelope(
    val formatVersion: Int = 1,
    val contextTag: String,
    val ephemeralPublicKeyBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
    val createdAtEpochMs: Long,
)

/**
 * EC P-256 Asymmetric Sealed Drop-Box (ephemeral ECDH + HKDF-SHA256 + AES-256-GCM).
 *
 * Allows locked-state background SMS capture to seal incoming financial SMS payloads
 * using only the public key stored in `vault_header.bin`. The corresponding private key
 * stays encrypted under `DB_DEK` and can never be read while the vault is locked.
 */
object IntakeDropBox {
    private const val CURVE_NAME = "secp256r1"
    private val HKDF_INFO = "cashflow-intake-dropbox-v1".toByteArray(StandardCharsets.UTF_8)
    private val json = Json { ignoreUnknownKeys = true }

    fun generateKeyPair(): IntakeKeyPairMaterial {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(CURVE_NAME))
        val pair = generator.generateKeyPair()
        return IntakeKeyPairMaterial(
            publicKeyX509 = pair.public.encoded,
            privateKeyPkcs8 = pair.private.encoded,
        )
    }

    fun seal(
        recipientPublicKeyX509: ByteArray,
        plaintextPayload: ByteArray,
        contextTag: String = "SMS_INTAKE_V1",
        createdAtEpochMs: Long = System.currentTimeMillis(),
    ): AppResult<SealedDropBoxEnvelope> {
        return try {
            val keyFactory = KeyFactory.getInstance("EC")
            val recipientPublicKey = keyFactory.generatePublic(X509EncodedKeySpec(recipientPublicKeyX509))

            val ephemeralGenerator = KeyPairGenerator.getInstance("EC")
            ephemeralGenerator.initialize(ECGenParameterSpec(CURVE_NAME))
            val ephemeralPair = ephemeralGenerator.generateKeyPair()
            val ephemeralPubDer = ephemeralPair.public.encoded

            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(ephemeralPair.private)
            agreement.doPhase(recipientPublicKey, true)
            val sharedSecret = agreement.generateSecret()

            val aesKey = HkdfSha256.deriveKey(
                ikm = sharedSecret,
                salt = ephemeralPubDer,
                info = HKDF_INFO,
                outputLengthBytes = AesGcmCipher.KEY_LENGTH_BYTES,
            )
            try {
                val aad = buildAad(ephemeralPubDer, contextTag)
                val encrypted = AesGcmCipher.encrypt(
                    key = aesKey,
                    plaintext = plaintextPayload,
                    aad = aad,
                )
                val encoder = Base64.getEncoder()
                AppResult.Success(
                    SealedDropBoxEnvelope(
                        formatVersion = 1,
                        contextTag = contextTag,
                        ephemeralPublicKeyBase64 = encoder.encodeToString(ephemeralPubDer),
                        ivBase64 = encoder.encodeToString(encrypted.iv),
                        ciphertextBase64 = encoder.encodeToString(encrypted.ciphertextWithTag),
                        createdAtEpochMs = createdAtEpochMs,
                    ),
                )
            } finally {
                Arrays.fill(sharedSecret, 0.toByte())
                Arrays.fill(aesKey, 0.toByte())
            }
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Failed to seal intake payload", t))
        }
    }

    fun unseal(
        recipientPrivateKeyPkcs8: ByteArray,
        envelope: SealedDropBoxEnvelope,
        expectedContextTag: String = envelope.contextTag,
    ): AppResult<ByteArray> {
        if (envelope.contextTag != expectedContextTag) {
            return AppResult.Failure(AppError.Security("Intake envelope context mismatch"))
        }
        return try {
            val decoder = Base64.getDecoder()
            val ephemeralPubDer = decoder.decode(envelope.ephemeralPublicKeyBase64)
            val iv = decoder.decode(envelope.ivBase64)
            val ciphertext = decoder.decode(envelope.ciphertextBase64)

            val keyFactory = KeyFactory.getInstance("EC")
            val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(recipientPrivateKeyPkcs8))
            val ephemeralPublicKey = keyFactory.generatePublic(X509EncodedKeySpec(ephemeralPubDer))

            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(privateKey)
            agreement.doPhase(ephemeralPublicKey, true)
            val sharedSecret = agreement.generateSecret()

            val aesKey = HkdfSha256.deriveKey(
                ikm = sharedSecret,
                salt = ephemeralPubDer,
                info = HKDF_INFO,
                outputLengthBytes = AesGcmCipher.KEY_LENGTH_BYTES,
            )
            try {
                val aad = buildAad(ephemeralPubDer, expectedContextTag)
                val plaintext = AesGcmCipher.decrypt(
                    key = aesKey,
                    envelope = AesGcmEnvelope(iv = iv, ciphertextWithTag = ciphertext),
                    aad = aad,
                )
                AppResult.Success(plaintext)
            } finally {
                Arrays.fill(sharedSecret, 0.toByte())
                Arrays.fill(aesKey, 0.toByte())
            }
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Failed to unseal or authenticate intake payload", t))
        }
    }

    fun encodeEnvelope(envelope: SealedDropBoxEnvelope): ByteArray =
        json.encodeToString(envelope).toByteArray(StandardCharsets.UTF_8)

    fun decodeEnvelope(bytes: ByteArray): AppResult<SealedDropBoxEnvelope> = try {
        AppResult.Success(json.decodeFromString<SealedDropBoxEnvelope>(String(bytes, StandardCharsets.UTF_8)))
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Security("Malformed intake drop-box envelope", t))
    }

    private fun buildAad(ephemeralPubDer: ByteArray, contextTag: String): ByteArray {
        val tagBytes = contextTag.toByteArray(StandardCharsets.UTF_8)
        return ByteArray(ephemeralPubDer.size + tagBytes.size).apply {
            System.arraycopy(ephemeralPubDer, 0, this, 0, ephemeralPubDer.size)
            System.arraycopy(tagBytes, 0, this, ephemeralPubDer.size, tagBytes.size)
        }
    }
}

/**
 * File-backed app-private `intake_queue` store holding `.enc` sealed payloads captured while locked.
 */
class IntakeDropBoxQueue(
    private val queueDir: File,
) {
    fun enqueueSealed(envelope: SealedDropBoxEnvelope): AppResult<File> {
        var tmpFile: File? = null
        return try {
            if (!queueDir.exists()) queueDir.mkdirs()
            val id = "${envelope.createdAtEpochMs}_${UUID.randomUUID()}"
            val temp = File(queueDir, "$id.tmp").also { tmpFile = it }
            val finalFile = File(queueDir, "$id.enc")
            val serialized = IntakeDropBox.encodeEnvelope(envelope)
            FileOutputStream(temp).use { fos ->
                fos.write(serialized)
                fos.fd.sync()
            }
            enforceOwnerOnlyPermissions(temp)
            if (!temp.renameTo(finalFile)) {
                temp.delete()
                return AppResult.Failure(AppError.Storage("Atomic rename failed for intake drop-box item"))
            }
            enforceOwnerOnlyPermissions(finalFile)
            AppResult.Success(finalFile)
        } catch (t: Throwable) {
            runCatching { tmpFile?.takeIf { it.exists() }?.delete() }
            AppResult.Failure(AppError.Storage("Unable to write sealed intake payload", t))
        }
    }

    private fun enforceOwnerOnlyPermissions(file: File) {
        file.setReadable(false, false)
        file.setReadable(true, true)
        file.setWritable(false, false)
        file.setWritable(true, true)
        file.setExecutable(false, false)
    }

    fun listPendingFiles(): List<File> {
        if (!queueDir.exists()) return emptyList()
        return queueDir.listFiles { f -> f.isFile && f.name.endsWith(".enc") }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    fun drainAndUnsealAll(
        privateKeyPkcs8: ByteArray,
        expectedContextTag: String = "SMS_INTAKE_V1",
    ): List<AppResult<ByteArray>> {
        val files = listPendingFiles()
        val results = mutableListOf<AppResult<ByteArray>>()
        for (file in files) {
            val rawResult = runCatching { file.readBytes() }
            if (rawResult.isFailure) {
                results += AppResult.Failure(
                    AppError.Storage("Failed reading intake file", rawResult.exceptionOrNull()),
                )
                continue
            }
            val decoded = IntakeDropBox.decodeEnvelope(rawResult.getOrThrow())
            val unsealed = when (decoded) {
                is AppResult.Success -> IntakeDropBox.unseal(privateKeyPkcs8, decoded.value, expectedContextTag)
                is AppResult.Failure -> decoded
            }
            results += unsealed
            secureDelete(file)
        }
        return results
    }

    fun secureDelete(file: File) {
        runCatching {
            if (file.exists() && file.isFile) {
                val length = file.length().coerceAtMost(1_048_576L).toInt()
                if (length > 0) {
                    FileOutputStream(file).use { fos ->
                        fos.write(ByteArray(length))
                        fos.fd.sync()
                    }
                }
                file.delete()
            }
        }
    }
}
