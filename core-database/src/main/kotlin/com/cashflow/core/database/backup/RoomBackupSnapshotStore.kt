package com.cashflow.core.database.backup

import androidx.room.withTransaction
import com.cashflow.core.backup.BackupSnapshotStore
import com.cashflow.core.backup.CashFlowBackupSnapshot
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.di.VaultDatabaseManager
import com.cashflow.core.database.mapper.EntityMappers.toDomain
import com.cashflow.core.database.mapper.EntityMappers.toEntity
import com.cashflow.core.time.WallClock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomBackupSnapshotStore(
    private val databaseProvider: () -> CashFlowDatabase,
    private val clock: WallClock,
) : BackupSnapshotStore {

    @Inject
    constructor(
        databaseManager: VaultDatabaseManager,
        clock: WallClock,
    ) : this(databaseProvider = { databaseManager.getOrOpen() }, clock = clock)

    override suspend fun captureSnapshot(includeSmsHistory: Boolean): CashFlowBackupSnapshot {
        val db = databaseProvider()
        return db.withTransaction {
            val dao = db.backupSnapshotDao()
            CashFlowBackupSnapshot(
                schemaVersion = CashFlowDatabase.SCHEMA_VERSION,
                exportedAtEpochMs = clock.nowEpochMs(),
                includesSmsHistory = includeSmsHistory,
                accounts = dao.getAllAccounts().map { it.toDomain() },
                categories = dao.getAllCategories().map { it.toDomain() },
                merchants = dao.getAllMerchants().map { it.toDomain() },
                merchantAliases = dao.getAllMerchantAliases().map { it.toDomain() },
                merchantRules = dao.getAllMerchantRules().map { it.toDomain() },
                subscriptions = dao.getAllSubscriptions().map { it.toDomain() },
                recurringPatterns = dao.getAllRecurringPatterns().map { it.toDomain() },
                transactions = dao.getAllTransactions().map { it.toDomain() },
                pendingClarifications = dao.getAllPendingClarifications().map { it.toDomain() },
                budgets = dao.getAllBudgets().map { it.toDomain() },
                goals = dao.getAllGoals().map { it.toDomain() },
                balanceSnapshots = dao.getAllBalanceSnapshots().map { it.toDomain() },
                smsMessages = if (includeSmsHistory) dao.getAllSmsMessages().map { it.toDomain() } else emptyList(),
                smsProcessingHistory = if (includeSmsHistory) {
                    dao.getAllSmsProcessingHistory().map { it.toDomain() }
                } else {
                    emptyList()
                },
                ignoredAccountReferences = dao.getAllIgnoredAccountReferences().map { it.toDomain() },
                financialObligations = dao.getAllFinancialObligations().map { it.toDomain() },
                customAccountTypes = dao.getAllCustomAccountTypes().map { it.toDomain() },
                depositTerms = dao.getAllDepositTerms().map { it.toDomain() },
                retirementSchemeDetails = dao.getAllRetirementSchemeDetails().map { it.toDomain() },
                investmentHoldings = dao.getAllInvestmentHoldings().map { it.toDomain() },
                holdingValuations = dao.getAllHoldingValuations().map { it.toDomain() },
                sipSchedules = dao.getAllSipSchedules().map { it.toDomain() },
                fnoPositions = dao.getAllFnoPositions().map { it.toDomain() },
                fnoTrades = dao.getAllFnoTrades().map { it.toDomain() },
            )
        }
    }

    override suspend fun replaceAllDataAtomically(snapshot: CashFlowBackupSnapshot) {
        val db = databaseProvider()
        db.withTransaction {
            val dao = db.backupSnapshotDao()
            wipeTablesInsideTransaction(dao)

            // Insert parents before children (strict SQLite FK compliance)
            if (snapshot.customAccountTypes.isNotEmpty()) {
                dao.insertCustomAccountTypes(snapshot.customAccountTypes.map { it.toEntity() })
            }
            if (snapshot.accounts.isNotEmpty()) {
                dao.insertAccounts(snapshot.accounts.map { it.toEntity() })
            }
            if (snapshot.categories.isNotEmpty()) {
                // Insert root categories first, then subcategories referencing parent_category_id
                val roots = snapshot.categories.filter { it.parentCategoryId == null }
                val children = snapshot.categories.filter { it.parentCategoryId != null }
                if (roots.isNotEmpty()) dao.insertCategories(roots.map { it.toEntity() })
                if (children.isNotEmpty()) dao.insertCategories(children.map { it.toEntity() })
            }
            if (snapshot.merchants.isNotEmpty()) {
                dao.insertMerchants(snapshot.merchants.map { it.toEntity() })
            }
            if (snapshot.merchantAliases.isNotEmpty()) {
                dao.insertMerchantAliases(snapshot.merchantAliases.map { it.toEntity() })
            }
            if (snapshot.merchantRules.isNotEmpty()) {
                dao.insertMerchantRules(snapshot.merchantRules.map { it.toEntity() })
            }
            if (snapshot.subscriptions.isNotEmpty()) {
                dao.insertSubscriptions(snapshot.subscriptions.map { it.toEntity() })
            }
            if (snapshot.recurringPatterns.isNotEmpty()) {
                dao.insertRecurringPatterns(snapshot.recurringPatterns.map { it.toEntity() })
            }
            if (snapshot.smsMessages.isNotEmpty()) {
                dao.insertSmsMessages(snapshot.smsMessages.map { it.toEntity() })
            }
            if (snapshot.smsProcessingHistory.isNotEmpty()) {
                dao.insertSmsProcessingHistory(snapshot.smsProcessingHistory.map { it.toEntity() })
            }
            if (snapshot.transactions.isNotEmpty()) {
                val validSmsIds = snapshot.smsMessages.mapTo(hashSetOf()) { it.id }
                val validTxnIds = snapshot.transactions.mapTo(hashSetOf()) { it.id }
                // Insert transactions first with null linkedTransactionId, then restore self-FK links
                val sanitized = snapshot.transactions.map { txn ->
                    txn.copy(
                        linkedTransactionId = null,
                        sourceSmsId = txn.sourceSmsId?.takeIf { it in validSmsIds },
                    ).toEntity()
                }
                dao.insertTransactions(sanitized)
                for (txn in snapshot.transactions) {
                    val linked = txn.linkedTransactionId
                    if (!linked.isNullOrBlank() && linked in validTxnIds) {
                        dao.restoreTransactionLink(txn.id, linked)
                    }
                }
            }
            if (snapshot.pendingClarifications.isNotEmpty()) {
                dao.insertPendingClarifications(snapshot.pendingClarifications.map { it.toEntity() })
            }
            if (snapshot.budgets.isNotEmpty()) {
                dao.insertBudgets(snapshot.budgets.map { it.toEntity() })
            }
            if (snapshot.goals.isNotEmpty()) {
                dao.insertGoals(snapshot.goals.map { it.toEntity() })
            }
            if (snapshot.balanceSnapshots.isNotEmpty()) {
                val validSmsIds = snapshot.smsMessages.mapTo(hashSetOf()) { it.id }
                dao.insertBalanceSnapshots(
                    snapshot.balanceSnapshots.map { snap ->
                        snap.copy(sourceSmsId = snap.sourceSmsId?.takeIf { it in validSmsIds }).toEntity()
                    },
                )
            }
            if (snapshot.ignoredAccountReferences.isNotEmpty()) {
                dao.insertIgnoredAccountReferences(snapshot.ignoredAccountReferences.map { it.toEntity() })
            }
            if (snapshot.financialObligations.isNotEmpty()) {
                val validAccountIds = snapshot.accounts.mapTo(hashSetOf()) { it.id }
                val validTxnIds = snapshot.transactions.mapTo(hashSetOf()) { it.id }
                dao.insertFinancialObligations(
                    snapshot.financialObligations.map { obligation ->
                        obligation.copy(
                            accountId = obligation.accountId?.takeIf { it in validAccountIds },
                            linkedTransactionId = obligation.linkedTransactionId?.takeIf { it in validTxnIds },
                        ).toEntity()
                    },
                )
            }
            if (snapshot.depositTerms.isNotEmpty()) {
                dao.insertDepositTerms(snapshot.depositTerms.map { it.toEntity() })
            }
            if (snapshot.retirementSchemeDetails.isNotEmpty()) {
                dao.insertRetirementSchemeDetails(snapshot.retirementSchemeDetails.map { it.toEntity() })
            }
            if (snapshot.investmentHoldings.isNotEmpty()) {
                dao.insertInvestmentHoldings(snapshot.investmentHoldings.map { it.toEntity() })
            }
            if (snapshot.holdingValuations.isNotEmpty()) {
                dao.insertHoldingValuations(snapshot.holdingValuations.map { it.toEntity() })
            }
            if (snapshot.sipSchedules.isNotEmpty()) {
                dao.insertSipSchedules(snapshot.sipSchedules.map { it.toEntity() })
            }
            if (snapshot.fnoPositions.isNotEmpty()) {
                dao.insertFnoPositions(snapshot.fnoPositions.map { it.toEntity() })
            }
            if (snapshot.fnoTrades.isNotEmpty()) {
                val validTxnIds = snapshot.transactions.mapTo(hashSetOf()) { it.id }
                val validPositionIds = snapshot.fnoPositions.mapTo(hashSetOf()) { it.id }
                dao.insertFnoTrades(
                    snapshot.fnoTrades.map { trade ->
                        trade.copy(
                            linkedTransactionId = trade.linkedTransactionId?.takeIf { it in validTxnIds },
                            positionId = trade.positionId?.takeIf { it in validPositionIds },
                        ).toEntity()
                    },
                )
            }
        }
    }

    override suspend fun wipeAllFinancialDataAtomically() {
        val db = databaseProvider()
        db.withTransaction {
            wipeTablesInsideTransaction(db.backupSnapshotDao())
        }
    }

    private suspend fun wipeTablesInsideTransaction(dao: com.cashflow.core.database.dao.BackupSnapshotDao) {
        dao.deleteAllFnoTrades()
        dao.deleteAllFnoPositions()
        dao.deleteAllSipSchedules()
        dao.deleteAllHoldingValuations()
        dao.deleteAllInvestmentHoldings()
        dao.deleteAllRetirementSchemeDetails()
        dao.deleteAllDepositTerms()
        dao.deleteAllFinancialObligations()
        dao.deleteAllPendingClarifications()
        dao.deleteAllBalanceSnapshots()
        dao.clearTransactionLinks()
        dao.deleteAllTransactions()
        dao.deleteAllSmsProcessingHistory()
        dao.deleteAllSmsMessages()
        dao.deleteAllRecurringPatterns()
        dao.deleteAllSubscriptions()
        dao.deleteAllBudgets()
        dao.deleteAllGoals()
        dao.deleteAllMerchantRules()
        dao.deleteAllMerchantAliases()
        dao.deleteAllMerchants()
        dao.clearCategoryParents()
        dao.deleteAllCategories()
        dao.deleteAllAccounts()
        dao.deleteAllCustomAccountTypes()
        dao.deleteAllIgnoredAccountReferences()
    }
}
