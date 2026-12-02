package com.cashflow.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.cashflow.core.database.converter.DatabaseConverters
import com.cashflow.core.database.dao.AccountDao
import com.cashflow.core.database.dao.AccountMaintenanceDao
import com.cashflow.core.database.dao.BackupMetadataDao
import com.cashflow.core.database.dao.BackupSnapshotDao
import com.cashflow.core.database.dao.BalanceSnapshotDao
import com.cashflow.core.database.dao.BudgetDao
import com.cashflow.core.database.dao.FinancialGoalDao
import com.cashflow.core.database.dao.FinancialObligationDao
import com.cashflow.core.database.dao.IgnoredAccountReferenceDao
import com.cashflow.core.database.dao.MerchantAliasDao
import com.cashflow.core.database.dao.MerchantDao
import com.cashflow.core.database.dao.MerchantRuleDao
import com.cashflow.core.database.dao.PendingClarificationDao
import com.cashflow.core.database.dao.RecurringPaymentPatternDao
import com.cashflow.core.database.dao.SecurityEventDao
import com.cashflow.core.database.dao.SmsMessageDao
import com.cashflow.core.database.dao.SmsProcessingHistoryDao
import com.cashflow.core.database.dao.SubscriptionDao
import com.cashflow.core.database.dao.TransactionCategoryDao
import com.cashflow.core.database.dao.TransactionDao
import com.cashflow.core.database.dao.UserSecurityDao
import com.cashflow.core.database.dao.VaultMetadataDao
import com.cashflow.core.database.entity.AccountEntity
import com.cashflow.core.database.entity.BackupMetadataEntity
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
import com.cashflow.core.database.entity.SecurityEventEntity
import com.cashflow.core.database.entity.SmsMessageEntity
import com.cashflow.core.database.entity.SmsProcessingHistoryEntity
import com.cashflow.core.database.entity.SubscriptionEntity
import com.cashflow.core.database.entity.TransactionCategoryEntity
import com.cashflow.core.database.entity.TransactionEntity
import com.cashflow.core.database.entity.UserSecurityEntity
import com.cashflow.core.database.entity.VaultMetadataEntity

@Database(
    entities = [
        VaultMetadataEntity::class,
        UserSecurityEntity::class,
        AccountEntity::class,
        IgnoredAccountReferenceEntity::class,
        TransactionCategoryEntity::class,
        MerchantEntity::class,
        MerchantAliasEntity::class,
        MerchantRuleEntity::class,
        SmsMessageEntity::class,
        SmsProcessingHistoryEntity::class,
        TransactionEntity::class,
        PendingClarificationEntity::class,
        SubscriptionEntity::class,
        RecurringPaymentPatternEntity::class,
        BudgetEntity::class,
        FinancialGoalEntity::class,
        FinancialObligationEntity::class,
        BalanceSnapshotEntity::class,
        SecurityEventEntity::class,
        BackupMetadataEntity::class,
    ],
    version = CashFlowDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
@TypeConverters(DatabaseConverters::class)
abstract class CashFlowDatabase : RoomDatabase() {
    abstract fun vaultMetadataDao(): VaultMetadataDao
    abstract fun userSecurityDao(): UserSecurityDao
    abstract fun accountDao(): AccountDao
    abstract fun accountMaintenanceDao(): AccountMaintenanceDao
    abstract fun ignoredAccountReferenceDao(): IgnoredAccountReferenceDao
    abstract fun transactionCategoryDao(): TransactionCategoryDao
    abstract fun merchantDao(): MerchantDao
    abstract fun merchantAliasDao(): MerchantAliasDao
    abstract fun merchantRuleDao(): MerchantRuleDao
    abstract fun smsMessageDao(): SmsMessageDao
    abstract fun smsProcessingHistoryDao(): SmsProcessingHistoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun pendingClarificationDao(): PendingClarificationDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun recurringPaymentPatternDao(): RecurringPaymentPatternDao
    abstract fun budgetDao(): BudgetDao
    abstract fun financialGoalDao(): FinancialGoalDao
    abstract fun financialObligationDao(): FinancialObligationDao
    abstract fun balanceSnapshotDao(): BalanceSnapshotDao
    abstract fun securityEventDao(): SecurityEventDao
    abstract fun backupMetadataDao(): BackupMetadataDao
    abstract fun backupSnapshotDao(): BackupSnapshotDao

    companion object {
        const val DATABASE_NAME = "cashflow_vault.db"
        const val SCHEMA_VERSION = 4
    }
}
