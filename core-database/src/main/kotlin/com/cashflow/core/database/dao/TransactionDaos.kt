package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import com.cashflow.core.database.entity.PendingClarificationEntity
import com.cashflow.core.database.entity.TransactionEntity
import com.cashflow.core.model.ClarificationStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY occurred_at_epoch_ms DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE local_date >= :fromLocalDate AND local_date <= :toLocalDate
        ORDER BY occurred_at_epoch_ms DESC
        """,
    )
    fun observeByDateRange(fromLocalDate: String, toLocalDate: String): Flow<List<TransactionEntity>>

    @RawQuery(observedEntities = [TransactionEntity::class])
    fun observeFiltered(query: SupportSQLiteQuery): Flow<List<TransactionEntity>>

    @RawQuery
    suspend fun getFiltered(query: SupportSQLiteQuery): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :transactionId LIMIT 1")
    suspend fun getById(transactionId: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE reference_number = :referenceNumber ORDER BY occurred_at_epoch_ms DESC")
    suspend fun findByReferenceNumber(referenceNumber: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE dedup_fingerprint = :dedupFingerprint ORDER BY occurred_at_epoch_ms DESC")
    suspend fun findByDedupFingerprint(dedupFingerprint: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE account_id = :accountId ORDER BY occurred_at_epoch_ms DESC")
    suspend fun getByAccountId(accountId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE subscription_id = :subscriptionId ORDER BY occurred_at_epoch_ms DESC")
    suspend fun getBySubscriptionId(subscriptionId: String): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE occurred_at_epoch_ms >= :fromEpochMs AND occurred_at_epoch_ms <= :toEpochMs
        ORDER BY occurred_at_epoch_ms DESC
        """,
    )
    suspend fun getInTimeWindow(fromEpochMs: Long, toEpochMs: Long): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionEntity)

    @Upsert
    suspend fun upsert(entity: TransactionEntity)

    @Query(
        """
        UPDATE transactions
        SET linked_transaction_id = :linkedTransactionId,
            is_excluded_from_totals = :excludeFromTotals,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :primaryTransactionId
        """,
    )
    suspend fun updateLink(
        primaryTransactionId: String,
        linkedTransactionId: String,
        excludeFromTotals: Boolean,
        updatedAtEpochMs: Long,
    )

    @Query("DELETE FROM transactions WHERE id = :transactionId")
    suspend fun deleteById(transactionId: String)
}

@Dao
interface PendingClarificationDao {
    @Query("SELECT * FROM pending_clarifications WHERE status = :status ORDER BY created_at_epoch_ms DESC")
    fun observeByStatus(status: ClarificationStatus): Flow<List<PendingClarificationEntity>>

    @Query("SELECT * FROM pending_clarifications WHERE status IN ('OPEN', 'SNOOZED') ORDER BY created_at_epoch_ms DESC")
    fun observeActionableQueue(): Flow<List<PendingClarificationEntity>>

    @Query("SELECT COUNT(*) FROM pending_clarifications WHERE status IN ('OPEN', 'SNOOZED')")
    fun observeOpenCount(): Flow<Int>

    @Query("SELECT * FROM pending_clarifications WHERE id = :clarificationId LIMIT 1")
    suspend fun getById(clarificationId: String): PendingClarificationEntity?

    @Query("SELECT * FROM pending_clarifications WHERE transaction_id = :transactionId LIMIT 1")
    suspend fun getByTransactionId(transactionId: String): PendingClarificationEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: PendingClarificationEntity)

    @Upsert
    suspend fun upsert(entity: PendingClarificationEntity)

    @Query(
        """
        UPDATE pending_clarifications
        SET status = :status,
            snooze_until_epoch_ms = :snoozeUntilEpochMs,
            resolved_at_epoch_ms = :resolvedAtEpochMs
        WHERE id = :clarificationId
        """,
    )
    suspend fun updateStatus(
        clarificationId: String,
        status: ClarificationStatus,
        snoozeUntilEpochMs: Long?,
        resolvedAtEpochMs: Long?,
    )
}
