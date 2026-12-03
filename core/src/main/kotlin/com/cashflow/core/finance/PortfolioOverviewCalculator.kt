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
    /** Combined CC + loan principal (same as [totalLiabilities]; kept for callers). */
    val creditCardAndLoanOutstanding: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    /** Credit-card outstanding only — never mixed with loan principal in UI cards. */
    val creditCardOutstanding: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    /** Loan / other-borrowing principal outstanding only. */
    val loanPrincipalOutstanding: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    val netWorth: PortfolioBucket = PortfolioBucket(Money.zero(currency)),
    /** Sum of available credit across cards — not an asset. */
    val totalAvailableCreditLimit: Money = Money.zero(currency),
    /** Sum of card credit limits (neutral). */
    val totalCreditLimit: Money = Money.zero(currency),
    val ownedAccountCount: Int = 0,
    val bankAndCashAccountCount: Int = 0,
    val mealBenefitAccountCount: Int = 0,
    val investmentAccountCount: Int = 0,
    val retirementAccountCount: Int = 0,
    val creditCardAccountCount: Int = 0,
    val loanAccountCount: Int = 0,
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
        var creditCardMinor = 0L
        var loanMinor = 0L
        var availableCreditMinor = 0L
        var creditLimitMinor = 0L
        var bankCashCount = 0
        var mealBenefitCount = 0
        var investmentCount = 0
        var retirementCount = 0
        var creditCardCount = 0
        var loanCount = 0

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
                    if (account.accountType == AccountType.CREDIT_CARD) {
                        creditCardMinor = Math.addExact(creditCardMinor, outstanding)
                        creditCardCount++
                        val avail = rec?.availableCreditLimit?.amountMinor ?: account.availableCreditLimitMinor
                        if (avail != null && avail > 0L) {
                            availableCreditMinor = Math.addExact(availableCreditMinor, avail)
                        }
                        val limit = account.creditLimitMinor
                            ?: if (avail != null) Math.addExact(outstanding, avail) else null
                        if (limit != null && limit > 0L) {
                            creditLimitMinor = Math.addExact(creditLimitMinor, limit)
                        }
                    } else {
                        loanMinor = Math.addExact(loanMinor, outstanding)
                        loanCount++
                    }
                }
                account.accountType.isMealBenefit -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    mealBenefitMinor = Math.addExact(mealBenefitMinor, bal)
                    mealBenefitCount++
                }
                account.accountType.isBankOrCashBalance -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    bankCashMinor = Math.addExact(bankCashMinor, bal)
                    bankCashCount++
                }
                account.accountType.isDeposit -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    depositMinor = Math.addExact(depositMinor, bal)
                    bankCashCount++
                }
                account.accountType.isRetirement -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    retirementMinor = Math.addExact(retirementMinor, bal)
                    retirementCount++
                }
                account.accountType.isInvestment -> {
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    investmentAccountLedgerMinor = Math.addExact(investmentAccountLedgerMinor, bal)
                    investmentCount++
                }
                else -> {
                    // CUSTOM and any unclassified asset: treat as bank/cash-like ledger asset
                    val bal = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                    bankCashMinor = Math.addExact(bankCashMinor, bal)
                    bankCashCount++
                }
            }
        }
        val liabilityMinor = Math.addExact(creditCardMinor, loanMinor)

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
            creditCardOutstanding = PortfolioBucket(
                Money(creditCardMinor, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            loanPrincipalOutstanding = PortfolioBucket(
                Money(loanMinor, currency),
                ValueProvenance.LEDGER_CALCULATED,
            ),
            netWorth = PortfolioBucket(Money(netWorthMinor, currency), ValueProvenance.MIXED),
            totalAvailableCreditLimit = Money(availableCreditMinor, currency),
            totalCreditLimit = Money(creditLimitMinor, currency),
            ownedAccountCount = ownedActive.size,
            bankAndCashAccountCount = bankCashCount,
            mealBenefitAccountCount = mealBenefitCount,
            investmentAccountCount = investmentCount,
            retirementAccountCount = retirementCount,
            creditCardAccountCount = creditCardCount,
            loanAccountCount = loanCount,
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
