package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.HoldingValuation
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.model.ValuationSource
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money

/**
 * Provenance label for portfolio figures. Never invents valuations — uses only supplied data.
 */
enum class ValueProvenance {
    LEDGER_CALCULATED,
    MANUAL,
    STATEMENT_IMPORT,
    EXTERNAL_OR_NAV,
    COST_BASIS_ONLY,
    MIXED,
    NONE,
}

data class PortfolioBucket(
    val amount: Money,
    val provenance: ValueProvenance = ValueProvenance.LEDGER_CALCULATED,
)

/**
 * Consolidated portfolio overview with explicit asset / liability / investment / retirement buckets.
 */
data class ConsolidatedPortfolioOverview(
    val currency: CurrencyCode = CurrencyCode.INR,
    val totalAssets: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val totalLiabilities: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val investmentValue: PortfolioBucket = PortfolioBucket(Money.zero(currency), ValueProvenance.NONE),
    val retirementSavings: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val bankAndCashBalances: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    /** Meal/benefit prepaid balances — assets, but never mixed into bank & cash. */
    val mealBenefitBalances: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val creditCardAndLoanOutstanding: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val netWorth: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val totalAvailableCreditLimit: Money = Money.zero(currency),
    val ownedAccountCount: Int = 0,
)

object PortfolioOverviewCalculator {

