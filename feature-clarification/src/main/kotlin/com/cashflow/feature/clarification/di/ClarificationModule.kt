package com.cashflow.feature.clarification.di

import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.feature.clarification.notification.SmartClarificationNotifier
import com.cashflow.feature.clarification.policy.ClarificationSettingsStore
import com.cashflow.feature.clarification.policy.SharedPrefsClarificationSettingsStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ClarificationBindingsModule {
    @Binds
    @Singleton
    abstract fun bindClarificationSettingsStore(
        impl: SharedPrefsClarificationSettingsStore,
    ): ClarificationSettingsStore

    @Binds
    @Singleton
    abstract fun bindClarificationNotificationDispatcher(
        impl: SmartClarificationNotifier,
    ): ClarificationNotificationDispatcher
}
