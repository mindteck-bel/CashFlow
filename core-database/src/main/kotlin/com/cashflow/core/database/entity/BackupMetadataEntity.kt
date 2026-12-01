package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.BackupOperationType
import com.cashflow.core.model.BackupVerificationStatus

@Entity(
    tableName = "backup_metadata",
    indices = [
        Index(
            value = ["created_at_epoch_ms"],
            orders = [Index.Order.DESC],
            name = "index_backup_metadata_created_desc",
        ),
        Index(value = ["operation_type"], name = "index_backup_metadata_operation_type"),
    ],
)
data class BackupMetadataEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "operation_type")
    val operationType: BackupOperationType,
    @ColumnInfo(name = "format_version")
    val formatVersion: Int = 1,
    @ColumnInfo(name = "file_display_name")
    val fileDisplayName: String,
    @ColumnInfo(name = "file_sha256")
    val fileSha256: String,
    @ColumnInfo(name = "kdf_params_json")
    val kdfParamsJson: String? = null,
    @ColumnInfo(name = "includes_sms_history")
    val includesSmsHistory: Boolean = false,
    @ColumnInfo(name = "record_count_summary_json")
    val recordCountSummaryJson: String,
    @ColumnInfo(name = "verification_status")
    val verificationStatus: BackupVerificationStatus,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
)