    fun summarize(
        accounts: Iterable<Account>,
        transactions: Iterable<FinancialTransaction>,
        holdings: Iterable<InvestmentHolding> = emptyList(),
        latestValuationsByHoldingId: Map<String, HoldingValuation> = emptyMap(),
        currency: CurrencyCode = CurrencyCode.INR,
    ): ConsolidatedPortfolioOverview {
        val ownedActive = accounts.filter {
            !it.isArchived &&
                it.currency == currency &&
                it.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM
        }
        val reconciliations = AccountBalanceReconciler.reconcileAll(ownedActive, transactions)
            .associateBy { it.accountId }

        var bankCashMinor = 0L
        var depositMinor = 0L
        var mealBenefitMinor = 0L
        var retirementMinor = 0L
        var investmentAccountLedgerMinor = 0L
        var liabilityMinor = 0L
        var availableCreditMinor = 0L

        for (account in ownedActive) {
            val rec = reconciliations[account.id]
            when {
                account.accountType.isLiability -> {
                    val outstanding = rec?.outstandingLiability?.amountMinor
                        ?: if (account.accountType == AccountType.CREDIT_CARD &&
                            account.creditCardOutstandingMinor != null
                        ) {
                            account.creditCardOutstandingMinor
                        } else {
                            kotlin.math.abs(
                                minOf(0L, rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor),
                            )
                        }
                    liabilityMinor = Math.addExact(liabilityMinor, outstanding)
                    if (account.accountType == AccountType.CREDIT_CARD) {
                        val avail = rec?.availableCreditLimit?.amountMinor ?: account.availableCreditLimitMinor
                        if (avail != null && avail > 0L) {
                            availableCreditMinor = Math.addExact(availableCreditMinor, avail)
                        }
                    }
                }
                account.accountType.isMealBenefit -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    mealBenefitMinor = Math.addExact(mealBenefitMinor, bal)
                }
                account.accountType.isBankOrCashBalance -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    bankCashMinor = Math.addExact(bankCashMinor, bal)
                }
                account.accountType.isDeposit -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    depositMinor = Math.addExact(depositMinor, bal)
                }
                account.accountType.isRetirement -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    retirementMinor = Math.addExact(retirementMinor, bal)
                }
                account.accountType.isInvestment -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    investmentAccountLedgerMinor = Math.addExact(investmentAccountLedgerMinor, bal)
                }
                else -> {
                    // CUSTOM and any unclassified asset: treat as bank/cash-like ledger asset
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    bankCashMinor = Math.addExact(bankCashMinor, bal)
                }
            }
        }

        val holdingValue = summarizeHoldings(
            holdings = holdings.filter { !it.isArchived && it.currency == currency },
            latestValuationsByHoldingId = latestValuationsByHoldingId,
            currency = currency,
        )

        // Prefer holding valuations (or cost) when present; otherwise fall back to investment account ledgers.
        val investmentMinor = if (holdingValue.amount.amountMinor > 0L || holdings.any { !it.isArchived }) {
            holdingValue.amount.amountMinor
        } else {
            investmentAccountLedgerMinor
        }
        val investmentProvenance = if (holdingValue.amount.amountMinor > 0L || holdings.any { !it.isArchived }) {
            holdingValue.provenance
        } else if (investmentAccountLedgerMinor != 0L) {
            ValueProvenance.LEDGER_CALCULATED
        } else {
            ValueProvenance.NONE
        }

        val bankCashWithDeposits = Math.addExact(bankCashMinor, depositMinor)
        val totalAssetsMinor = Math.addExact(
            Math.addExact(
                Math.addExact(bankCashWithDeposits, mealBenefitMinor),
                retirementMinor,
            ),
            investmentMinor,
        )
        val netWorthMinor = Math.subtractExact(totalAssetsMinor, liabilityMinor)

        return ConsolidatedPortfolioOverview(
            currency = currency,
            totalAssets = PortfolioBucket(Money(totalAssetsMinor, currency), ValueProvenance.MIXED),
            totalLiabilities = PortfolioBucket(
                Money(liabilityMinor, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            investmentValue = PortfolioBucket(Money(investmentMinor, currency), investmentProvenance),
            retirementSavings = PortfolioBucket(
                Money(retirementMinor, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            bankAndCashBalances = PortfolioBucket(
                Money(bankCashWithDeposits, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            mealBenefitBalances = PortfolioBucket(
                Money(mealBenefitMinor, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            creditCardAndLoanOutstanding = PortfolioBucket(
                Money(liabilityMinor, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            netWorth = PortfolioBucket(Money(netWorthMinor, currency), ValueProvenance.MIXED),
            totalAvailableCreditLimit = Money(availableCreditMinor, currency),
            ownedAccountCount = ownedActive.size,
        )
    }

    /**
     * Holding value uses the latest supplied valuation when present; otherwise cost basis only.
     * Never invents market prices.
     */
    fun summarizeHoldings(
        holdings: Iterable<InvestmentHolding>,
        latestValuationsByHoldingId: Map<String, HoldingValuation>,
        currency: CurrencyCode = CurrencyCode.INR,
    ): PortfolioBucket {
        var totalMinor = 0L
        val sources = linkedSetOf<ValuationSource>()
        var usedCostFallback = false
        var usedValuation = false

        for (holding in holdings) {
            if (holding.currency != currency) continue
            val valuation = latestValuationsByHoldingId[holding.id]
            if (valuation != null) {
                totalMinor = Math.addExact(totalMinor, valuation.valueMinor)
                sources.add(valuation.source)
                usedValuation = true
            } else if (holding.costBasisMinor > 0L) {
                totalMinor = Math.addExact(totalMinor, holding.costBasisMinor)
                usedCostFallback = true
            }
        }

        val provenance = when {
            !usedValuation && !usedCostFallback -> ValueProvenance.NONE
            usedValuation && usedCostFallback -> ValueProvenance.MIXED
            usedCostFallback -> ValueProvenance.COST_BASIS_ONLY
            sources.size > 1 -> ValueProvenance.MIXED
            sources.singleOrNull() == ValuationSource.MANUAL -> ValueProvenance.MANUAL
            sources.singleOrNull() == ValuationSource.STATEMENT_IMPORT -> ValueProvenance.STATEMENT_IMPORT
            sources.singleOrNull() == ValuationSource.COST_BASIS_FALLBACK -> ValueProvenance.COST_BASIS_ONLY
            sources.singleOrNull() == ValuationSource.NAV_ASOF ||
                sources.singleOrNull() == ValuationSource.BROKER_FEED -> ValueProvenance.EXTERNAL_OR_NAV
            else -> ValueProvenance.MIXED
        }

        return PortfolioBucket(Money(totalMinor, currency), provenance)
    }

    fun ValueProvenance.displayLabel(): String = when (this) {
        ValueProvenance.LEDGER_CALCULATED -> "From your transactions"
        ValueProvenance.MANUAL -> "Entered by you"
        ValueProvenance.STATEMENT_IMPORT -> "From a statement"
        ValueProvenance.EXTERNAL_OR_NAV -> "External / NAV update"
        ValueProvenance.COST_BASIS_ONLY -> "Purchase cost (no market value yet)"
        ValueProvenance.MIXED -> "Mixed sources"
        ValueProvenance.NONE -> "No value yet"
    }
}
