package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

data class FinancialSummary(
    val currency: CurrencyCode,
    val grossIncome: Money,
    val grossExpenses: Money,
    val totalRefundsAndReversals: Money,
    val netExpenses: Money,
    val netCashFlow: Money,
    val savingsRatePercent: BigDecimal,
    val investmentOutflow: Money,
    val emiOutflow: Money,
    val excludedTransferVolume: Money,
    val excludedCardSettlementVolume: Money,
    val categoryExpenseTotals: Map<String, Money>,
    val includedTransactionCount: Int,
    val excludedTransactionCount: Int,
)

data class BudgetUtilization(
    val budgetId: String,
    val spent: Money,
    val limit: Money,
    val remaining: Money,
    val utilizationPercent: BigDecimal,
    val isWarning: Boolean,
    val isExceeded: Boolean,
)

/**
 * Pure-domain, decimal-safe financial aggregation engine.
 *
 * Anti-double-count invariants:
 * - [VerificationStatus.IGNORED] transactions are always excluded.
 * - [TransactionType.INTERNAL_TRANSFER] is never counted as income or expense.
 * - [TransactionType.CREDIT_CARD_PAYMENT] is excluded when flagged `isExcludedFromTotals`
 *   or when the counterparty credit card tracks purchases individually (`trackCardPurchasesIndividually = true`).
 * - [TransactionType.REFUND] and [TransactionType.REVERSAL] credits offset gross expenses
 *   (and debit reversals reduce refunds / add back to expenses) without inflating income.
 * - All monetary sums use exact 64-bit integer minor units (`Long` + `Math.addExact` / `Math.subtractExact`);
 *   percentages and proration use `BigDecimal` with `MathContext.DECIMAL64` and `RoundingMode.HALF_EVEN`.
 */
object FinancialSummaryCalculator {

    private val HUNDRED = BigDecimal.valueOf(100)
    private val WEEKS_PER_YEAR = BigDecimal.valueOf(52)
    private val MONTHS_PER_YEAR = BigDecimal.valueOf(12)
    private val AVERAGE_DAYS_PER_MONTH = BigDecimal("365.25")
        .divide(MONTHS_PER_YEAR, MathContext.DECIMAL64)

    fun summarize(
        transactions: Iterable<FinancialTransaction>,
        currency: CurrencyCode = CurrencyCode.INR,
        accountsById: Map<String, Account> = emptyMap(),
    ): FinancialSummary {
        var grossIncomeMinor = 0L
        var grossExpensesMinor = 0L
        var refundsAndReversalsMinor = 0L
        var investmentOutflowMinor = 0L
        var emiOutflowMinor = 0L
        var excludedTransferMinor = 0L
        var excludedCardSettlementMinor = 0L
        var includedCount = 0
        var excludedCount = 0
        val categoryTotalsMinor = linkedMapOf<String, Long>()

        for (txn in transactions) {
            if (txn.currency != currency) continue

            if (txn.verificationStatus == VerificationStatus.IGNORED) {
                excludedCount++
                continue
            }

            if (txn.transactionType == TransactionType.INTERNAL_TRANSFER) {
                excludedCount++
                if (txn.direction == TransactionDirection.DEBIT || txn.linkedTransactionId == null) {
                    excludedTransferMinor = Math.addExact(excludedTransferMinor, txn.amountMinor)
                }
                continue
            }

            if (txn.transactionType == TransactionType.CREDIT_CARD_PAYMENT) {
                val counterparty = txn.counterpartyAccountId?.let(accountsById::get)
                val primaryAccount = accountsById[txn.accountId]
                val cardTracksIndividually = when {
                    counterparty?.accountType == AccountType.CREDIT_CARD -> counterparty.trackCardPurchasesIndividually
                    primaryAccount?.accountType == AccountType.CREDIT_CARD -> primaryAccount.trackCardPurchasesIndividually
                    else -> false
                }
                if (txn.isExcludedFromTotals || cardTracksIndividually) {
                    excludedCount++
                    if (txn.direction == TransactionDirection.DEBIT || txn.linkedTransactionId == null) {
                        excludedCardSettlementMinor = Math.addExact(excludedCardSettlementMinor, txn.amountMinor)
                    }
                    continue
                }
            }

            if (txn.isExcludedFromTotals) {
                excludedCount++
                continue
            }

            includedCount++
            when (txn.transactionType) {
                TransactionType.INCOME -> {
                    grossIncomeMinor = if (txn.direction == TransactionDirection.CREDIT) {
                        Math.addExact(grossIncomeMinor, txn.amountMinor)
                    } else {
                        Math.subtractExact(grossIncomeMinor, txn.amountMinor)
                    }
                }

                TransactionType.EXPENSE,
                TransactionType.OTHER,
                TransactionType.CREDIT_CARD_PAYMENT,
                -> {
                    if (txn.direction == TransactionDirection.DEBIT) {
                        grossExpensesMinor = Math.addExact(grossExpensesMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, txn.amountMinor)
                    } else {
                        refundsAndReversalsMinor = Math.addExact(refundsAndReversalsMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, Math.negateExact(txn.amountMinor))
                    }
                }

                TransactionType.EMI,
                TransactionType.LOAN_REPAYMENT,
                -> {
                    if (txn.direction == TransactionDirection.DEBIT) {
                        val interestExpense = txn.interestMinor
                        val expensePortion = if (txn.principalMinor != null || interestExpense != null) {
                            interestExpense ?: 0L
                        } else {
                            txn.amountMinor
                        }
                        if (expensePortion > 0L) {
                            grossExpensesMinor = Math.addExact(grossExpensesMinor, expensePortion)
                            accumulateCategory(categoryTotalsMinor, txn.categoryId, expensePortion)
                        }
                        emiOutflowMinor = Math.addExact(emiOutflowMinor, txn.amountMinor)
                    } else {
                        refundsAndReversalsMinor = Math.addExact(refundsAndReversalsMinor, txn.amountMinor)
                        emiOutflowMinor = Math.subtractExact(emiOutflowMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, Math.negateExact(txn.amountMinor))
                    }
                }

                TransactionType.LOAN_DISBURSEMENT -> Unit // Liability inflow, never income

                TransactionType.REFUND,
                TransactionType.REVERSAL,
                -> {
                    if (txn.direction == TransactionDirection.CREDIT) {
                        refundsAndReversalsMinor = Math.addExact(refundsAndReversalsMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, Math.negateExact(txn.amountMinor))
                    } else {
                        grossExpensesMinor = Math.addExact(grossExpensesMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, txn.amountMinor)
                    }
                }

                TransactionType.INVESTMENT -> {
                    if (txn.direction == TransactionDirection.DEBIT) {
                        investmentOutflowMinor = Math.addExact(investmentOutflowMinor, txn.amountMinor)
                    } else {
                        grossIncomeMinor = Math.addExact(grossIncomeMinor, txn.amountMinor)
                    }
                }

                TransactionType.INTERNAL_TRANSFER -> Unit // Handled above
            }
        }

        val netExpensesMinor = Math.subtractExact(grossExpensesMinor, refundsAndReversalsMinor)
        val netCashFlowMinor = Math.subtractExact(grossIncomeMinor, netExpensesMinor)
        val savingsRate = if (grossIncomeMinor <= 0L) {
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN)
        } else {
            BigDecimal.valueOf(netCashFlowMinor)
                .multiply(HUNDRED, MathContext.DECIMAL64)
                .divide(BigDecimal.valueOf(grossIncomeMinor), 2, RoundingMode.HALF_EVEN)
        }

