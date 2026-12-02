package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.cashflow.core.database.entity.CustomAccountTypeEntity
import com.cashflow.core.database.entity.DepositTermsEntity
import com.cashflow.core.database.entity.FnoPositionEntity
import com.cashflow.core.database.entity.FnoTradeEntity
import com.cashflow.core.database.entity.HoldingValuationEntity
import com.cashflow.core.database.entity.InvestmentHoldingEntity
import com.cashflow.core.database.entity.RetirementSchemeDetailsEntity
import com.cashflow.core.database.entity.SipScheduleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomAccountTypeDao {
    @Query("SELECT * FROM custom_account_types WHERE is_archived = 0 ORDER BY sort_order ASC, name ASC")
    fun observeActive(): Flow<List<CustomAccountTypeEntity>>

    @Query("SELECT * FROM custom_account_types ORDER BY is_archived ASC, sort_order ASC, name ASC")
    fun observeAll(): Flow<List<CustomAccountTypeEntity>>

    @Query("SELECT * FROM custom_account_types ORDER BY is_archived ASC, sort_order ASC, name ASC")
    suspend fun getAll(): List<CustomAccountTypeEntity>

    @Query("SELECT * FROM custom_account_types WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CustomAccountTypeEntity?

    @Query(
        """
        SELECT * FROM custom_account_types
        WHERE lower(name) = lower(:name)
        LIMIT 1
        """,
    )
    suspend fun findByName(name: String): CustomAccountTypeEntity?

    @Upsert
    suspend fun upsert(entity: CustomAccountTypeEntity)

    @Query(
        """
        UPDATE custom_account_types
        SET is_archived = :archived,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :id
        """,
    )
    suspend fun setArchived(id: String, archived: Boolean, updatedAtEpochMs: Long)
}

@Dao
interface DepositTermsDao {
    @Query("SELECT * FROM deposit_terms WHERE account_id = :accountId LIMIT 1")
    suspend fun getByAccountId(accountId: String): DepositTermsEntity?

    @Query("SELECT * FROM deposit_terms")
    suspend fun getAll(): List<DepositTermsEntity>

    @Upsert
    suspend fun upsert(entity: DepositTermsEntity)

    @Query("DELETE FROM deposit_terms WHERE account_id = :accountId")
    suspend fun deleteByAccountId(accountId: String)
}

@Dao
interface RetirementSchemeDetailsDao {
    @Query("SELECT * FROM retirement_scheme_details WHERE account_id = :accountId LIMIT 1")
    suspend fun getByAccountId(accountId: String): RetirementSchemeDetailsEntity?

    @Query("SELECT * FROM retirement_scheme_details")
    suspend fun getAll(): List<RetirementSchemeDetailsEntity>

    @Upsert
    suspend fun upsert(entity: RetirementSchemeDetailsEntity)

    @Query("DELETE FROM retirement_scheme_details WHERE account_id = :accountId")
    suspend fun deleteByAccountId(accountId: String)
}

@Dao
interface InvestmentHoldingDao {
    @Query("SELECT * FROM investment_holdings WHERE is_archived = 0 ORDER BY display_name ASC")
    fun observeActive(): Flow<List<InvestmentHoldingEntity>>

    @Query(
        """
        SELECT * FROM investment_holdings
        WHERE account_id = :accountId AND is_archived = 0
        ORDER BY display_name ASC
        """,
    )
    fun observeForAccount(accountId: String): Flow<List<InvestmentHoldingEntity>>

    @Query("SELECT * FROM investment_holdings ORDER BY display_name ASC")
    suspend fun getAll(): List<InvestmentHoldingEntity>

    @Query("SELECT * FROM investment_holdings WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InvestmentHoldingEntity?

    @Query("SELECT * FROM investment_holdings WHERE account_id = :accountId ORDER BY display_name ASC")
    suspend fun getByAccountId(accountId: String): List<InvestmentHoldingEntity>

    @Upsert
    suspend fun upsert(entity: InvestmentHoldingEntity)

    @Query(
        """
        UPDATE investment_holdings
        SET is_archived = :archived,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :id
        """,
    )
    suspend fun setArchived(id: String, archived: Boolean, updatedAtEpochMs: Long)
}

@Dao
interface HoldingValuationDao {
    @Query(
        """
        SELECT * FROM holding_valuations
        WHERE holding_id = :holdingId
        ORDER BY as_of_epoch_ms DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestForHolding(holdingId: String): HoldingValuationEntity?

    @Query("SELECT * FROM holding_valuations ORDER BY as_of_epoch_ms DESC")
    suspend fun getAll(): List<HoldingValuationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: HoldingValuationEntity)
}

@Dao
interface SipScheduleDao {
    @Query("SELECT * FROM sip_schedules WHERE status = 'ACTIVE' ORDER BY next_due_date_local ASC")
    fun observeActive(): Flow<List<SipScheduleEntity>>

    @Query("SELECT * FROM sip_schedules ORDER BY updated_at_epoch_ms DESC")
    suspend fun getAll(): List<SipScheduleEntity>

    @Query("SELECT * FROM sip_schedules WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SipScheduleEntity?

    @Query("SELECT * FROM sip_schedules WHERE account_id = :accountId ORDER BY updated_at_epoch_ms DESC")
    suspend fun getByAccountId(accountId: String): List<SipScheduleEntity>

    @Upsert
    suspend fun upsert(entity: SipScheduleEntity)
}

@Dao
interface FnoPositionDao {
    @Query("SELECT * FROM fno_positions WHERE status = 'OPEN' ORDER BY opened_at_epoch_ms DESC")
    fun observeOpen(): Flow<List<FnoPositionEntity>>

    @Query("SELECT * FROM fno_positions ORDER BY opened_at_epoch_ms DESC")
    suspend fun getAll(): List<FnoPositionEntity>

    @Query("SELECT * FROM fno_positions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FnoPositionEntity?

    @Query("SELECT * FROM fno_positions WHERE account_id = :accountId ORDER BY opened_at_epoch_ms DESC")
    suspend fun getByAccountId(accountId: String): List<FnoPositionEntity>

    @Upsert
    suspend fun upsert(entity: FnoPositionEntity)
}

@Dao
interface FnoTradeDao {
    @Query("SELECT * FROM fno_trades ORDER BY traded_at_epoch_ms DESC")
    suspend fun getAll(): List<FnoTradeEntity>

    @Query(
        """
        SELECT * FROM fno_trades
        WHERE account_id = :accountId
        ORDER BY traded_at_epoch_ms DESC
        """,
    )
    suspend fun getByAccountId(accountId: String): List<FnoTradeEntity>

    @Query(
        """
        SELECT * FROM fno_trades
        WHERE position_id = :positionId
        ORDER BY traded_at_epoch_ms DESC
        """,
    )
    suspend fun getByPositionId(positionId: String): List<FnoTradeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FnoTradeEntity)

    @Upsert
    suspend fun upsert(entity: FnoTradeEntity)
}
