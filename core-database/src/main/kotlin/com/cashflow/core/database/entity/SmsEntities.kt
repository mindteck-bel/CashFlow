package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.SmsRetentionState
import com.cashflow.core.model.SmsSourceChannel

/**
 * Minimal redacted SMS retention table.
 * Full raw SMS text is never persisted permanently — only the SHA-256 hash,
 * normalized sender ID, optional masked 4-digit suffix, and optional redacted snippet (<=160 chars).
 */
@Entity(
    tableName = "sms_messages",
    indices = [
        Index(
            value = ["sender_address", "body_sha256", "received_minute_bucket"],
            unique = true,
            name = "index_sms_messages_dedup_key",
        ),
        Index(value = ["android_sms_id"], name = "index_sms_messages_android_sms_id"),
        Index(
            value = ["received_at_epoch_ms"],
            orders = [Index.Order.DESC],
            name = "index_sms_messages_received_desc",
        ),
    ],
)
data class SmsMessageEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "android_sms_id")
    val androidSmsId: Long? = null,
    @ColumnInfo(name = "sender_address")
    val senderAddress: String,
    @ColumnInfo(name = "masked_account_suffix")
    val maskedAccountSuffix: String? = null,
    @ColumnInfo(name = "received_at_epoch_ms")
    val receivedAtEpochMs: Long,
    @ColumnInfo(name = "received_minute_bucket")
    val receivedMinuteBucket: Long,
    @ColumnInfo(name = "body_sha256")
    val bodySha256: String,
    @ColumnInfo(name = "redacted_snippet")
    val redactedSnippet: String? = null,
    @ColumnInfo(name = "retention_state")
    val retentionState: SmsRetentionState = SmsRetentionState.REDACTED,
    @ColumnInfo(name = "classification_outcome")
    val classificationOutcome: SmsClassificationOutcome,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "message_category")
    val messageCategory: FinancialMessageCategory? = null,
    @ColumnInfo(name = "source_channel", defaultValue = "SMS_INBOX")
    val sourceChannel: SmsSourceChannel = SmsSourceChannel.SMS_INBOX,
)

@Entity(
    tableName = "sms_processing_history",
    foreignKeys = [
        ForeignKey(
            entity = SmsMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["sms_message_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["sms_message_id"], name = "index_sms_processing_history_sms_message_id"),
        Index(
            value = ["processed_at_epoch_ms"],
            orders = [Index.Order.DESC],
            name = "index_sms_processing_history_processed_desc",
        ),
        Index(value = ["status"], name = "index_sms_processing_history_status"),
    ],
)
data class SmsProcessingHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "sms_message_id")
    val smsMessageId: String,
    @ColumnInfo(name = "processing_run_id")
    val processingRunId: String,
    @ColumnInfo(name = "trigger_source")
    val triggerSource: SmsProcessingTriggerSource,
    @ColumnInfo(name = "parser_rule_id")
    val parserRuleId: String? = null,
    @ColumnInfo(name = "parser_version")
    val parserVersion: Int,
    @ColumnInfo(name = "status")
    val status: SmsProcessingStatus,
    @ColumnInfo(name = "extracted_txn_count")
    val extractedTxnCount: Int = 0,
    @ColumnInfo(name = "confidence_score")
    val confidenceScore: Int = 0,
    @ColumnInfo(name = "error_code")
    val errorCode: String? = null,
    @ColumnInfo(name = "processed_at_epoch_ms")
    val processedAtEpochMs: Long,
)
