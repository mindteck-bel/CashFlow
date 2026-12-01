package com.cashflow.core.money

/**
 * Pure-Kotlin deterministic currency formatter supporting Indian lakh/crore grouping
 * (e.g., ₹1,25,000.50) as well as standard 3-digit international grouping.
 */
object CurrencyFormatter {

    fun format(
        money: Money,
        showPositiveSign: Boolean = false,
        includeSymbol: Boolean = true,
        trimZeroDecimals: Boolean = true,
    ): String {
        val negative = money.amountMinor < 0L
        val absMinor = if (money.amountMinor == Long.MIN_VALUE) {
            error("Unsupported Long.MIN_VALUE amount")
        } else {
            kotlin.math.abs(money.amountMinor)
        }

        val scale = money.currency.fractionDigits
        val divisor = money.currency.minorUnitsPerMajor
        val majorPart = absMinor / divisor
        val minorPart = absMinor % divisor

        val groupedMajor = if (money.currency.useIndianGrouping) {
            formatIndianInteger(majorPart.toString())
        } else {
            formatStandardInteger(majorPart.toString())
        }

        val numberBody = if (scale > 0 && (!trimZeroDecimals || minorPart != 0L)) {
            "$groupedMajor.${minorPart.toString().padStart(scale, '0')}"
        } else {
            groupedMajor
        }

        val signPrefix = when {
            negative -> "-"
            showPositiveSign && money.amountMinor > 0L -> "+"
            else -> ""
        }
        val symbolPrefix = if (includeSymbol) money.currency.symbol else ""
        return "$signPrefix$symbolPrefix$numberBody"
    }

    private fun formatIndianInteger(digits: String): String {
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        val remaining = digits.dropLast(3)
        val groupedRemaining = buildString {
            var idx = remaining.length
            while (idx > 0) {
                val start = maxOf(0, idx - 2)
                if (isNotEmpty()) insert(0, ',')
                insert(0, remaining.substring(start, idx))
                idx = start
            }
        }
        return "$groupedRemaining,$lastThree"
    }

    private fun formatStandardInteger(digits: String): String {
        if (digits.length <= 3) return digits
        return buildString {
            var count = 0
            for (i in digits.length - 1 downTo 0) {
                if (count > 0 && count % 3 == 0) insert(0, ',')
                insert(0, digits[i])
                count++
            }
        }
    }
}
