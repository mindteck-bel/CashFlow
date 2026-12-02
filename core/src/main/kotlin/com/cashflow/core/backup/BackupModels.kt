package com.cashflow.core.backup

import com.cashflow.core.model.Account
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.Budget
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialObligation
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.TransactionCategory
import kotlinx.serialization.Serializable

/**
 * Full logical financial snapshot serialized inside authenticated `.cfbk` encrypted backups.
 *
 * Strictly contains structured financial records (and optional redacted SMS audit records
 * when explicitly opted in); NEVER contains raw unredacted SMS bodies, vault keys, or secrets.
 */
@Serializable
data class CashFlowBackupSnapshot(
    val schemaVersion: Int = 4,
    val exportedAtEpochMs: Long,
    val includesSmsHistory: Boolean = false,
    val accounts: List<Account> = emptyList(),
    val categories: List<TransactionCategory> = emptyList(),
    val merchants: List<Merchant> = emptyList(),
    val merchantAliases: List<MerchantAlias> = emptyList(),
    val merchantRules: List<MerchantRule> = emptyList(),
    val subscriptions: List<Subscription> = emptyList(),
    val recurringPatterns: List<RecurringPaymentPattern> = emptyList(),
    val transactions: List<FinancialTransaction> = emptyList(),
    val pendingClarifications: List<PendingClarification> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    val goals: List<FinancialGoal> = emptyList(),
    val balanceSnapshots: List<BalanceSnapshot> = emptyList(),
    val smsMessages: List<SmsMessageRecord> = emptyList(),
    val smsProcessingHistory: List<SmsProcessingHistoryRecord> = emptyList(),
    val ignoredAccountReferences: List<IgnoredAccountReference> = emptyList(),
    /** Present from schema v4; empty default keeps v3 restore payloads decode-compatible. */
    val financialObligations: List<FinancialObligation> = emptyList(),
) {
    fun recordCounts(): Map<String, Int> = linkedMapOf(
        "accounts" to accounts.size,
        "categories" to categories.size,
        "merchants" to merchants.size,
        "merchantAliases" to merchantAliases.size,
        "merchantRules" to merchantRules.size,
        "subscriptions" to subscriptions.size,
        "recurringPatterns" to recurringPatterns.size,
        "transactions" to transactions.size,
        "pendingClarifications" to pendingClarifications.size,
        "budgets" to budgets.size,
        "goals" to goals.size,
        "balanceSnapshots" to balanceSnapshots.size,
        "smsMessages" to smsMessages.size,
        "smsProcessingHistory" to smsProcessingHistory.size,
    ).apply {
        if (schemaVersion >= 3 || ignoredAccountReferences.isNotEmpty()) {
            put("ignoredAccountReferences", ignoredAccountReferences.size)
        }
        if (schemaVersion >= 4 || financialObligations.isNotEmpty()) {
            put("financialObligations", financialObligations.size)
        }
    }
}

/**
 * Implemented by `:core-database` to capture and atomically replace or wipe financial tables
 * inside a single SQLite/SQLCipher transaction.
 */
interface BackupSnapshotStore {
    suspend fun captureSnapshot(includeSmsHistory: Boolean): CashFlowBackupSnapshot
    suspend fun replaceAllDataAtomically(snapshot: CashFlowBackupSnapshot)
    suspend fun wipeAllFinancialDataAtomically()
}
