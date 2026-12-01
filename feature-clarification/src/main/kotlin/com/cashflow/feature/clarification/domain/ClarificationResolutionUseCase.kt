package com.cashflow.feature.clarification.domain

import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.intelligence.LearningResult
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.repository.AccountMaintenanceStore
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.IgnoredAccountReferenceRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.sms.SmsSenderClassifier
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ClarificationResolutionOutcome(
    val resolved: Boolean,
    val updatedTransaction: FinancialTransaction? = null,
    val learningResult: LearningResult? = null,
    val movedStagedTransactionCount: Int = 0,
    val confirmedAccount: Account? = null,
)

/**
 * Core use case for resolving, snoozing, ignoring, or confirming account ownership on pending
 * clarifications, tightly integrated with [MerchantLearningEngine] and [AccountIdentityResolver].
 */
@Singleton
class ClarificationResolutionUseCase @Inject constructor(
    private val clarificationRepository: ClarificationRepository,
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val merchantRepository: MerchantRepository,
    private val merchantLearningEngine: MerchantLearningEngine,
    private val wallClock: WallClock,
    private val accountMaintenanceStore: AccountMaintenanceStore,
    private val ignoredAccountReferenceRepository: IgnoredAccountReferenceRepository,
) {
    /** Convenience constructor for unit tests that only exercise merchant/category clarifications. */
    constructor(
        clarificationRepository: ClarificationRepository,
        transactionRepository: TransactionRepository,
        accountRepository: AccountRepository,
        merchantRepository: MerchantRepository,
        merchantLearningEngine: MerchantLearningEngine,
        wallClock: WallClock,
    ) : this(
        clarificationRepository = clarificationRepository,
        transactionRepository = transactionRepository,
        accountRepository = accountRepository,
        merchantRepository = merchantRepository,
        merchantLearningEngine = merchantLearningEngine,
        wallClock = wallClock,
        accountMaintenanceStore = FallbackAccountMaintenanceStore(accountRepository, transactionRepository),
        ignoredAccountReferenceRepository = NoOpIgnoredAccountReferenceRepository,
    )
    suspend fun evaluateLearningEligibility(transaction: FinancialTransaction): LearningEligibility {
        val existingMerchant = transaction.merchantId?.let { merchantRepository.getMerchantById(it) }
        return merchantLearningEngine.evaluateEligibility(
            rawMerchantText = transaction.rawMerchantText ?: transaction.recipientName,
            upiVpa = transaction.recipientUpiVpa,
            existingMerchant = existingMerchant,
        )
    }

    suspend fun resolveClarification(
        clarificationId: String,
        selectedCategoryId: String,
        merchantOrRecipientName: String? = null,
        description: String? = null,
        rememberLocally: Boolean = false,
    ): ClarificationResolutionOutcome {
        val clarification = clarificationRepository.getById(clarificationId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val txn = transactionRepository.getById(clarification.transactionId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val now = wallClock.nowEpochMs()

        val cleanedMerchant = merchantOrRecipientName?.trim()?.takeIf { it.isNotEmpty() }
            ?: txn.recipientName
            ?: txn.rawMerchantText
        val cleanedDescription = description?.trim()?.takeIf { it.isNotEmpty() } ?: txn.description

        val learningResult = if (rememberLocally || cleanedMerchant != null) {
            merchantLearningEngine.learnFromUserCorrection(
                canonicalMerchantName = cleanedMerchant,
                rawMerchantText = txn.rawMerchantText ?: cleanedMerchant,
                upiVpa = txn.recipientUpiVpa,
                selectedCategoryId = selectedCategoryId,
                rememberForFuture = rememberLocally,
            )
        } else {
            null
        }

        val updatedTxn = txn.copy(
            categoryId = selectedCategoryId,
            merchantId = learningResult?.merchant?.id ?: txn.merchantId,
            recipientName = cleanedMerchant ?: txn.recipientName,
            description = cleanedDescription,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 100,
            verificationStatus = VerificationStatus.USER_VERIFIED,
            updatedAtEpochMs = now,
        )
        transactionRepository.upsert(updatedTxn)
        clarificationRepository.updateStatus(
            clarificationId = clarification.id,
            status = ClarificationStatus.RESOLVED,
            snoozeUntilEpochMs = null,
            resolvedAtEpochMs = now,
        )

        return ClarificationResolutionOutcome(
            resolved = true,
            updatedTransaction = updatedTxn,
            learningResult = learningResult,
        )
    }

    /**
     * Resolves a `CONFIRM_ACCOUNT_OWNERSHIP` clarification by linking this transaction (and any
     * sibling staged transactions sharing the same `detectedAccountHint`) to an existing confirmed account.
     */
    suspend fun resolveAccountOwnershipByLinking(
        clarificationId: String,
        targetAccountId: String,
    ): ClarificationResolutionOutcome {
        val clarification = clarificationRepository.getById(clarificationId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val txn = transactionRepository.getById(clarification.transactionId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val target = accountRepository.getById(targetAccountId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        if (target.ownershipStatus == AccountOwnershipStatus.UNASSIGNED_SYSTEM) {
            return ClarificationResolutionOutcome(resolved = false)
        }

        val now = wallClock.nowEpochMs()
        val siblings = findMatchingStagedTransactions(txn)
        val parsed = AccountIdentityResolver.parseDetectedAccountHint(txn.detectedAccountHint)
        val enrichedTarget = target.copy(
            institutionName = target.institutionName?.takeIf { it.isNotBlank() } ?: parsed?.institutionName,
            canonicalInstitutionKey = target.canonicalInstitutionKey?.takeIf { it.isNotBlank() }
                ?: parsed?.canonicalInstitutionKey
                ?: AccountIdentityResolver.canonicalKeyForAccount(target),
            maskedNumber = target.maskedNumber?.takeIf { it.isNotBlank() } ?: parsed?.maskedNumber,
            ownershipStatus = AccountOwnershipStatus.CONFIRMED,
            updatedAtEpochMs = now,
        )

        val moved = moveStagedTransactionsToTarget(siblings, enrichedTarget, now)
        finalizeStagedClarifications(siblings, now)
        return ClarificationResolutionOutcome(
            resolved = true,
            updatedTransaction = transactionRepository.getById(txn.id),
            movedStagedTransactionCount = moved,
            confirmedAccount = accountRepository.getById(enrichedTarget.id) ?: enrichedTarget,
        )
    }

    /**
     * Resolves a `CONFIRM_ACCOUNT_OWNERSHIP` clarification by creating a new `CONFIRMED` owned
     * account and moving this transaction (and any matching staged siblings) onto it.
     */
    suspend fun resolveAccountOwnershipByCreatingAccount(
        clarificationId: String,
        accountName: String,
        accountType: AccountType,
        institutionName: String? = null,
        maskedSuffix: String? = null,
    ): ClarificationResolutionOutcome {
        val clarification = clarificationRepository.getById(clarificationId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val txn = transactionRepository.getById(clarification.transactionId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val cleanName = accountName.trim()
        if (cleanName.length < 2) return ClarificationResolutionOutcome(resolved = false)

        val now = wallClock.nowEpochMs()
        val parsed = AccountIdentityResolver.parseDetectedAccountHint(txn.detectedAccountHint)
        val cleanInst = institutionName?.trim()?.takeIf { it.isNotEmpty() } ?: parsed?.institutionName
        val cleanMask = AccountIdentityResolver.normalizeMask(maskedSuffix ?: parsed?.maskedNumber)
        val newAccount = Account(
            id = "acc_${UUID.randomUUID().toString().take(12)}",
            name = cleanName,
            accountType = accountType,
            institutionName = cleanInst,
            canonicalInstitutionKey = SmsSenderClassifier.canonicalizeInstitutionKey(cleanInst ?: cleanName),
            maskedNumber = cleanMask,
            currency = txn.currency,
            openingBalanceMinor = 0L,
            calculatedBalanceMinor = 0L,
            ownershipStatus = AccountOwnershipStatus.CONFIRMED,
            isAutoCreated = false,
            isArchived = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        accountRepository.upsert(newAccount)

        val siblings = findMatchingStagedTransactions(txn)
        val moved = moveStagedTransactionsToTarget(siblings, newAccount, now)
        finalizeStagedClarifications(siblings, now)
        return ClarificationResolutionOutcome(
            resolved = true,
            updatedTransaction = transactionRepository.getById(txn.id),
            movedStagedTransactionCount = moved,
            confirmedAccount = accountRepository.getById(newAccount.id) ?: newAccount,
        )
    }

    /**
     * Resolves a `CONFIRM_ACCOUNT_OWNERSHIP` clarification by marking the detected reference as
     * "Not my account" (persisted in `ignored_account_references`) and ignoring all matching staged
     * transactions without ever creating an owned account.
     */
    suspend fun resolveAccountOwnershipByIgnoring(
        clarificationId: String,
    ): ClarificationResolutionOutcome {
        val clarification = clarificationRepository.getById(clarificationId)
            ?: return ClarificationResolutionOutcome(resolved = false)
        val txn = transactionRepository.getById(clarification.transactionId)
            ?: return ClarificationResolutionOutcome(resolved = false)

        val now = wallClock.nowEpochMs()
        val parsed = AccountIdentityResolver.parseDetectedAccountHint(txn.detectedAccountHint)
        if (parsed != null && (parsed.canonicalInstitutionKey != null || parsed.maskedNumber != null)) {
            ignoredAccountReferenceRepository.upsert(
                IgnoredAccountReference(
                    id = "ign_${UUID.randomUUID().toString().take(12)}",
                    canonicalInstitutionKey = parsed.canonicalInstitutionKey,
                    maskedNumber = parsed.maskedNumber,
                    accountType = parsed.accountType,
                    createdAtEpochMs = now,
                ),
            )
        }

        val siblings = findMatchingStagedTransactions(txn)
        for (item in siblings) {
            transactionRepository.upsert(
                item.copy(
                    verificationStatus = VerificationStatus.IGNORED,
                    isExcludedFromTotals = true,
                    updatedAtEpochMs = now,
                ),
            )
            val c = clarificationRepository.getByTransactionId(item.id)
            if (c != null && c.status != ClarificationStatus.DISMISSED) {
                clarificationRepository.updateStatus(
                    clarificationId = c.id,
                    status = ClarificationStatus.DISMISSED,
                    snoozeUntilEpochMs = null,
                    resolvedAtEpochMs = now,
                )
            }
        }
        return ClarificationResolutionOutcome(
            resolved = true,
            updatedTransaction = transactionRepository.getById(txn.id),
            movedStagedTransactionCount = siblings.size,
        )
    }

    private suspend fun findMatchingStagedTransactions(txn: FinancialTransaction): List<FinancialTransaction> {
        val stagedAll = transactionRepository
            .getByAccountId(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)
            .filter { it.verificationStatus != VerificationStatus.IGNORED }
        val hint = txn.detectedAccountHint?.trim()?.takeIf { it.isNotEmpty() }
        val matches = if (hint != null) {
            stagedAll.filter { it.detectedAccountHint.equals(hint, ignoreCase = true) }
        } else {
            emptyList()
        }
        return if (matches.isNotEmpty()) matches else listOf(txn)
    }

    private suspend fun moveStagedTransactionsToTarget(
        stagedTxns: List<FinancialTransaction>,
        targetAccount: Account,
        now: Long,
    ): Int {
        val ids = stagedTxns.map { it.id }
        return accountMaintenanceStore.reassignStagedTransactionsAtomic(
            transactionIds = ids,
            targetAccountId = targetAccount.id,
            updatedTargetAccount = targetAccount,
            nowEpochMs = now,
        )
    }

    private suspend fun finalizeStagedClarifications(
        stagedTxns: List<FinancialTransaction>,
        now: Long,
    ) {
        for (item in stagedTxns) {
            val fresh = transactionRepository.getById(item.id) ?: continue
            val c = clarificationRepository.getByTransactionId(item.id)
            val needsCategoryReview = fresh.categoryId == null || fresh.confidenceScore < 85
            if (needsCategoryReview) {
                if (c != null && c.promptReason == ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP) {
                    clarificationRepository.upsert(
                        c.copy(
                            promptReason = ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY,
                            status = ClarificationStatus.OPEN,
                        ),
                    )
                }
            } else {
                transactionRepository.upsert(
                    fresh.copy(
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        updatedAtEpochMs = now,
                    ),
                )
                if (c != null && c.status != ClarificationStatus.RESOLVED) {
                    clarificationRepository.updateStatus(
                        clarificationId = c.id,
                        status = ClarificationStatus.RESOLVED,
                        snoozeUntilEpochMs = null,
                        resolvedAtEpochMs = now,
                    )
                }
            }
        }
    }

    /**
     * Snoozes a clarification while keeping it visible inside the `PendingClarifications` queue.
     */
    suspend fun remindLater(
        clarificationId: String,
        snoozeDurationMs: Long = 60L * 60L * 1000L,
    ): Boolean {
        val clarification = clarificationRepository.getById(clarificationId) ?: return false
        val now = wallClock.nowEpochMs()
        clarificationRepository.updateStatus(
            clarificationId = clarification.id,
            status = ClarificationStatus.SNOOZED,
            snoozeUntilEpochMs = now + snoozeDurationMs.coerceAtLeast(60_000L),
            resolvedAtEpochMs = null,
        )
        return true
    }

    /**
     * Marks a transaction as `IGNORED`, excludes it from financial totals, reverses its balance
     * impact on the owning account so `calculatedBalanceMinor` stays reconciled with the ledger,
     * and closes its clarification.
     */
    suspend fun ignoreTransaction(clarificationId: String): Boolean {
        val clarification = clarificationRepository.getById(clarificationId) ?: return false
        val txn = transactionRepository.getById(clarification.transactionId) ?: return false
        val now = wallClock.nowEpochMs()

        transactionRepository.upsert(
            txn.copy(
                verificationStatus = VerificationStatus.IGNORED,
                isExcludedFromTotals = true,
                updatedAtEpochMs = now,
            ),
        )
        AccountBalanceReconciler.reconcileAndPersistAccountBalance(
            accountId = txn.accountId,
            accountRepository = accountRepository,
            transactionRepository = transactionRepository,
            nowEpochMs = now,
        )
        clarificationRepository.updateStatus(
            clarificationId = clarification.id,
            status = ClarificationStatus.DISMISSED,
            snoozeUntilEpochMs = null,
            resolvedAtEpochMs = now,
        )
        return true
    }

    /**
     * Dismissing a notification or closing the sheet without choosing an action MUST preserve
     * the item as `OPEN` in `PendingClarifications`.
     */
    suspend fun preserveOnDismiss(clarificationId: String): Boolean {
        val clarification = clarificationRepository.getById(clarificationId) ?: return false
        if (clarification.status == ClarificationStatus.SNOOZED) return true
        clarificationRepository.updateStatus(
            clarificationId = clarification.id,
            status = ClarificationStatus.OPEN,
            snoozeUntilEpochMs = null,
            resolvedAtEpochMs = null,
        )
        return true
    }
}

private class FallbackAccountMaintenanceStore(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
) : AccountMaintenanceStore {
    override suspend fun mergeAccountsAtomic(
        sourceAccountId: String,
        targetAccountId: String,
        nowEpochMs: Long,
    ): com.cashflow.core.repository.AccountMergeResult? = null

    override suspend fun reassignStagedTransactionsAtomic(
        transactionIds: List<String>,
        targetAccountId: String,
        updatedTargetAccount: Account?,
        nowEpochMs: Long,
    ): Int {
        if (updatedTargetAccount != null) {
            accountRepository.upsert(updatedTargetAccount)
        }
        var moved = 0
        for (id in transactionIds) {
            val txn = transactionRepository.getById(id) ?: continue
            transactionRepository.upsert(
                txn.copy(
                    accountId = targetAccountId,
                    detectedAccountHint = null,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            moved++
        }
        AccountBalanceReconciler.reconcileAndPersistAccountBalance(
            accountId = targetAccountId,
            accountRepository = accountRepository,
            transactionRepository = transactionRepository,
            nowEpochMs = nowEpochMs,
        )
        return moved
    }
}

private object NoOpIgnoredAccountReferenceRepository : IgnoredAccountReferenceRepository {
    override fun observeAll(): kotlinx.coroutines.flow.Flow<List<IgnoredAccountReference>> =
        kotlinx.coroutines.flow.flowOf(emptyList())

    override suspend fun getAll(): List<IgnoredAccountReference> = emptyList()

    override suspend fun isIgnored(
        canonicalInstitutionKey: String?,
        maskedNumber: String?,
        accountType: AccountType,
    ): Boolean = false

    override suspend fun upsert(reference: IgnoredAccountReference) = Unit

    override suspend fun deleteById(id: String) = Unit
}
