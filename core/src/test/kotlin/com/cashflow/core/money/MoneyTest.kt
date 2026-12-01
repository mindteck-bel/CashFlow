package com.cashflow.core.money

import com.cashflow.core.error.AppResult
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

class MoneyTest {

    @Test
    fun `parse handles Indian comma notation and currency prefixes without floating point loss`() {
        val parsed = Money.parse("Rs. 1,25,000.50", CurrencyCode.INR)
        assertThat(parsed).isEqualTo(AppResult.Success(Money(12_500_050L, CurrencyCode.INR)))

        val rupeeSymbol = Money.parse("₹350.00", CurrencyCode.INR)
        assertThat(rupeeSymbol).isEqualTo(AppResult.Success(Money(35_000L, CurrencyCode.INR)))

        val classicFloatTrap = Money.parse("0.10", CurrencyCode.INR).getOrNull()!! +
            Money.parse("0.20", CurrencyCode.INR).getOrNull()!!
        assertThat(classicFloatTrap).isEqualTo(Money(30L, CurrencyCode.INR))
    }

    @Test
    fun `parse rejects empty, malformed, and excessive precision amounts`() {
        assertThat(Money.parse("", CurrencyCode.INR).isFailure).isTrue()
        assertThat(Money.parse("abc", CurrencyCode.INR).isFailure).isTrue()
        assertThat(Money.parse("12.345", CurrencyCode.INR).isFailure).isTrue()
        // Trailing zeroes beyond scale that strip cleanly are valid
        assertThat(Money.parse("12.3400", CurrencyCode.INR)).isEqualTo(
            AppResult.Success(Money(1234L, CurrencyCode.INR)),
        )
    }

    @Test
    fun `arithmetic rejects mismatched currencies`() {
        val inr = Money.ofMajor(100, CurrencyCode.INR)
        val usd = Money.ofMajor(100, CurrencyCode.USD)
        assertThrows(IllegalArgumentException::class.java) { inr + usd }
        assertThrows(IllegalArgumentException::class.java) { inr - usd }
        assertThrows(IllegalArgumentException::class.java) { inr.compareTo(usd) }
    }

    @Test
    fun `percentageOf and scaleByRatio use exact BigDecimal HALF_EVEN rounding`() {
        val savings = Money.ofMajor(25_000, CurrencyCode.INR)
        val income = Money.ofMajor(100_000, CurrencyCode.INR)
        assertThat(savings.percentageOf(income)).isEqualTo(BigDecimal("25.00"))
        assertThat(savings.percentageOf(Money.zero(CurrencyCode.INR))).isEqualTo(BigDecimal("0.00"))

        val annualSub = Money.ofMajor(1_199, CurrencyCode.INR) // ₹1,199.00 / 12 = ₹99.9166 -> ₹99.92
        assertThat(annualSub.scaleByRatio(1, 12)).isEqualTo(Money(9_992L, CurrencyCode.INR))
    }

    @Test
    fun `CurrencyFormatter and Money formatDisplay use Indian numbering for all INR amounts`() {
        assertThat(Money.zero(CurrencyCode.INR).formatDisplay()).isEqualTo("₹0")
        assertThat(Money.ofMajor(500, CurrencyCode.INR).formatDisplay()).isEqualTo("₹500")
        assertThat(Money.ofMajor(1_250, CurrencyCode.INR).formatDisplay()).isEqualTo("₹1,250")
        assertThat(Money.ofMajor(12_500, CurrencyCode.INR).formatDisplay()).isEqualTo("₹12,500")
        assertThat(Money.ofMajor(100_000, CurrencyCode.INR).formatDisplay()).isEqualTo("₹1,00,000")
        assertThat(Money(123_456_750L, CurrencyCode.INR).formatDisplay()).isEqualTo("₹12,34,567.50")
        assertThat(Money(1_000_000_000L, CurrencyCode.INR).formatDisplay()).isEqualTo("₹1,00,00,000")
        assertThat(Money(35_005L, CurrencyCode.INR).formatDisplay()).isEqualTo("₹350.05")
        assertThat(Money(-10_540_000L, CurrencyCode.INR).formatDisplay()).isEqualTo("-₹1,05,400")
        assertThat(Money(-12_500_050L, CurrencyCode.INR).formatDisplay()).isEqualTo("-₹1,25,000.50")
        assertThat(Money.ofMajor(250_000, CurrencyCode.INR).formatDisplay(showPositiveSign = true))
            .isEqualTo("+₹2,50,000")
        assertThat(CurrencyFormatter.format(Money(35_000L, CurrencyCode.INR), trimZeroDecimals = false))
            .isEqualTo("₹350.00")
        assertThat(CurrencyFormatter.format(Money(125_000_50L, CurrencyCode.USD))).isEqualTo("$125,000.50")
    }
}
