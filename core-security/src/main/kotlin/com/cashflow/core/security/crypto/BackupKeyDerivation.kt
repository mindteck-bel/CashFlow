package com.cashflow.core.security.crypto

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

data class WrappedBackupKeySlots(
    val passwordSalt: ByteArray,
    val kdfParameters: KdfParameters,
    val passwordWrappedDek: AesGcmEnvelope,
    val recoverySalt: ByteArray?,
    val recoveryWrappedDek: AesGcmEnvelope?,
) {
    override fun toString(): String =
        "WrappedBackupKeySlots(hasRecoverySlot=${recoveryWrappedDek != null}, slots=[REDACTED])"
}

/**
 * Strictly domain-separated per-backup key hierarchy.
 *
 * Every backup generates a fresh random 256-bit `BACKUP_DEK` that NEVER shares or
 * derives from `DB_DEK`, wrapped by Argon2id(backupPassword) and optionally an
 * HKDF-derived slot from the user's Recovery Key.
 */
@Singleton
class BackupKeyDerivation @Inject constructor(
    private val passwordKdf: PasswordKdf,
) {
    fun generateBackupDek(activeDbDekToExclude: ByteArray? = null): ByteArray {
        repeat(4) {
            val candidate = AesGcmCipher.randomBytes(AesGcmCipher.KEY_LENGTH_BYTES)
            if (activeDbDekToExclude == null || !MessageDigest.isEqual(candidate, activeDbDekToExclude)) {
                return candidate
            }
            Arrays.fill(candidate, 0.toByte())
        }
        error("CSPRNG failed to generate distinct BACKUP_DEK")
    }

    fun wrapBackupDek(
        backupDek: ByteArray,
        backupPassword: CharArray,
        headerAad: ByteArray,
        kdfParameters: KdfParameters = KdfParameters(),
        optionalRecoveryKeyBytes: ByteArray? = null,
    ): AppResult<WrappedBackupKeySlots> {
        require(backupDek.size == AesGcmCipher.KEY_LENGTH_BYTES)
        val pwSalt = AesGcmCipher.randomBytes(SALT_BYTES)
        val kdfResult = passwordKdf.deriveKey(backupPassword, pwSalt, kdfParameters)
        val rawKdf = when (kdfResult) {
            is AppResult.Success -> kdfResult.value
            is AppResult.Failure -> return kdfResult
        }
        val pwKek = HkdfSha256.deriveKey(
            ikm = rawKdf,
            salt = pwSalt,
            info = PASSWORD_WRAP_DOMAIN,
            outputLengthBytes = AesGcmCipher.KEY_LENGTH_BYTES,
        )
        val pwEnvelope = try {
            AesGcmCipher.encrypt(
                key = pwKek,
                plaintext = backupDek,
                aad = combineAad(PASSWORD_WRAP_DOMAIN, headerAad),
            )
        } finally {
            Arrays.fill(rawKdf, 0.toByte())
            Arrays.fill(pwKek, 0.toByte())
        }

        var recSalt: ByteArray? = null
        var recEnvelope: AesGcmEnvelope? = null
        if (optionalRecoveryKeyBytes != null) {
            val salt = AesGcmCipher.randomBytes(SALT_BYTES)
            val recKek = HkdfSha256.deriveKey(
                ikm = optionalRecoveryKeyBytes,
                salt = salt,
                info = RECOVERY_WRAP_DOMAIN,
                outputLengthBytes = AesGcmCipher.KEY_LENGTH_BYTES,
            )
            try {
                recSalt = salt
                recEnvelope = AesGcmCipher.encrypt(
                    key = recKek,
                    plaintext = backupDek,
                    aad = combineAad(RECOVERY_WRAP_DOMAIN, headerAad),
                )
            } finally {
                Arrays.fill(recKek, 0.toByte())
            }
        }

        return AppResult.Success(
            WrappedBackupKeySlots(
                passwordSalt = pwSalt,
                kdfParameters = kdfParameters,
                passwordWrappedDek = pwEnvelope,
                recoverySalt = recSalt,
                recoveryWrappedDek = recEnvelope,
            ),
        )
    }

    fun unwrapWithPassword(
        slots: WrappedBackupKeySlots,
        backupPassword: CharArray,
        headerAad: ByteArray,
    ): AppResult<ByteArray> {
        val kdfResult = passwordKdf.deriveKey(backupPassword, slots.passwordSalt, slots.kdfParameters)
        val rawKdf = when (kdfResult) {
            is AppResult.Success -> kdfResult.value
            is AppResult.Failure -> return kdfResult
        }
        val pwKek = HkdfSha256.deriveKey(
            ikm = rawKdf,
            salt = slots.passwordSalt,
            info = PASSWORD_WRAP_DOMAIN,
            outputLengthBytes = AesGcmCipher.KEY_LENGTH_BYTES,
        )
        return try {
            val dek = AesGcmCipher.decrypt(
                key = pwKek,
                envelope = slots.passwordWrappedDek,
                aad = combineAad(PASSWORD_WRAP_DOMAIN, headerAad),
            )
            AppResult.Success(dek)
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Backup password or integrity verification failed", t))
        } finally {
            Arrays.fill(rawKdf, 0.toByte())
            Arrays.fill(pwKek, 0.toByte())
        }
    }

    fun unwrapWithRecoveryKey(
        slots: WrappedBackupKeySlots,
        recoveryKeyBytes: ByteArray,
        headerAad: ByteArray,
    ): AppResult<ByteArray> {
        val recSalt = slots.recoverySalt
            ?: return AppResult.Failure(AppError.Security("Backup does not include a recovery key slot"))
        val recEnv = slots.recoveryWrappedDek
            ?: return AppResult.Failure(AppError.Security("Backup does not include a recovery key slot"))
        val recKek = HkdfSha256.deriveKey(
            ikm = recoveryKeyBytes,
            salt = recSalt,
            info = RECOVERY_WRAP_DOMAIN,
            outputLengthBytes = AesGcmCipher.KEY_LENGTH_BYTES,
        )
        return try {
            val dek = AesGcmCipher.decrypt(
                key = recKek,
                envelope = recEnv,
                aad = combineAad(RECOVERY_WRAP_DOMAIN, headerAad),
            )
            AppResult.Success(dek)
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Security("Recovery key verification failed for backup", t))
        } finally {
            Arrays.fill(recKek, 0.toByte())
        }
    }

    private fun combineAad(domain: ByteArray, headerAad: ByteArray): ByteArray =
        ByteArray(domain.size + headerAad.size).apply {
            System.arraycopy(domain, 0, this, 0, domain.size)
            System.arraycopy(headerAad, 0, this, domain.size, headerAad.size)
        }

    companion object {
        private const val SALT_BYTES = 32
        private val PASSWORD_WRAP_DOMAIN = "cashflow-backup-pw-v1".toByteArray(StandardCharsets.UTF_8)
        private val RECOVERY_WRAP_DOMAIN = "cashflow-backup-recovery-v1".toByteArray(StandardCharsets.UTF_8)
    }
}
