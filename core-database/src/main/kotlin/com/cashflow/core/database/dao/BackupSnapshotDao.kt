package com.cashflow.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cashflow.core.database.entity.AccountEntity
import com.cashflow.core.database.entity.BalanceSnapshotEntity
import com.cashflow.core.database.entity.BudgetEntity
import com.cashflow.core.database.entity.FinancialGoalEntity
import com.cashflow.core.database.entity.FinancialObligationEntity
import com.cashflow.core.database.entity.IgnoredAccountReferenceEntity
import com.cashflow.core.database.entity.MerchantAliasEntity
import com.cashflow.core.database.entity.MerchantEntity
import com.cashflow.core.database.entity.MerchantRuleEntity
import com.cashflow.core.database.entity.PendingClarificationEntity
import com.cashflow.core.database.entity.RecurringPaymentPatternEntity
import com.cashflow.core.database.entity.SmsMessageEntity
import com.cashflow.core.database.entity.SmsProcessingHistoryEntity
import com.cashflow.core.database.entity.SubscriptionEntity
import com.cashflow.core.database.entity.TransactionCategoryEntity
import com.cashflow.core.database.entity.TransactionEntity

@Dao
interface BackupSnapshotDao {
    @Query("SELECT * FROM accounts")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM transaction_categories")
    suspend fun getAllCategories(): List<TransactionCategoryEntity>

    @Query("SELECT * FROM merchants")
    suspend fun getAllMerchants(): List<MerchantEntity>

    @Query("SELECT * FROM merchant_aliases")
    suspend fun getAllMerchantAliases(): List<MerchantAliasEntity>

    @Query("SELECT * FROM merchant_rules")
    suspend fun getAllMerchantRules(): List<MerchantRuleEntity>

    @Query("SELECT * FROM subscriptions")
    suspend fun getAllSubscriptions(): List<SubscriptionEntity>

    @Query("SELECT * FROM recurring_payment_patterns")
    suspend fun getAllRecurringPatterns(): List<RecurringPaymentPatternEntity>

    @Query("SELECT * FROM transactions")
    suspend fun getAllTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM pending_clarifications")
    suspend fun getAllPendingClarifications(): List<PendingClarificationEntity>

    @Query("SELECT * FROM budgets")
    suspend fun getAllBudgets(): List<BudgetEntity>

    @Query("SELECT * FROM financial_goals")
    suspend fun getAllGoals(): List<FinancialGoalEntity>

    @Query("SELECT * FROM balance_snapshots")
    suspend fun getAllBalanceSnapshots(): List<BalanceSnapshotEntity>

    @Query("SELECT * FROM sms_messages")
    suspend fun getAllSmsMessages(): List<SmsMessageEntity>

    @Query("SELECT * FROM sms_processing_history")
    suspend fun getAllSmsProcessingHistory(): List<SmsProcessingHistoryEntity>

    @Query("SELECT * FROM ignored_account_references")
    suspend fun getAllIgnoredAccountReferences(): List<IgnoredAccountReferenceEntity>

    @Query("SELECT * FROM financial_obligations")
    suspend fun getAllFinancialObligations(): List<FinancialObligationEntity>

    // Child-to-parent wipe queries (respecting SQLite foreign keys)
    @Query("DELETE FROM financial_obligations")
    suspend fun deleteAllFinancialObligations()

    @Query("DELETE FROM pending_clarifications")
    suspend fun deleteAllPendingClarifications()

    @Query("DELETE FROM balance_snapshots")
    suspend fun deleteAllBalanceSnapshots()

    @Query("UPDATE transactions SET linked_transaction_id = NULL")
    suspend fun clearTransactionLinks()

    @Query("DELETE FROM transactions")
    suspend fun deleteAllTransactions()

    @Query("DELETE FROM sms_processing_history")
    suspend fun deleteAllSmsProcessingHistory()

    @Query("DELETE FROM sms_messages")
    suspend fun deleteAllSmsMessages()

    @Query("DELETE FROM recurring_payment_patterns")
    suspend fun deleteAllRecurringPatterns()

    @Query("DELETE FROM subscriptions")
    suspend fun deleteAllSubscriptions()

    @Query("DELETE FROM budgets")
    suspend fun deleteAllBudgets()

    @Query("DELETE FROM financial_goals")
    suspend fun deleteAllGoals()

    @Query("DELETE FROM merchant_rules")
    suspend fun deleteAllMerchantRules()

    @Query("DELETE FROM merchant_aliases")
    suspend fun deleteAllMerchantAliases()

    @Query("DELETE FROM merchants")
    suspend fun deleteAllMerchants()

    @Query("UPDATE transaction_categories SET parent_category_id = NULL")
    suspend fun clearCategoryParents()

    @Query("DELETE FROM transaction_categories")
    suspend fun deleteAllCategories()

    @Query("DELETE FROM accounts")
    suspend fun deleteAllAccounts()

    @Query("DELETE FROM ignored_account_references")
    suspend fun deleteAllIgnoredAccountReferences()

    // Parent-to-child insert queries
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccounts(items: List<AccountEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(items: List<TransactionCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMerchants(items: List<MerchantEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMerchantAliases(items: List<MerchantAliasEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMerchantRules(items: List<MerchantRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubscriptions(items: List<SubscriptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecurringPatterns(items: List<RecurringPaymentPatternEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSmsMessages(items: List<SmsMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSmsProcessingHistory(items: List<SmsProcessingHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(items: List<TransactionEntity>)

    @Query("UPDATE transactions SET linked_transaction_id = :linkedId WHERE id = :txnId")
    suspend fun restoreTransactionLink(txnId: String, linkedId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingClarifications(items: List<PendingClarificationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBudgets(items: List<BudgetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGoals(items: List<FinancialGoalEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBalanceSnapshots(items: List<BalanceSnapshotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIgnoredAccountReferences(items: List<IgnoredAccountReferenceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFinancialObligations(items: List<FinancialObligationEntity>)
}
