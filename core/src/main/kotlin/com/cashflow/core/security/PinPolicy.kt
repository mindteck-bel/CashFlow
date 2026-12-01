package com.cashflow.core.security

/**
 * Validates independent application PINs and passphrases before KDF derivation.
 * Enforces minimum 8-character length while supporting longer numeric PINs or
 * full alphanumeric passphrases up to 64 characters.
 */
sealed interface PinValidationResult {
    data object Valid : PinValidationResult
    data class Invalid(val reason: PinValidationFailure) : PinValidationResult
}

enum class PinValidationFailure {
    TOO_SHORT,
    TOO_LONG,
    BLANK_OR_WHITESPACE_ONLY,
    ALL_CHARACTERS_IDENTICAL,
    SIMPLE_NUMERIC_SEQUENCE,
}

object PinPolicy {
    const val MIN_LENGTH = 8
    const val MAX_LENGTH = 64

    fun validate(candidate: CharArray): PinValidationResult {
        if (candidate.size < MIN_LENGTH) {
            return PinValidationResult.Invalid(PinValidationFailure.TOO_SHORT)
        }
        if (candidate.size > MAX_LENGTH) {
            return PinValidationResult.Invalid(PinValidationFailure.TOO_LONG)
        }
        if (candidate.all { it.isWhitespace() }) {
            return PinValidationResult.Invalid(PinValidationFailure.BLANK_OR_WHITESPACE_ONLY)
        }
        val first = candidate[0]
        if (candidate.all { it == first }) {
            return PinValidationResult.Invalid(PinValidationFailure.ALL_CHARACTERS_IDENTICAL)
        }
        if (candidate.all { it.isDigit() } && isSimpleNumericSequence(candidate)) {
            return PinValidationResult.Invalid(PinValidationFailure.SIMPLE_NUMERIC_SEQUENCE)
        }
        return PinValidationResult.Valid
    }

    private fun isSimpleNumericSequence(digits: CharArray): Boolean {
        var ascending = true
        var descending = true
        for (i in 1 until digits.size) {
            val prev = digits[i - 1] - '0'
            val curr = digits[i] - '0'
            if ((prev + 1) % 10 != curr) ascending = false
            if ((prev + 9) % 10 != curr) descending = false
        }
        return ascending || descending
    }
}
