package com.cashflow.core.repository

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BackupMetadataRecord
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.Budget
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.DepositTerms
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialObligation
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.FnoPosition
import com.cashflow.core.model.FnoTrade
import com.cashflow.core.model.HoldingValuation
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.RetirementSchemeDetails
import com.cashflow.core.model.SipSchedule
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.UserSecurityProfile
import kotlinx.coroutines.flow.Flow

interface UserSecurityRepository {
    fun observeProfile(): Flow<UserSecurityProfile?>
    suspend fun getProfile(): UserSecurityProfile?
    suspend fun upsertProfile(profile: UserSecurityProfile)
}

interface AccountRepository {
    fun observeActiveAccounts(): Flow<List<Account>>
    fun observeAllAccounts(): Flow<List<Account>>
    suspend fun getAll(): List<Account>
    suspend fun getById(accountId: String): Account?
    suspend fun findByInstitutionAndMask(
        institutionName: String,
        maskedNumber: String,
        accountType: AccountType,
    ): Account?
    suspend fun upsert(account: Account)
    suspend fun updateCalculatedBalance(accountId: String, calculatedBalanceMinor: Long, updatedAtEpochMs: Long)
    suspend fun updateReportedBalance(
        accountId: String,
        reportedBalanceMinor: Long,
        reportedAtEpochMs: Long,
        updatedAtEpochMs: Long,
    )
    suspend fun setArchived(accountId: String, archived: Boolean, updatedAtEpochMs: Long)
}

interface CategoryRepository {
    fun observeActiveCategories(): Flow<List<TransactionCategory>>
    fun observeByKind(kind: CategoryKind): Flow<List<TransactionCategory>>
    suspend fun getById(categoryId: String): TransactionCategory?
    suspend fun getAll(): List<TransactionCategory>
    suspend fun upsert(category: TransactionCategory)
    suspend fun upsertAll(categories: List<TransactionCategory>)
    suspend fun deleteCustomCategory(categoryId: String): Boolean
}

interface MerchantRepository {
    fun observeAllMerchants(): Flow<List<Merchant>>
    suspend fun getAllMerchants(): List<Merchant>
    suspend fun getMerchantById(merchantId: String): Merchant?
    suspend fun findByCanonicalName(canonicalName: String): Merchant?
    suspend fun upsertMerchant(merchant: Merchant)

    suspend fun getAllAliases(): List<MerchantAlias>
    suspend fun getAliasesForMerchant(merchantId: String): List<MerchantAlias>
    suspend fun findAliasByNormalized(normalizedAlias: String): MerchantAlias?
    suspend fun upsertAlias(alias: MerchantAlias)

    fun observeAllRules(): Flow<List<MerchantRule>>
    fun observeEnabledRules(): Flow<List<MerchantRule>>
    suspend fun getAllRules(): List<MerchantRule>
    suspend fun getEnabledRulesOrderedByPriority(): List<MerchantRule>
    suspend fun upsertRule(rule: MerchantRule)
    suspend fun incrementRuleHitCount(ruleId: String, updatedAtEpochMs: Long)
    suspend fun deleteRule(ruleId: String)
}

interface SmsAuditRepository {
    fun observeRecentMessages(limit: Int = 100): Flow<List<SmsMessageRecord>>
    suspend fun getById(smsId: String): SmsMessageRecord?
    suspend fun findByDeduplicationKey(
        senderAddress: String,
        bodySha256: String,
        receivedMinuteBucket: Long,
    ): SmsMessageRecord?
    suspend fun existsByAndroidSmsId(androidSmsId: Long): Boolean
    suspend fun insertMessage(record: SmsMessageRecord)
    suspend fun purgeRedactedSnippets(): Int

    fun observeProcessingHistory(limit: Int = 100): Flow<List<SmsProcessingHistoryRecord>>
    suspend fun getProcessingHistoryForSms(smsMessageId: String): List<SmsProcessingHistoryRecord>
    suspend fun insertProcessingHistory(record: SmsProcessingHistoryRecord)
}

