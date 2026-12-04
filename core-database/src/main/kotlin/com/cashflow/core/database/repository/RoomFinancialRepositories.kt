package com.cashflow.core.database.repository

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.di.VaultDatabaseManager
import com.cashflow.core.database.mapper.EntityMappers.toDomain
import com.cashflow.core.database.mapper.EntityMappers.toEntity
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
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
import com.cashflow.core.repository.AccountMaintenanceStore
import com.cashflow.core.repository.AccountMergeResult
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BackupMetadataRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.BudgetGoalRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.repository.FinancialObligationRepository
import com.cashflow.core.repository.IgnoredAccountReferenceRepository
import com.cashflow.core.repository.InvestmentPortfolioRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.repository.SmsDataPurgeResult
import com.cashflow.core.repository.SmsDataPurgeStore
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.repository.UserSecurityRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomUserSecurityRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : UserSecurityRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeProfile(): Flow<UserSecurityProfile?> =
        dbProvider().userSecurityDao().observeProfile().map { it?.toDomain() }

    override suspend fun getProfile(): UserSecurityProfile? =
        dbProvider().userSecurityDao().getProfile()?.toDomain()

    override suspend fun upsertProfile(profile: UserSecurityProfile) {
        dbProvider().userSecurityDao().upsert(profile.toEntity())
    }
}

@Singleton
class RoomAccountRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : AccountRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeActiveAccounts(): Flow<List<Account>> =
        dbProvider().accountDao().observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeAllAccounts(): Flow<List<Account>> =
        dbProvider().accountDao().observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getAll(): List<Account> =
        dbProvider().accountDao().getAll().map { it.toDomain() }

    override suspend fun getById(accountId: String): Account? =
        dbProvider().accountDao().getById(accountId)?.toDomain()

    override suspend fun findByInstitutionAndMask(
        institutionName: String,
        maskedNumber: String,
        accountType: AccountType,
    ): Account? = dbProvider().accountDao()
        .findByInstitutionAndMask(institutionName, maskedNumber, accountType)
        ?.toDomain()

    override suspend fun upsert(account: Account) {
        dbProvider().accountDao().upsert(account.toEntity())
    }

    override suspend fun updateCalculatedBalance(
        accountId: String,
        calculatedBalanceMinor: Long,
        updatedAtEpochMs: Long,
    ) {
        dbProvider().accountDao().updateCalculatedBalance(accountId, calculatedBalanceMinor, updatedAtEpochMs)
    }

    override suspend fun updateReportedBalance(
        accountId: String,
        reportedBalanceMinor: Long,
        reportedAtEpochMs: Long,
        updatedAtEpochMs: Long,
    ) {
        dbProvider().accountDao().updateReportedBalance(
            accountId = accountId,
            reportedBalanceMinor = reportedBalanceMinor,
            reportedAtEpochMs = reportedAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
        )
    }

    override suspend fun setArchived(accountId: String, archived: Boolean, updatedAtEpochMs: Long) {
        dbProvider().accountDao().setArchived(accountId, archived, updatedAtEpochMs)
    }
}

@Singleton
class RoomCategoryRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : CategoryRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeActiveCategories(): Flow<List<TransactionCategory>> =
        dbProvider().transactionCategoryDao().observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeByKind(kind: CategoryKind): Flow<List<TransactionCategory>> =
        dbProvider().transactionCategoryDao().observeByKind(kind).map { list -> list.map { it.toDomain() } }

    override suspend fun getById(categoryId: String): TransactionCategory? =
        dbProvider().transactionCategoryDao().getById(categoryId)?.toDomain()

    override suspend fun getAll(): List<TransactionCategory> =
        dbProvider().transactionCategoryDao().getAll().map { it.toDomain() }

    override suspend fun upsert(category: TransactionCategory) {
        dbProvider().transactionCategoryDao().upsert(category.toEntity())
    }

    override suspend fun upsertAll(categories: List<TransactionCategory>) {
        dbProvider().transactionCategoryDao().upsertAll(categories.map { it.toEntity() })
    }

    override suspend fun deleteCustomCategory(categoryId: String): Boolean {
        val dao = dbProvider().transactionCategoryDao()
        val existing = dao.getById(categoryId) ?: return false
        if (existing.isSystemDefault) return false
        val inUse = dao.countTransactionsUsingCategory(categoryId) > 0
        return if (inUse) {
            dao.upsert(existing.copy(isArchived = true))
            true
        } else {
            dao.deleteCustomById(categoryId) > 0
        }
    }
}

