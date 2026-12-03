package com.cashflow.core.model

import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import kotlinx.serialization.Serializable

@Serializable
data class CustomAccountType(
    val id: String,
    val name: String,
    val accountGroup: AccountGroup = AccountGroup.CUSTOM,
    val assetLiabilityKind: AssetLiabilityKind = AssetLiabilityKind.ASSET,
    /**
     * Explicit opt-in: custom types are never inferred as expense payment sources by name.
     * Defaults to false so existing custom types stay ineligible until the user enables this.
     */
    val isPaymentSourceEligible: Boolean = false,
    val iconKey: String = "custom",
    val colorToken: String = "teal",
    val parentTypeId: String? = null,
    val isSystemDefault: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    init {
        require(name.isNotBlank()) { "Custom account type name must not be blank" }
        require(!isSystemDefault || !isArchived) {
            "System default custom types should not start archived"
        }
    }
}

@Serializable
data class DepositTerms(
    val accountId: String,
    val principalMinor: Long,
    val interestRateBps: Int? = null,
    val startDateLocal: String? = null,
    val maturityDateLocal: String? = null,
    val compounding: DepositCompounding = DepositCompounding.QUARTERLY,
    val rdInstallmentMinor: Long? = null,
    val bankName: String? = null,
    val notes: String? = null,
    val currency: CurrencyCode = CurrencyCode.INR,
    val updatedAtEpochMs: Long,
) {
    init {
        require(principalMinor >= 0L) { "Deposit principal must be non-negative" }
        require(interestRateBps == null || interestRateBps >= 0) { "Interest rate bps must be non-negative" }
        require(rdInstallmentMinor == null || rdInstallmentMinor >= 0L) {
            "RD installment must be non-negative"
        }
    }

    val principal: Money get() = Money(principalMinor, currency)
    val rdInstallment: Money? get() = rdInstallmentMinor?.let { Money(it, currency) }
}

/**
 * Scheme-specific metadata. For NPS, [schemeAccountNumber] holds the PRAN.
 * For EPF/PF, it may hold the UAN or member ID — never invent identifiers.
 */
@Serializable
data class RetirementSchemeDetails(
    val accountId: String,
    val schemeAccountNumber: String? = null,
    val employerName: String? = null,
    val contributionDay: Int? = null,
    val notes: String? = null,
    val updatedAtEpochMs: Long,
) {
    init {
        require(contributionDay == null || contributionDay in 1..31) {
            "contributionDay must be in 1..31"
        }
    }

    /** Alias for NPS PRAN readability in UI and docs. */
    val pran: String? get() = schemeAccountNumber
}

/**
 * Individual investment holding (MF scheme, stock, ETF lot, bond, gold, etc.).
 * Quantity uses micro-units (1 unit = 1_000_000 micro) for fractional MF units.
 */
@Serializable
data class InvestmentHolding(
    val id: String,
    val accountId: String,
    val instrumentKind: InstrumentKind,
    val displayName: String,
    val symbolOrIsin: String? = null,
    val folioOrDematRef: String? = null,
    val quantityMicro: Long = 0L,
    val costBasisMinor: Long = 0L,
    val currency: CurrencyCode = CurrencyCode.INR,
    val isArchived: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    init {
        require(displayName.isNotBlank()) { "Holding display name must not be blank" }
        require(quantityMicro >= 0L) { "Holding quantity must be non-negative" }
        require(costBasisMinor >= 0L) { "Cost basis must be non-negative" }
    }

    val costBasis: Money get() = Money(costBasisMinor, currency)
}

@Serializable
data class HoldingValuation(
    val id: String,
    val holdingId: String,
    val asOfEpochMs: Long,
    val valueMinor: Long,
    val unitPriceMinor: Long? = null,
    val source: ValuationSource,
    val notes: String? = null,
    val currency: CurrencyCode = CurrencyCode.INR,
    val recordedAtEpochMs: Long,
) {
    init {
        require(valueMinor >= 0L) { "Valuation value must be non-negative" }
        require(unitPriceMinor == null || unitPriceMinor >= 0L) { "Unit price must be non-negative" }
    }

    val value: Money get() = Money(valueMinor, currency)
    val unitPrice: Money? get() = unitPriceMinor?.let { Money(it, currency) }
}

/**
 * SIP is a recurring investment **method/schedule**, not an account type.
 */
@Serializable
data class SipSchedule(
    val id: String,
    val accountId: String,
    val holdingId: String? = null,
    val amountMinor: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
    val cadence: BillingCycle = BillingCycle.MONTHLY,
    val dayOfPeriod: Int? = null,
    val nextDueDateLocal: String? = null,
    val status: SipScheduleStatus = SipScheduleStatus.ACTIVE,
    val fundingAccountId: String? = null,
    val notes: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    init {
        require(amountMinor > 0L) { "SIP amount must be positive" }
        require(dayOfPeriod == null || dayOfPeriod in 1..31) { "SIP dayOfPeriod must be in 1..31" }
    }

    val amount: Money get() = Money(amountMinor, currency)
}

@Serializable
data class FnoPosition(
    val id: String,
    val accountId: String,
    val underlyingSymbol: String,
    val instrumentLabel: String,
    val quantity: Long,
    val averagePriceMinor: Long,
    val marginBlockedMinor: Long? = null,
    val status: FnoPositionStatus = FnoPositionStatus.OPEN,
    val currency: CurrencyCode = CurrencyCode.INR,
    val openedAtEpochMs: Long,
    val closedAtEpochMs: Long? = null,
    val notes: String? = null,
    val updatedAtEpochMs: Long,
) {
    init {
        require(underlyingSymbol.isNotBlank()) { "Underlying symbol must not be blank" }
        require(instrumentLabel.isNotBlank()) { "Instrument label must not be blank" }
        require(averagePriceMinor >= 0L) { "Average price must be non-negative" }
        require(marginBlockedMinor == null || marginBlockedMinor >= 0L) {
            "Margin blocked must be non-negative"
        }
    }

    val averagePrice: Money get() = Money(averagePriceMinor, currency)
    val marginBlocked: Money? get() = marginBlockedMinor?.let { Money(it, currency) }
}

@Serializable
data class FnoTrade(
    val id: String,
    val accountId: String,
    val positionId: String? = null,
    val tradeSide: FnoTradeSide,
    val underlyingSymbol: String,
    val instrumentLabel: String,
    val quantity: Long,
    val priceMinor: Long,
    val brokerageMinor: Long = 0L,
    val chargesMinor: Long = 0L,
    val realizedPnlMinor: Long? = null,
    val tradedAtEpochMs: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
    val linkedTransactionId: String? = null,
    val notes: String? = null,
    val createdAtEpochMs: Long,
) {
    init {
        require(quantity > 0L) { "Trade quantity must be positive" }
        require(priceMinor >= 0L) { "Trade price must be non-negative" }
        require(brokerageMinor >= 0L) { "Brokerage must be non-negative" }
        require(chargesMinor >= 0L) { "Charges must be non-negative" }
        require(underlyingSymbol.isNotBlank()) { "Underlying symbol must not be blank" }
    }

    val price: Money get() = Money(priceMinor, currency)
    val brokerage: Money get() = Money(brokerageMinor, currency)
    val charges: Money get() = Money(chargesMinor, currency)
    val realizedPnl: Money? get() = realizedPnlMinor?.let { Money(it, currency) }
}
