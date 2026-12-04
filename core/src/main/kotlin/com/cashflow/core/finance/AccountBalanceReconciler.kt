package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountClassification
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.TransactionRepository
import kotlin.math.abs

enum class ReconciliationStatus {
    RECONCILED,
    DISCREPANCY_DETECTED,
    UNREPORTED,
}

/**
 * High-level net-worth summary across active user-owned accounts (excluding archived accounts and
 * hidden `UNASSIGNED_SYSTEM` staging accounts). Available credit limit is tracked strictly
 * separately and is never added to cash assets or net worth.
 */
data class PortfolioNetWorthSummary(
    val currency: CurrencyCode = CurrencyCode.INR,
    val totalAssets: Money = Money.zero(currency),
    val totalLiabilities: Money = Money.zero(currency),
    val netWorth: Money = Money.zero(currency),
    val totalAvailableCreditLimit: Money = Money.zero(currency),
    val ownedAccountCount: Int = 0,
)

/**
 * Explicitly separates ledger-calculated balance from bank-reported balance and tracks
 * liability-specific metrics (outstanding debt, available credit limit) separately from
 * asset cash balances.
 */
data class AccountReconciliationResult(
    val accountId: String,
    val openingBalance: Money,
    val totalCredits: Money,
    val totalDebits: Money,
    val calculatedBalance: Money,
    val reportedBalance: Money?,
    val reportedAtEpochMs: Long?,
    val discrepancy: Money?,
    val status: ReconciliationStatus,
    val includedTransactionCount: Int,
    val isLiabilityAccount: Boolean = false,
    val outstandingLiability: Money? = null,
    val availableCreditLimit: Money? = null,
    val totalPrincipalRepaid: Money = Money.zero(openingBalance.currency),
    val totalInterestPaid: Money = Money.zero(openingBalance.currency),
)

object AccountBalanceReconciler {

    fun isLiabilityAccount(accountType: AccountType): Boolean = accountType.isLiability

    fun isLiabilityAccount(
        account: Account,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): Boolean = AccountClassification.isLiability(account, customTypesById)

