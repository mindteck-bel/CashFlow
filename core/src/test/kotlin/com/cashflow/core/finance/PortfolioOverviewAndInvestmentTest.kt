package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.HoldingValuation
import com.cashflow.core.model.InstrumentKind
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.ValuationSource
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PortfolioOverviewAndInvestmentTest {

    private val epoch = 1_700_000_000_000L

    private fun account(
        id: String,
        name: String,
        type: AccountType,
        opening: Long,
        calculated: Long = opening,
    ) = Account(
        id = id,
        name = name,
        accountType = type,
        openingBalanceMinor = opening,
        calculatedBalanceMinor = calculated,
        createdAtEpochMs = epoch,
        updatedAtEpochMs = epoch,
        ownershipStatus = AccountOwnershipStatus.CONFIRMED,
    )

    private fun txn(
        id: String,
        accountId: String,
        amountMinor: Long,
        direction: TransactionDirection,
        type: TransactionType,
        counterpartyAccountId: String? = null,
    ) = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        transactionType = type,
        direction = direction,
        occurredAtEpochMs = epoch,
        localDate = "2026-03-01",
        accountId = accountId,
        counterpartyAccountId = counterpartyAccountId,
        description = "test",
        sourceType = TransactionSourceType.MANUAL,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 100,
        verificationStatus = VerificationStatus.MANUALLY_ENTERED,
        dedupFingerprint = "fp_$id",
        createdAtEpochMs = epoch,
        updatedAtEpochMs = epoch,
    )

    @Test
    fun accountType_helpers_map_groups_without_treating_sip_or_pran_as_types() {
        assertThat(AccountType.entries.any { it.name == "SIP" }).isFalse()
        assertThat(AccountType.entries.any { it.name == "PRAN" }).isFalse()
        assertThat(AccountType.NPS.isRetirement).isTrue()
        assertThat(AccountType.MUTUAL_FUND.isInvestment).isTrue()
        assertThat(AccountType.FIXED_DEPOSIT.isDeposit).isTrue()
        assertThat(AccountType.OTHER_BORROWING.isLiability).isTrue()
        assertThat(AccountType.CURRENT.isBankAccount).isTrue()
        assertThat(AccountType.SAVINGS.accountGroup.name).isEqualTo("BANKING")
        assertThat(AccountType.EPF.accountGroup.name).isEqualTo("RETIREMENT_AND_GOVERNMENT")
        assertThat(AccountType.GOLD.accountGroup.name).isEqualTo("INVESTMENTS")
        assertThat(AccountType.MEAL_BENEFIT.isBankOrCashBalance).isFalse()
        assertThat(AccountType.CASH.isBankOrCashBalance).isTrue()
        assertThat(AccountType.WALLET.isBankOrCashBalance).isTrue()
        assertThat(AccountType.MEAL_BENEFIT.isPaymentCapableSource).isTrue()
        assertThat(AccountType.CREDIT_CARD.isPaymentCapableSource).isTrue()
        assertThat(AccountType.NPS.isPaymentCapableSource).isFalse()
        assertThat(AccountType.LOAN.isPaymentCapableSource).isFalse()
        assertThat(AccountType.CUSTOM.isPaymentCapableSource).isFalse()
        assertThat(AccountType.SAVINGS.accountsListGroup.name).isEqualTo("BANK_AND_CASH")
        assertThat(AccountType.MEAL_BENEFIT.accountsListGroup.name).isEqualTo("MEAL_AND_BENEFIT")
        assertThat(AccountType.CREDIT_CARD.accountsListGroup.name).isEqualTo("CREDIT_CARDS")
        assertThat(AccountType.LOAN.accountsListGroup.name).isEqualTo("LOANS")
        assertThat(AccountType.NPS.accountsListGroup.name).isEqualTo("RETIREMENT")
        assertThat(AccountType.MUTUAL_FUND.accountsListGroup.name).isEqualTo("INVESTMENTS")
    }

    @Test
    fun meal_benefit_balances_are_assets_but_excluded_from_bank_and_cash() {
        val bank = account("acc_bank", "Savings", AccountType.SAVINGS, 100_000_00L)
        val meal = account("acc_meal", "Pluxee", AccountType.MEAL_BENEFIT, 5_000_00L)
        val overview = PortfolioOverviewCalculator.summarize(
            accounts = listOf(bank, meal),
            transactions = emptyList(),
        )
        assertThat(overview.bankAndCashBalances.amount.amountMinor).isEqualTo(100_000_00L)
        assertThat(overview.mealBenefitBalances.amount.amountMinor).isEqualTo(5_000_00L)
        assertThat(overview.totalAssets.amount.amountMinor).isEqualTo(105_000_00L)
        assertThat(overview.netWorth.amount.amountMinor).isEqualTo(105_000_00L)
    }

    @Test
    fun investment_contribution_is_excluded_from_operating_expenses() {
        val bank = account("acc_bank", "HDFC", AccountType.SAVINGS, 500_000_00L)
        val nps = account("acc_nps", "NPS", AccountType.NPS, 0L)
        val contribution = txn(
            id = "txn_nps",
            accountId = bank.id,
            amountMinor = 10_000_00L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.INVESTMENT,
            counterpartyAccountId = nps.id,
        )
        val grocery = txn(
            id = "txn_exp",
            accountId = bank.id,
            amountMinor = 500_00L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.EXPENSE,
        )

        val summary = FinancialSummaryCalculator.summarize(
            transactions = listOf(contribution, grocery),
            currency = CurrencyCode.INR,
            accountsById = mapOf(bank.id to bank, nps.id to nps),
        )

        assertThat(summary.grossExpenses.amountMinor).isEqualTo(500_00L)
        assertThat(summary.investmentOutflow.amountMinor).isEqualTo(10_000_00L)
        assertThat(summary.netExpenses.amountMinor).isEqualTo(500_00L)
    }

    @Test
    fun portfolio_overview_buckets_assets_liabilities_investments_and_retirement() {
        val bank = account("acc_bank", "Savings", AccountType.SAVINGS, 100_000_00L)
        val cc = account("acc_cc", "Card", AccountType.CREDIT_CARD, -20_000_00L, calculated = -20_000_00L)
            .copy(creditCardOutstandingMinor = 20_000_00L, creditLimitMinor = 100_000_00L)
        val ppf = account("acc_ppf", "PPF", AccountType.PPF, 50_000_00L)
        val mf = account("acc_mf", "MF Folio", AccountType.MUTUAL_FUND, 0L)
        val holding = InvestmentHolding(
            id = "hold_1",
            accountId = mf.id,
            instrumentKind = InstrumentKind.MUTUAL_FUND_SCHEME,
            displayName = "Index Fund",
            quantityMicro = 100_000_000L,
            costBasisMinor = 25_000_00L,
            createdAtEpochMs = epoch,
            updatedAtEpochMs = epoch,
        )
        val valuation = HoldingValuation(
            id = "hval_1",
            holdingId = holding.id,
            asOfEpochMs = epoch,
            valueMinor = 30_000_00L,
            source = ValuationSource.MANUAL,
            recordedAtEpochMs = epoch,
        )

        val overview = PortfolioOverviewCalculator.summarize(
            accounts = listOf(bank, cc, ppf, mf),
            transactions = emptyList(),
            holdings = listOf(holding),
            latestValuationsByHoldingId = mapOf(holding.id to valuation),
        )

        assertThat(overview.bankAndCashBalances.amount.amountMinor).isEqualTo(100_000_00L)
        assertThat(overview.retirementSavings.amount.amountMinor).isEqualTo(50_000_00L)
        assertThat(overview.investmentValue.amount.amountMinor).isEqualTo(30_000_00L)
        assertThat(overview.investmentValue.provenance).isEqualTo(ValueProvenance.MANUAL)
        assertThat(overview.totalLiabilities.amount.amountMinor).isEqualTo(20_000_00L)
        assertThat(overview.creditCardOutstanding.amount.amountMinor).isEqualTo(20_000_00L)
        assertThat(overview.loanPrincipalOutstanding.amount.amountMinor).isEqualTo(0L)
        assertThat(overview.totalCreditLimit.amountMinor).isEqualTo(100_000_00L)
        assertThat(overview.creditCardAccountCount).isEqualTo(1)
        assertThat(overview.retirementAccountCount).isEqualTo(1)
        assertThat(overview.investmentAccountCount).isEqualTo(1)
        // assets = bank 100k + retirement 50k + investment 30k
        assertThat(overview.totalAssets.amount.amountMinor).isEqualTo(180_000_00L)
        assertThat(overview.netWorth.amount.amountMinor).isEqualTo(160_000_00L)
    }

    @Test
    fun missing_investment_valuation_is_none_not_zero_asset_fiction() {
        val mf = account("acc_mf", "MF Folio", AccountType.MUTUAL_FUND, 0L)
        val overview = PortfolioOverviewCalculator.summarize(
            accounts = listOf(mf),
            transactions = emptyList(),
            holdings = emptyList(),
        )
        assertThat(overview.investmentValue.amount.amountMinor).isEqualTo(0L)
        assertThat(overview.investmentValue.provenance).isEqualTo(ValueProvenance.NONE)
    }

    @Test
    fun holdings_without_valuation_use_cost_basis_only_and_never_invent_market_value() {
        val holding = InvestmentHolding(
            id = "hold_2",
            accountId = "acc_mf",
            instrumentKind = InstrumentKind.STOCK_EQUITY,
            displayName = "INFY",
            quantityMicro = 10_000_000L,
            costBasisMinor = 12_000_00L,
            createdAtEpochMs = epoch,
            updatedAtEpochMs = epoch,
        )
        val bucket = PortfolioOverviewCalculator.summarizeHoldings(
            holdings = listOf(holding),
            latestValuationsByHoldingId = emptyMap(),
        )
        assertThat(bucket.amount.amountMinor).isEqualTo(12_000_00L)
        assertThat(bucket.provenance).isEqualTo(ValueProvenance.COST_BASIS_ONLY)
    }

    @Test
    fun other_borrowing_is_treated_as_liability_in_reconciler() {
        val loan = account("acc_borrow", "Friends loan", AccountType.OTHER_BORROWING, 40_000_00L)
        val repayment = txn(
            id = "txn_pay",
            accountId = loan.id,
            amountMinor = 5_000_00L,
            direction = TransactionDirection.CREDIT,
            type = TransactionType.LOAN_REPAYMENT,
        )
        val rec = AccountBalanceReconciler.reconcile(loan, listOf(repayment))
        assertThat(rec.isLiabilityAccount).isTrue()
        assertThat(rec.outstandingLiability?.amountMinor).isEqualTo(35_000_00L)
        assertThat(rec.calculatedBalance.amountMinor).isEqualTo(-35_000_00L)
    }
}