@Singleton
class RoomMerchantRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : MerchantRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeAllMerchants(): Flow<List<Merchant>> =
        dbProvider().merchantDao().observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllMerchants(): List<Merchant> =
        dbProvider().merchantDao().getAll().map { it.toDomain() }

    override suspend fun getMerchantById(merchantId: String): Merchant? =
        dbProvider().merchantDao().getById(merchantId)?.toDomain()

    override suspend fun findByCanonicalName(canonicalName: String): Merchant? =
        dbProvider().merchantDao().findByCanonicalName(canonicalName)?.toDomain()

    override suspend fun upsertMerchant(merchant: Merchant) {
        dbProvider().merchantDao().upsert(merchant.toEntity())
    }

    override suspend fun getAllAliases(): List<MerchantAlias> =
        dbProvider().merchantAliasDao().getAll().map { it.toDomain() }

    override suspend fun getAliasesForMerchant(merchantId: String): List<MerchantAlias> =
        dbProvider().merchantAliasDao().getForMerchant(merchantId).map { it.toDomain() }

    override suspend fun findAliasByNormalized(normalizedAlias: String): MerchantAlias? =
        dbProvider().merchantAliasDao().findByNormalized(normalizedAlias)?.toDomain()

    override suspend fun upsertAlias(alias: MerchantAlias) {
        dbProvider().merchantAliasDao().upsert(alias.toEntity())
    }

    override fun observeAllRules(): Flow<List<MerchantRule>> =
        dbProvider().merchantRuleDao().observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeEnabledRules(): Flow<List<MerchantRule>> =
        dbProvider().merchantRuleDao().observeEnabled().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllRules(): List<MerchantRule> =
        dbProvider().merchantRuleDao().getAll().map { it.toDomain() }

    override suspend fun getEnabledRulesOrderedByPriority(): List<MerchantRule> =
        dbProvider().merchantRuleDao().getEnabledOrderedByPriority().map { it.toDomain() }

    override suspend fun upsertRule(rule: MerchantRule) {
        dbProvider().merchantRuleDao().upsert(rule.toEntity())
    }

    override suspend fun incrementRuleHitCount(ruleId: String, updatedAtEpochMs: Long) {
        dbProvider().merchantRuleDao().incrementHitCount(ruleId, updatedAtEpochMs)
    }

    override suspend fun deleteRule(ruleId: String) {
        dbProvider().merchantRuleDao().deleteById(ruleId)
    }
}

