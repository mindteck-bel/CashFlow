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
    val excessRefundCredit: Money = Money.zero(currency),
    val investmentInflow: Money = Money.zero(currency),
    val loanDisbursementInflow: Money = Money.zero(currency),
    val loanPrincipalRepaymentOutflow: Money = Money.zero(currency),
    val verifiedTransactionCount: Int = includedTransactionCount,
    val pendingClarificationCount: Int = 0,
    val pendingClarificationExpenseTotal: Money = Money.zero(currency),
    val uncategorizedExpenseTotal: Money = Money.zero(currency),
    val uncategorizedTransactionCount: Int = 0,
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
 * Pure-domain, decimal-safe financial aggregation engine with strict P&L accounting rules.
 *
 * Anti-double-count & ledger invariants:
 * - [VerificationStatus.IGNORED] transactions are always excluded.
 * - [TransactionType.INTERNAL_TRANSFER] never inflates income or expenses.
 * - [TransactionType.CREDIT_CARD_PAYMENT] never counts as income (card-side credit) and is
 *   excluded from expenses by default; only a bank-side debit explicitly linked to a card with
 *   `trackCardPurchasesIndividually = false` and `isExcludedFromTotals = false` counts as expense.
 * - [TransactionType.LOAN_DISBURSEMENT] is a liability inflow and never counts as income.
 * - [TransactionType.LOAN_REPAYMENT] and [TransactionType.EMI]: when principal/interest split is
 *   present, ONLY `interestMinor` counts as expense (`principalMinor` is debt reduction, tracked in
 *   [FinancialSummary.loanPrincipalRepaymentOutflow]). Unsplit repayments linked to a `LOAN` account
 *   or typed [TransactionType.LOAN_REPAYMENT] never inflate expenses; legacy unsplit `EMI` without a
 *   linked `LOAN` account continues to track cash outflow transparently.
 * - [TransactionType.REFUND] and [TransactionType.REVERSAL] credits offset gross expenses without
 *   inflating income; `netExpenses` is safely clamped at >= 0 with overflow tracked in
 *   [FinancialSummary.excessRefundCredit].
 * - [TransactionType.INVESTMENT] tracks principal outflows/inflows separately from operating P&L.
 * - [TransactionType.EMPLOYER_BENEFIT] meal/benefit allowance credits never inflate [FinancialSummary.grossIncome]
 *   (balance still updates via [AccountBalanceReconciler]).
 * - All monetary sums use exact 64-bit integer minor units (`Long` + `Math.addExact` / `Math.subtractExact`).
 */
object FinancialSummaryCalculator {

    private val HUNDRED = BigDecimal.valueOf(100)
    private val WEEKS_PER_YEAR = BigDecimal.valueOf(52)
    private val MONTHS_PER_YEAR = BigDecimal.valueOf(12)
    private val AVERAGE_DAYS_PER_MONTH = BigDecimal("365.25")
        .divide(MONTHS_PER_YEAR, MathContext.DECIMAL64)

    fun isCreditCardPaymentExcluded(
        txn: FinancialTransaction,
        accountsById: Map<String, Account>,
    ): Boolean {
        if (txn.transactionType != TransactionType.CREDIT_CARD_PAYMENT) return false
        // Credit card side receiving a bill payment is NEVER income and NEVER offsets expenses
        if (txn.direction == TransactionDirection.CREDIT) return true
        if (txn.isExcludedFromTotals) return true

        val counterparty = txn.counterpartyAccountId?.let(accountsById::get)
        val primaryAccount = accountsById[txn.accountId]
        val explicitlyUntrackedCard = when {
            counterparty?.accountType == AccountType.CREDIT_CARD -> !counterparty.trackCardPurchasesIndividually
            primaryAccount?.accountType == AccountType.CREDIT_CARD -> !primaryAccount.trackCardPurchasesIndividually
            else -> false
        }
        // Default: exclude CC bill payments unless explicitly opted into aggregate-bill tracking
        return !explicitlyUntrackedCard
    }

