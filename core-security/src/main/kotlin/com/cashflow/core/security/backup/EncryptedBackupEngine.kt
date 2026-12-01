package com.cashflow.core.security.backup

import com.cashflow.core.backup.CashFlowBackupSnapshot
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.AesGcmEnvelope
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.cashflow.core.security.crypto.WrappedBackupKeySlots
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Arrays
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

data class EncryptedBackupArtifact(
    val bytes: ByteArray,
    val fileSha256Hex: String,
    val formatVersion: Int,
    val kdfParamsJson: String,
    val recordCountsJson: String,
    val includesSmsHistory: Boolean,
)

data class DecryptedBackupResult(
    val snapshot: CashFlowBackupSnapshot,
    val createdAtEpochMs: Long,
    val formatVersion: Int,
    val fileSha256Hex: String,
    val payloadSha256Hex: String,
    val recordCounts: Map<String, Int>,
    val recordCountsJson: String,
    val includesSmsHistory: Boolean,
    val hasRecoverySlot: Boolean,
)

sealed interface BackupCredential {
    class Password(val chars: CharArray) : BackupCredential {
        fun wipe() = Arrays.fill(chars, '\u0000')
    }
    class RecoveryKey(val formattedCode: String) : BackupCredential
}

@Serializable
private data class AuthenticatedMetadataHeader(
    val magic: String,
    val formatVersion: Int,
    val createdAtEpochMs: Long,
    val payloadSha256Hex: String,
    val includesSmsHistory: Boolean,
    val recordCounts: Map<String, Int>,
)

@Serializable
private data class SerializedKdfParams(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    val outputLengthBytes: Int,
)

@Serializable
private data class CfbkContainer(
    val metadataHeaderJson: String,
    val kdfParams: SerializedKdfParams,
    val passwordSaltB64: String,
    val passwordWrappedDekIvB64: String,
    val passwordWrappedDekCtB64: String,
    val recoverySaltB64: String? = null,
    val recoveryWrappedDekIvB64: String? = null,
    val recoveryWrappedDekCtB64: String? = null,
    val payloadIvB64: String,
    val payloadCtB64: String,
)

/**
 * Authenticated `.cfbk` encrypted backup engine.
 *
 * Security invariants:
 * - Generates a fresh domain-separated 256-bit `BACKUP_DEK` per backup (NEVER reuses `DB_DEK`).
 * - Wraps `BACKUP_DEK` via Argon2id(backupPassword) and optionally via the user's Recovery Key.
 * - Binds the canonical versioned metadata header (including SHA-256 payload manifest & record counts)
 *   as AES-256-GCM AAD on BOTH the key-wrapping envelopes and the payload ciphertext.
 * - Rejects truncated, corrupted, header-tampered, ciphertext-tampered, or wrong-credential files
 *   completely in memory without ever touching live database tables.
 */