@Singleton
class RoomSmsAuditRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : SmsAuditRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeRecentMessages(limit: Int): Flow<List<SmsMessageRecord>> =
        dbProvider().smsMessageDao().observeRecent(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getById(smsId: String): SmsMessageRecord? =
        dbProvider().smsMessageDao().getById(smsId)?.toDomain()

    override suspend fun findByDeduplicationKey(
        senderAddress: String,
        bodySha256: String,
        receivedMinuteBucket: Long,
    ): SmsMessageRecord? = dbProvider().smsMessageDao()
        .findByDeduplicationKey(senderAddress, bodySha256, receivedMinuteBucket)
        ?.toDomain()

    override suspend fun existsByAndroidSmsId(androidSmsId: Long): Boolean =
        dbProvider().smsMessageDao().existsByAndroidSmsId(androidSmsId)

    override suspend fun insertMessage(record: SmsMessageRecord) {
        dbProvider().smsMessageDao().insert(record.toEntity())
    }

    override suspend fun purgeRedactedSnippets(): Int =
        dbProvider().smsMessageDao().purgeRedactedSnippets()

    override fun observeProcessingHistory(limit: Int): Flow<List<SmsProcessingHistoryRecord>> =
        dbProvider().smsProcessingHistoryDao().observeRecent(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getProcessingHistoryForSms(smsMessageId: String): List<SmsProcessingHistoryRecord> =
        dbProvider().smsProcessingHistoryDao().getForSmsMessage(smsMessageId).map { it.toDomain() }

    override suspend fun insertProcessingHistory(record: SmsProcessingHistoryRecord) {
        dbProvider().smsProcessingHistoryDao().insert(record.toEntity())
    }
}

@Singleton
class RoomTransactionRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : TransactionRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeTransactions(filter: TransactionQueryFilter): Flow<List<FinancialTransaction>> {
        val (sql, args) = buildFilterQuery(filter)
        return dbProvider().transactionDao()
            .observeFiltered(SimpleSQLiteQuery(sql, args.toTypedArray()))
            .map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getTransactions(filter: TransactionQueryFilter): List<FinancialTransaction> {
        val (sql, args) = buildFilterQuery(filter)
        return dbProvider().transactionDao()
            .getFiltered(SimpleSQLiteQuery(sql, args.toTypedArray()))
            .map { it.toDomain() }
    }

    override fun observeByDateRange(fromLocalDate: String, toLocalDate: String): Flow<List<FinancialTransaction>> =
        dbProvider().transactionDao()
            .observeByDateRange(fromLocalDate, toLocalDate)
            .map { list -> list.map { it.toDomain() } }

    override suspend fun getById(transactionId: String): FinancialTransaction? =
        dbProvider().transactionDao().getById(transactionId)?.toDomain()

    override suspend fun findByReferenceNumber(referenceNumber: String): List<FinancialTransaction> =
        dbProvider().transactionDao().findByReferenceNumber(referenceNumber).map { it.toDomain() }

    override suspend fun findByDedupFingerprint(dedupFingerprint: String): List<FinancialTransaction> =
        dbProvider().transactionDao().findByDedupFingerprint(dedupFingerprint).map { it.toDomain() }

    override suspend fun getByAccountId(accountId: String): List<FinancialTransaction> =
        dbProvider().transactionDao().getByAccountId(accountId).map { it.toDomain() }

    override suspend fun getBySubscriptionId(subscriptionId: String): List<FinancialTransaction> =
        dbProvider().transactionDao().getBySubscriptionId(subscriptionId).map { it.toDomain() }

    override suspend fun getInTimeWindow(fromEpochMs: Long, toEpochMs: Long): List<FinancialTransaction> =
        dbProvider().transactionDao().getInTimeWindow(fromEpochMs, toEpochMs).map { it.toDomain() }

    override suspend fun upsert(transaction: FinancialTransaction) {
        dbProvider().transactionDao().upsert(transaction.toEntity())
    }

    override suspend fun linkTransactions(
        primaryTransactionId: String,
        linkedTransactionId: String,
        excludeFromTotals: Boolean,
        updatedAtEpochMs: Long,
    ) {
        val db = dbProvider()
        db.withTransaction {
            val dao = db.transactionDao()
            dao.updateLink(primaryTransactionId, linkedTransactionId, excludeFromTotals, updatedAtEpochMs)
            dao.updateLink(linkedTransactionId, primaryTransactionId, excludeFromTotals, updatedAtEpochMs)
        }
    }

    override suspend fun deleteById(transactionId: String) {
        dbProvider().transactionDao().deleteById(transactionId)
    }

    internal companion object {
        fun buildFilterQuery(filter: TransactionQueryFilter): Pair<String, List<Any>> {
            val clauses = mutableListOf<String>()
            val args = mutableListOf<Any>()

            filter.accountId?.let {
                clauses += "account_id = ?"
                args += it
            }
            filter.categoryId?.let {
                clauses += "category_id = ?"
                args += it
            }
            filter.merchantId?.let {
                clauses += "merchant_id = ?"
                args += it
            }
            if (filter.transactionTypes.isNotEmpty()) {
                val placeholders = filter.transactionTypes.joinToString(",") { "?" }
                clauses += "transaction_type IN ($placeholders)"
                filter.transactionTypes.forEach { args += it.name }
            }
            if (filter.verificationStatuses.isNotEmpty()) {
                val placeholders = filter.verificationStatuses.joinToString(",") { "?" }
                clauses += "verification_status IN ($placeholders)"
                filter.verificationStatuses.forEach { args += it.name }
            }
            if (filter.accountTypes.isNotEmpty()) {
                val placeholders = filter.accountTypes.joinToString(",") { "?" }
                clauses += "account_id IN (SELECT id FROM accounts WHERE account_type IN ($placeholders))"
                filter.accountTypes.forEach { args += it.name }
            }
            filter.fromLocalDate?.let {
                clauses += "local_date >= ?"
                args += it
            }
            filter.toLocalDate?.let {
                clauses += "local_date <= ?"
                args += it
            }
            filter.minAmountMinor?.let {
                clauses += "amount_minor >= ?"
                args += it
            }
            filter.maxAmountMinor?.let {
                clauses += "amount_minor <= ?"
                args += it
            }
            if (!filter.includeExcludedFromTotals) {
                clauses += "is_excluded_from_totals = 0"
            }
            filter.searchQuery?.trim()?.takeIf { it.isNotEmpty() }?.let { query ->
                val pattern = "%$query%"
                clauses += "(raw_merchant_text LIKE ? OR recipient_name LIKE ? OR description LIKE ? OR reference_number LIKE ?)"
                args += pattern
                args += pattern
                args += pattern
                args += pattern
            }

            val whereSql = if (clauses.isEmpty()) "" else " WHERE ${clauses.joinToString(" AND ")}"
            return "SELECT * FROM transactions$whereSql ORDER BY occurred_at_epoch_ms DESC" to args
        }
    }
}

@Singleton
class RoomClarificationRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : ClarificationRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeByStatus(status: ClarificationStatus): Flow<List<PendingClarification>> =
        dbProvider().pendingClarificationDao().observeByStatus(status).map { list -> list.map { it.toDomain() } }

    override fun observeActionableQueue(): Flow<List<PendingClarification>> =
        dbProvider().pendingClarificationDao().observeActionableQueue().map { list -> list.map { it.toDomain() } }

    override fun observeOpenCount(): Flow<Int> =
        dbProvider().pendingClarificationDao().observeOpenCount()

    override suspend fun getById(clarificationId: String): PendingClarification? =
        dbProvider().pendingClarificationDao().getById(clarificationId)?.toDomain()

    override suspend fun getByTransactionId(transactionId: String): PendingClarification? =
        dbProvider().pendingClarificationDao().getByTransactionId(transactionId)?.toDomain()

    override suspend fun upsert(clarification: PendingClarification) {
        dbProvider().pendingClarificationDao().upsert(clarification.toEntity())
    }

    override suspend fun updateStatus(
        clarificationId: String,
        status: ClarificationStatus,
        snoozeUntilEpochMs: Long?,
        resolvedAtEpochMs: Long?,
    ) {
        dbProvider().pendingClarificationDao().updateStatus(
            clarificationId = clarificationId,
            status = status,
            snoozeUntilEpochMs = snoozeUntilEpochMs,
            resolvedAtEpochMs = resolvedAtEpochMs,
        )
    }
}

