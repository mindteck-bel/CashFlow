package com.cashflow.core.security.vault

import com.cashflow.core.security.KdfParameters
import kotlinx.serialization.Serializable

@Serializable
data class StoredKdfParameters(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    val outputLengthBytes: Int,
) {
    fun toDomain(): KdfParameters = KdfParameters(
        memoryKiB = memoryKiB,
        iterations = iterations,
        parallelism = parallelism,
        outputLengthBytes = outputLengthBytes,
    )

    companion object {
        fun fromDomain(params: KdfParameters): StoredKdfParameters = StoredKdfParameters(
            memoryKiB = params.memoryKiB,
            iterations = params.iterations,
            parallelism = params.parallelism,
            outputLengthBytes = params.outputLengthBytes,
        )
    }
}

@Serializable
data class WrappedBlob(
    val ivBase64: String,
    val ciphertextBase64: String,
)

@Serializable
data class PinWrappedSlot(
    val saltBase64: String,
    val verifyKeyBase64: String,
    val innerBlob: WrappedBlob? = null,
    val outerBlob: WrappedBlob? = null,
    val hardwareBackedOuterWrap: Boolean = true,
) {
    override fun toString(): String =
        "PinWrappedSlot(hardwareBackedOuterWrap=$hardwareBackedOuterWrap, material=[REDACTED])"
}

@Serializable
data class KeystoreWrappedSlot(
    val ivBase64: String,
    val ciphertextBase64: String,
    val enrolledAtEpochMs: Long,
) {
    override fun toString(): String =
        "KeystoreWrappedSlot(enrolledAtEpochMs=$enrolledAtEpochMs, material=[REDACTED])"
}

@Serializable
data class RecoveryWrappedSlot(
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
    val createdAtEpochMs: Long,
) {
    override fun toString(): String =
        "RecoveryWrappedSlot(createdAtEpochMs=$createdAtEpochMs, material=[REDACTED])"
}

@Serializable
data class PersistedLockoutState(
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L,
    val lockoutUntilElapsedMs: Long = 0L,
    val lastFailureEpochMs: Long = 0L,
    val lockoutDurationMs: Long = 0L,
    val stateMacBase64: String = "",
) {
    fun canonicalPayload(): String =
        "$failedAttempts|$lockoutUntilEpochMs|$lockoutUntilElapsedMs|$lastFailureEpochMs|$lockoutDurationMs"
}

@Serializable
data class VaultHeader(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val keyVersion: Int = 1,
    val kdfParameters: StoredKdfParameters,
    val pinSlot: PinWrappedSlot,
    val biometricSlot: KeystoreWrappedSlot? = null,
    val deviceCredentialSlot: KeystoreWrappedSlot? = null,
    val recoverySlot: RecoveryWrappedSlot,
    val intakePublicKeyBase64: String,
    val wrappedIntakePrivateKey: WrappedBlob,
    val lockoutState: PersistedLockoutState = PersistedLockoutState(),
    val inactivityTimeoutSeconds: Long = 60L,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    override fun toString(): String =
        "VaultHeader(formatVersion=$formatVersion, keyVersion=$keyVersion, biometric=${biometricSlot != null}, deviceCredential=${deviceCredentialSlot != null}, slots=[REDACTED])"

    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}
