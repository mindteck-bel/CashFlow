package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.cashflow.core.database.entity.BudgetEntity
import com.cashflow.core.database.entity.FinancialGoalEntity
import com.cashflow.core.database.entity.FinancialObligationEntity
import com.cashflow.core.database.entity.RecurringPaymentPatternEntity
import com.cashflow.core.database.entity.SubscriptionEntity
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.SubscriptionStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY next_due_date_local ASC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions WHERE status = :status ORDER BY next_due_date_local ASC")
    fun observeByStatus(status: SubscriptionStatus): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions WHERE id = :subscriptionId LIMIT 1")
    suspend fun getById(subscriptionId: String): SubscriptionEntity?

    @Upsert
    suspend fun upsert(entity: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE id = :subscriptionId")
    suspend fun deleteById(subscriptionId: String)
}

@Dao
interface RecurringPaymentPatternDao {
    @Query("SELECT * FROM recurring_payment_patterns ORDER BY last_seen_at_epoch_ms DESC")
    fun observeAll(): Flow<List<RecurringPaymentPatternEntity>>

    @Query("SELECT * FROM recurring_payment_patterns WHERE approval_status = :status ORDER BY last_seen_at_epoch_ms DESC")
    fun observeByStatus(status: RecurringApprovalStatus): Flow<List<RecurringPaymentPatternEntity>>

    @Query("SELECT * FROM recurring_payment_patterns WHERE cluster_key = :clusterKey LIMIT 1")
    suspend fun findByClusterKey(clusterKey: String): RecurringPaymentPatternEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: RecurringPaymentPatternEntity)

    @Upsert
    suspend fun upsert(entity: RecurringPaymentPatternEntity)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE is_active = 1 ORDER BY name ASC")
    fun observeActive(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE id = :budgetId LIMIT 1")
    suspend fun getById(budgetId: String): BudgetEntity?

    @Upsert
    suspend fun upsert(entity: BudgetEntity)

    @Query("DELETE FROM budgets WHERE id = :budgetId")
    suspend fun deleteById(budgetId: String)
}

@Dao
interface FinancialGoalDao {
    @Query("SELECT * FROM financial_goals ORDER BY target_date_local ASC, name ASC")
    fun observeAll(): Flow<List<FinancialGoalEntity>>

    @Query("SELECT * FROM financial_goals WHERE status = :status ORDER BY target_date_local ASC, name ASC")
    fun observeByStatus(status: FinancialGoalStatus): Flow<List<FinancialGoalEntity>>

    @Query("SELECT * FROM financial_goals WHERE id = :goalId LIMIT 1")
    suspend fun getById(goalId: String): FinancialGoalEntity?

    @Upsert
    suspend fun upsert(entity: FinancialGoalEntity)

    @Query("DELETE FROM financial_goals WHERE id = :goalId")
    suspend fun deleteById(goalId: String)
}

@Dao
interface FinancialObligationDao {
    @Query("SELECT * FROM financial_obligations ORDER BY due_date_local ASC, title ASC")
    fun observeAll(): Flow<List<FinancialObligationEntity>>

    @Query("SELECT * FROM financial_obligations WHERE status = :status ORDER BY due_date_local ASC, title ASC")
    fun observeByStatus(status: FinancialObligationStatus): Flow<List<FinancialObligationEntity>>

    @Query("SELECT * FROM financial_obligations WHERE id = :obligationId LIMIT 1")
    suspend fun getById(obligationId: String): FinancialObligationEntity?

    @Query("SELECT * FROM financial_obligations ORDER BY due_date_local ASC, title ASC")
    suspend fun getAll(): List<FinancialObligationEntity>

    @Upsert
    suspend fun upsert(entity: FinancialObligationEntity)

    @Query("DELETE FROM financial_obligations WHERE id = :obligationId")
    suspend fun deleteById(obligationId: String)
}