    fun isLoanLedgerCreditLeg(
        txn: FinancialTransaction,
        accountsById: Map<String, Account>,
    ): Boolean {
        if (txn.direction != TransactionDirection.CREDIT) return false
        if (txn.transactionType != TransactionType.LOAN_REPAYMENT && txn.transactionType != TransactionType.EMI) {
            return false
        }
        val primaryAccount = accountsById[txn.accountId]
        return primaryAccount?.accountType?.isLiability == true &&
            primaryAccount.accountType != AccountType.CREDIT_CARD
    }

    fun summarize(
        transactions: Iterable<FinancialTransaction>,
        currency: CurrencyCode = CurrencyCode.INR,
        accountsById: Map<String, Account> = emptyMap(),
    ): FinancialSummary {
        var grossIncomeMinor = 0L
        var grossExpensesMinor = 0L
        var refundsAndReversalsMinor = 0L
        var investmentOutflowMinor = 0L
        var investmentInflowMinor = 0L
        var emiOutflowMinor = 0L
        var loanDisbursementInflowMinor = 0L
        var loanPrincipalRepaymentMinor = 0L
        var excludedTransferMinor = 0L
        var excludedCardSettlementMinor = 0L
        var includedCount = 0
        var excludedCount = 0
        var verifiedCount = 0
        var pendingClarificationCount = 0
        var pendingClarificationExpenseMinor = 0L
        var uncategorizedExpenseMinor = 0L
        var uncategorizedTxnCount = 0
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
                if (isCreditCardPaymentExcluded(txn, accountsById)) {
                    excludedCount++
                    if (txn.direction == TransactionDirection.DEBIT || txn.linkedTransactionId == null) {
                        excludedCardSettlementMinor = Math.addExact(excludedCardSettlementMinor, txn.amountMinor)
                    }
                    continue
                }
            }

            if (txn.transactionType == TransactionType.LOAN_DISBURSEMENT) {
                excludedCount++
                val primaryAccount = accountsById[txn.accountId]
                val isBankCreditLeg = txn.direction == TransactionDirection.CREDIT &&
                    primaryAccount?.accountType?.isLiability != true
                if (isBankCreditLeg || txn.linkedTransactionId == null) {
                    loanDisbursementInflowMinor = Math.addExact(loanDisbursementInflowMinor, txn.amountMinor)
                }
                continue
            }

            if (txn.transactionType == TransactionType.EMPLOYER_BENEFIT) {
                // Meal/benefit card allowance credits update the meal account balance via reconciler
                // but must never inflate salary/operating grossIncome or expense totals.
                excludedCount++
                continue
            }

            if (isLoanLedgerCreditLeg(txn, accountsById)) {
                excludedCount++
                continue
            }

            if (txn.isExcludedFromTotals) {
                excludedCount++
                continue
            }

