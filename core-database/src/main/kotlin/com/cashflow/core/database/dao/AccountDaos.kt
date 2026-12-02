package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.cashflow.core.database.entity.AccountEntity
import com.cashflow.core.database.entity.BalanceSnapshotEntity
import com.cashflow.core.database.entity.IgnoredAccountReferenceEntity
import com.cashflow.core.model.AccountType
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE is_archived = 0 AND ownership_status != 'UNASSIGNED_SYSTEM' ORDER BY name ASC")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE ownership_status != 'UNASSIGNED_SYSTEM' ORDER BY is_archived ASC, name ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY is_archived ASC, name ASC")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :accountId LIMIT 1")
    suspend fun getById(accountId: String): AccountEntity?

    @Query(
        """
        SELECT * FROM accounts
        WHERE institution_name = :institutionName
          AND masked_number = :maskedNumber
          AND account_type = :accountType
        LIMIT 1
        """,
    )
    suspend fun findByInstitutionAndMask(
        institutionName: String,
        maskedNumber: String,
        accountType: AccountType,
    ): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AccountEntity)

    @Upsert
    suspend fun upsert(entity: AccountEntity)

    @Query(
        """
        UPDATE accounts
        SET calculated_balance_minor = :calculatedBalanceMinor,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :accountId
        """,
    )
    suspend fun updateCalculatedBalance(
        accountId: String,
        calculatedBalanceMinor: Long,
        updatedAtEpochMs: Long,
    )

    @Query(
        """
        UPDATE accounts
        SET last_reported_balance_minor = :reportedBalanceMinor,
            last_reported_balance_at_epoch_ms = :reportedAtEpochMs,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :accountId
        """,
    )
    suspend fun updateReportedBalance(
        accountId: String,
        reportedBalanceMinor: Long,
        reportedAtEpochMs: Long,
        updatedAtEpochMs: Long,
    )

    @Query(
        """
        UPDATE accounts
        SET is_archived = :archived,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :accountId
        """,
    )
    suspend fun setArchived(accountId: String, archived: Boolean, updatedAtEpochMs: Long)

    @Query("DELETE FROM accounts WHERE id = :accountId")
    suspend fun deleteById(accountId: String)
}

@Dao
interface BalanceSnapshotDao {
    @Query(
        """
        SELECT * FROM balance_snapshots
        WHERE account_id = :accountId
        ORDER BY recorded_at_epoch_ms DESC
        LIMIT :limit
        """,
    )
    fun observeForAccount(accountId: String, limit: Int = 30): Flow<List<BalanceSnapshotEntity>>

    @Query(
        """
        SELECT * FROM balance_snapshots
        WHERE account_id = :accountId
        ORDER BY recorded_at_epoch_ms DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestForAccount(accountId: String): BalanceSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: BalanceSnapshotEntity)
}

@Dao
interface IgnoredAccountReferenceDao {
    @Query("SELECT * FROM ignored_account_references ORDER BY created_at_epoch_ms DESC")
    fun observeAll(): Flow<List<IgnoredAccountReferenceEntity>>

    @Query("SELECT * FROM ignored_account_references ORDER BY created_at_epoch_ms DESC")
    suspend fun getAll(): List<IgnoredAccountReferenceEntity>

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM ignored_account_references
            WHERE ((canonical_institution_key IS NULL AND :canonicalInstitutionKey IS NULL) OR canonical_institution_key = :canonicalInstitutionKey)
              AND ((masked_number IS NULL AND :maskedNumber IS NULL) OR masked_number = :maskedNumber)
              AND account_type = :accountType
        )
        """,
    )
    suspend fun exists(
        canonicalInstitutionKey: String?,
        maskedNumber: String?,
        accountType: AccountType,
    ): Boolean

    @Upsert
    suspend fun upsert(entity: IgnoredAccountReferenceEntity)