@Singleton
class RoomSubscriptionRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : SubscriptionRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeSubscriptions(status: SubscriptionStatus?): Flow<List<Subscription>> {
        val dao = dbProvider().subscriptionDao()
        val source = if (status == null) dao.observeAll() else dao.observeByStatus(status)
        return source.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getById(subscriptionId: String): Subscription? =
        dbProvider().subscriptionDao().getById(subscriptionId)?.toDomain()

    override suspend fun upsertSubscription(subscription: Subscription) {
        dbProvider().subscriptionDao().upsert(subscription.toEntity())
    }

    override suspend fun deleteSubscription(subscriptionId: String) {
        dbProvider().subscriptionDao().deleteById(subscriptionId)
    }

    override fun observePatterns(status: RecurringApprovalStatus?): Flow<List<RecurringPaymentPattern>> {
        val dao = dbProvider().recurringPaymentPatternDao()
        val source = if (status == null) dao.observeAll() else dao.observeByStatus(status)
        return source.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun findPatternByClusterKey(clusterKey: String): RecurringPaymentPattern? =
        dbProvider().recurringPaymentPatternDao().findByClusterKey(clusterKey)?.toDomain()

    override suspend fun upsertPattern(pattern: RecurringPaymentPattern) {
        dbProvider().recurringPaymentPatternDao().upsert(pattern.toEntity())
    }
}

@Singleton
class RoomBudgetGoalRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : BudgetGoalRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeActiveBudgets(): Flow<List<Budget>> =
        dbProvider().budgetDao().observeActive().map { list -> list.map { it.toDomain() } }

    override suspend fun getBudgetById(budgetId: String): Budget? =
        dbProvider().budgetDao().getById(budgetId)?.toDomain()

    override suspend fun upsertBudget(budget: Budget) {
        dbProvider().budgetDao().upsert(budget.toEntity())
    }

    override suspend fun deleteBudget(budgetId: String) {
        dbProvider().budgetDao().deleteById(budgetId)
    }

    override fun observeGoals(status: FinancialGoalStatus?): Flow<List<FinancialGoal>> {
        val dao = dbProvider().financialGoalDao()
        val source = if (status == null) dao.observeAll() else dao.observeByStatus(status)
        return source.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getGoalById(goalId: String): FinancialGoal? =
        dbProvider().financialGoalDao().getById(goalId)?.toDomain()

    override suspend fun upsertGoal(goal: FinancialGoal) {
        dbProvider().financialGoalDao().upsert(goal.toEntity())
    }

    override suspend fun deleteGoal(goalId: String) {
        dbProvider().financialGoalDao().deleteById(goalId)
    }
}

@Singleton
class RoomBalanceSnapshotRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : BalanceSnapshotRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeForAccount(accountId: String, limit: Int): Flow<List<BalanceSnapshot>> =
        dbProvider().balanceSnapshotDao().observeForAccount(accountId, limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getLatestForAccount(accountId: String): BalanceSnapshot? =
        dbProvider().balanceSnapshotDao().getLatestForAccount(accountId)?.toDomain()

    override suspend fun insert(snapshot: BalanceSnapshot) {
        dbProvider().balanceSnapshotDao().insert(snapshot.toEntity())
    }
}

@Singleton
class RoomBackupMetadataRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : BackupMetadataRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeHistory(limit: Int): Flow<List<BackupMetadataRecord>> =
        dbProvider().backupMetadataDao().observeHistory(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getLatest(): BackupMetadataRecord? =
        dbProvider().backupMetadataDao().getLatest()?.toDomain()

    override suspend fun insert(record: BackupMetadataRecord) {
        dbProvider().backupMetadataDao().insert(record.toEntity())
    }
}

@Singleton
class RoomIgnoredAccountReferenceRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : IgnoredAccountReferenceRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeAll(): Flow<List<IgnoredAccountReference>> =
        dbProvider().ignoredAccountReferenceDao().observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getAll(): List<IgnoredAccountReference> =
        dbProvider().ignoredAccountReferenceDao().getAll().map { it.toDomain() }