@Singleton
class EncryptedBackupEngine @Inject constructor(
    private val backupKeyDerivation: BackupKeyDerivation,
    private val vaultKeyProvider: VaultKeyProvider,
) {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun createBackup(
        snapshot: CashFlowBackupSnapshot,
        backupPassword: CharArray,
        optionalRecoveryKeyFormatted: String? = null,
        kdfParameters: KdfParameters = KdfParameters(),
    ): AppResult<EncryptedBackupArtifact> {
        if (backupPassword.size < MIN_BACKUP_PASSWORD_LENGTH) {
            return AppResult.Failure(
                AppError.Validation("Backup password must be at least $MIN_BACKUP_PASSWORD_LENGTH characters."),
            )
        }

        val recoveryKeyBytes = if (!optionalRecoveryKeyFormatted.isNullOrBlank()) {
            when (val decoded = RecoveryKeyCodec.decode(optionalRecoveryKeyFormatted)) {
                is AppResult.Success -> decoded.value
                is AppResult.Failure -> return decoded
            }
        } else {
            null
        }

        val activeDbDek = vaultKeyProvider.copyActiveDbKeyOrNull()
        val backupDek = try {
            backupKeyDerivation.generateBackupDek(activeDbDekToExclude = activeDbDek)
        } finally {
            activeDbDek?.let { Arrays.fill(it, 0.toByte()) }
        }

        val payloadBytes = json.encodeToString(snapshot).toByteArray(StandardCharsets.UTF_8)
        return try {
            val payloadSha256Hex = sha256Hex(payloadBytes)
            val counts = snapshot.recordCounts()
            val metadataHeader = AuthenticatedMetadataHeader(
                magic = MAGIC,
                formatVersion = FORMAT_VERSION,
                createdAtEpochMs = snapshot.exportedAtEpochMs,
                payloadSha256Hex = payloadSha256Hex,
                includesSmsHistory = snapshot.includesSmsHistory,
                recordCounts = counts,
            )
            val metadataHeaderJson = json.encodeToString(metadataHeader)
            val headerAad = metadataHeaderJson.toByteArray(StandardCharsets.UTF_8)

            val wrappedSlots = when (
                val wrapRes = backupKeyDerivation.wrapBackupDek(
                    backupDek = backupDek,
                    backupPassword = backupPassword,
                    headerAad = headerAad,
                    kdfParameters = kdfParameters,
                    optionalRecoveryKeyBytes = recoveryKeyBytes,
                )
            ) {
                is AppResult.Success -> wrapRes.value
                is AppResult.Failure -> return wrapRes
            }

            val payloadEnvelope = AesGcmCipher.encrypt(
                key = backupDek,
                plaintext = payloadBytes,
                aad = headerAad,
            )

            val serializedKdf = SerializedKdfParams(
                memoryKiB = kdfParameters.memoryKiB,
                iterations = kdfParameters.iterations,
                parallelism = kdfParameters.parallelism,
                outputLengthBytes = kdfParameters.outputLengthBytes,
            )
            val container = CfbkContainer(
                metadataHeaderJson = metadataHeaderJson,
                kdfParams = serializedKdf,
                passwordSaltB64 = encodeB64(wrappedSlots.passwordSalt),
                passwordWrappedDekIvB64 = encodeB64(wrappedSlots.passwordWrappedDek.iv),
                passwordWrappedDekCtB64 = encodeB64(wrappedSlots.passwordWrappedDek.ciphertextWithTag),
                recoverySaltB64 = wrappedSlots.recoverySalt?.let(::encodeB64),
                recoveryWrappedDekIvB64 = wrappedSlots.recoveryWrappedDek?.iv?.let(::encodeB64),
                recoveryWrappedDekCtB64 = wrappedSlots.recoveryWrappedDek?.ciphertextWithTag?.let(::encodeB64),
                payloadIvB64 = encodeB64(payloadEnvelope.iv),
                payloadCtB64 = encodeB64(payloadEnvelope.ciphertextWithTag),
            )
            val containerBytes = json.encodeToString(container).toByteArray(StandardCharsets.UTF_8)
            val framed = ByteBuffer.allocate(MAGIC_BYTES.size + 4 + 4 + containerBytes.size)
                .put(MAGIC_BYTES)
                .putInt(FORMAT_VERSION)
                .putInt(containerBytes.size)
                .put(containerBytes)
                .array()

            AppResult.Success(
                EncryptedBackupArtifact(
                    bytes = framed,
                    fileSha256Hex = sha256Hex(framed),
                    formatVersion = FORMAT_VERSION,
                    kdfParamsJson = json.encodeToString(serializedKdf),
                    recordCountsJson = json.encodeToString(counts),
                    includesSmsHistory = snapshot.includesSmsHistory,
                ),
            )
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Encrypted backup creation failed.", t))
        } finally {
            Arrays.fill(backupDek, 0.toByte())
            Arrays.fill(payloadBytes, 0.toByte())
            recoveryKeyBytes?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    fun verifyAndDecrypt(
        cfbkBytes: ByteArray,
        credential: BackupCredential,
    ): AppResult<DecryptedBackupResult> {
        if (cfbkBytes.size < MAGIC_BYTES.size + 8) {
            return AppResult.Failure(AppError.Security("Backup file is truncated or corrupted."))
        }
        val magicSlice = cfbkBytes.copyOfRange(0, MAGIC_BYTES.size)
        if (!MessageDigest.isEqual(magicSlice, MAGIC_BYTES)) {
            return AppResult.Failure(AppError.Security("Invalid backup file header (not a .cfbk file)."))
        }

        val buffer = ByteBuffer.wrap(cfbkBytes, MAGIC_BYTES.size, cfbkBytes.size - MAGIC_BYTES.size)
        val version = buffer.int
        if (version != FORMAT_VERSION) {
            return AppResult.Failure(AppError.Security("Unsupported .cfbk backup format version: $version."))
        }
        val declaredLength = buffer.int
        if (declaredLength <= 0 || declaredLength != buffer.remaining()) {
            return AppResult.Failure(AppError.Security("Backup file length mismatch (truncated or trailing data)."))
        }

        val containerJson = String(cfbkBytes, MAGIC_BYTES.size + 8, declaredLength, StandardCharsets.UTF_8)
        val container = runCatching { json.decodeFromString<CfbkContainer>(containerJson) }.getOrElse {
            return AppResult.Failure(AppError.Security("Backup container is malformed.", it))
        }
        val metadataHeader = runCatching {
            json.decodeFromString<AuthenticatedMetadataHeader>(container.metadataHeaderJson)
        }.getOrElse {
            return AppResult.Failure(AppError.Security("Backup metadata header is malformed.", it))
        }
        if (metadataHeader.magic != MAGIC || metadataHeader.formatVersion != FORMAT_VERSION) {
            return AppResult.Failure(AppError.Security("Backup metadata header version mismatch."))
        }

        val kdfParameters = runCatching {
            KdfParameters(
                memoryKiB = container.kdfParams.memoryKiB,
                iterations = container.kdfParams.iterations,
                parallelism = container.kdfParams.parallelism,
                outputLengthBytes = container.kdfParams.outputLengthBytes,
            )
        }.getOrElse {
            return AppResult.Failure(AppError.Security("Invalid KDF parameters in backup header.", it))
        }

        val slots = runCatching {
            val recSalt = container.recoverySaltB64?.let(::decodeB64)
            val recEnv = if (container.recoveryWrappedDekIvB64 != null && container.recoveryWrappedDekCtB64 != null) {
                AesGcmEnvelope(
                    iv = decodeB64(container.recoveryWrappedDekIvB64),
                    ciphertextWithTag = decodeB64(container.recoveryWrappedDekCtB64),
                )
            } else {
                null
            }
            WrappedBackupKeySlots(
                passwordSalt = decodeB64(container.passwordSaltB64),
                kdfParameters = kdfParameters,
                passwordWrappedDek = AesGcmEnvelope(
                    iv = decodeB64(container.passwordWrappedDekIvB64),
                    ciphertextWithTag = decodeB64(container.passwordWrappedDekCtB64),
                ),
                recoverySalt = recSalt,
                recoveryWrappedDek = recEnv,
            )
        }.getOrElse {
            return AppResult.Failure(AppError.Security("Corrupted key slot encoding in backup.", it))
        }

        val headerAad = container.metadataHeaderJson.toByteArray(StandardCharsets.UTF_8)
        val backupDekResult = when (credential) {
            is BackupCredential.Password -> backupKeyDerivation.unwrapWithPassword(
                slots = slots,
                backupPassword = credential.chars,
                headerAad = headerAad,
            )
            is BackupCredential.RecoveryKey -> {
                val decodedKey = when (val d = RecoveryKeyCodec.decode(credential.formattedCode)) {
                    is AppResult.Success -> d.value
                    is AppResult.Failure -> return d
                }
                try {
                    backupKeyDerivation.unwrapWithRecoveryKey(
                        slots = slots,
                        recoveryKeyBytes = decodedKey,
                        headerAad = headerAad,
                    )
                } finally {
                    Arrays.fill(decodedKey, 0.toByte())
                }
            }
        }
        val backupDek = when (backupDekResult) {
            is AppResult.Success -> backupDekResult.value
            is AppResult.Failure -> return backupDekResult
        }

        var decryptedBytes: ByteArray? = null
        return try {
            val payloadEnvelope = AesGcmEnvelope(
                iv = decodeB64(container.payloadIvB64),
                ciphertextWithTag = decodeB64(container.payloadCtB64),
            )
            decryptedBytes = AesGcmCipher.decrypt(
                key = backupDek,
                envelope = payloadEnvelope,
                aad = headerAad,
            )
            val actualSha256 = sha256Hex(decryptedBytes)
            val expectedBytes = metadataHeader.payloadSha256Hex.toByteArray(StandardCharsets.UTF_8)
            val actualBytes = actualSha256.toByteArray(StandardCharsets.UTF_8)
            if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
                return AppResult.Failure(AppError.Security("Backup payload SHA-256 tamper manifest mismatch."))
            }

            val snapshot = json.decodeFromString<CashFlowBackupSnapshot>(
                String(decryptedBytes, StandardCharsets.UTF_8),
            )
            if (snapshot.schemaVersion !in 1..MAX_SUPPORTED_SCHEMA_VERSION) {
                return AppResult.Failure(
                    AppError.Security("Unsupported backup database schema version: ${snapshot.schemaVersion}."),
                )
            }
            if (snapshot.recordCounts() != metadataHeader.recordCounts) {
                return AppResult.Failure(AppError.Security("Backup manifest record counts do not match decrypted payload."))
            }
            validateSnapshotIntegrity(snapshot)?.let { errorMessage ->
                return AppResult.Failure(AppError.Security(errorMessage))
            }

            AppResult.Success(
                DecryptedBackupResult(
                    snapshot = snapshot,
                    createdAtEpochMs = metadataHeader.createdAtEpochMs,
                    formatVersion = metadataHeader.formatVersion,
                    fileSha256Hex = sha256Hex(cfbkBytes),
                    payloadSha256Hex = actualSha256,
                    recordCounts = metadataHeader.recordCounts,
                    recordCountsJson = json.encodeToString(metadataHeader.recordCounts),
                    includesSmsHistory = metadataHeader.includesSmsHistory,
                    hasRecoverySlot = slots.recoveryWrappedDek != null,
                ),
            )
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Backup decryption or integrity verification failed.", t))
        } finally {
            Arrays.fill(backupDek, 0.toByte())
            decryptedBytes?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    private fun validateSnapshotIntegrity(snapshot: CashFlowBackupSnapshot): String? {
        val accountIds = snapshot.accounts.mapTo(hashSetOf()) { it.id }
        val categoryIds = snapshot.categories.mapTo(hashSetOf()) { it.id }
        val transactionIds = snapshot.transactions.mapTo(hashSetOf()) { it.id }
        for (txn in snapshot.transactions) {
            if (txn.accountId !in accountIds) {
                return "Backup payload references missing account (${txn.accountId})."
            }
            if (txn.categoryId != null && txn.categoryId !in categoryIds) {
                return "Backup payload references missing category (${txn.categoryId})."
            }
            if (txn.linkedTransactionId != null && txn.linkedTransactionId !in transactionIds) {
                return "Backup payload references missing linked transaction (${txn.linkedTransactionId})."
            }
        }
        for (budget in snapshot.budgets) {
            if (budget.categoryId != null && budget.categoryId !in categoryIds) {
                return "Backup payload references missing budget category (${budget.categoryId})."
            }
        }
        return null
    }

    companion object {
        const val MAGIC = "CFBK"
        const val FORMAT_VERSION = 1
        const val MAX_SUPPORTED_SCHEMA_VERSION = 2
        const val MIN_BACKUP_PASSWORD_LENGTH = 8
        private val MAGIC_BYTES = MAGIC.toByteArray(StandardCharsets.US_ASCII)

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString(separator = "") { "%02x".format(it) }
        }

        private fun encodeB64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        private fun decodeB64(b64: String): ByteArray = Base64.getDecoder().decode(b64)
    }
}
