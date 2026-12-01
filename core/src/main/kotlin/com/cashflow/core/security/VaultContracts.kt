package com.cashflow.core.security

import com.cashflow.core.error.AppResult
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure-domain vault & security contracts shared across :core-security and :core-database
 * without introducing any circular Gradle dependencies.
 */
sealed interface VaultSessionState {
    data object Uninitialized : VaultSessionState
    data object Locked : VaultSessionState
    data class Unlocked(
        val unlockedAtElapsedMs: Long,
        val lastActiveElapsedMs: Long,
        val lastReauthElapsedMs: Long = unlockedAtElapsedMs,
    ) : VaultSessionState
    data class ReauthRequired(val reason: String) : VaultSessionState
}

interface VaultSessionManager {
    val sessionState: StateFlow<VaultSessionState>
    val inactivityTimeoutSeconds: StateFlow<Long>

    fun initializeFromVaultStatus(isInitialized: Boolean)
    fun markInitializedAndUnlock(dbPassphrase: ByteArray)
    fun unlock(dbPassphrase: ByteArray)
    fun replaceActiveDbKey(newDbPassphrase: ByteArray)
    fun lock(reason: String = "MANUAL")
    fun requestReauth(reason: String)
    fun markReauthenticated()
    fun isReauthFresh(maxAgeSeconds: Long = 300L): Boolean
    fun recordUserActivity()
    fun onAppBackgrounded()
    fun onAppForegrounded()
    fun setInactivityTimeoutSeconds(seconds: Long)
}

interface VaultKeyProvider {
    fun copyActiveDbKeyOrNull(): ByteArray?
}

/**
 * Implemented by :core-database so :core-security can trigger SQLCipher `PRAGMA rekey`
 * atomically during full DB_DEK rotation without creating a circular Gradle dependency.
 */
fun interface DatabaseRekeyHook {
    suspend fun rekeyActiveDatabase(newDbKeyBytes: ByteArray): AppResult<Unit>
}

data class KdfParameters(
    val memoryKiB: Int = DEFAULT_MEMORY_KIB,
    val iterations: Int = DEFAULT_ITERATIONS,
    val parallelism: Int = DEFAULT_PARALLELISM,
    val outputLengthBytes: Int = DEFAULT_OUTPUT_BYTES,
) {
    init {
        require(memoryKiB >= MIN_MEMORY_KIB) { "memoryKiB must be >= $MIN_MEMORY_KIB" }
        require(iterations >= 2) { "iterations must be >= 2" }
        require(parallelism >= 1) { "parallelism must be >= 1" }
        require(outputLengthBytes >= 32) { "outputLengthBytes must be >= 32" }
    }

    companion object {
        const val MIN_MEMORY_KIB = 8 * 1024
        const val DEFAULT_MEMORY_KIB = 48 * 1024
        const val DEFAULT_ITERATIONS = 3
        const val DEFAULT_PARALLELISM = 1
        const val DEFAULT_OUTPUT_BYTES = 64
    }
}

interface PasswordKdf {
    val algorithmName: String
    fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        parameters: KdfParameters = KdfParameters(),
    ): AppResult<ByteArray>
}

enum class SecurityEventType {
    AUTH_SUCCESS_PIN,
    AUTH_SUCCESS_BIOMETRIC,
    AUTH_SUCCESS_DEVICE_CREDENTIAL,
    AUTH_FAILURE_PIN,
    AUTH_LOCKOUT,
    REAUTH_SUCCESS,
    REAUTH_FAILURE,
    MANUAL_LOCK,
    TIMEOUT_LOCK,
    PIN_CHANGED,
    BIOMETRIC_TOGGLED,
    DEVICE_CREDENTIAL_TOGGLED,
    RECOVERY_KEY_CREATED,
    RECOVERY_KEY_USED,
    KEY_ROTATED,
    KEY_INVALIDATED,
    LOCKOUT_TAMPER_DETECTED,
    BACKUP_EXPORTED,
    BACKUP_RESTORED,
    CSV_EXPORTED,
    ROOT_WARNING,
    SIGNATURE_WARNING,
    DATA_WIPED,
}

enum class SecurityEventSeverity {
    INFO,
    WARNING,
    CRITICAL,
}

data class SecurityEventRecord(
    val eventId: String,
    val eventType: SecurityEventType,
    val severity: SecurityEventSeverity,
    val actorContext: String,
    val detailCode: String?,
    val occurredAtEpochMs: Long,
)

data class ChainedSecurityEvent(
    val seqId: Long,
    val eventId: String,
    val eventType: SecurityEventType,
    val severity: SecurityEventSeverity,
    val actorContext: String,
    val detailCode: String?,
    val prevEventHash: String,
    val eventHash: String,
    val occurredAtEpochMs: Long,
)

/**
 * Implemented by :core-database to persist hash-chained security events into SQLCipher
 * whenever the vault is open.
 */
interface SecurityEventSink {
    suspend fun appendEvent(record: SecurityEventRecord): Boolean
    suspend fun flushBuffered(records: List<SecurityEventRecord>): Boolean
}

interface SecurityEventLogger {
    suspend fun log(
        eventType: SecurityEventType,
        severity: SecurityEventSeverity = SecurityEventSeverity.INFO,
        actorContext: String = "FOREGROUND_UI",
        detailCode: String? = null,
    )

    suspend fun flushToPersistentSink()
}

interface SecurityAuditReader {
    suspend fun getRecentEvents(limit: Int = 50): List<ChainedSecurityEvent>
    suspend fun verifyAuditChain(): SecurityAuditHashChain.VerificationResult
}
