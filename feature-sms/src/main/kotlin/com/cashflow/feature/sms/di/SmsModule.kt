package com.cashflow.feature.sms.di

import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.cashflow.feature.sms.ingestion.SmsPipelineProcessor
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SmsEngineModule {
    @Provides
    @Singleton
    fun provideSmsParsingEngine(): SmsParsingEngine = SmsParsingEngine()

    @Provides
    @Singleton
    fun provideMerchantLearningEngine(
        merchantRepository: MerchantRepository,
        wallClock: WallClock,
    ): MerchantLearningEngine = MerchantLearningEngine(merchantRepository, wallClock)

    @Provides
    @Singleton
    fun provideClarificationNotificationDispatcher(): ClarificationNotificationDispatcher =
        ClarificationNotificationDispatcher.NoOp
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SmsBindingsModule {
    @Binds
    @Singleton
    abstract fun bindSmsPipelineProcessor(impl: DefaultSmsPipelineProcessor): SmsPipelineProcessor
}
