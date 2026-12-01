package com.cashflow.core.database.audit

import androidx.room.withTransaction
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.di.VaultDatabaseManager
import com.cashflow.core.database.entity.SecurityEventEntity
import com.cashflow.core.security.ChainedSecurityEvent
import com.cashflow.core.security.SecurityAuditHashChain
import com.cashflow.core.security.SecurityAuditReader
import com.cashflow.core.security.SecurityEventRecord
import com.cashflow.core.security.SecurityEventSink
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Append-only, SHA-256 hash-chained persistence store for [SecurityEventEntity].
 * Automatically links each newly persisted event to the previous row's `event_hash`
 * (or `GENESIS` for `seq_id = 1`) and verifies full chain integrity on demand.
 */
@Singleton
class SecurityEventAuditStore(
    private val databaseProvider: () -> CashFlowDatabase?,
) : SecurityEventSink, SecurityAuditReader {

    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this(
        databaseProvider = { vaultDatabaseManager.getIfOpenOrTryOpen() },
    )

    private val appendMutex = Mutex()

    override suspend fun appendEvent(record: SecurityEventRecord): Boolean = appendMutex.withLock {
        val db = databaseProvider() ?: return false
        return runCatching {
            db.withTransaction {
                insertChainedRow(db, record)
            }
            true
        }.getOrDefault(false)
    }

    override suspend fun flushBuffered(records: List<SecurityEventRecord>): Boolean = appendMutex.withLock {
        if (records.isEmpty()) return true
        val db = databaseProvider() ?: return false
        return runCatching {
            db.withTransaction {
                for (record in records) {
                    insertChainedRow(db, record)
                }
            }
            true
        }.getOrDefault(false)
    }

    override suspend fun getRecentEvents(limit: Int): List<ChainedSecurityEvent> {
        val db = databaseProvider() ?: return emptyList()
        return db.securityEventDao().getAllOrderedAsc()
            .takeLast(limit.coerceAtLeast(1))
            .asReversed()
            .map { entity ->
                ChainedSecurityEvent(
                    seqId = entity.seqId,
                    eventId = entity.eventId,
                    eventType = entity.eventType,
                    severity = entity.severity,
                    actorContext = entity.actorContext,
                    detailCode = entity.detailCode,
                    prevEventHash = entity.prevEventHash,
                    eventHash = entity.eventHash,
                    occurredAtEpochMs = entity.occurredAt.toEpochMilli(),
                )
            }
    }

    override suspend fun verifyAuditChain(): SecurityAuditHashChain.VerificationResult =
        verifyIntegrity()

    suspend fun verifyIntegrity(): SecurityAuditHashChain.VerificationResult {
        val db = databaseProvider()
            ?: return SecurityAuditHashChain.VerificationResult.Tampered(0L, "Vault database unavailable")
        val rows = db.securityEventDao().getAllOrderedAsc()
        val chained = rows.map { entity ->
            ChainedSecurityEvent(
                seqId = entity.seqId,
                eventId = entity.eventId,
                eventType = entity.eventType,
                severity = entity.severity,
                actorContext = entity.actorContext,
                detailCode = entity.detailCode,
                prevEventHash = entity.prevEventHash,
                eventHash = entity.eventHash,
                occurredAtEpochMs = entity.occurredAt.toEpochMilli(),
            )
        }
        return SecurityAuditHashChain.verify(chained)
    }

    private suspend fun insertChainedRow(db: CashFlowDatabase, record: SecurityEventRecord) {
        val dao = db.securityEventDao()
        val latest = dao.getLatest()
        val nextSeqId = (latest?.seqId ?: 0L) + 1L
        val prevHash = latest?.eventHash ?: SecurityAuditHashChain.GENESIS_HASH
        val computedHash = SecurityAuditHashChain.computeHash(
            prevEventHash = prevHash,
            seqId = nextSeqId,
            eventId = record.eventId,
            eventType = record.eventType,
            severity = record.severity,
            actorContext = record.actorContext,
            occurredAtEpochMs = record.occurredAtEpochMs,
            detailCode = record.detailCode,
        )
        dao.insert(
            SecurityEventEntity(
                seqId = nextSeqId,
                eventId = record.eventId,
                eventType = record.eventType,
                severity = record.severity,
                actorContext = record.actorContext,
                detailCode = record.detailCode,
                prevEventHash = prevHash,
                eventHash = computedHash,
                occurredAt = Instant.ofEpochMilli(record.occurredAtEpochMs),
            ),
        )
    }
}
