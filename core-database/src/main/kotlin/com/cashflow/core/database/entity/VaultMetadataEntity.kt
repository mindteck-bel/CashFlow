package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cashflow.core.money.CurrencyCode
import java.time.Instant

/**
 * Phase 1 foundation vault metadata entity (singleton row id = 1).
 * Expanded to full UserSecurity + remaining 16 domain entities in Phase 2/3 migrations.
 */
@Entity(tableName = "vault_metadata")
data class VaultMetadataEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "schema_initialized_at")
    val schemaInitializedAt: Instant,
    @ColumnInfo(name = "default_currency")
    val defaultCurrency: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "key_version")
    val keyVersion: Int = 1,
    @ColumnInfo(name = "opening_balance_minor")
    val openingBalanceMinor: Long = 0L,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
