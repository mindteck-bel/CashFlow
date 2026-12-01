package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal

class FinancialSummaryCalculatorTest {

    private val now = 1_764_556_800_000L

    private val savingsAccount = Account(
        id = "acc_hdfc",
        name = "HDFC Savings ••1234",
        accountType = AccountType.SAVINGS,
        openingBalanceMinor = 10_000_00L,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private val trackedCreditCard = Account(
        id = "acc_cc_tracked",
        name = "HDFC Regalia ••5678",
        accountType = AccountType.CREDIT_CARD,
        trackCardPurchasesIndividually = true,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private val untrackedCreditCard = Account(
        id = "acc_cc_untracked",
        name = "Corp Card ••9999",
        accountType = AccountType.CREDIT_CARD,
        trackCardPurchasesIndividually = false,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    @Test
    fun `summarizes income, expenses, refunds, reversals, EMI, investments and prevents double counting`() {
        val accounts = listOf(savingsAccount, trackedCreditCard, untrackedCreditCard).associateBy { it.id }

        val txns = listOf(
            // Salary ₹1,00,000.00
            txn("t1", 10_000_000L, TransactionType.INCOME, TransactionDirection.CREDIT, "acc_hdfc", "cat_salary"),
            // Food ₹1,250.50
            txn("t2", 125_050L, TransactionType.EXPENSE, TransactionDirection.DEBIT, "acc_hdfc", "cat_food"),
            // Card purchase ₹4,500.00 on tracked card
            txn("t3", 450_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, "acc_cc_tracked", "cat_shopping"),
            // Refund ₹500.00 on shopping (offsets expenses, does not inflate income)
            txn("t4", 50_000L, TransactionType.REFUND, TransactionDirection.CREDIT, "acc_cc_tracked", "cat_shopping"),
            // Reversal ₹250.50 on food
            txn("t5", 25_050L, TransactionType.REVERSAL, TransactionDirection.CREDIT, "acc_hdfc", "cat_food"),
            // EMI ₹15,000.00
            txn("t6", 1_500_000L, TransactionType.EMI, TransactionDirection.DEBIT, "acc_hdfc", "cat_emi"),
            // SIP Investment ₹20,000.00 (tracked separately from consumption expenses)
            txn("t7", 2_000_000L, TransactionType.INVESTMENT, TransactionDirection.DEBIT, "acc_hdfc", "cat_invest"),
            // Internal transfer debit & credit legs (MUST be excluded even if isExcludedFromTotals=false)
            txn(
                id = "t8",
                amountMinor = 500_000L,
                type = TransactionType.INTERNAL_TRANSFER,
                direction = TransactionDirection.DEBIT,
                accountId = "acc_hdfc",
                categoryId = "cat_transfer",
                counterpartyAccountId = "acc_other",
                linkedTransactionId = "t9",
                isExcludedFromTotals = false,
            ),
            txn(
                id = "t9",
                amountMinor = 500_000L,
                type = TransactionType.INTERNAL_TRANSFER,
                direction = TransactionDirection.CREDIT,
                accountId = "acc_other",
                categoryId = "cat_transfer",
                counterpartyAccountId = "acc_hdfc",
                linkedTransactionId = "t8",
                isExcludedFromTotals = false,
            ),
            // Credit card bill payment to TRACKED card ₹4,000.00 -> MUST be excluded to avoid double count
            txn(
                id = "t10",
                amountMinor = 400_000L,
                type = TransactionType.CREDIT_CARD_PAYMENT,
                direction = TransactionDirection.DEBIT,
                accountId = "acc_hdfc",
                categoryId = "cat_cc_pay",
                counterpartyAccountId = "acc_cc_tracked",
                isExcludedFromTotals = false,
            ),
            // Credit card bill payment to UNTRACKED card ₹3,000.00 -> counts as expense
            txn(
                id = "t11",
                amountMinor = 300_000L,
                type = TransactionType.CREDIT_CARD_PAYMENT,
                direction = TransactionDirection.DEBIT,
                accountId = "acc_hdfc",
                categoryId = "cat_cc_pay",
                counterpartyAccountId = "acc_cc_untracked",
                isExcludedFromTotals = false,
            ),
            // Ignored transaction ₹9,999.00 -> excluded
            txn(
                id = "t12",
                amountMinor = 999_900L,
                type = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                accountId = "acc_hdfc",
                categoryId = "cat_food",
                verificationStatus = VerificationStatus.IGNORED,
            ),
        )

        val summary = FinancialSummaryCalculator.summarize(txns, CurrencyCode.INR, accounts)

        assertThat(summary.grossIncome).isEqualTo(Money(10_000_000L, CurrencyCode.INR))
        // Gross expenses: 125_050 + 450_000 + 1_500_000 + 300_000 = 2_375_050
        assertThat(summary.grossExpenses).isEqualTo(Money(2_375_050L, CurrencyCode.INR))
        // Refunds + reversals: 50_000 + 25_050 = 75_050
        assertThat(summary.totalRefundsAndReversals).isEqualTo(Money(75_050L, CurrencyCode.INR))
        // Net expenses: 2_375_050 - 75_050 = 2_300_000 (₹23,000.00)
        assertThat(summary.netExpenses).isEqualTo(Money(2_300_000L, CurrencyCode.INR))
        // Net cashflow: 10_000_000 - 2_300_000 = 7_700_000 (₹77,000.00)
        assertThat(summary.netCashFlow).isEqualTo(Money(7_700_000L, CurrencyCode.INR))
        assertThat(summary.savingsRatePercent).isEqualTo(BigDecimal("77.00"))
        assertThat(summary.emiOutflow).isEqualTo(Money(1_500_000L, CurrencyCode.INR))
        assertThat(summary.investmentOutflow).isEqualTo(Money(2_000_000L, CurrencyCode.INR))
        assertThat(summary.excludedTransferVolume).isEqualTo(Money(500_000L, CurrencyCode.INR))
        assertThat(summary.excludedCardSettlementVolume).isEqualTo(Money(400_000L, CurrencyCode.INR))
        assertThat(summary.categoryExpenseTotals["cat_food"]).isEqualTo(Money(100_000L, CurrencyCode.INR))
        assertThat(summary.categoryExpenseTotals["cat_shopping"]).isEqualTo(Money(400_000L, CurrencyCode.INR))
        assertThat(summary.includedTransactionCount).isEqualTo(8)
        assertThat(summary.excludedTransactionCount).isEqualTo(4)
    }

    @Test
    fun `handles very large multi-crore paise amounts without floating-point precision loss`() {
        // ₹90,07,19,92,54,740.99 (exceeds IEEE-754 Double 53-bit exact integer limit 2^53 = 9_007_199_254_740_992)
        val hugeIncome1 = 9_007_199_254_740_993L
        val hugeIncome2 = 100_000_000_000_007L
        val hugeExpense = 1_000_000_000_000_001L

        val txns = listOf(
            txn("h1", hugeIncome1, TransactionType.INCOME, TransactionDirection.CREDIT, "acc_hdfc", "cat_salary"),
            txn("h2", hugeIncome2, TransactionType.INCOME, TransactionDirection.CREDIT, "acc_hdfc", "cat_salary"),
            txn("h3", hugeExpense, TransactionType.EXPENSE, TransactionDirection.DEBIT, "acc_hdfc", "cat_shopping"),
        )

        val summary = FinancialSummaryCalculator.summarize(txns, CurrencyCode.INR)

        assertThat(summary.grossIncome.amountMinor).isEqualTo(9_107_199_254_741_000L)
        assertThat(summary.netExpenses.amountMinor).isEqualTo(1_000_000_000_000_001L)
        assertThat(summary.netCashFlow.amountMinor).isEqualTo(8_107_199_254_740_999L)
    }

    @Test
    fun `normalizes subscription billing cycles and evaluates budget thresholds accurately`() {
        val annualPrime = Subscription(
            id = "sub_prime",
            name = "Amazon Prime",
            amountMinor = 149_900L, // ₹1,499.00/yr -> ₹124.9166... -> 12492 paise
            billingCycle = BillingCycle.ANNUAL,
            status = SubscriptionStatus.ACTIVE,
            startDateLocal = "2026-01-01",
            nextDueDateLocal = "2027-01-01",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        assertThat(FinancialSummaryCalculator.monthlyNormalizedAmount(annualPrime))
            .isEqualTo(Money(12_492L, CurrencyCode.INR))

        val quarterly = annualPrime.copy(id = "sub_q", amountMinor = 100_000L, billingCycle = BillingCycle.QUARTERLY)
        assertThat(FinancialSummaryCalculator.monthlyNormalizedAmount(quarterly))
            .isEqualTo(Money(33_333L, CurrencyCode.INR))

        val weekly = annualPrime.copy(id = "sub_w", amountMinor = 12_000L, billingCycle = BillingCycle.WEEKLY)
        assertThat(FinancialSummaryCalculator.monthlyNormalizedAmount(weekly))
            .isEqualTo(Money(52_000L, CurrencyCode.INR))

        val budget = Budget(
            id = "b_food",
            name = "Food",
            categoryId = "cat_food",
            periodType = BudgetPeriodType.MONTHLY,
            limitAmountMinor = 1_000_000L,
            warningThresholdPct = 80,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        val warningState = FinancialSummaryCalculator.evaluateBudget(budget, Money(850_000L, CurrencyCode.INR))
        assertThat(warningState.utilizationPercent).isEqualTo(BigDecimal("85.00"))
        assertThat(warningState.remaining).isEqualTo(Money(150_000L, CurrencyCode.INR))
        assertThat(warningState.isWarning).isTrue()
        assertThat(warningState.isExceeded).isFalse()

        val exceededState = FinancialSummaryCalculator.evaluateBudget(budget, Money(1_125_000L, CurrencyCode.INR))
        assertThat(exceededState.utilizationPercent).isEqualTo(BigDecimal("112.50"))
        assertThat(exceededState.remaining).isEqualTo(Money(-125_000L, CurrencyCode.INR))
        assertThat(exceededState.isWarning).isFalse()
        assertThat(exceededState.isExceeded).isTrue()
    }

    private fun txn(
        id: String,
        amountMinor: Long,
        type: TransactionType,
        direction: TransactionDirection,
        accountId: String,
        categoryId: String?,
        counterpartyAccountId: String? = null,
        linkedTransactionId: String? = null,
        isExcludedFromTotals: Boolean = false,
        verificationStatus: VerificationStatus = VerificationStatus.AUTO_CATEGORIZED,
    ) = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        transactionType = type,
        direction = direction,
        occurredAtEpochMs = now,
        localDate = "2026-12-01",
        accountId = accountId,
        counterpartyAccountId = counterpartyAccountId,
        categoryId = categoryId,
        sourceType = TransactionSourceType.SMS_AUTO,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 95,
        verificationStatus = verificationStatus,
        linkedTransactionId = linkedTransactionId,
        dedupFingerprint = "fp_$id",
        isExcludedFromTotals = isExcludedFromTotals,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )
}
