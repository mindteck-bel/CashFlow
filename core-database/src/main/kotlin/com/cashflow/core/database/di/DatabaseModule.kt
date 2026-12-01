package com.cashflow.core.database.di

import android.content.Context
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.security.VaultKeyProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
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
) {
    @Volatile
    private var activeDatabase: CashFlowDatabase? = null

    @Synchronized
    fun getOrOpen(): CashFlowDatabase {
        activeDatabase?.takeIf { it.isOpen }?.let { return it }
        val opened = databaseFactory.openEncryptedDatabase(context, vaultKeyProvider)
        activeDatabase = opened
        return opened
    }

    @Synchronized
    fun closeIfOpen() {
        activeDatabase?.close()
        activeDatabase = null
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
}
