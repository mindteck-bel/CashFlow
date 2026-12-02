package com.cashflow.core.database.di

import android.content.Context
import com.cashflow.core.backup.BackupSnapshotStore
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountMaintenanceStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBackupMetadataRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomCustomAccountTypeRepository
import com.cashflow.core.database.repository.RoomFinancialObligationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomInvestmentPortfolioRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSmsDataPurgeStore
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.repository.RoomUserSecurityRepository
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.repository.AccountMaintenanceStore
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BackupMetadataRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.BudgetGoalRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.repository.FinancialObligationRepository
import com.cashflow.core.repository.IgnoredAccountReferenceRepository
import com.cashflow.core.repository.InvestmentPortfolioRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.repository.SmsDataPurgeStore
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.repository.UserSecurityRepository
import com.cashflow.core.security.DatabaseRekeyHook
import com.cashflow.core.security.SecurityAuditReader
import com.cashflow.core.security.SecurityEventSink
import com.cashflow.core.security.VaultKeyProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the active [CashFlowDatabase] handle in sync with vault lock/unlock state.
 * Callers never hold a stale open database handle across lock boundaries.
 */
@Singleton
class VaultDatabaseManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val databaseFactory: SqlCipherDatabaseFactory,
    private val vaultKeyProvider: VaultKeyProvider,
) : DatabaseRekeyHook {
    private val dbLock = Any()

    @Volatile
    private var activeDatabase: CashFlowDatabase? = null

    fun getOrOpen(): CashFlowDatabase = synchronized(dbLock) {
        if (vaultKeyProvider.copyActiveDbKeyOrNull().also { it?.let { k -> Arrays.fill(k, 0.toByte()) } } == null) {
            closeIfOpen()
            error("Cannot access CashFlowDatabase while vault is locked")
        }
        activeDatabase?.takeIf { it.isOpen }?.let { return it }
        val opened = databaseFactory.openEncryptedDatabase(context, vaultKeyProvider)
        activeDatabase = opened
        return opened
    }

    fun getIfOpenOrTryOpen(): CashFlowDatabase? = synchronized(dbLock) {
        runCatching { getOrOpen() }.getOrNull()
    }

    fun closeIfOpen() = synchronized(dbLock) {
        activeDatabase?.close()
        activeDatabase = null
    }

    override suspend fun rekeyActiveDatabase(newDbKeyBytes: ByteArray): AppResult<Unit> = synchronized(dbLock) {
        try {
            val db = getOrOpen()
            databaseFactory.rekeyDatabase(db, newDbKeyBytes)
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Storage("SQLCipher database rekey failed", t))
        } finally {
            Arrays.fill(newDbKeyBytes, 0.toByte())
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideVaultDatabaseManager(
        @ApplicationContext context: Context,
        databaseFactory: SqlCipherDatabaseFactory,
        vaultKeyProvider: VaultKeyProvider,
    ): VaultDatabaseManager = VaultDatabaseManager(context, databaseFactory, vaultKeyProvider)

    @Provides
    @Singleton
    fun provideDatabaseRekeyHook(manager: VaultDatabaseManager): DatabaseRekeyHook = manager

    @Provides
    @Singleton
    fun provideSecurityEventAuditStore(manager: VaultDatabaseManager): SecurityEventAuditStore =
        SecurityEventAuditStore(manager)

    @Provides
    @Singleton
    fun provideSecurityEventSink(store: SecurityEventAuditStore): SecurityEventSink = store

    @Provides
    @Singleton
    fun provideSecurityAuditReader(store: SecurityEventAuditStore): SecurityAuditReader = store
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DatabaseRepositoryBindingsModule {

    @Binds
    @Singleton
    abstract fun bindUserSecurityRepository(impl: RoomUserSecurityRepository): UserSecurityRepository

    @Binds
    @Singleton
    abstract fun bindAccountRepository(impl: RoomAccountRepository): AccountRepository

    @Binds
    @Singleton
    abstract fun bindCategoryRepository(impl: RoomCategoryRepository): CategoryRepository

    @Binds
    @Singleton
    abstract fun bindMerchantRepository(impl: RoomMerchantRepository): MerchantRepository

    @Binds
    @Singleton
    abstract fun bindSmsAuditRepository(impl: RoomSmsAuditRepository): SmsAuditRepository

    @Binds
    @Singleton
    abstract fun bindTransactionRepository(impl: RoomTransactionRepository): TransactionRepository

    @Binds
    @Singleton
    abstract fun bindClarificationRepository(impl: RoomClarificationRepository): ClarificationRepository

    @Binds
    @Singleton
    abstract fun bindSubscriptionRepository(impl: RoomSubscriptionRepository): SubscriptionRepository

    @Binds
    @Singleton
    abstract fun bindBudgetGoalRepository(impl: RoomBudgetGoalRepository): BudgetGoalRepository

    @Binds
    @Singleton
    abstract fun bindBalanceSnapshotRepository(impl: RoomBalanceSnapshotRepository): BalanceSnapshotRepository

    @Binds
    @Singleton
    abstract fun bindBackupMetadataRepository(impl: RoomBackupMetadataRepository): BackupMetadataRepository

    @Binds
    @Singleton
    abstract fun bindBackupSnapshotStore(impl: RoomBackupSnapshotStore): BackupSnapshotStore

    @Binds
    @Singleton
    abstract fun bindIgnoredAccountReferenceRepository(
        impl: RoomIgnoredAccountReferenceRepository,
    ): IgnoredAccountReferenceRepository

    @Binds
    @Singleton
    abstract fun bindAccountMaintenanceStore(
        impl: RoomAccountMaintenanceStore,
    ): AccountMaintenanceStore

    @Binds
    @Singleton
    abstract fun bindSmsDataPurgeStore(
        impl: RoomSmsDataPurgeStore,
    ): SmsDataPurgeStore

    @Binds
    @Singleton
    abstract fun bindFinancialObligationRepository(
        impl: RoomFinancialObligationRepository,
    ): FinancialObligationRepository

    @Binds
    @Singleton
    abstract fun bindCustomAccountTypeRepository(
        impl: RoomCustomAccountTypeRepository,
    ): CustomAccountTypeRepository

    @Binds
    @Singleton
    abstract fun bindInvestmentPortfolioRepository(
        impl: RoomInvestmentPortfolioRepository,
    ): InvestmentPortfolioRepository
}
