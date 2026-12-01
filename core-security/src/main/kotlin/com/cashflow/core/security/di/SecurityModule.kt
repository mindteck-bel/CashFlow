package com.cashflow.core.security.di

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
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.SystemWallClock
import com.cashflow.core.time.WallClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
}
