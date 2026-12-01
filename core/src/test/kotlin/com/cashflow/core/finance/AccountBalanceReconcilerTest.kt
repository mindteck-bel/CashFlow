package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AccountBalanceReconcilerTest {

    private val now = 1_764_556_800_000L

    @Test
    fun `separates calculated balance from bank-reported balance and detects discrepancy accurately`() {
        val savings = Account(
            id = "acc_1",
            name = "HDFC Savings ••1234",
            accountType = AccountType.SAVINGS,
            openingBalanceMinor = 5_000_000L, // ₹50,000.00
            lastReportedBalanceMinor = 6_200_000L,
            lastReportedBalanceAtEpochMs = now - 5_000L,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        val txns = listOf(
            // Salary +₹25,000.00
            txn("t1", "acc_1", 2_500_000L, TransactionType.INCOME, TransactionDirection.CREDIT),
            // Rent -₹10,000.00
            txn("t2", "acc_1", 1_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT),
            // Internal transfer out -₹2,500.00 (still reduces THIS account's cash balance!)
            txn(
                id = "t3",
                accountId = "acc_1",
                amountMinor = 250_000L,
                type = TransactionType.INTERNAL_TRANSFER,
                direction = TransactionDirection.DEBIT,
                isExcludedFromTotals = true,
            ),
            // Ignored transaction -> must NOT affect calculated balance
            txn(
                id = "t4",
                accountId = "acc_1",
                amountMinor = 999_999L,
                type = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                status = VerificationStatus.IGNORED,
            ),
            // Transaction on another account -> ignored for acc_1
            txn("t5", "acc_other", 500_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT),
        )

        // Calculated: 50,000 + 25,000 - 10,000 - 2,500 = 62,500.00 (6_250_000 paise)
        // Snapshot reports: ₹62,150.00 (6_215_000 paise) -> discrepancy = -₹350.00 (-35_000 paise)
        val snapshot = BalanceSnapshot(
            id = "snap_1",
            accountId = "acc_1",
            reportedBalanceMinor = 6_215_000L,
            calculatedBalanceAtTimeMinor = 6_250_000L,
            source = BalanceSnapshotSource.SMS_REPORTED,
            recordedAtEpochMs = now,
        )

        val result = AccountBalanceReconciler.reconcile(savings, txns, snapshot)

        assertThat(result.openingBalance).isEqualTo(Money(5_000_000L, CurrencyCode.INR))
        assertThat(result.totalCredits).isEqualTo(Money(2_500_000L, CurrencyCode.INR))
        assertThat(result.totalDebits).isEqualTo(Money(1_250_000L, CurrencyCode.INR))
        assertThat(result.calculatedBalance).isEqualTo(Money(6_250_000L, CurrencyCode.INR))
        assertThat(result.reportedBalance).isEqualTo(Money(6_215_000L, CurrencyCode.INR))
        assertThat(result.discrepancy).isEqualTo(Money(-35_000L, CurrencyCode.INR))
        assertThat(result.status).isEqualTo(ReconciliationStatus.DISCREPANCY_DETECTED)
        assertThat(result.includedTransactionCount).isEqualTo(3)
    }

    @Test
    fun `reports RECONCILED when reported equals calculated and UNREPORTED when no bank snapshot exists`() {
        val exactAccount = Account(
            id = "acc_exact",
            name = "SBI Savings",
            accountType = AccountType.SAVINGS,
            openingBalanceMinor = 1_000_000L,
            lastReportedBalanceMinor = 1_150_000L,
            lastReportedBalanceAtEpochMs = now,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val cashWallet = Account(
            id = "acc_cash",
            name = "Cash",
            accountType = AccountType.CASH,
            openingBalanceMinor = 200_000L,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        val txns = listOf(
            txn("c1", "acc_exact", 150_000L, TransactionType.REFUND, TransactionDirection.CREDIT),
            txn("c2", "acc_cash", 50_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT),
        )

        val results = AccountBalanceReconciler.reconcileAll(listOf(exactAccount, cashWallet), txns)
        val exactRes = results.first { it.accountId == "acc_exact" }
        val cashRes = results.first { it.accountId == "acc_cash" }

        assertThat(exactRes.status).isEqualTo(ReconciliationStatus.RECONCILED)
        assertThat(exactRes.discrepancy).isEqualTo(Money.zero(CurrencyCode.INR))

        assertThat(cashRes.status).isEqualTo(ReconciliationStatus.UNREPORTED)
        assertThat(cashRes.calculatedBalance).isEqualTo(Money(150_000L, CurrencyCode.INR))
        assertThat(cashRes.reportedBalance).isNull()
        assertThat(cashRes.discrepancy).isNull()
    }

    private fun txn(
        id: String,
        accountId: String,
        amountMinor: Long,
        type: TransactionType,
        direction: TransactionDirection,
        isExcludedFromTotals: Boolean = false,
        status: VerificationStatus = VerificationStatus.AUTO_CATEGORIZED,
    ) = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        transactionType = type,
        direction = direction,
        occurredAtEpochMs = now,
        localDate = "2026-12-01",
        accountId = accountId,
        sourceType = TransactionSourceType.SMS_AUTO,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 90,
        verificationStatus = status,
        dedupFingerprint = "fp_$id",
        isExcludedFromTotals = isExcludedFromTotals,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )
}
