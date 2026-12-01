package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cashflow.core.database.entity.SmsMessageEntity
import com.cashflow.core.database.entity.SmsProcessingHistoryEntity
import com.cashflow.core.model.SmsRetentionState
import kotlinx.coroutines.flow.Flow

@Dao
interface SmsMessageDao {
    @Query("SELECT * FROM sms_messages ORDER BY received_at_epoch_ms DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<SmsMessageEntity>>

    @Query("SELECT * FROM sms_messages WHERE id = :smsId LIMIT 1")
    suspend fun getById(smsId: String): SmsMessageEntity?

    @Query(
        """
        SELECT * FROM sms_messages
        WHERE sender_address = :senderAddress
          AND body_sha256 = :bodySha256
          AND received_minute_bucket = :receivedMinuteBucket
        LIMIT 1
        """,
    )
    suspend fun findByDeduplicationKey(
        senderAddress: String,
        bodySha256: String,
        receivedMinuteBucket: Long,
    ): SmsMessageEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM sms_messages WHERE android_sms_id = :androidSmsId)")
    suspend fun existsByAndroidSmsId(androidSmsId: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SmsMessageEntity)

    @Query(
        """
        UPDATE sms_messages
        SET redacted_snippet = NULL,
            retention_state = :purgedState
        WHERE redacted_snippet IS NOT NULL OR retention_state != :purgedState
        """,
    )
    suspend fun purgeRedactedSnippets(purgedState: SmsRetentionState = SmsRetentionState.PURGED): Int

    @Query("DELETE FROM sms_messages WHERE id = :smsId")
    suspend fun deleteById(smsId: String)
}

@Dao
interface SmsProcessingHistoryDao {
    @Query("SELECT * FROM sms_processing_history ORDER BY processed_at_epoch_ms DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<SmsProcessingHistoryEntity>>

    @Query(
        """
        SELECT * FROM sms_processing_history
        WHERE sms_message_id = :smsMessageId
        ORDER BY processed_at_epoch_ms DESC
        """,
    )
    suspend fun getForSmsMessage(smsMessageId: String): List<SmsProcessingHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SmsProcessingHistoryEntity)
}
