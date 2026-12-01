package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.Money

enum class ReconciliationStatus {
    RECONCILED,
    DISCREPANCY_DETECTED,
    UNREPORTED,
}

/**
 * Explicitly separates ledger-calculated balance from bank-reported balance so
 * bank SMS balance notices never silently overwrite the transaction ledger.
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
)

object AccountBalanceReconciler {

    /**
     * Computes an account's calculated balance from its opening balance and all non-ignored
     * ledger transactions belonging to `account.id`, then compares it against the latest
     * bank-reported snapshot (or `account.lastReportedBalanceMinor` if no snapshot is provided).
     *
     * Note: Internal transfers and credit card settlements DO move cash between accounts, so they
     * MUST affect each account's calculated balance even though they are excluded from income/expense totals.
     */
    fun reconcile(
        account: Account,
        transactions: Iterable<FinancialTransaction>,
        latestSnapshot: BalanceSnapshot? = null,
    ): AccountReconciliationResult {
        var creditsMinor = 0L
        var debitsMinor = 0L
        var count = 0

        for (txn in transactions) {
            if (txn.accountId != account.id) continue
            if (txn.currency != account.currency) continue
            if (txn.verificationStatus == VerificationStatus.IGNORED) continue

            count++
            when (txn.direction) {
                TransactionDirection.CREDIT -> creditsMinor = Math.addExact(creditsMinor, txn.amountMinor)
                TransactionDirection.DEBIT -> debitsMinor = Math.addExact(debitsMinor, txn.amountMinor)
            }
        }

        val calculatedMinor = Math.subtractExact(
            Math.addExact(account.openingBalanceMinor, creditsMinor),
            debitsMinor,
        )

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

        val discrepancyMinor = effectiveReportedMinor?.let { reported ->
            Math.subtractExact(reported, calculatedMinor)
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
        )
    }

    fun reconcileAll(
        accounts: Iterable<Account>,
        transactions: Iterable<FinancialTransaction>,
        latestSnapshotsByAccount: Map<String, BalanceSnapshot> = emptyMap(),
    ): List<AccountReconciliationResult> {
        val txnsByAccount = transactions.groupBy { it.accountId }
        return accounts.map { account ->
            reconcile(
                account = account,
                transactions = txnsByAccount[account.id].orEmpty(),
                latestSnapshot = latestSnapshotsByAccount[account.id],
            )
        }
    }
}