    override suspend fun isIgnored(
        canonicalInstitutionKey: String?,
        maskedNumber: String?,
        accountType: AccountType,
    ): Boolean = dbProvider().ignoredAccountReferenceDao().exists(
        canonicalInstitutionKey = canonicalInstitutionKey,
        maskedNumber = maskedNumber,
        accountType = accountType,
    )

    override suspend fun upsert(reference: IgnoredAccountReference) {
        dbProvider().ignoredAccountReferenceDao().upsert(reference.toEntity())
    }

    override suspend fun deleteById(id: String) {
        dbProvider().ignoredAccountReferenceDao().deleteById(id)
    }
}

@Singleton
class RoomAccountMaintenanceStore constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : AccountMaintenanceStore {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override suspend fun mergeAccountsAtomic(
        sourceAccountId: String,
        targetAccountId: String,
        nowEpochMs: Long,
    ): AccountMergeResult? {
        if (sourceAccountId == targetAccountId) return null
        if (sourceAccountId == AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID ||
            targetAccountId == AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID
        ) {
            return null
        }

        val db = dbProvider()
        return db.withTransaction {
            val accountDao = db.accountDao()
            val maintenanceDao = db.accountMaintenanceDao()
            val txnDao = db.transactionDao()
            val snapshotDao = db.balanceSnapshotDao()

            val source = accountDao.getById(sourceAccountId)?.toDomain() ?: return@withTransaction null
            val target = accountDao.getById(targetAccountId)?.toDomain() ?: return@withTransaction null

            val movedCount = maintenanceDao.reassignTransactionsAccount(sourceAccountId, targetAccountId, nowEpochMs)
            maintenanceDao.clearSelfCounterpartyReferences(sourceAccountId, targetAccountId, nowEpochMs)
            maintenanceDao.reassignCounterpartyAccount(sourceAccountId, targetAccountId, nowEpochMs)
            maintenanceDao.reassignBalanceSnapshots(sourceAccountId, targetAccountId)
            maintenanceDao.reassignSubscriptions(sourceAccountId, targetAccountId, nowEpochMs)
            maintenanceDao.reassignRecurringPatterns(sourceAccountId, targetAccountId, nowEpochMs)
            maintenanceDao.reassignGoalLinkedAccounts(sourceAccountId, targetAccountId, nowEpochMs)

            // Preserve missing metadata on target from source
            val mergedMetadataTarget = target.copy(
                institutionName = target.institutionName?.takeIf { it.isNotBlank() } ?: source.institutionName,
                canonicalInstitutionKey = target.canonicalInstitutionKey?.takeIf { it.isNotBlank() }
                    ?: source.canonicalInstitutionKey
                    ?: AccountIdentityResolver.canonicalKeyForAccount(target)
                    ?: AccountIdentityResolver.canonicalKeyForAccount(source),
                maskedNumber = target.maskedNumber?.takeIf { it.isNotBlank() } ?: source.maskedNumber,
                upiHandleSuffix = target.upiHandleSuffix?.takeIf { it.isNotBlank() } ?: source.upiHandleSuffix,
                creditLimitMinor = target.creditLimitMinor ?: source.creditLimitMinor,
                availableCreditLimitMinor = target.availableCreditLimitMinor ?: source.availableCreditLimitMinor,
                billingCycleDay = target.billingCycleDay ?: source.billingCycleDay,
                loanOriginalPrincipalMinor = target.loanOriginalPrincipalMinor ?: source.loanOriginalPrincipalMinor,
                loanInterestRateBps = target.loanInterestRateBps ?: source.loanInterestRateBps,
                loanEmiAmountMinor = target.loanEmiAmountMinor ?: source.loanEmiAmountMinor,
                loanEmiDay = target.loanEmiDay ?: source.loanEmiDay,
                ownershipStatus = AccountOwnershipStatus.CONFIRMED,
                isArchived = false,
                updatedAtEpochMs = nowEpochMs,
            )

            // Recompute balances from full merged ledger + latest merged snapshot
            val mergedTxns = txnDao.getByAccountId(targetAccountId).map { it.toDomain() }
            val latestSnapshot = snapshotDao.getLatestForAccount(targetAccountId)?.toDomain()
            val rec = AccountBalanceReconciler.reconcile(mergedMetadataTarget, mergedTxns, latestSnapshot)

            val finalTarget = mergedMetadataTarget.copy(
                calculatedBalanceMinor = rec.calculatedBalance.amountMinor,
                creditCardOutstandingMinor = if (mergedMetadataTarget.accountType == AccountType.CREDIT_CARD) {
                    rec.outstandingLiability?.amountMinor
                } else {
                    mergedMetadataTarget.creditCardOutstandingMinor
                },
                availableCreditLimitMinor = if (mergedMetadataTarget.accountType == AccountType.CREDIT_CARD &&
                    mergedMetadataTarget.creditLimitMinor != null
                ) {
                    rec.availableCreditLimit?.amountMinor
                } else {
                    mergedMetadataTarget.availableCreditLimitMinor
                },
                lastReportedBalanceMinor = latestSnapshot?.reportedBalanceMinor
                    ?: mergedMetadataTarget.lastReportedBalanceMinor
                    ?: source.lastReportedBalanceMinor,
                lastReportedBalanceAtEpochMs = latestSnapshot?.recordedAtEpochMs
                    ?: mergedMetadataTarget.lastReportedBalanceAtEpochMs
                    ?: source.lastReportedBalanceAtEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )

            accountDao.upsert(finalTarget.toEntity())
            accountDao.deleteById(sourceAccountId)

            AccountMergeResult(
                mergedTarget = finalTarget,
                movedTransactionCount = movedCount,
                deletedSourceAccountId = sourceAccountId,
            )
        }
    }

