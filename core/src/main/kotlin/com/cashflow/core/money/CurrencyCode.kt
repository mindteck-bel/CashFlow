package com.cashflow.core.money

import kotlinx.serialization.Serializable

@Serializable
enum class CurrencyCode(
    val isoCode: String,
    val symbol: String,
    val fractionDigits: Int,
    val useIndianGrouping: Boolean = false,
) {
    INR("INR", "₹", 2, useIndianGrouping = true),
    USD("USD", "$", 2),
    EUR("EUR", "€", 2),
    GBP("GBP", "£", 2),
    AED("AED", "AED ", 2),
    SGD("SGD", "S$", 2),
    JPY("JPY", "¥", 0),
    ;

    val minorUnitsPerMajor: Long
        get() = when (fractionDigits) {
            0 -> 1L
            2 -> 100L
            else -> error("Unsupported fractionDigits: $fractionDigits")
        }

    companion object {
        fun fromIsoCode(code: String): CurrencyCode =
            entries.firstOrNull { it.isoCode.equals(code.trim(), ignoreCase = true) }
                ?: INR
    }
}
