package com.cashflow.feature.transactions.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.intelligence.DeduplicationEngine
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountPaymentCapability
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.CustomAccountTypeRepository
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
    val counterpartyAccountId: String? = null,
    val principalInput: String? = null,
    val interestInput: String? = null,
    val userNote: String? = null,
)

data class DateGroupedTransactions(
    val localDate: String,
    val transactions: List<FinancialTransaction>,
)

/**
 * Decimal-safe transaction CRUD, date grouping, duplicate flagging, paired two-legged
 * transfers/CC repayments/loan EMIs, and authoritative balance reconciliation.
 * Never uses Double/Float for currency math.
 */
@Singleton
class TransactionManagementUseCase @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val customAccountTypeRepository: CustomAccountTypeRepository,
    private val merchantRepository: MerchantRepository,
    private val clarificationRepository: ClarificationRepository,
    private val merchantLearningEngine: MerchantLearningEngine,
    private val wallClock: WallClock,
) {
    suspend fun createManualTransaction(input: ManualTransactionInput): AppResult<FinancialTransaction> {
        val account = accountRepository.getById(input.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Selected account does not exist"))
        validateExpensePaymentSource(account, input.transactionType)?.let { return it }

        val parsedMoney = when (val res = Money.parse(input.amountInput, account.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (!parsedMoney.isPositive) {
            return AppResult.Failure(AppError.ValidationError("NON_POSITIVE_AMOUNT", "Amount must be greater than zero"))
        }

        val counterpartyAccount = when (val cpRes = resolveCounterpartyAccount(account, input.counterpartyAccountId)) {
            is AppResult.Failure -> return cpRes
            is AppResult.Success -> cpRes.value
        }

        val (principalMinor, interestMinor) = when (
            val splitRes = parsePrincipalAndInterest(
                principalInput = input.principalInput,
                interestInput = input.interestInput,
                totalMinor = parsedMoney.amountMinor,
                currency = account.currency,
            )
        ) {
            is AppResult.Failure -> return splitRes
            is AppResult.Success -> splitRes.value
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
        val cleanNote = input.userNote?.trim()?.takeIf { it.isNotEmpty() }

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

        val isExcluded = isPrimaryExcludedFromTotals(
            transactionType = input.transactionType,
            direction = input.direction,
            primaryAccount = account,
            counterpartyAccount = counterpartyAccount,
        )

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
            counterpartyAccountId = counterpartyAccount?.id,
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
            counterpartyName = cleanMerchant ?: counterpartyAccount?.name,
            userNote = cleanNote,
            principalMinor = principalMinor,
            interestMinor = interestMinor,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        transactionRepository.upsert(transaction)

        val finalTransaction = if (counterpartyAccount != null && shouldCreatePairedLeg(input.transactionType, counterpartyAccount)) {
            val pairedLeg = buildCounterpartyLeg(
                pairedId = "txn_manual_cp_${UUID.randomUUID().toString().take(12)}",
                primary = transaction,
                primaryAccount = account,
                counterpartyAccount = counterpartyAccount,
                now = now,
            )
            transactionRepository.upsert(pairedLeg)
            val linkedPrimary = transaction.copy(linkedTransactionId = pairedLeg.id)
            transactionRepository.upsert(linkedPrimary)
            reconcileAccounts(setOf(account.id, counterpartyAccount.id), now)
            linkedPrimary
        } else {
            reconcileAccounts(setOf(account.id), now)
            transaction
        }

        return AppResult.Success(finalTransaction)
    }

    suspend fun updateTransaction(
        transactionId: String,
        input: ManualTransactionInput,
    ): AppResult<FinancialTransaction> {
        val existing = transactionRepository.getById(transactionId)
            ?: return AppResult.Failure(AppError.NotFound("Transaction not found"))
        val newAccount = accountRepository.getById(input.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Selected account does not exist"))
        validateExpensePaymentSource(newAccount, input.transactionType)?.let { return it }

        val parsedMoney = when (val res = Money.parse(input.amountInput, newAccount.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (!parsedMoney.isPositive) {
            return AppResult.Failure(AppError.ValidationError("NON_POSITIVE_AMOUNT", "Amount must be greater than zero"))
        }

        val counterpartyAccount = when (val cpRes = resolveCounterpartyAccount(newAccount, input.counterpartyAccountId)) {
            is AppResult.Failure -> return cpRes
            is AppResult.Success -> cpRes.value
        }

        val (principalMinor, interestMinor) = when (
            val splitRes = parsePrincipalAndInterest(
                principalInput = input.principalInput,
                interestInput = input.interestInput,
                totalMinor = parsedMoney.amountMinor,
                currency = newAccount.currency,
            )
        ) {
            is AppResult.Failure -> return splitRes
            is AppResult.Success -> splitRes.value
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
        val cleanNote = input.userNote?.trim()?.takeIf { it.isNotEmpty() } ?: existing.userNote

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

        val isExcluded = isPrimaryExcludedFromTotals(
            transactionType = input.transactionType,
            direction = input.direction,
            primaryAccount = newAccount,
            counterpartyAccount = counterpartyAccount,
        )

        val affectedAccounts = linkedSetOf(existing.accountId, newAccount.id)
        existing.counterpartyAccountId?.let { affectedAccounts += it }
        counterpartyAccount?.id?.let { affectedAccounts += it }

        val existingPartner = existing.linkedTransactionId?.let { transactionRepository.getById(it) }
        val isManualMirrorPartner = existingPartner != null &&
            existingPartner.sourceType == TransactionSourceType.MANUAL &&
            existingPartner.linkedTransactionId == existing.id
        existingPartner?.accountId?.let { affectedAccounts += it }

        var updated = existing.copy(
            amountMinor = parsedMoney.amountMinor,
            currency = newAccount.currency,
            transactionType = input.transactionType,
            direction = input.direction,
            occurredAtEpochMs = occurredAtEpochMs,
            localDate = normalizedDate,
            accountId = newAccount.id,
            counterpartyAccountId = counterpartyAccount?.id,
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
            counterpartyName = cleanMerchant ?: counterpartyAccount?.name ?: existing.counterpartyName,
            userNote = cleanNote,
            principalMinor = principalMinor,
            interestMinor = interestMinor,
            updatedAtEpochMs = now,
        )

        val wantsPairedLeg = counterpartyAccount != null && shouldCreatePairedLeg(input.transactionType, counterpartyAccount)
        when {
            wantsPairedLeg && isManualMirrorPartner -> {
                val updatedPartner = buildCounterpartyLeg(
                    pairedId = existingPartner.id,
                    primary = updated,
                    primaryAccount = newAccount,
                    counterpartyAccount = counterpartyAccount,
                    now = now,
                    createdAtEpochMs = existingPartner.createdAtEpochMs,
                )
                transactionRepository.upsert(updated)
                transactionRepository.upsert(updatedPartner)
            }
            wantsPairedLeg && existingPartner == null -> {
                val newPartner = buildCounterpartyLeg(
                    pairedId = "txn_manual_cp_${UUID.randomUUID().toString().take(12)}",
                    primary = updated,
                    primaryAccount = newAccount,
                    counterpartyAccount = counterpartyAccount,
                    now = now,
                )
                updated = updated.copy(linkedTransactionId = newPartner.id)
                transactionRepository.upsert(updated)
                transactionRepository.upsert(newPartner)
            }
            !wantsPairedLeg && isManualMirrorPartner -> {
                updated = updated.copy(linkedTransactionId = null)
                transactionRepository.upsert(updated)
                transactionRepository.deleteById(existingPartner.id)
            }
            else -> {
                transactionRepository.upsert(updated)
            }
        }

        reconcileAccounts(affectedAccounts, now)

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
        val affectedAccounts = linkedSetOf(existing.accountId)

        existing.linkedTransactionId?.let { linkedId ->
            transactionRepository.getById(linkedId)?.let { partner ->
                affectedAccounts += partner.accountId
                val isAutoMirroredManualLeg = existing.sourceType == TransactionSourceType.MANUAL &&
                    partner.sourceType == TransactionSourceType.MANUAL &&
                    partner.linkedTransactionId == existing.id &&
                    partner.id.startsWith("txn_manual_cp_")
                if (isAutoMirroredManualLeg) {
                    transactionRepository.deleteById(partner.id)
                } else {
                    transactionRepository.upsert(
                        partner.copy(
                            linkedTransactionId = null,
                            updatedAtEpochMs = now,
                        ),
                    )
                }
            }
        }

        transactionRepository.deleteById(transactionId)
        reconcileAccounts(affectedAccounts, now)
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

    private suspend fun resolveCounterpartyAccount(
        primaryAccount: Account,
        counterpartyAccountId: String?,
    ): AppResult<Account?> {
        val cpId = counterpartyAccountId?.trim()?.takeIf { it.isNotEmpty() } ?: return AppResult.Success(null)
        if (cpId == primaryAccount.id) {
            return AppResult.Failure(
                AppError.ValidationError("SAME_ACCOUNT", "Counterparty account must be different from the primary account"),
            )
        }
        val cp = accountRepository.getById(cpId)
            ?: return AppResult.Failure(AppError.NotFound("Selected counterparty account does not exist"))
        if (cp.currency != primaryAccount.currency) {
            return AppResult.Failure(
                AppError.ValidationError("CURRENCY_MISMATCH", "Both accounts must use the same currency"),
            )
        }
        return AppResult.Success(cp)
    }

    private fun parsePrincipalAndInterest(
        principalInput: String?,
        interestInput: String?,
        totalMinor: Long,
        currency: com.cashflow.core.money.CurrencyCode,
    ): AppResult<Pair<Long?, Long?>> {
        val principalMinor = principalInput?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            when (val res = Money.parse(raw, currency)) {
                is AppResult.Failure -> return res
                is AppResult.Success -> {
                    if (res.value.amountMinor < 0L) {
                        return AppResult.Failure(AppError.ValidationError("INVALID_PRINCIPAL", "Principal cannot be negative"))
                    }
                    res.value.amountMinor
                }
            }
        }
        val interestMinor = interestInput?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            when (val res = Money.parse(raw, currency)) {
                is AppResult.Failure -> return res
                is AppResult.Success -> {
                    if (res.value.amountMinor < 0L) {
                        return AppResult.Failure(AppError.ValidationError("INVALID_INTEREST", "Interest cannot be negative"))
                    }
                    res.value.amountMinor
                }
            }
        }
        if (principalMinor != null && interestMinor != null &&
            Math.addExact(principalMinor, interestMinor) > totalMinor
        ) {
            return AppResult.Failure(
                AppError.ValidationError("SPLIT_EXCEEDS_TOTAL", "Principal plus interest cannot exceed the total amount"),
            )
        }
        return AppResult.Success(principalMinor to interestMinor)
    }

    private suspend fun validateExpensePaymentSource(
        account: Account,
        transactionType: TransactionType,
    ): AppResult.Failure? {
        if (transactionType != TransactionType.EXPENSE) return null
        val customTypes = customAccountTypeRepository.getAll().associateBy(CustomAccountType::id)
        return if (AccountPaymentCapability.isExpensePaymentSource(account, customTypes)) {
            null
        } else {
            AppResult.Failure(
                AppError.ValidationError(
                    "INVALID_EXPENSE_SOURCE",
                    "Pick a payment account (bank, cash, card, meal card, or eligible wallet). Loans and investments are not expense sources.",
                ),
            )
        }
    }

    private fun shouldCreatePairedLeg(
        type: TransactionType,
        counterpartyAccount: Account,
    ): Boolean = when (type) {
        TransactionType.INTERNAL_TRANSFER,
        TransactionType.CREDIT_CARD_PAYMENT,
        TransactionType.LOAN_DISBURSEMENT,
        -> true
        TransactionType.LOAN_REPAYMENT,
        TransactionType.EMI,
        -> counterpartyAccount.accountType == AccountType.LOAN
        else -> false
    }

    private fun isPrimaryExcludedFromTotals(
        transactionType: TransactionType,
        direction: TransactionDirection,
        primaryAccount: Account,
        counterpartyAccount: Account?,
    ): Boolean = when (transactionType) {
        TransactionType.INTERNAL_TRANSFER -> true
        TransactionType.LOAN_DISBURSEMENT -> true
        TransactionType.CREDIT_CARD_PAYMENT -> {
            if (direction == TransactionDirection.CREDIT) {
                true
            } else {
                val untrackedCard = (counterpartyAccount?.accountType == AccountType.CREDIT_CARD &&
                    !counterpartyAccount.trackCardPurchasesIndividually) ||
                    (primaryAccount.accountType == AccountType.CREDIT_CARD &&
                        !primaryAccount.trackCardPurchasesIndividually)
                !untrackedCard
            }
        }
        else -> false
    }

    private fun buildCounterpartyLeg(
        pairedId: String,
        primary: FinancialTransaction,
        primaryAccount: Account,
        counterpartyAccount: Account,
        now: Long,
        createdAtEpochMs: Long = now,
    ): FinancialTransaction {
        val oppositeDirection = if (primary.direction == TransactionDirection.DEBIT) {
            TransactionDirection.CREDIT
        } else {
            TransactionDirection.DEBIT
        }
        val fp = SmsAmountAndDateExtractor.sha256Hex(
            "${counterpartyAccount.id}|${primary.amountMinor}|$oppositeDirection|${primary.localDate}|$pairedId",
        )
        return FinancialTransaction(
            id = pairedId,
            amountMinor = primary.amountMinor,
            currency = counterpartyAccount.currency,
            transactionType = primary.transactionType,
            direction = oppositeDirection,
            occurredAtEpochMs = primary.occurredAtEpochMs,
            localDate = primary.localDate,
            accountId = counterpartyAccount.id,
            counterpartyAccountId = primaryAccount.id,
            merchantId = primary.merchantId,
            rawMerchantText = primaryAccount.name,
            recipientName = primaryAccount.name,
            categoryId = primary.categoryId,
            description = primary.description,
            referenceNumber = primary.referenceNumber,
            sourceType = TransactionSourceType.MANUAL,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 100,
            verificationStatus = primary.verificationStatus,
            linkedTransactionId = primary.id,
            dedupFingerprint = fp,
            isExcludedFromTotals = true,
            counterpartyName = primaryAccount.name,
            userNote = primary.userNote,
            principalMinor = primary.principalMinor,
            interestMinor = primary.interestMinor,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = now,
        )
    }

    private suspend fun reconcileAccounts(accountIds: Set<String>, now: Long) {
        for (id in accountIds) {
            AccountBalanceReconciler.reconcileAndPersistAccountBalance(
                accountId = id,
                accountRepository = accountRepository,
                transactionRepository = transactionRepository,
                nowEpochMs = now,
            )
        }
    }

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
            TransactionType.EMPLOYER_BENEFIT,
            -> TransactionDirection.CREDIT
            else -> TransactionDirection.DEBIT
        }
    }
}
