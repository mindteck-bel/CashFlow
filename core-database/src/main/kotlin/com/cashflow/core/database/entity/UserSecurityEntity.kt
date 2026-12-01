package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Singleton vault policy & metadata row (`id = 1`) mirrored inside the encrypted database.
 * Never stores plaintext PIN or raw DB_DEK.
 */
@Entity(tableName = "user_security")
data class UserSecurityEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "pin_verifier_hash", typeAffinity = ColumnInfo.BLOB)
    val pinVerifierHash: ByteArray,
    @ColumnInfo(name = "pin_salt", typeAffinity = ColumnInfo.BLOB)
    val pinSalt: ByteArray,
    @ColumnInfo(name = "kdf_algorithm")
    val kdfAlgorithm: String = "ARGON2ID",
    @ColumnInfo(name = "kdf_memory_kib")
    val kdfMemoryKib: Int,
    @ColumnInfo(name = "kdf_iterations")
    val kdfIterations: Int,
    @ColumnInfo(name = "kdf_parallelism")
    val kdfParallelism: Int,
    @ColumnInfo(name = "min_pin_length")
    val minPinLength: Int = 8,
    @ColumnInfo(name = "failed_attempts")
    val failedAttempts: Int = 0,
    @ColumnInfo(name = "lockout_until_elapsed_ms")
    val lockoutUntilElapsedMs: Long = 0L,
    @ColumnInfo(name = "lockout_until_epoch_ms")
    val lockoutUntilEpochMs: Long = 0L,
    @ColumnInfo(name = "biometric_enabled")
    val biometricEnabled: Boolean = false,
    @ColumnInfo(name = "device_credential_fallback_enabled")
    val deviceCredentialFallbackEnabled: Boolean = false,
    @ColumnInfo(name = "inactivity_timeout_sec")
    val inactivityTimeoutSec: Int = 60,
    @ColumnInfo(name = "key_version")
    val keyVersion: Int = 1,
    @ColumnInfo(name = "recovery_key_configured")
    val recoveryKeyConfigured: Boolean = false,
    @ColumnInfo(name = "recovery_key_created_at_epoch_ms")
    val recoveryKeyCreatedAtEpochMs: Long? = null,
    @ColumnInfo(name = "db_key_rotated_at_epoch_ms")
    val dbKeyRotatedAtEpochMs: Long? = null,
    @ColumnInfo(name = "intake_public_key_spki", typeAffinity = ColumnInfo.BLOB)
    val intakePublicKeySpki: ByteArray? = null,
    @ColumnInfo(name = "wrapped_intake_private_key", typeAffinity = ColumnInfo.BLOB)
    val wrappedIntakePrivateKey: ByteArray? = null,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UserSecurityEntity) return false
        return id == other.id &&
            pinVerifierHash.contentEquals(other.pinVerifierHash) &&
            pinSalt.contentEquals(other.pinSalt) &&
            kdfAlgorithm == other.kdfAlgorithm &&
            kdfMemoryKib == other.kdfMemoryKib &&
            kdfIterations == other.kdfIterations &&
            kdfParallelism == other.kdfParallelism &&
            minPinLength == other.minPinLength &&
            failedAttempts == other.failedAttempts &&
            lockoutUntilElapsedMs == other.lockoutUntilElapsedMs &&
            lockoutUntilEpochMs == other.lockoutUntilEpochMs &&
            biometricEnabled == other.biometricEnabled &&
            deviceCredentialFallbackEnabled == other.deviceCredentialFallbackEnabled &&
            inactivityTimeoutSec == other.inactivityTimeoutSec &&
            keyVersion == other.keyVersion &&
            recoveryKeyConfigured == other.recoveryKeyConfigured &&
            recoveryKeyCreatedAtEpochMs == other.recoveryKeyCreatedAtEpochMs &&
            dbKeyRotatedAtEpochMs == other.dbKeyRotatedAtEpochMs &&
            intakePublicKeySpki.contentEquals(other.intakePublicKeySpki) &&
            wrappedIntakePrivateKey.contentEquals(other.wrappedIntakePrivateKey) &&
            updatedAtEpochMs == other.updatedAtEpochMs
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + pinVerifierHash.contentHashCode()
        result = 31 * result + pinSalt.contentHashCode()
        result = 31 * result + kdfAlgorithm.hashCode()
        result = 31 * result + kdfMemoryKib
        result = 31 * result + kdfIterations
        result = 31 * result + kdfParallelism
        result = 31 * result + minPinLength
        result = 31 * result + failedAttempts
        result = 31 * result + lockoutUntilElapsedMs.hashCode()
        result = 31 * result + lockoutUntilEpochMs.hashCode()
        result = 31 * result + biometricEnabled.hashCode()
        result = 31 * result + deviceCredentialFallbackEnabled.hashCode()
        result = 31 * result + inactivityTimeoutSec
        result = 31 * result + keyVersion
        result = 31 * result + recoveryKeyConfigured.hashCode()
        result = 31 * result + (recoveryKeyCreatedAtEpochMs?.hashCode() ?: 0)
        result = 31 * result + (dbKeyRotatedAtEpochMs?.hashCode() ?: 0)
        result = 31 * result + (intakePublicKeySpki?.contentHashCode() ?: 0)
        result = 31 * result + (wrappedIntakePrivateKey?.contentHashCode() ?: 0)
        result = 31 * result + updatedAtEpochMs.hashCode()
        return result
    }

    companion object {
        const val SINGLETON_ID = 1
    }
}