interface TransactionRepository {
    fun observeTransactions(filter: TransactionQueryFilter = TransactionQueryFilter()): Flow<List<FinancialTransaction>>
    fun observeByDateRange(fromLocalDate: String, toLocalDate: String): Flow<List<FinancialTransaction>>
    /** One-shot query of all transactions matching [filter] (not limited to a loaded page). */
    suspend fun getTransactions(filter: TransactionQueryFilter = TransactionQueryFilter()): List<FinancialTransaction>
    suspend fun getById(transactionId: String): FinancialTransaction?
    suspend fun findByReferenceNumber(referenceNumber: String): List<FinancialTransaction>
    suspend fun findByDedupFingerprint(dedupFingerprint: String): List<FinancialTransaction>
    suspend fun getByAccountId(accountId: String): List<FinancialTransaction>
    suspend fun getBySubscriptionId(subscriptionId: String): List<FinancialTransaction>
    suspend fun getInTimeWindow(fromEpochMs: Long, toEpochMs: Long): List<FinancialTransaction>
    suspend fun upsert(transaction: FinancialTransaction)
    suspend fun linkTransactions(
        primaryTransactionId: String,
        linkedTransactionId: String,
        excludeFromTotals: Boolean,
        updatedAtEpochMs: Long,
    )
    suspend fun deleteById(transactionId: String)
}

interface ClarificationRepository {
    fun observeByStatus(status: ClarificationStatus): Flow<List<PendingClarification>>
    fun observeActionableQueue(): Flow<List<PendingClarification>>
    fun observeOpenCount(): Flow<Int>
    suspend fun getById(clarificationId: String): PendingClarification?
    suspend fun getByTransactionId(transactionId: String): PendingClarification?
    suspend fun upsert(clarification: PendingClarification)
    suspend fun updateStatus(
        clarificationId: String,
        status: ClarificationStatus,
        snoozeUntilEpochMs: Long? = null,
        resolvedAtEpochMs: Long? = null,
    )
}

interface SubscriptionRepository {
    fun observeSubscriptions(status: SubscriptionStatus? = null): Flow<List<Subscription>>
    suspend fun getById(subscriptionId: String): Subscription?
    suspend fun upsertSubscription(subscription: Subscription)
    suspend fun deleteSubscription(subscriptionId: String)

    fun observePatterns(status: RecurringApprovalStatus? = null): Flow<List<RecurringPaymentPattern>>
    suspend fun findPatternByClusterKey(clusterKey: String): RecurringPaymentPattern?
    suspend fun upsertPattern(pattern: RecurringPaymentPattern)
}

interface BudgetGoalRepository {
    fun observeActiveBudgets(): Flow<List<Budget>>
    suspend fun getBudgetById(budgetId: String): Budget?
    suspend fun upsertBudget(budget: Budget)
    suspend fun deleteBudget(budgetId: String)

    fun observeGoals(status: FinancialGoalStatus? = null): Flow<List<FinancialGoal>>
    suspend fun getGoalById(goalId: String): FinancialGoal?
    suspend fun upsertGoal(goal: FinancialGoal)
    suspend fun deleteGoal(goalId: String)
}

interface BalanceSnapshotRepository {
    fun observeForAccount(accountId: String, limit: Int = 30): Flow<List<BalanceSnapshot>>
    suspend fun getLatestForAccount(accountId: String): BalanceSnapshot?
    suspend fun insert(snapshot: BalanceSnapshot)
}

interface BackupMetadataRepository {
    fun observeHistory(limit: Int = 50): Flow<List<BackupMetadataRecord>>
    suspend fun getLatest(): BackupMetadataRecord?
    suspend fun insert(record: BackupMetadataRecord)
}

interface IgnoredAccountReferenceRepository {
    fun observeAll(): Flow<List<IgnoredAccountReference>>
    suspend fun getAll(): List<IgnoredAccountReference>
    suspend fun isIgnored(
        canonicalInstitutionKey: String?,
        maskedNumber: String?,
        accountType: AccountType,
    ): Boolean
    suspend fun upsert(reference: IgnoredAccountReference)
    suspend fun deleteById(id: String)
}

data class AccountMergeResult(
    val mergedTarget: Account,
    val movedTransactionCount: Int,
    val deletedSourceAccountId: String,
)

/**
 * Atomic multi-table persistence operations for account consolidation and staging-inbox reassignment.
 */
interface AccountMaintenanceStore {
    /**
     * Atomically merges [sourceAccountId] into [targetAccountId], reassigning all transactions,
     * counterparty references (nulling self-references), balance snapshots, subscriptions,
     * recurring payment patterns, and linked financial goals, preserving missing metadata on the
     * target, recomputing target balances, and deleting [sourceAccountId].
     */
    suspend fun mergeAccountsAtomic(
        sourceAccountId: String,
        targetAccountId: String,
        nowEpochMs: Long,
    ): AccountMergeResult?