    override suspend fun reassignStagedTransactionsAtomic(
        transactionIds: List<String>,
        targetAccountId: String,
        updatedTargetAccount: Account?,
        nowEpochMs: Long,
    ): Int {
        if (transactionIds.isEmpty()) return 0
        val db = dbProvider()
        return db.withTransaction {
            val accountDao = db.accountDao()
            val maintenanceDao = db.accountMaintenanceDao()
            val txnDao = db.transactionDao()
            val snapshotDao = db.balanceSnapshotDao()

            if (updatedTargetAccount != null) {
                accountDao.upsert(updatedTargetAccount.toEntity())
            }
            val target = updatedTargetAccount ?: accountDao.getById(targetAccountId)?.toDomain()
                ?: return@withTransaction 0

            val moved = maintenanceDao.reassignSpecificTransactions(
                transactionIds = transactionIds,
                targetAccountId = targetAccountId,
                updatedAtEpochMs = nowEpochMs,
            )

            val allTargetTxns = txnDao.getByAccountId(targetAccountId).map { it.toDomain() }
            val latestSnapshot = snapshotDao.getLatestForAccount(targetAccountId)?.toDomain()
            val rec = AccountBalanceReconciler.reconcile(target, allTargetTxns, latestSnapshot)

            val reconciled = target.copy(
                calculatedBalanceMinor = rec.calculatedBalance.amountMinor,
                creditCardOutstandingMinor = if (target.accountType == AccountType.CREDIT_CARD) {
                    rec.outstandingLiability?.amountMinor
                } else {
                    target.creditCardOutstandingMinor
                },
                availableCreditLimitMinor = if (target.accountType == AccountType.CREDIT_CARD &&
                    target.creditLimitMinor != null
                ) {
                    rec.availableCreditLimit?.amountMinor
                } else {
                    target.availableCreditLimitMinor
                },
                updatedAtEpochMs = nowEpochMs,
            )
            accountDao.upsert(reconciled.toEntity())
            moved
        }
    }
}

@Singleton
class RoomFinancialObligationRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : FinancialObligationRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeAll(): Flow<List<FinancialObligation>> =
        dbProvider().financialObligationDao().observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeByStatus(status: FinancialObligationStatus): Flow<List<FinancialObligation>> =
        dbProvider().financialObligationDao().observeByStatus(status).map { list -> list.map { it.toDomain() } }

    override suspend fun getById(obligationId: String): FinancialObligation? =
        dbProvider().financialObligationDao().getById(obligationId)?.toDomain()

    override suspend fun getAll(): List<FinancialObligation> =
        dbProvider().financialObligationDao().getAll().map { it.toDomain() }

    override suspend fun upsert(obligation: FinancialObligation) {
        dbProvider().financialObligationDao().upsert(obligation.toEntity())
    }

    override suspend fun deleteById(obligationId: String) {
        dbProvider().financialObligationDao().deleteById(obligationId)
    }
}

