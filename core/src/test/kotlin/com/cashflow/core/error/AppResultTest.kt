package com.cashflow.core.error

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppResultTest {

    @Test
    fun `map and flatMap propagate success and short-circuit failure`() {
        val success = AppResult.Success(10)
            .map { it * 2 }
            .flatMap { AppResult.Success("val=$it") }

        assertThat(success).isEqualTo(AppResult.Success("val=20"))

        val failure: AppResult<Int> = AppResult.Failure(AppError.VaultLocked)
        val mapped = failure.map { it * 2 }
        assertThat(mapped).isEqualTo(AppResult.Failure(AppError.VaultLocked))
    }

    @Test
    fun `runCatchingResult wraps non-cancellation exceptions into typed AppError`() {
        val ok = runCatchingResult { 42 }
        assertThat(ok).isEqualTo(AppResult.Success(42))

        val failed = runCatchingResult(
            errorMapper = { AppError.StorageError(userMessage = "disk full") },
        ) {
            throw IllegalStateException("boom")
        }
        assertThat(failed.isFailure).isTrue()
        assertThat(failed.errorOrNull()?.code).isEqualTo("STORAGE_ERROR")
    }
}
