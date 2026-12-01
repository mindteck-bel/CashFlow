package com.cashflow.feature.sms.di

import com.cashflow.core.sms.SmsParsingEngine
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
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SmsBindingsModule {
    @Binds
    @Singleton
    abstract fun bindSmsPipelineProcessor(impl: DefaultSmsPipelineProcessor): SmsPipelineProcessor
}
