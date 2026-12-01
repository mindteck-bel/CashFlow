package com.cashflow.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.cashflow.core.database.converter.DatabaseConverters
import com.cashflow.core.database.dao.SecurityEventDao
import com.cashflow.core.database.dao.VaultMetadataDao
import com.cashflow.core.database.entity.SecurityEventEntity
import com.cashflow.core.database.entity.VaultMetadataEntity

@Database(
    entities = [
        VaultMetadataEntity::class,
        SecurityEventEntity::class,
    ],
    version = CashFlowDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
@TypeConverters(DatabaseConverters::class)
abstract class CashFlowDatabase : RoomDatabase() {
    abstract fun vaultMetadataDao(): VaultMetadataDao
    abstract fun securityEventDao(): SecurityEventDao

    companion object {
        const val DATABASE_NAME = "cashflow_vault.db"
        const val SCHEMA_VERSION = 1
    }
}
