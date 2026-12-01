package com.cashflow.feature.transactions.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.DeduplicationEngine
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.sms.SmsAmountAndDateExtractor
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import java.time.ZoneOffset
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class ManualTransactionInput(
    val amountInput: String,
    val accountId: String,
    val transactionType: TransactionType,
    val direction: TransactionDirection,
    val localDate: String,
    val categoryId: String?,
    val merchantOrRecipient: String?,
    val description: String?,
    val referenceNumber: String?,
    val rememberMerchantRule: Boolean = false,
)

data class DateGroupedTransactions(
    val localDate: String,
    val transactions: List<FinancialTransaction>,
)

/**
 * Decimal-safe transaction CRUD, date grouping, duplicate flagging, and balance consistency engine.
 * Never uses Double/Float for currency math.
 */
@Singleton
class TransactionManagementUseCase @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val merchantRepository: MerchantRepository,
    private val clarificationRepository: ClarificationRepository,
    private val merchantLearningEngine: MerchantLearningEngine,
    private val wallClock: WallClock,
) {
    suspend fun createManualTransaction(input: ManualTransactionInput): AppResult<FinancialTransaction> {
        val account = accountRepository.getById(input.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Selected account does not exist"))

        val parsedMoney = when (val res = Money.parse(input.amountInput, account.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (!parsedMoney.isPositive) {
            return AppResult.Failure(AppError.ValidationError("NON_POSITIVE_AMOUNT", "Amount must be greater than zero"))
        }

        val normalizedDate = CashFlowDateFormatter.parseToIso(input.localDate)
            ?: return AppResult.Failure(AppError.ValidationError("INVALID_DATE", "Pick a valid date (dd/mm/yyyy)"))
        val occurredAtEpochMs = parseLocalDateToEpochMs(normalizedDate)
            ?: return AppResult.Failure(AppError.ValidationError("INVALID_DATE", "Pick a valid date (dd/mm/yyyy)"))

        val now = wallClock.nowEpochMs()
        val txnId = "txn_manual_${UUID.randomUUID().toString().take(12)}"
        val cleanMerchant = input.merchantOrRecipient?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDesc = input.description?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRef = input.referenceNumber?.trim()?.takeIf { it.isNotEmpty() }

        val learning = if (input.rememberMerchantRule && input.categoryId != null && cleanMerchant != null) {
            merchantLearningEngine.learnFromUserCorrection(
                canonicalMerchantName = cleanMerchant,
                rawMerchantText = cleanMerchant,
                upiVpa = null,
                selectedCategoryId = input.categoryId,
                rememberForFuture = true,
            )
        } else {
            null
        }

        val isExcluded = input.transactionType == TransactionType.INTERNAL_TRANSFER ||
            input.transactionType == TransactionType.CREDIT_CARD_PAYMENT

        val fingerprint = SmsAmountAndDateExtractor.sha256Hex(
            "${account.id}|${parsedMoney.amountMinor}|${input.direction}|$normalizedDate|$txnId",
        )

        val transaction = FinancialTransaction(
            id = txnId,
            amountMinor = parsedMoney.amountMinor,
            currency = account.currency,
            transactionType = input.transactionType,
            direction = input.direction,
            occurredAtEpochMs = occurredAtEpochMs,
            localDate = normalizedDate,
            accountId = account.id,
            merchantId = learning?.merchant?.id,
            rawMerchantText = cleanMerchant,
            recipientName = cleanMerchant,
            categoryId = input.categoryId,
            description = cleanDesc,
            referenceNumber = cleanRef,
            sourceType = TransactionSourceType.MANUAL,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 100,
            verificationStatus = VerificationStatus.MANUALLY_ENTERED,
            dedupFingerprint = fingerprint,
            isExcludedFromTotals = isExcluded,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        transactionRepository.upsert(transaction)
        applyBalanceDelta(account.id, signedImpact(transaction), now)
        return AppResult.Success(transaction)
    }

    suspend fun updateTransaction(
        transactionId: String,
        input: ManualTransactionInput,
    ): AppResult<FinancialTransaction> {
        val existing = transactionRepository.getById(transactionId)
            ?: return AppResult.Failure(AppError.NotFound("Transaction not found"))
        val newAccount = accountRepository.getById(input.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Selected account does not exist"))

        val parsedMoney = when (val res = Money.parse(input.amountInput, newAccount.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (!parsedMoney.isPositive) {
            return AppResult.Failure(AppError.ValidationError("NON_POSITIVE_AMOUNT", "Amount must be greater than zero"))
        }

        val normalizedDate = CashFlowDateFormatter.parseToIso(input.localDate)
            ?: return AppResult.Failure(AppError.ValidationError("INVALID_DATE", "Pick a valid date (dd/mm/yyyy)"))
        val occurredAtEpochMs = if (normalizedDate == existing.localDate) {
            existing.occurredAtEpochMs
        } else {
            parseLocalDateToEpochMs(normalizedDate)
                ?: return AppResult.Failure(AppError.ValidationError("INVALID_DATE", "Pick a valid date (dd/mm/yyyy)"))
        }

        val now = wallClock.nowEpochMs()
        val cleanMerchant = input.merchantOrRecipient?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDesc = input.description?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRef = input.referenceNumber?.trim()?.takeIf { it.isNotEmpty() }

        val learning = if (input.rememberMerchantRule && input.categoryId != null &&
            (cleanMerchant != null || !existing.rawMerchantText.isNullOrBlank() || !existing.recipientUpiVpa.isNullOrBlank())
        ) {
            merchantLearningEngine.learnFromUserCorrection(
                canonicalMerchantName = cleanMerchant ?: existing.recipientName,
                rawMerchantText = existing.rawMerchantText ?: cleanMerchant,
                upiVpa = existing.recipientUpiVpa,
                selectedCategoryId = input.categoryId,
                rememberForFuture = true,
            )
        } else {
            null
        }

        // Editing a previously IGNORED transaction promotes it to USER_VERIFIED and restores total inclusion
        val isExcluded = input.transactionType == TransactionType.INTERNAL_TRANSFER ||
            input.transactionType == TransactionType.CREDIT_CARD_PAYMENT

        val updated = existing.copy(
            amountMinor = parsedMoney.amountMinor,
            currency = newAccount.currency,
            transactionType = input.transactionType,
            direction = input.direction,
            occurredAtEpochMs = occurredAtEpochMs,
            localDate = normalizedDate,
            accountId = newAccount.id,
            merchantId = learning?.merchant?.id ?: existing.merchantId,
            recipientName = cleanMerchant,
            rawMerchantText = existing.rawMerchantText ?: cleanMerchant,
            categoryId = input.categoryId,
            description = cleanDesc,
            referenceNumber = cleanRef,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 100,
            verificationStatus = VerificationStatus.USER_VERIFIED,
            isExcludedFromTotals = isExcluded,
            updatedAtEpochMs = now,
        )

        // Reverse prior balance delta on old account, apply new delta on target account
        if (existing.verificationStatus != VerificationStatus.IGNORED) {
            applyBalanceDelta(existing.accountId, -signedImpact(existing), now)
        }
        transactionRepository.upsert(updated)
        if (updated.verificationStatus != VerificationStatus.IGNORED) {
            applyBalanceDelta(updated.accountId, signedImpact(updated), now)
        }

        // Resolve any open pending clarification tied to this transaction
        clarificationRepository.getByTransactionId(existing.id)?.let { pending ->
            if (pending.status == ClarificationStatus.OPEN || pending.status == ClarificationStatus.SNOOZED) {
                clarificationRepository.updateStatus(
                    clarificationId = pending.id,
                    status = ClarificationStatus.RESOLVED,
                    snoozeUntilEpochMs = null,
                    resolvedAtEpochMs = now,
                )
            }
        }

        return AppResult.Success(updated)
    }

    suspend fun deleteTransaction(transactionId: String): Boolean {
        val existing = transactionRepository.getById(transactionId) ?: return false
        val now = wallClock.nowEpochMs()

        // Unlink paired counterparty transaction if present
        existing.linkedTransactionId?.let { linkedId ->
            transactionRepository.getById(linkedId)?.let { partner ->
                transactionRepository.upsert(
                    partner.copy(
                        linkedTransactionId = null,
                        updatedAtEpochMs = now,
                    ),
                )
            }
        }

        if (existing.verificationStatus != VerificationStatus.IGNORED) {
            applyBalanceDelta(existing.accountId, -signedImpact(existing), now)
        }
        transactionRepository.deleteById(transactionId)
        return true
    }

    suspend fun evaluateLearningEligibility(transaction: FinancialTransaction): LearningEligibility {
        val existingMerchant = transaction.merchantId?.let { merchantRepository.getMerchantById(it) }
        return merchantLearningEngine.evaluateEligibility(
            rawMerchantText = transaction.rawMerchantText ?: transaction.recipientName,
            upiVpa = transaction.recipientUpiVpa,
            existingMerchant = existingMerchant,
        )
    }

    private suspend fun applyBalanceDelta(accountId: String, deltaMinor: Long, now: Long) {
        if (deltaMinor == 0L) return
        val account = accountRepository.getById(accountId) ?: return
        accountRepository.updateCalculatedBalance(
            accountId = accountId,
            calculatedBalanceMinor = Math.addExact(account.calculatedBalanceMinor, deltaMinor),
            updatedAtEpochMs = now,
        )
    }

    private fun signedImpact(txn: FinancialTransaction): Long =
        if (txn.direction == TransactionDirection.CREDIT) txn.amountMinor else -txn.amountMinor

    companion object {
        fun groupByDate(transactions: List<FinancialTransaction>): List<DateGroupedTransactions> =
            transactions
                .groupBy { it.localDate }
                .entries
                .sortedByDescending { it.key }
                .map { (date, list) ->
                    DateGroupedTransactions(
                        localDate = date,
                        transactions = list.sortedByDescending { it.occurredAtEpochMs },
                    )
                }

        /**
         * Identifies potential duplicate transactions (same account, exact amount, same direction
         * within ±120 seconds) so the UI can display a clear duplicate indicator badge.
         */
        fun detectPossibleDuplicateIds(transactions: List<FinancialTransaction>): Set<String> {
            val duplicates = mutableSetOf<String>()
            val sorted = transactions.sortedBy { it.occurredAtEpochMs }
            for (i in sorted.indices) {
                val a = sorted[i]
                if (a.verificationStatus == VerificationStatus.IGNORED) continue
                for (j in i + 1 until sorted.size) {
                    val b = sorted[j]
                    if (abs(b.occurredAtEpochMs - a.occurredAtEpochMs) > DeduplicationEngine.FUZZY_WINDOW_MS) break
                    if (b.verificationStatus == VerificationStatus.IGNORED) continue
                    if (a.accountId == b.accountId &&
                        a.amountMinor == b.amountMinor &&
                        a.direction == b.direction
                    ) {
                        duplicates += a.id
                        duplicates += b.id
                    }
                }
            }
            return duplicates
        }

        fun parseLocalDateToEpochMs(localDate: String): Long? =
            CashFlowDateFormatter.parseLocalDate(localDate)
                ?.atTime(12, 0)
                ?.toInstant(ZoneOffset.UTC)
                ?.toEpochMilli()

        fun defaultDirectionFor(type: TransactionType): TransactionDirection = when (type) {
            TransactionType.INCOME,
            TransactionType.REFUND,
            TransactionType.REVERSAL,
            TransactionType.LOAN_DISBURSEMENT,
            -> TransactionDirection.CREDIT
            else -> TransactionDirection.DEBIT
        }
    }
}