        return FinancialSummary(
            currency = currency,
            grossIncome = Money(grossIncomeMinor, currency),
            grossExpenses = Money(grossExpensesMinor, currency),
            totalRefundsAndReversals = Money(refundsAndReversalsMinor, currency),
            netExpenses = Money(netExpensesMinor, currency),
            netCashFlow = Money(netCashFlowMinor, currency),
            savingsRatePercent = savingsRate,
            investmentOutflow = Money(investmentOutflowMinor, currency),
            emiOutflow = Money(emiOutflowMinor, currency),
            excludedTransferVolume = Money(excludedTransferMinor, currency),
            excludedCardSettlementVolume = Money(excludedCardSettlementMinor, currency),
            categoryExpenseTotals = categoryTotalsMinor.mapValues { (_, minor) -> Money(minor, currency) },
            includedTransactionCount = includedCount,
            excludedTransactionCount = excludedCount,
        )
    }

    fun monthlyNormalizedAmount(subscription: Subscription): Money {
        val raw = BigDecimal.valueOf(subscription.amountMinor)
        val normalizedMinor = when (subscription.billingCycle) {
            BillingCycle.WEEKLY -> raw
                .multiply(WEEKS_PER_YEAR, MathContext.DECIMAL64)
                .divide(MONTHS_PER_YEAR, 0, RoundingMode.HALF_EVEN)
                .longValueExact()

            BillingCycle.MONTHLY -> subscription.amountMinor

            BillingCycle.QUARTERLY -> raw
                .divide(BigDecimal.valueOf(3), 0, RoundingMode.HALF_EVEN)
                .longValueExact()

            BillingCycle.HALF_YEARLY -> raw
                .divide(BigDecimal.valueOf(6), 0, RoundingMode.HALF_EVEN)
                .longValueExact()

            BillingCycle.ANNUAL -> raw
                .divide(MONTHS_PER_YEAR, 0, RoundingMode.HALF_EVEN)
                .longValueExact()

            BillingCycle.CUSTOM_DAYS -> {
                val interval = requireNotNull(subscription.customIntervalDays) {
                    "customIntervalDays required for CUSTOM_DAYS billing cycle"
                }
                raw.multiply(AVERAGE_DAYS_PER_MONTH, MathContext.DECIMAL64)
                    .divide(BigDecimal.valueOf(interval.toLong()), 0, RoundingMode.HALF_EVEN)
                    .longValueExact()
            }
        }
        return Money(normalizedMinor, subscription.currency)
    }

    fun evaluateBudget(budget: Budget, spent: Money): BudgetUtilization {
        require(budget.currency == spent.currency) {
            "Budget currency ${budget.currency} does not match spent currency ${spent.currency}"
        }
        val pct = spent.percentageOf(budget.limitAmount)
        val remaining = budget.limitAmount - spent
        val warningThreshold = BigDecimal.valueOf(budget.warningThresholdPct.toLong())
        val isExceeded = spent.amountMinor > budget.limitAmountMinor
        val isWarning = !isExceeded && pct >= warningThreshold
        return BudgetUtilization(
            budgetId = budget.id,
            spent = spent,
            limit = budget.limitAmount,
            remaining = remaining,
            utilizationPercent = pct,
            isWarning = isWarning,
            isExceeded = isExceeded,
        )
    }

    private fun accumulateCategory(
        totals: MutableMap<String, Long>,
        categoryId: String?,
        deltaMinor: Long,
    ) {
        if (categoryId == null) return
        val previous = totals[categoryId] ?: 0L
        totals[categoryId] = Math.addExact(previous, deltaMinor)
    }
}
