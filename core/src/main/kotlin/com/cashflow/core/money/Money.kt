package com.cashflow.core.money

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Decimal-safe monetary value stored exclusively in integer minor units
 * (e.g., paise for INR, cents for USD). Floating-point types are forbidden.
 */
@Serializable
data class Money(
    val amountMinor: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
) : Comparable<Money> {

    val isZero: Boolean get() = amountMinor == 0L
    val isPositive: Boolean get() = amountMinor > 0L
    val isNegative: Boolean get() = amountMinor < 0L

    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        return Money(Math.addExact(amountMinor, other.amountMinor), currency)
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        return Money(Math.subtractExact(amountMinor, other.amountMinor), currency)
    }

    operator fun unaryMinus(): Money = Money(Math.negateExact(amountMinor), currency)

    fun abs(): Money = Money(Math.abs(amountMinor), currency)

    override fun compareTo(other: Money): Int {
        requireSameCurrency(other)
        return amountMinor.compareTo(other.amountMinor)
    }

    fun toBigDecimal(): BigDecimal =
        BigDecimal.valueOf(amountMinor, currency.fractionDigits)

    /**
     * Exact decimal-safe display string (e.g. `₹350.00`, `$12.50`) without floating-point math.
     */
    fun formatDisplay(): String {
        val negative = amountMinor < 0L
        val plain = BigDecimal.valueOf(Math.abs(amountMinor), currency.fractionDigits).toPlainString()
        return if (negative) "-${currency.symbol}$plain" else "${currency.symbol}$plain"
    }

    /**
     * Computes `(this / denominator) * 100` using banker's rounding (HALF_EVEN)
     * with 2 decimal places. Returns BigDecimal.ZERO if denominator is zero.
     */
    fun percentageOf(denominator: Money): BigDecimal {
        requireSameCurrency(denominator)
        if (denominator.amountMinor == 0L) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN)
        return BigDecimal.valueOf(amountMinor)
            .multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(denominator.amountMinor), 2, RoundingMode.HALF_EVEN)
    }

    /**
     * Multiplies by a rational ratio (e.g., annual -> monthly = 1 / 12) using exact BigDecimal math.
     */
    fun scaleByRatio(numerator: Long, denominator: Long): Money {
        require(denominator != 0L) { "Denominator cannot be zero" }
        val scaled = BigDecimal.valueOf(amountMinor)
            .multiply(BigDecimal.valueOf(numerator), MathContext.DECIMAL64)
            .divide(BigDecimal.valueOf(denominator), 0, RoundingMode.HALF_EVEN)
            .longValueExact()
        return Money(scaled, currency)
    }

    private fun requireSameCurrency(other: Money) {
        require(currency == other.currency) {
            "Currency mismatch: cannot combine ${currency.isoCode} with ${other.currency.isoCode}"
        }
    }

    companion object {
        fun zero(currency: CurrencyCode = CurrencyCode.INR): Money = Money(0L, currency)

        fun ofMajor(major: Long, currency: CurrencyCode = CurrencyCode.INR): Money =
            Money(Math.multiplyExact(major, currency.minorUnitsPerMajor), currency)

        fun fromBigDecimal(
            value: BigDecimal,
            currency: CurrencyCode = CurrencyCode.INR,
            roundingMode: RoundingMode = RoundingMode.HALF_EVEN,
        ): Money {
            val scaled = value.setScale(currency.fractionDigits, roundingMode)
            val minor = scaled.movePointRight(currency.fractionDigits).longValueExact()
            return Money(minor, currency)
        }

        /**
         * Parses a decimal amount string (supporting Indian/international commas and optional sign)
         * directly into integer minor units without ever touching Float or Double.
         */
        fun parse(
            raw: String,
            currency: CurrencyCode = CurrencyCode.INR,
        ): AppResult<Money> {
            val cleaned = raw
                .trim()
                .replace(",", "")
                .replace("₹", "")
                .replace("$", "")
                .replace("€", "")
                .replace("£", "")
                .replace(Regex("^(?i)(Rs\\.?|INR|USD|EUR|GBP|AED|SGD)\\s*"), "")
                .trim()

            if (cleaned.isEmpty()) {
                return AppResult.Failure(AppError.ValidationError("EMPTY_AMOUNT", "Amount cannot be empty"))
            }

            return try {
                val decimal = BigDecimal(cleaned)
                if (decimal.scale() > currency.fractionDigits) {
                    val stripped = decimal.stripTrailingZeros()
                    if (stripped.scale() > currency.fractionDigits) {
                        return AppResult.Failure(
                            AppError.ValidationError(
                                "EXCESSIVE_PRECISION",
                                "Amount exceeds ${currency.fractionDigits} decimal places",
                            ),
                        )
                    }
                }
                AppResult.Success(fromBigDecimal(decimal, currency, RoundingMode.UNNECESSARY))
            } catch (_: NumberFormatException) {
                AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT_FORMAT", "Invalid numeric format"))
            } catch (_: ArithmeticException) {
                AppResult.Failure(AppError.ValidationError("AMOUNT_OVERFLOW", "Amount out of supported range"))
            }
        }
    }
}