    /**
     * Atomically moves staged transactions from the unassigned staging account to [targetAccountId],
     * optionally updates [updatedTargetAccount] metadata, and recomputes the target's balance.
     */
    suspend fun reassignStagedTransactionsAtomic(
        transactionIds: List<String>,
        targetAccountId: String,
        updatedTargetAccount: Account?,
        nowEpochMs: Long,
    ): Int
}

data class SmsDataPurgeResult(
    val deletedTransactionCount: Int,
    val deletedSmsMessageCount: Int,
    val deletedProcessingHistoryCount: Int,
    val deletedSmsBalanceSnapshotCount: Int,
    val deletedClarificationCount: Int,
    val reconciledAccountCount: Int,
)

/**
 * Atomic, selective purge of SMS- and notification-imported records (`SMS_AUTO`, `SMS_IMPORT`,
 * `sms_messages`, `sms_processing_history`, `SMS_REPORTED` balance snapshots, and clarifications
 * tied to deleted SMS transactions) while preserving 100% of manual entries, confirmed accounts,
 * categories, budgets, goals, subscriptions, and custom merchant rules, and authoritatively
 * recomputing every account's balance afterward.
 */
interface SmsDataPurgeStore {
    /**
     * Counts records that [purgeSmsImportedDataAtomic] would delete (same filters), without mutating data.
     * [SmsDataPurgeResult.reconciledAccountCount] is the number of accounts that would be reconciled.
     */
    suspend fun previewSmsImportedDataPurge(): SmsDataPurgeResult

    suspend fun purgeSmsImportedDataAtomic(nowEpochMs: Long): SmsDataPurgeResult
}

interface FinancialObligationRepository {
    fun observeAll(): Flow<List<FinancialObligation>>
    fun observeByStatus(status: FinancialObligationStatus): Flow<List<FinancialObligation>>
    suspend fun getById(obligationId: String): FinancialObligation?
    suspend fun getAll(): List<FinancialObligation>
    suspend fun upsert(obligation: FinancialObligation)
    suspend fun deleteById(obligationId: String)
}

interface CustomAccountTypeRepository {
    fun observeActive(): Flow<List<CustomAccountType>>
    fun observeAll(): Flow<List<CustomAccountType>>
    suspend fun getAll(): List<CustomAccountType>
    suspend fun getById(id: String): CustomAccountType?
    suspend fun findByName(name: String): CustomAccountType?
    suspend fun upsert(type: CustomAccountType)
    suspend fun setArchived(id: String, archived: Boolean, updatedAtEpochMs: Long)
}

interface InvestmentPortfolioRepository {
    suspend fun getAllDepositTerms(): List<DepositTerms>
    suspend fun getDepositTerms(accountId: String): DepositTerms?
    suspend fun upsertDepositTerms(terms: DepositTerms)

    suspend fun getAllRetirementDetails(): List<RetirementSchemeDetails>
    suspend fun getRetirementDetails(accountId: String): RetirementSchemeDetails?
    suspend fun upsertRetirementDetails(details: RetirementSchemeDetails)

    fun observeActiveHoldings(): Flow<List<InvestmentHolding>>
    fun observeHoldingsForAccount(accountId: String): Flow<List<InvestmentHolding>>
    suspend fun getAllHoldings(): List<InvestmentHolding>
    suspend fun getHoldingById(id: String): InvestmentHolding?
    suspend fun upsertHolding(holding: InvestmentHolding)
    suspend fun setHoldingArchived(id: String, archived: Boolean, updatedAtEpochMs: Long)

    suspend fun getLatestValuation(holdingId: String): HoldingValuation?
    suspend fun getAllValuations(): List<HoldingValuation>
    suspend fun insertValuation(valuation: HoldingValuation)

    fun observeActiveSipSchedules(): Flow<List<SipSchedule>>
    suspend fun getAllSipSchedules(): List<SipSchedule>
    suspend fun upsertSipSchedule(schedule: SipSchedule)

    fun observeOpenFnoPositions(): Flow<List<FnoPosition>>
    suspend fun getAllFnoPositions(): List<FnoPosition>
    suspend fun upsertFnoPosition(position: FnoPosition)

    suspend fun getAllFnoTrades(): List<FnoTrade>
    suspend fun upsertFnoTrade(trade: FnoTrade)
}
