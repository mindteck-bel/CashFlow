package com.cashflow.feature.clarification.domain

import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.intelligence.LearningResult
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.WallClock
import javax.inject.Inject
import javax.inject.Singleton

data class ClarificationResolutionOutcome(
    val resolved: Boolean,
    val updatedTransaction: FinancialTransaction? = null,
    val learningResult: LearningResult? = null,
)

/**
 * Core use case for resolving, snoozing, ignoring, or deferring pending clarifications,
 * tightly integrated with [MerchantLearningEngine] and its aggregator/P2P safety guards.
 */
@Singleton
class ClarificationResolutionUseCase @Inject constructor(
    private val clarificationRepository: ClarificationRepository,
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val merchantRepository: MerchantRepository,
    private val merchantLearningEngine: MerchantLearningEngine,
    private val wallClock: WallClock,
) {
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

        if (txn.verificationStatus != VerificationStatus.IGNORED) {
            val signedImpact = if (txn.direction == TransactionDirection.CREDIT) {
                txn.amountMinor
            } else {
                -txn.amountMinor
            }
            accountRepository.getById(txn.accountId)?.let { account ->
                accountRepository.updateCalculatedBalance(
                    accountId = account.id,
                    calculatedBalanceMinor = Math.subtractExact(account.calculatedBalanceMinor, signedImpact),
                    updatedAtEpochMs = now,
                )
            }
        }

        transactionRepository.upsert(
            txn.copy(
                verificationStatus = VerificationStatus.IGNORED,
                isExcludedFromTotals = true,
                updatedAtEpochMs = now,
            ),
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