    /**
     * Computes an account's calculated balance from its opening balance and all non-ignored
     * ledger transactions belonging to `account.id`:
     * - Asset accounts (`BANK`, `SAVINGS`, `SALARY`, `UPI_LINKED`, `CASH`, `WALLET`, `CUSTOM` asset):
     *   `calculatedBalance = opening + credits - debits`
     * - `CREDIT_CARD` (revolving liability):
     *   `rawLiability = abs(opening) + debits - credits`
     *   `outstandingLiability = max(0, rawLiability)`
     *   `calculatedBalance = -rawLiability` (negative net-worth contribution when owed > 0)
     *   `availableCreditLimit` is computed separately (`creditLimit - outstanding` or bank-reported `Avl Lmt`)
     *   and is NEVER added to bank cash balance.
     * - `LOAN` / `OTHER_BORROWING` / custom liabilities (installment liability):
     *   `rawPrincipal = abs(opening) + disbursements/debits - principalRepayments`
     *   (when EMI/repayment specifies `principalMinor` / `interestMinor`, ONLY principal reduces loan balance)
     *   `outstandingLiability = max(0, rawPrincipal)`
     *   `calculatedBalance = -outstandingLiability`
     */
    fun reconcile(
        account: Account,
        transactions: Iterable<FinancialTransaction>,
        latestSnapshot: BalanceSnapshot? = null,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): AccountReconciliationResult {
        var creditsMinor = 0L
        var debitsMinor = 0L
        var principalAdditionsMinor = 0L
        var principalReductionsMinor = 0L
        var interestPaidMinor = 0L
        var count = 0
        val isCustomLiability = account.accountType == AccountType.CUSTOM &&
            AccountClassification.isLiability(account, customTypesById)
        val isLoanLike = account.accountType == AccountType.LOAN ||
            account.accountType == AccountType.OTHER_BORROWING ||
            isCustomLiability

        for (txn in transactions) {
            if (txn.accountId != account.id) continue
            if (txn.currency != account.currency) continue
            if (txn.verificationStatus == VerificationStatus.IGNORED) continue

            count++
            when (txn.direction) {
                TransactionDirection.CREDIT -> creditsMinor = Math.addExact(creditsMinor, txn.amountMinor)
                TransactionDirection.DEBIT -> debitsMinor = Math.addExact(debitsMinor, txn.amountMinor)
            }

            if (isLoanLike) {
                when {
                    txn.transactionType == TransactionType.LOAN_DISBURSEMENT -> {
                        principalAdditionsMinor = Math.addExact(principalAdditionsMinor, txn.amountMinor)
                    }
                    txn.direction == TransactionDirection.CREDIT -> {
                        val principalPart = when {
                            txn.principalMinor != null -> txn.principalMinor
                            txn.interestMinor != null -> maxOf(0L, Math.subtractExact(txn.amountMinor, txn.interestMinor))
                            else -> txn.amountMinor
                        }
                        principalReductionsMinor = Math.addExact(principalReductionsMinor, principalPart)
                        if (txn.interestMinor != null) {
                            interestPaidMinor = Math.addExact(interestPaidMinor, txn.interestMinor)
                        }
                    }
                    else -> {
                        // Capitalized fee or debit adjustment increasing loan principal
                        principalAdditionsMinor = Math.addExact(principalAdditionsMinor, txn.amountMinor)
                    }
                }
            }
        }

        val isLiability = isLiabilityAccount(account, customTypesById)
        val calculatedMinor: Long
        val outstandingLiabilityMinor: Long?
        val availableCreditLimitMinor: Long?

        when {
            account.accountType == AccountType.CREDIT_CARD -> {
                val openingLiability = abs(account.openingBalanceMinor)
                val rawLiability = Math.subtractExact(
                    Math.addExact(openingLiability, debitsMinor),
                    creditsMinor,
                )
                val outstanding = maxOf(0L, rawLiability)
                outstandingLiabilityMinor = outstanding
                calculatedMinor = Math.negateExact(rawLiability)
                availableCreditLimitMinor = account.creditLimitMinor?.let { limit ->
                    maxOf(0L, Math.subtractExact(limit, outstanding))
                } ?: account.availableCreditLimitMinor
            }

            isLoanLike -> {
                val openingPrincipal = abs(account.openingBalanceMinor)
                val rawPrincipal = Math.subtractExact(
                    Math.addExact(openingPrincipal, principalAdditionsMinor),
                    principalReductionsMinor,
                )
                val outstanding = maxOf(0L, rawPrincipal)
                outstandingLiabilityMinor = outstanding
                calculatedMinor = Math.negateExact(outstanding)
                availableCreditLimitMinor = null
            }

            else -> {
                calculatedMinor = Math.subtractExact(
                    Math.addExact(account.openingBalanceMinor, creditsMinor),
                    debitsMinor,
                )
                outstandingLiabilityMinor = null
                availableCreditLimitMinor = null
            }
        }

        val effectiveReportedMinor: Long?
        val effectiveReportedAt: Long?
        if (latestSnapshot != null && latestSnapshot.accountId == account.id &&
            latestSnapshot.currency == account.currency
        ) {
            effectiveReportedMinor = latestSnapshot.reportedBalanceMinor
            effectiveReportedAt = latestSnapshot.recordedAtEpochMs
        } else {
            effectiveReportedMinor = account.lastReportedBalanceMinor
            effectiveReportedAt = account.lastReportedBalanceAtEpochMs
        }

        val comparisonTargetMinor = if (isLiability) {
            outstandingLiabilityMinor ?: abs(calculatedMinor)
        } else {
            calculatedMinor
        }
        val discrepancyMinor = effectiveReportedMinor?.let { reported ->
            Math.subtractExact(reported, comparisonTargetMinor)
        }
        val status = when {
            discrepancyMinor == null -> ReconciliationStatus.UNREPORTED
            discrepancyMinor == 0L -> ReconciliationStatus.RECONCILED
            else -> ReconciliationStatus.DISCREPANCY_DETECTED
        }

        return AccountReconciliationResult(
            accountId = account.id,
            openingBalance = Money(account.openingBalanceMinor, account.currency),
            totalCredits = Money(creditsMinor, account.currency),
            totalDebits = Money(debitsMinor, account.currency),
            calculatedBalance = Money(calculatedMinor, account.currency),
            reportedBalance = effectiveReportedMinor?.let { Money(it, account.currency) },
            reportedAtEpochMs = effectiveReportedAt,
            discrepancy = discrepancyMinor?.let { Money(it, account.currency) },
            status = status,
            includedTransactionCount = count,
            isLiabilityAccount = isLiability,
            outstandingLiability = outstandingLiabilityMinor?.let { Money(it, account.currency) },
            availableCreditLimit = availableCreditLimitMinor?.let { Money(it, account.currency) },
            totalPrincipalRepaid = Money(principalReductionsMinor, account.currency),
            totalInterestPaid = Money(interestPaidMinor, account.currency),
        )
    }

