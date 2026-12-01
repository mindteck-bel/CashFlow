package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.cashflow.core.database.entity.MerchantAliasEntity
import com.cashflow.core.database.entity.MerchantEntity
import com.cashflow.core.database.entity.MerchantRuleEntity
import com.cashflow.core.database.entity.TransactionCategoryEntity
import com.cashflow.core.model.CategoryKind
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionCategoryDao {
    @Query("SELECT * FROM transaction_categories WHERE is_archived = 0 ORDER BY sort_order ASC, name ASC")
    fun observeActive(): Flow<List<TransactionCategoryEntity>>

    @Query("SELECT * FROM transaction_categories WHERE is_archived = 0 AND kind = :kind ORDER BY sort_order ASC, name ASC")
    fun observeByKind(kind: CategoryKind): Flow<List<TransactionCategoryEntity>>

    @Query("SELECT * FROM transaction_categories WHERE id = :categoryId LIMIT 1")
    suspend fun getById(categoryId: String): TransactionCategoryEntity?

    @Query("SELECT * FROM transaction_categories ORDER BY sort_order ASC, name ASC")
    suspend fun getAll(): List<TransactionCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entities: List<TransactionCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TransactionCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<TransactionCategoryEntity>)

    @Query("SELECT COUNT(*) FROM transaction_categories")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE category_id = :categoryId")
    suspend fun countTransactionsUsingCategory(categoryId: String): Int

    @Query("DELETE FROM transaction_categories WHERE id = :categoryId AND is_system_default = 0")
    suspend fun deleteCustomById(categoryId: String): Int
}

@Dao
interface MerchantDao {
    @Query("SELECT * FROM merchants ORDER BY canonical_name ASC")
    fun observeAll(): Flow<List<MerchantEntity>>

    @Query("SELECT * FROM merchants ORDER BY canonical_name ASC")
    suspend fun getAll(): List<MerchantEntity>

    @Query("SELECT * FROM merchants WHERE id = :merchantId LIMIT 1")
    suspend fun getById(merchantId: String): MerchantEntity?

    @Query("SELECT * FROM merchants WHERE canonical_name = :canonicalName LIMIT 1")
    suspend fun findByCanonicalName(canonicalName: String): MerchantEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MerchantEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entities: List<MerchantEntity>)

    @Upsert
    suspend fun upsert(entity: MerchantEntity)

    @Query("SELECT COUNT(*) FROM merchants")
    suspend fun count(): Int
}

@Dao
interface MerchantAliasDao {
    @Query("SELECT * FROM merchant_aliases ORDER BY normalized_alias ASC")
    suspend fun getAll(): List<MerchantAliasEntity>

    @Query("SELECT * FROM merchant_aliases WHERE merchant_id = :merchantId ORDER BY normalized_alias ASC")
    suspend fun getForMerchant(merchantId: String): List<MerchantAliasEntity>

    @Query("SELECT * FROM merchant_aliases WHERE normalized_alias = :normalizedAlias LIMIT 1")
    suspend fun findByNormalized(normalizedAlias: String): MerchantAliasEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MerchantAliasEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entities: List<MerchantAliasEntity>)

    @Upsert
    suspend fun upsert(entity: MerchantAliasEntity)

    @Query("SELECT COUNT(*) FROM merchant_aliases")
    suspend fun count(): Int
}

@Dao
interface MerchantRuleDao {
    @Query("SELECT * FROM merchant_rules ORDER BY priority DESC, created_at_epoch_ms ASC")
    fun observeAll(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules ORDER BY priority DESC, created_at_epoch_ms ASC")
    suspend fun getAll(): List<MerchantRuleEntity>

    @Query("SELECT * FROM merchant_rules WHERE is_enabled = 1 ORDER BY priority DESC, created_at_epoch_ms ASC")
    fun observeEnabled(): Flow<List<MerchantRuleEntity>>

    @Query("SELECT * FROM merchant_rules WHERE is_enabled = 1 ORDER BY priority DESC, created_at_epoch_ms ASC")
    suspend fun getEnabledOrderedByPriority(): List<MerchantRuleEntity>

    @Upsert
    suspend fun upsert(entity: MerchantRuleEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entities: List<MerchantRuleEntity>)

    @Query(
        """
        UPDATE merchant_rules
        SET hit_count = hit_count + 1,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :ruleId
        """,
    )
    suspend fun incrementHitCount(ruleId: String, updatedAtEpochMs: Long)

    @Query("DELETE FROM merchant_rules WHERE id = :ruleId")
    suspend fun deleteById(ruleId: String)

    @Query("SELECT COUNT(*) FROM merchant_rules")
    suspend fun count(): Int
}
