package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import java.time.Instant

/**
 * Local append-only, hash-chained security audit event table.
 * Must NEVER store PINs, passwords, SMS text, transaction amounts, or keys.
 */
@Entity(
    tableName = "security_events",
    indices = [
        Index(value = ["event_id"], unique = true),
        Index(value = ["occurred_at"]),
        Index(value = ["event_type"]),
    ],
)
data class SecurityEventEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "seq_id")
    val seqId: Long = 0L,
    @ColumnInfo(name = "event_id")
    val eventId: String,
    @ColumnInfo(name = "event_type")
    val eventType: SecurityEventType,
    @ColumnInfo(name = "severity")
    val severity: SecurityEventSeverity,
    @ColumnInfo(name = "actor_context")
    val actorContext: String,
    @ColumnInfo(name = "detail_code")
    val detailCode: String?,
    @ColumnInfo(name = "prev_event_hash")
    val prevEventHash: String,
    @ColumnInfo(name = "event_hash")
    val eventHash: String,
    @ColumnInfo(name = "occurred_at")
    val occurredAt: Instant,
)