    @Query("DELETE FROM ignored_account_references WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AccountMaintenanceDao {
    @Query(
        """
        UPDATE transactions
        SET account_id = :targetAccountId,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE account_id = :sourceAccountId
        """,
    )
    suspend fun reassignTransactionsAccount(
        sourceAccountId: String,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE transactions
        SET counterparty_account_id = NULL,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE account_id = :targetAccountId
          AND (counterparty_account_id = :sourceAccountId OR counterparty_account_id = :targetAccountId)
        """,
    )
    suspend fun clearSelfCounterpartyReferences(
        sourceAccountId: String,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE transactions
        SET counterparty_account_id = :targetAccountId,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE counterparty_account_id = :sourceAccountId
          AND account_id != :targetAccountId
        """,
    )
    suspend fun reassignCounterpartyAccount(
        sourceAccountId: String,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE balance_snapshots
        SET account_id = :targetAccountId
        WHERE account_id = :sourceAccountId
        """,
    )
    suspend fun reassignBalanceSnapshots(
        sourceAccountId: String,
        targetAccountId: String,
    ): Int

    @Query(
        """
        UPDATE subscriptions
        SET account_id = :targetAccountId,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE account_id = :sourceAccountId
        """,
    )
    suspend fun reassignSubscriptions(
        sourceAccountId: String,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE recurring_payment_patterns
        SET account_id = :targetAccountId,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE account_id = :sourceAccountId
        """,
    )
    suspend fun reassignRecurringPatterns(
        sourceAccountId: String,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE financial_goals
        SET linked_account_id = :targetAccountId,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE linked_account_id = :sourceAccountId
        """,
    )
    suspend fun reassignGoalLinkedAccounts(
        sourceAccountId: String,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE transactions
        SET account_id = :targetAccountId,
            detected_account_hint = NULL,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id IN (:transactionIds)
        """,
    )
    suspend fun reassignSpecificTransactions(
        transactionIds: List<String>,
        targetAccountId: String,
        updatedAtEpochMs: Long,
    ): Int

    @Query(
        """
        UPDATE transactions
        SET linked_transaction_id = NULL,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE linked_transaction_id IN (
            SELECT id FROM transactions WHERE source_type IN ('SMS_AUTO', 'SMS_IMPORT')
        )
        """,
    )
    suspend fun unlinkManualReferencesToSmsTransactions(updatedAtEpochMs: Long): Int

    @Query(
        """
        DELETE FROM pending_clarifications
        WHERE transaction_id IN (
            SELECT id FROM transactions WHERE source_type IN ('SMS_AUTO', 'SMS_IMPORT')
        )
        """,
    )
    suspend fun deleteClarificationsForSmsTransactions(): Int

    @Query("DELETE FROM transactions WHERE source_type IN ('SMS_AUTO', 'SMS_IMPORT')")
    suspend fun deleteSmsImportedTransactions(): Int

    @Query("DELETE FROM balance_snapshots WHERE source = 'SMS_REPORTED' OR source_sms_id IS NOT NULL")
    suspend fun deleteSmsBalanceSnapshots(): Int

    @Query("DELETE FROM sms_processing_history")
    suspend fun deleteAllSmsProcessingHistory(): Int

    @Query("DELETE FROM sms_messages")
    suspend fun deleteAllSmsMessages(): Int

    @Query(
        """
        SELECT COUNT(*) FROM pending_clarifications
        WHERE transaction_id IN (
            SELECT id FROM transactions WHERE source_type IN ('SMS_AUTO', 'SMS_IMPORT')
        )
        """,
    )
    suspend fun countClarificationsForSmsTransactions(): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE source_type IN ('SMS_AUTO', 'SMS_IMPORT')")
    suspend fun countSmsImportedTransactions(): Int

    @Query("SELECT COUNT(*) FROM balance_snapshots WHERE source = 'SMS_REPORTED' OR source_sms_id IS NOT NULL")
    suspend fun countSmsBalanceSnapshots(): Int

    @Query("SELECT COUNT(*) FROM sms_processing_history")
    suspend fun countAllSmsProcessingHistory(): Int

    @Query("SELECT COUNT(*) FROM sms_messages")
    suspend fun countAllSmsMessages(): Int

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun countAllAccounts(): Int
}