@Singleton
class RoomSmsDataPurgeStore constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : SmsDataPurgeStore {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override suspend fun previewSmsImportedDataPurge(): SmsDataPurgeResult {
        val db = dbProvider()
        val maintenanceDao = db.accountMaintenanceDao()
        return SmsDataPurgeResult(
            deletedTransactionCount = maintenanceDao.countSmsImportedTransactions(),
            deletedSmsMessageCount = maintenanceDao.countAllSmsMessages(),
            deletedProcessingHistoryCount = maintenanceDao.countAllSmsProcessingHistory(),
            deletedSmsBalanceSnapshotCount = maintenanceDao.countSmsBalanceSnapshots(),
            deletedClarificationCount = maintenanceDao.countClarificationsForSmsTransactions(),
            reconciledAccountCount = maintenanceDao.countAllAccounts(),
        )
    }

    override suspend fun purgeSmsImportedDataAtomic(nowEpochMs: Long): SmsDataPurgeResult {
        val db = dbProvider()
        return db.withTransaction {
            val maintenanceDao = db.accountMaintenanceDao()
            val accountDao = db.accountDao()
            val txnDao = db.transactionDao()
            val snapshotDao = db.balanceSnapshotDao()

            maintenanceDao.unlinkManualReferencesToSmsTransactions(nowEpochMs)
            val deletedClarifications = maintenanceDao.deleteClarificationsForSmsTransactions()
            val deletedTxns = maintenanceDao.deleteSmsImportedTransactions()
            val deletedSnapshots = maintenanceDao.deleteSmsBalanceSnapshots()
            val deletedHistory = maintenanceDao.deleteAllSmsProcessingHistory()
            val deletedSmsMessages = maintenanceDao.deleteAllSmsMessages()

            val remainingAccounts = accountDao.getAll().map { it.toDomain() }
            var reconciledCount = 0
            for (account in remainingAccounts) {
                val remainingTxns = txnDao.getByAccountId(account.id).map { it.toDomain() }
                val latestRemainingSnapshot = snapshotDao.getLatestForAccount(account.id)?.toDomain()
                val clearedStaleSnapshotAccount = account.copy(
                    lastReportedBalanceMinor = latestRemainingSnapshot?.reportedBalanceMinor,
                    lastReportedBalanceAtEpochMs = latestRemainingSnapshot?.recordedAtEpochMs,
                )
                val rec = AccountBalanceReconciler.reconcile(
                    account = clearedStaleSnapshotAccount,
                    transactions = remainingTxns,
                    latestSnapshot = latestRemainingSnapshot,
                )
                val updated = clearedStaleSnapshotAccount.copy(
                    calculatedBalanceMinor = rec.calculatedBalance.amountMinor,
                    creditCardOutstandingMinor = if (account.accountType == AccountType.CREDIT_CARD) {
                        rec.outstandingLiability?.amountMinor
                    } else {
                        account.creditCardOutstandingMinor
                    },
                    availableCreditLimitMinor = if (account.accountType == AccountType.CREDIT_CARD) {
                        if (account.creditLimitMinor != null) {
                            rec.availableCreditLimit?.amountMinor
                        } else {
                            null
                        }
                    } else {
                        account.availableCreditLimitMinor
                    },
                    updatedAtEpochMs = nowEpochMs,
                )
                accountDao.upsert(updated.toEntity())
                reconciledCount++
            }

            SmsDataPurgeResult(
                deletedTransactionCount = deletedTxns,
                deletedSmsMessageCount = deletedSmsMessages,
                deletedProcessingHistoryCount = deletedHistory,
                deletedSmsBalanceSnapshotCount = deletedSnapshots,
                deletedClarificationCount = deletedClarifications,
                reconciledAccountCount = reconciledCount,
            )
        }
    }
}

