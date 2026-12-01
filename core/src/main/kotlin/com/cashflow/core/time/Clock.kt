package com.cashflow.core.time

import kotlinx.coroutines.CoroutineDispatcher

interface WallClock {
    fun nowEpochMs(): Long
}

interface MonotonicClock {
    fun elapsedRealtimeMs(): Long
}

object SystemWallClock : WallClock {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
}

interface DispatcherProvider {
    val io: CoroutineDispatcher
    val default: CoroutineDispatcher
    val main: CoroutineDispatcher
}
