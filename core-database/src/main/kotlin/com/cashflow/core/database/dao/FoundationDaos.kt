package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cashflow.core.database.entity.SecurityEventEntity
import com.cashflow.core.database.entity.VaultMetadataEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultMetadataDao {
    @Query("SELECT * FROM vault_metadata WHERE id = 1 LIMIT 1")
    fun observeMetadata(): Flow<VaultMetadataEntity?>

    @Query("SELECT * FROM vault_metadata WHERE id = 1 LIMIT 1")
    suspend fun getMetadata(): VaultMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VaultMetadataEntity)
}

@Dao
interface SecurityEventDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: SecurityEventEntity): Long

    @Query("SELECT * FROM security_events ORDER BY seq_id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<SecurityEventEntity>>

    @Query("SELECT * FROM security_events ORDER BY seq_id ASC")
    suspend fun getAllOrderedAsc(): List<SecurityEventEntity>

    @Query("SELECT * FROM security_events ORDER BY seq_id DESC LIMIT 1")
    suspend fun getLatest(): SecurityEventEntity?

    @Query("SELECT COUNT(*) FROM security_events")
    suspend fun count(): Int
}
