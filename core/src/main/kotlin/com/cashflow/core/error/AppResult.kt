package com.cashflow.core.error

sealed interface AppError {
    val code: String
    val userMessage: String

    data object VaultLocked : AppError {
        override val code: String = "VAULT_LOCKED"
        override val userMessage: String = "Unlock CashFlow to continue."
    }

    data class AuthFailed(
        val remainingAttempts: Int? = null,
        override val userMessage: String = "Authentication failed.",
    ) : AppError {
        override val code: String = "AUTH_FAILED"
    }

    data class BruteForceLockedOut(
        val retryAfterSeconds: Long,
        override val userMessage: String = "Too many failed attempts. Please wait before trying again.",
    ) : AppError {
        override val code: String = "BRUTE_FORCE_LOCKOUT"
    }

    data class CryptoFailure(
        override val code: String = "CRYPTO_FAILURE",
        override val userMessage: String = "A cryptographic operation could not be completed.",
    ) : AppError

    data class IntegrityViolation(
        override val code: String = "INTEGRITY_VIOLATION",
        override val userMessage: String = "Data integrity verification failed.",
    ) : AppError

    data class ParseFailure(
        override val code: String = "PARSE_FAILURE",
        override val userMessage: String = "Unable to parse financial record.",
    ) : AppError

    data class StorageError(
        override val code: String = "STORAGE_ERROR",
        override val userMessage: String = "Local storage operation failed.",
    ) : AppError

    data class DuplicateDetected(
        val existingId: String,
        override val userMessage: String = "A matching transaction already exists.",
    ) : AppError {
        override val code: String = "DUPLICATE_DETECTED"
    }

    data class PermissionDenied(
        val permissionName: String,
        override val userMessage: String = "Required permission is not granted.",
    ) : AppError {
        override val code: String = "PERMISSION_DENIED"
    }

    data class ValidationError(
        override val code: String,
        override val userMessage: String,
    ) : AppError

    data class Unexpected(
        override val code: String = "UNEXPECTED_ERROR",
        override val userMessage: String = "An unexpected error occurred.",
    ) : AppError
}

sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>

    val isSuccess: Boolean get() = this is Success
    val isFailure: Boolean get() = this is Failure

    fun getOrNull(): T? = (this as? Success)?.value
    fun errorOrNull(): AppError? = (this as? Failure)?.error
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(value))
    is AppResult.Failure -> this
}

inline fun <T, R> AppResult<T>.flatMap(transform: (T) -> AppResult<R>): AppResult<R> = when (this) {
    is AppResult.Success -> transform(value)
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(action: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) action(value)
    return this
}

inline fun <T> AppResult<T>.onFailure(action: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) action(error)
    return this
}

inline fun <T> runCatchingResult(
    errorMapper: (Throwable) -> AppError = { AppError.Unexpected() },
    block: () -> T,
): AppResult<T> = try {
    AppResult.Success(block())
} catch (t: Throwable) {
    if (t is kotlinx.coroutines.CancellationException) throw t
    AppResult.Failure(errorMapper(t))
}