            includedCount++
            var expenseContributionMinor = 0L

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
                        expenseContributionMinor = txn.amountMinor
                    } else {
                        refundsAndReversalsMinor = Math.addExact(refundsAndReversalsMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, Math.negateExact(txn.amountMinor))
                    }
                }

                TransactionType.EMI,
                TransactionType.LOAN_REPAYMENT,
                -> {
                    if (txn.direction == TransactionDirection.DEBIT) {
                        val primaryAccount = accountsById[txn.accountId]
                        val counterpartyAccount = txn.counterpartyAccountId?.let(accountsById::get)
                        val linkedToLoanAccount =
                            (primaryAccount?.accountType?.isLiability == true &&
                                primaryAccount.accountType != AccountType.CREDIT_CARD) ||
                                (counterpartyAccount?.accountType?.isLiability == true &&
                                    counterpartyAccount.accountType != AccountType.CREDIT_CARD)
                        val hasSplit = txn.principalMinor != null || txn.interestMinor != null

                        val interestExpenseMinor: Long
                        val principalPortionMinor: Long
                        when {
                            hasSplit -> {
                                interestExpenseMinor = txn.interestMinor ?: 0L
                                principalPortionMinor = txn.principalMinor
                                    ?: maxOf(0L, Math.subtractExact(txn.amountMinor, interestExpenseMinor))
                            }
                            linkedToLoanAccount || txn.transactionType == TransactionType.LOAN_REPAYMENT -> {
                                interestExpenseMinor = 0L
                                principalPortionMinor = txn.amountMinor
                            }
                            else -> {
                                // Legacy unsplit EMI with no linked LOAN account
                                interestExpenseMinor = txn.amountMinor
                                principalPortionMinor = 0L
                            }
                        }

                        if (interestExpenseMinor > 0L) {
                            grossExpensesMinor = Math.addExact(grossExpensesMinor, interestExpenseMinor)
                            accumulateCategory(categoryTotalsMinor, txn.categoryId, interestExpenseMinor)
                            expenseContributionMinor = interestExpenseMinor
                        }
                        if (principalPortionMinor > 0L) {
                            loanPrincipalRepaymentMinor = Math.addExact(loanPrincipalRepaymentMinor, principalPortionMinor)
                        }
                        emiOutflowMinor = Math.addExact(emiOutflowMinor, txn.amountMinor)
                    } else {
                        // Bank-side EMI reversal credit
                        refundsAndReversalsMinor = Math.addExact(refundsAndReversalsMinor, txn.amountMinor)
                        emiOutflowMinor = Math.subtractExact(emiOutflowMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, Math.negateExact(txn.amountMinor))
                    }
                }

                TransactionType.REFUND,
                TransactionType.REVERSAL,
                -> {
                    if (txn.direction == TransactionDirection.CREDIT) {
                        refundsAndReversalsMinor = Math.addExact(refundsAndReversalsMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, Math.negateExact(txn.amountMinor))
                    } else {
                        grossExpensesMinor = Math.addExact(grossExpensesMinor, txn.amountMinor)
                        accumulateCategory(categoryTotalsMinor, txn.categoryId, txn.amountMinor)
                        expenseContributionMinor = txn.amountMinor
                    }
                }

                TransactionType.INVESTMENT -> {
                    if (txn.direction == TransactionDirection.DEBIT) {
                        investmentOutflowMinor = Math.addExact(investmentOutflowMinor, txn.amountMinor)
                    } else {
                        investmentInflowMinor = Math.addExact(investmentInflowMinor, txn.amountMinor)
                    }
                }

                TransactionType.INTERNAL_TRANSFER,
                TransactionType.LOAN_DISBURSEMENT,
                TransactionType.EMPLOYER_BENEFIT,
                -> Unit // Handled above
            }

            if (txn.verificationStatus == VerificationStatus.PENDING_CLARIFICATION) {
                pendingClarificationCount++
                if (expenseContributionMinor > 0L) {
                    pendingClarificationExpenseMinor = Math.addExact(
                        pendingClarificationExpenseMinor,
                        expenseContributionMinor,
                    )
                }
            } else {
                verifiedCount++
            }

            if (txn.categoryId == null && expenseContributionMinor > 0L) {
                uncategorizedTxnCount++
                uncategorizedExpenseMinor = Math.addExact(uncategorizedExpenseMinor, expenseContributionMinor)
            }
        }

        val rawNetExpensesMinor = Math.subtractExact(grossExpensesMinor, refundsAndReversalsMinor)
        val netExpensesMinor = maxOf(0L, rawNetExpensesMinor)
        val excessRefundCreditMinor = if (rawNetExpensesMinor < 0L) Math.negateExact(rawNetExpensesMinor) else 0L
        val netCashFlowMinor = Math.addExact(
            Math.subtractExact(grossIncomeMinor, netExpensesMinor),
            excessRefundCreditMinor,
        )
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
            excessRefundCredit = Money(excessRefundCreditMinor, currency),
            investmentInflow = Money(investmentInflowMinor, currency),
            loanDisbursementInflow = Money(loanDisbursementInflowMinor, currency),
            loanPrincipalRepaymentOutflow = Money(loanPrincipalRepaymentMinor, currency),
            verifiedTransactionCount = verifiedCount,
            pendingClarificationCount = pendingClarificationCount,
            pendingClarificationExpenseTotal = Money(pendingClarificationExpenseMinor, currency),
            uncategorizedExpenseTotal = Money(uncategorizedExpenseMinor, currency),
            uncategorizedTransactionCount = uncategorizedTxnCount,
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