    fun reconcileAll(
        accounts: Iterable<Account>,
        transactions: Iterable<FinancialTransaction>,
        latestSnapshotsByAccount: Map<String, BalanceSnapshot> = emptyMap(),
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): List<AccountReconciliationResult> {
        val txnsByAccount = transactions.groupBy { it.accountId }
        return accounts.map { account ->
            reconcile(
                account = account,
                transactions = txnsByAccount[account.id].orEmpty(),
                latestSnapshot = latestSnapshotsByAccount[account.id],
                customTypesById = customTypesById,
            )
        }
    }

    /**
     * Aggregates Assets, Liabilities (credit card + loan dues), Net Worth (`assets - liabilities`),
     * and Available Credit Limit across active confirmed/owned accounts in [currency].
     * Archived and `UNASSIGNED_SYSTEM` staging accounts are strictly excluded.
     */
    fun summarizePortfolio(
        accounts: Iterable<Account>,
        transactions: Iterable<FinancialTransaction>,
        currency: CurrencyCode = CurrencyCode.INR,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): PortfolioNetWorthSummary {
        val ownedActive = accounts.filter {
            !it.isArchived &&
                it.currency == currency &&
                it.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM
        }
        val reconciliationsById = reconcileAll(
            accounts = ownedActive,
            transactions = transactions,
            customTypesById = customTypesById,
        ).associateBy { it.accountId }

        var totalAssetsMinor = 0L
        var totalLiabilitiesMinor = 0L
        var totalAvailableCreditMinor = 0L

        for (account in ownedActive) {
            val rec = reconciliationsById[account.id]
            if (isLiabilityAccount(account, customTypesById)) {
                val liabilityMinor = rec?.outstandingLiability?.amountMinor
                    ?: if (account.accountType == AccountType.CREDIT_CARD && account.creditCardOutstandingMinor != null) {
                        account.creditCardOutstandingMinor
                    } else {
                        abs(rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor)
                    }
                totalLiabilitiesMinor = Math.addExact(totalLiabilitiesMinor, liabilityMinor)

                if (account.accountType == AccountType.CREDIT_CARD) {
                    val availLimit = rec?.availableCreditLimit?.amountMinor ?: account.availableCreditLimitMinor
                    if (availLimit != null && availLimit > 0L) {
                        totalAvailableCreditMinor = Math.addExact(totalAvailableCreditMinor, availLimit)
                    }
                }
            } else {
                val balanceMinor = rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor
                totalAssetsMinor = Math.addExact(totalAssetsMinor, balanceMinor)
            }
        }

        val netWorthMinor = Math.subtractExact(totalAssetsMinor, totalLiabilitiesMinor)
        return PortfolioNetWorthSummary(
            currency = currency,
            totalAssets = Money(totalAssetsMinor, currency),
            totalLiabilities = Money(totalLiabilitiesMinor, currency),
            netWorth = Money(netWorthMinor, currency),
            totalAvailableCreditLimit = Money(totalAvailableCreditMinor, currency),
            ownedAccountCount = ownedActive.size,
        )
    }

    /**
     * Authoritatively recomputes and persists an account's calculated balance (and credit card
     * outstanding / derived available limit) from the full ledger, eliminating drift from
     * incremental balance mutations.
     */
    suspend fun reconcileAndPersistAccountBalance(
        accountId: String,
        accountRepository: AccountRepository,
        transactionRepository: TransactionRepository,
        nowEpochMs: Long,
        latestSnapshot: BalanceSnapshot? = null,
    ): Account? {
        val account = accountRepository.getById(accountId) ?: return null
        val txns = transactionRepository.getByAccountId(accountId)
        val reconciled = reconcile(account, txns, latestSnapshot)
        val updated = account.copy(
            calculatedBalanceMinor = reconciled.calculatedBalance.amountMinor,
            creditCardOutstandingMinor = if (account.accountType == AccountType.CREDIT_CARD) {
                reconciled.outstandingLiability?.amountMinor
            } else {
                account.creditCardOutstandingMinor
            },
            availableCreditLimitMinor = if (account.accountType == AccountType.CREDIT_CARD) {
                if (account.creditLimitMinor != null) {
                    reconciled.availableCreditLimit?.amountMinor
                } else {
                    account.availableCreditLimitMinor
                }
            } else {
                account.availableCreditLimitMinor
            },
            updatedAtEpochMs = nowEpochMs,
        )
        accountRepository.upsert(updated)
        return updated
    }
}