@Singleton
class RoomCustomAccountTypeRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : CustomAccountTypeRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override fun observeActive(): Flow<List<CustomAccountType>> =
        dbProvider().customAccountTypeDao().observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeAll(): Flow<List<CustomAccountType>> =
        dbProvider().customAccountTypeDao().observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getAll(): List<CustomAccountType> =
        dbProvider().customAccountTypeDao().getAll().map { it.toDomain() }

    override suspend fun getById(id: String): CustomAccountType? =
        dbProvider().customAccountTypeDao().getById(id)?.toDomain()

    override suspend fun findByName(name: String): CustomAccountType? =
        dbProvider().customAccountTypeDao().findByName(name)?.toDomain()

    override suspend fun upsert(type: CustomAccountType) {
        dbProvider().customAccountTypeDao().upsert(type.toEntity())
    }

    override suspend fun setArchived(id: String, archived: Boolean, updatedAtEpochMs: Long) {
        dbProvider().customAccountTypeDao().setArchived(id, archived, updatedAtEpochMs)
    }
}

@Singleton
class RoomInvestmentPortfolioRepository constructor(
    private val dbProvider: () -> CashFlowDatabase,
) : InvestmentPortfolioRepository {
    @Inject
    constructor(vaultDatabaseManager: VaultDatabaseManager) : this({ vaultDatabaseManager.getOrOpen() })

    override suspend fun getAllDepositTerms(): List<DepositTerms> =
        dbProvider().depositTermsDao().getAll().map { it.toDomain() }

    override suspend fun getDepositTerms(accountId: String): DepositTerms? =
        dbProvider().depositTermsDao().getByAccountId(accountId)?.toDomain()

    override suspend fun upsertDepositTerms(terms: DepositTerms) {
        dbProvider().depositTermsDao().upsert(terms.toEntity())
    }

    override suspend fun getAllRetirementDetails(): List<RetirementSchemeDetails> =
        dbProvider().retirementSchemeDetailsDao().getAll().map { it.toDomain() }

    override suspend fun getRetirementDetails(accountId: String): RetirementSchemeDetails? =
        dbProvider().retirementSchemeDetailsDao().getByAccountId(accountId)?.toDomain()

    override suspend fun upsertRetirementDetails(details: RetirementSchemeDetails) {
        dbProvider().retirementSchemeDetailsDao().upsert(details.toEntity())
    }

    override fun observeActiveHoldings(): Flow<List<InvestmentHolding>> =
        dbProvider().investmentHoldingDao().observeActive().map { list -> list.map { it.toDomain() } }

    override fun observeHoldingsForAccount(accountId: String): Flow<List<InvestmentHolding>> =
        dbProvider().investmentHoldingDao().observeForAccount(accountId).map { list -> list.map { it.toDomain() } }

    override suspend fun getAllHoldings(): List<InvestmentHolding> =
        dbProvider().investmentHoldingDao().getAll().map { it.toDomain() }

    override suspend fun getHoldingById(id: String): InvestmentHolding? =
        dbProvider().investmentHoldingDao().getById(id)?.toDomain()

    override suspend fun upsertHolding(holding: InvestmentHolding) {
        dbProvider().investmentHoldingDao().upsert(holding.toEntity())
    }

    override suspend fun setHoldingArchived(id: String, archived: Boolean, updatedAtEpochMs: Long) {
        dbProvider().investmentHoldingDao().setArchived(id, archived, updatedAtEpochMs)
    }

    override suspend fun getLatestValuation(holdingId: String): HoldingValuation? =
        dbProvider().holdingValuationDao().getLatestForHolding(holdingId)?.toDomain()

    override suspend fun getAllValuations(): List<HoldingValuation> =
        dbProvider().holdingValuationDao().getAll().map { it.toDomain() }

    override suspend fun insertValuation(valuation: HoldingValuation) {
        dbProvider().holdingValuationDao().insert(valuation.toEntity())
    }

    override fun observeActiveSipSchedules(): Flow<List<SipSchedule>> =
        dbProvider().sipScheduleDao().observeActive().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllSipSchedules(): List<SipSchedule> =
        dbProvider().sipScheduleDao().getAll().map { it.toDomain() }

    override suspend fun upsertSipSchedule(schedule: SipSchedule) {
        dbProvider().sipScheduleDao().upsert(schedule.toEntity())
    }

    override fun observeOpenFnoPositions(): Flow<List<FnoPosition>> =
        dbProvider().fnoPositionDao().observeOpen().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllFnoPositions(): List<FnoPosition> =
        dbProvider().fnoPositionDao().getAll().map { it.toDomain() }

    override suspend fun upsertFnoPosition(position: FnoPosition) {
        dbProvider().fnoPositionDao().upsert(position.toEntity())
    }

    override suspend fun getAllFnoTrades(): List<FnoTrade> =
        dbProvider().fnoTradeDao().getAll().map { it.toDomain() }

    override suspend fun upsertFnoTrade(trade: FnoTrade) {
        dbProvider().fnoTradeDao().upsert(trade.toEntity())
    }
}
