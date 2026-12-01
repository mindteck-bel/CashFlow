package com.cashflow.core.security.di

import android.content.Context
import android.os.SystemClock
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.Argon2idPasswordKdf
import com.cashflow.core.security.BuildConfig
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.SensitiveLogGuard
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.crypto.AndroidKeystoreKeyManager
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.KeystoreProvider
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.SystemWallClock
import com.cashflow.core.time.WallClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SecurityBindingsModule {

    @Binds
    @Singleton
    abstract fun bindPasswordKdf(impl: Argon2idPasswordKdf): PasswordKdf

    @Binds
    @Singleton
    abstract fun bindVaultSessionManager(impl: VaultSessionManagerImpl): VaultSessionManager

    @Binds
    @Singleton
    abstract fun bindVaultKeyProvider(impl: VaultSessionManagerImpl): VaultKeyProvider

    @Binds
    @Singleton
    abstract fun bindSecurityEventLogger(impl: SecurityEventLoggerImpl): SecurityEventLogger

    @Binds
    @Singleton
    abstract fun bindAppPreferencesStore(impl: SharedPrefsAppPreferencesStore): AppPreferencesStore
}

@Module
@InstallIn(SingletonComponent::class)
object SecurityProvidersModule {

    @Provides
    @Singleton
    fun provideWallClock(): WallClock = SystemWallClock

    @Provides
    @Singleton
    fun provideMonotonicClock(): MonotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    }

    @Provides
    @Singleton
    fun provideSafeLogger(): SafeLogger = SensitiveLogGuard.createLogger(BuildConfig.DEBUG)

    @Provides
    @Singleton
    fun provideDispatcherProvider(): DispatcherProvider = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Main
    }

    @Provides
    @Singleton
    fun provideKeystoreProvider(): KeystoreProvider = AndroidKeystoreKeyManager()

    @Provides
    @Singleton
    fun provideVaultHeaderStore(@ApplicationContext context: Context): VaultHeaderStore =
        VaultHeaderStore(File(context.noBackupFilesDir, "cashflow_vault"))

    @Provides
    @Singleton
    fun provideIntakeDropBoxQueue(@ApplicationContext context: Context): IntakeDropBoxQueue =
        IntakeDropBoxQueue(File(context.noBackupFilesDir, "intake_queue"))

    @Provides
    @Singleton
    fun provideVaultManager(
        headerStore: VaultHeaderStore,
        intakeQueue: IntakeDropBoxQueue,
        passwordKdf: PasswordKdf,
        keystoreProvider: KeystoreProvider,
        vaultSessionManager: VaultSessionManager,
        vaultKeyProvider: VaultKeyProvider,
        securityEventLogger: SecurityEventLogger,
        wallClock: WallClock,
        monotonicClock: MonotonicClock,
        safeLogger: SafeLogger,
    ): VaultManager = VaultManager(
        headerStore = headerStore,
        intakeQueue = intakeQueue,
        passwordKdf = passwordKdf,
        keystoreProvider = keystoreProvider,
        vaultSessionManager = vaultSessionManager,
        vaultKeyProvider = vaultKeyProvider,
        securityEventLogger = securityEventLogger,
        wallClock = wallClock,
        monotonicClock = monotonicClock,
        safeLogger = safeLogger,
    )
}
