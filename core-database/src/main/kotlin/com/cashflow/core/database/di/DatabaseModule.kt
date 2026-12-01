package com.cashflow.core.database.di

import android.content.Context
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.security.DatabaseRekeyHook
import com.cashflow.core.security.SecurityEventSink
import com.cashflow.core.security.VaultKeyProvider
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
}
