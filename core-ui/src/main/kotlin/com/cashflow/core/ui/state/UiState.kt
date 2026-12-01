package com.cashflow.core.ui.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.cashflow.core.error.AppError
import kotlinx.coroutines.flow.Flow

@Immutable
sealed interface AsyncUiState<out T> {
    data object Loading : AsyncUiState<Nothing>
    data class Content<T>(val data: T) : AsyncUiState<T>
    data class Empty(val title: String, val subtitle: String) : AsyncUiState<Nothing>
    data class Error(val error: AppError) : AsyncUiState<Nothing>
}

@Composable
fun <T> CollectAsEffect(
    flow: Flow<T>,
    onEffect: suspend (T) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(flow, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            flow.collect { onEffect(it) }
        }
    }
}
