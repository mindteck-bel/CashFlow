package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cashflow.core.database.entity.BackupMetadataEntity
import com.cashflow.core.database.entity.UserSecurityEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserSecurityDao {
    @Query("SELECT * FROM user_security WHERE id = 1 LIMIT 1")
    fun observeProfile(): Flow<UserSecurityEntity?>

    @Query("SELECT * FROM user_security WHERE id = 1 LIMIT 1")
    suspend fun getProfile(): UserSecurityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserSecurityEntity)
}

@Dao
interface BackupMetadataDao {
    @Query("SELECT * FROM backup_metadata ORDER BY created_at_epoch_ms DESC LIMIT :limit")
    fun observeHistory(limit: Int = 50): Flow<List<BackupMetadataEntity>>

    @Query("SELECT * FROM backup_metadata ORDER BY created_at_epoch_ms DESC LIMIT 1")
    suspend fun getLatest(): BackupMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: BackupMetadataEntity)
}
