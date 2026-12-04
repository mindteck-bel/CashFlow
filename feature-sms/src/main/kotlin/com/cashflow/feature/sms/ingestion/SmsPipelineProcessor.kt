package com.cashflow.feature.sms.ingestion

import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.intelligence.AccountResolutionResult
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.intelligence.ContactMatcher
import com.cashflow.core.intelligence.DeduplicationEngine
import com.cashflow.core.intelligence.DeduplicationVerdict
import com.cashflow.core.intelligence.LocalContactEntry
import com.cashflow.core.intelligence.LocalContactsLookup
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.intelligence.TransactionClassificationEngine
import com.cashflow.core.intelligence.TransferAndSettlementMatcher
import com.cashflow.core.intelligence.TransferSettlementMatch
import com.cashflow.core.intelligence.UpiAppAttribution
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.ClarificationChannel
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.SmsRetentionState
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.IgnoredAccountReferenceRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsAmountAndDateExtractor
import com.cashflow.core.sms.SmsParseOutcome
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.sms.SmsSignalFlag
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class SmsIngestionResult(
    val status: SmsProcessingStatus,
    val createdTransactionIds: List<String> = emptyList(),
    val mergedTransactionIds: List<String> = emptyList(),
    val pendingClarificationIds: List<String> = emptyList(),
    val updatedBalanceSnapshot: Boolean = false,
    val duplicateSkipped: Boolean = false,
)

/**
 * Orchestrates local processing of a single [RawSmsInput] when the encrypted vault is unlocked.
 */
interface SmsPipelineProcessor {
    suspend fun processSms(
        input: RawSmsInput,
        triggerSource: SmsProcessingTriggerSource,
        processingRunId: String = UUID.randomUUID().toString(),
    ): SmsIngestionResult

    suspend fun processBatch(
        inputs: List<RawSmsInput>,
        triggerSource: SmsProcessingTriggerSource,
        processingRunId: String = UUID.randomUUID().toString(),
        onEachProcessed: suspend (index: Int, result: SmsIngestionResult) -> Boolean = { _, _ -> true },
    ): List<SmsIngestionResult> {
        val results = ArrayList<SmsIngestionResult>(inputs.size)
        for ((index, input) in inputs.withIndex()) {
            val res = processSms(input, triggerSource, processingRunId)
            results += res
            if (!onEachProcessed(index, res)) break
        }
        return results
    }
}

/**
 * End-to-end 8-stage local SMS ingestion pipeline:
 * 1-5. Parse via [SmsParsingEngine] (sender classification, OTP/promo/failed rejection, multi-txn split).
 * 6. 3-Layer Deduplication (L1 SMS key, L2 UTR/RRN merge, L3 ±120s fuzzy window).
 * 7. Transfer, Credit Card Settlement, and Refund/Reversal pairing via [TransferAndSettlementMatcher].
 * 8. Deterministic Classification & Confidence scoring via [TransactionClassificationEngine] using
 *    local [MerchantRepository] rules/aliases/catalog -> Persist Transaction + PendingClarification
 *    + BalanceSnapshot + Account calculated balance.
 */
@Singleton
class DefaultSmsPipelineProcessor @Inject constructor(
    private val parsingEngine: SmsParsingEngine,
    private val smsAuditRepository: SmsAuditRepository,
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val merchantRepository: MerchantRepository,
    private val clarificationRepository: ClarificationRepository,
    private val balanceSnapshotRepository: BalanceSnapshotRepository,
    private val clarificationDispatcher: ClarificationNotificationDispatcher,
    private val wallClock: WallClock,
    private val ignoredAccountReferenceRepository: IgnoredAccountReferenceRepository,
    private val localContactsLookup: LocalContactsLookup = LocalContactsLookup.NoOp,
) : SmsPipelineProcessor {

    private class BatchCatalogCache(
        val enabledRules: List<com.cashflow.core.model.MerchantRule>,
        val aliasesByKey: Map<String, com.cashflow.core.model.MerchantAlias>,
        val merchantsById: Map<String, com.cashflow.core.model.Merchant>,
        val accountsById: MutableMap<String, Account>,
        val ignoredReferences: List<IgnoredAccountReference>,
        val contacts: List<LocalContactEntry>,
    ) {
        fun putAccount(account: Account) {
            accountsById[account.id] = account
        }
    }

    override suspend fun processBatch(
        inputs: List<RawSmsInput>,
        triggerSource: SmsProcessingTriggerSource,
        processingRunId: String,
        onEachProcessed: suspend (index: Int, result: SmsIngestionResult) -> Boolean,
    ): List<SmsIngestionResult> {
        if (inputs.isEmpty()) return emptyList()
        val cache = BatchCatalogCache(
            enabledRules = merchantRepository.getEnabledRulesOrderedByPriority(),
            aliasesByKey = merchantRepository.getAllAliases().associateBy { it.normalizedAlias },
            merchantsById = merchantRepository.getAllMerchants().associateBy { it.id },
            accountsById = accountRepository.getAll().associateByTo(LinkedHashMap()) { it.id },
            ignoredReferences = ignoredAccountReferenceRepository.getAll(),
            contacts = localContactsLookup.getContactsIfPermitted(),
        )
        val results = ArrayList<SmsIngestionResult>(inputs.size)
        for ((index, input) in inputs.withIndex()) {
            val res = processSmsInternal(input, triggerSource, processingRunId, cache)
            results += res
            if (!onEachProcessed(index, res)) break
        }
        return results
    }

    override suspend fun processSms(
        input: RawSmsInput,
        triggerSource: SmsProcessingTriggerSource,
        processingRunId: String,
    ): SmsIngestionResult = processSmsInternal(input, triggerSource, processingRunId, batchCache = null)

    private suspend fun processSmsInternal(
        input: RawSmsInput,
        triggerSource: SmsProcessingTriggerSource,
        processingRunId: String,
        batchCache: BatchCatalogCache?,
    ): SmsIngestionResult {
        val now = wallClock.nowEpochMs()
        val outcome = parsingEngine.parse(input)

        val senderKey = outcome.senderInfo.normalizedCode.ifEmpty { input.senderAddress.trim() }
        val minuteBucket = input.receivedAtEpochMs / 60_000L

        // Layer 1 SMS delivery deduplication
        val alreadySeen = (input.androidSmsId != null && smsAuditRepository.existsByAndroidSmsId(input.androidSmsId!!)) ||
            smsAuditRepository.findByDeduplicationKey(
                senderAddress = senderKey,
                bodySha256 = outcome.bodySha256,
                receivedMinuteBucket = minuteBucket,
            ) != null
        if (alreadySeen) {
            return if (outcome is SmsParseOutcome.RejectedNonTransaction) {
                SmsIngestionResult(status = SmsProcessingStatus.IGNORED)
            } else {
                SmsIngestionResult(status = SmsProcessingStatus.DUPLICATE, duplicateSkipped = true)
            }
        }

        val smsId = UUID.randomUUID().toString()

        return when (outcome) {
            is SmsParseOutcome.RejectedNonTransaction -> {
                smsAuditRepository.insertMessage(
                    SmsMessageRecord(
                        id = smsId,
                        androidSmsId = input.androidSmsId,
                        senderAddress = senderKey,
                        maskedAccountSuffix = null,
                        receivedAtEpochMs = input.receivedAtEpochMs,
                        bodySha256 = outcome.bodySha256,
                        redactedSnippet = null,
                        retentionState = SmsRetentionState.PURGED,
                        classificationOutcome = outcome.classificationOutcome,
                        messageCategory = outcome.messageCategory,
                        sourceChannel = input.sourceChannel,
                        createdAtEpochMs = now,
                    ),
                )
                smsAuditRepository.insertProcessingHistory(
                    SmsProcessingHistoryRecord(
                        id = UUID.randomUUID().toString(),
                        smsMessageId = smsId,
                        processingRunId = processingRunId,
                        triggerSource = triggerSource,
                        parserVersion = SmsParsingEngine.PARSER_VERSION,
                        status = SmsProcessingStatus.IGNORED,
                        extractedTxnCount = 0,
                        errorCode = outcome.classificationOutcome.name,
                        processedAtEpochMs = now,
                    ),
                )
                SmsIngestionResult(status = SmsProcessingStatus.IGNORED)
            }

            is SmsParseOutcome.BalanceAlertOnly -> {
                smsAuditRepository.insertMessage(
                    SmsMessageRecord(
                        id = smsId,
                        androidSmsId = input.androidSmsId,
                        senderAddress = senderKey,
                        maskedAccountSuffix = outcome.maskedAccountSuffix,
                        receivedAtEpochMs = input.receivedAtEpochMs,
                        bodySha256 = outcome.bodySha256,
                        redactedSnippet = outcome.redactedSnippet,
                        retentionState = SmsRetentionState.REDACTED,
                        classificationOutcome = SmsClassificationOutcome.BALANCE_ONLY,
                        messageCategory = outcome.messageCategory,
                        sourceChannel = input.sourceChannel,
                        createdAtEpochMs = now,
                    ),
                )
                val resolution = resolveAccountIdentity(
                    institutionName = outcome.senderInfo.bankName,
                    canonicalInstitutionKey = outcome.senderInfo.canonicalInstitutionKey,
                    maskedSuffix = outcome.maskedAccountSuffix,
                    accountType = outcome.accountTypeHint,
                    batchCache = batchCache,
                )
                var snapshotRecorded = false
                val finalBalanceStatus = when (resolution) {
                    is AccountResolutionResult.MatchedConfirmed -> {
                        val account = resolution.account
                        if (outcome.isCreditLimitAlert) {
                            val updatedLimitAccount = account.copy(
                                availableCreditLimitMinor = outcome.reportedBalanceMinor,
                                updatedAtEpochMs = now,
                            )
                            accountRepository.upsert(updatedLimitAccount)
                            batchCache?.putAccount(updatedLimitAccount)
                        } else {
                            recordBalanceSnapshot(
                                account = account,
                                reportedBalanceMinor = outcome.reportedBalanceMinor,
                                sourceSmsId = smsId,
                                recordedAtEpochMs = input.receivedAtEpochMs,
                                now = now,
                                batchCache = batchCache,
                            )
                            snapshotRecorded = true
                        }
                        SmsProcessingStatus.PARSED
                    }

                    is AccountResolutionResult.SuppressedIgnored,
                    is AccountResolutionResult.UnconfirmedNeedsStaging,
                    -> SmsProcessingStatus.IGNORED
                }
                smsAuditRepository.insertProcessingHistory(
                    SmsProcessingHistoryRecord(
                        id = UUID.randomUUID().toString(),
                        smsMessageId = smsId,
                        processingRunId = processingRunId,
                        triggerSource = triggerSource,
                        parserRuleId = if (outcome.isCreditLimitAlert) "IN_CREDIT_LIMIT_ALERT_V2" else "IN_BALANCE_ALERT_V2",
                        parserVersion = SmsParsingEngine.PARSER_VERSION,
                        status = finalBalanceStatus,
                        extractedTxnCount = 0,
                        confidenceScore = if (finalBalanceStatus == SmsProcessingStatus.PARSED) 90 else 50,
                        processedAtEpochMs = now,
                    ),
                )
                SmsIngestionResult(status = finalBalanceStatus, updatedBalanceSnapshot = snapshotRecorded)
            }

            is SmsParseOutcome.ParsedTransactions -> {
                smsAuditRepository.insertMessage(
                    SmsMessageRecord(
                        id = smsId,
                        androidSmsId = input.androidSmsId,
                        senderAddress = senderKey,
                        maskedAccountSuffix = outcome.maskedAccountSuffix,
                        receivedAtEpochMs = input.receivedAtEpochMs,
                        bodySha256 = outcome.bodySha256,
                        redactedSnippet = outcome.redactedSnippet,
                        retentionState = SmsRetentionState.REDACTED,
                        classificationOutcome = SmsClassificationOutcome.TRANSACTION,
                        messageCategory = outcome.messageCategory,
                        sourceChannel = input.sourceChannel,
                        createdAtEpochMs = now,
                    ),
                )

                val enabledRules = batchCache?.enabledRules ?: merchantRepository.getEnabledRulesOrderedByPriority()
                val aliasesByKey = batchCache?.aliasesByKey ?: merchantRepository.getAllAliases().associateBy { it.normalizedAlias }
                val merchantsById = batchCache?.merchantsById ?: merchantRepository.getAllMerchants().associateBy { it.id }
                val contacts = batchCache?.contacts ?: localContactsLookup.getContactsIfPermitted()

                val createdIds = mutableListOf<String>()
                val mergedIds = mutableListOf<String>()
                val pendingClarificationIds = mutableListOf<String>()
                var updatedBalance = false
                var duplicateCount = 0
                var ignoredByAccountRuleCount = 0
                var minConfidence = 100

                val sourceType = if (triggerSource == SmsProcessingTriggerSource.HISTORICAL_IMPORT) {
                    TransactionSourceType.SMS_IMPORT
                } else {
                    TransactionSourceType.SMS_AUTO
                }

                for (candidate in outcome.candidates) {
                    val resolution = resolveAccountIdentity(
                        institutionName = candidate.bankName ?: outcome.senderInfo.bankName,
                        canonicalInstitutionKey = outcome.senderInfo.canonicalInstitutionKey,
                        maskedSuffix = candidate.maskedAccountSuffix ?: outcome.maskedAccountSuffix,
                        accountType = candidate.accountTypeHint,
                        batchCache = batchCache,
                    )

                    val (account, isStagedUnconfirmed, detectedHint) = when (resolution) {
                        is AccountResolutionResult.MatchedConfirmed ->
                            Triple(resolution.account, false, candidate.detectedAccountHint)
                        is AccountResolutionResult.SuppressedIgnored -> {
                            ignoredByAccountRuleCount++
                            continue
                        }
                        is AccountResolutionResult.UnconfirmedNeedsStaging -> {
                            val staging = getOrCreateUnassignedStagingAccount(
                                currency = candidate.currency,
                                now = now,
                                batchCache = batchCache,
                            )
                            Triple(staging, true, resolution.reference.displayHint)
                        }
                    }

                    // Stage 6: Layer 2 (UTR/RRN) & Layer 3 (fuzzy + cross-channel window) deduplication
                    val existingByRef = candidate.referenceNumber
                        ?.takeIf { it.length >= 6 }
                        ?.let { transactionRepository.findByReferenceNumber(it) }
                        ?: emptyList()
                    val fuzzyWindowTxns = transactionRepository.getInTimeWindow(
                        fromEpochMs = candidate.occurredAtEpochMs - DeduplicationEngine.CROSS_CHANNEL_WINDOW_MS,
                        toEpochMs = candidate.occurredAtEpochMs + DeduplicationEngine.CROSS_CHANNEL_WINDOW_MS,
                    )

                    val candidateSourceAppCode = UpiAppAttribution.resolveSourceAppCode(
                        senderCategory = outcome.senderInfo.category,
                        normalizedSenderCode = senderKey,
                        sourceChannel = input.sourceChannel,
                    )
                    val accountsByIdForDedup = batchCache?.accountsById
                        ?: accountRepository.getAll().associateBy { it.id }
                    val dedupVerdict = DeduplicationEngine.evaluate(
                        candidate = candidate,
                        resolvedAccountId = account.id,
                        existingByReference = existingByRef,
                        recentWindowTransactions = fuzzyWindowTxns,
                        nowEpochMs = now,
                        candidateSourceAppCode = candidateSourceAppCode,
                        accountsById = accountsByIdForDedup,
                    )

                    when (dedupVerdict) {
                        is DeduplicationVerdict.MergeByReference,
                        is DeduplicationVerdict.MergeCrossChannel,
                        is DeduplicationVerdict.MergeSameAccount,
                        -> {
                            val mergedTarget = when (dedupVerdict) {
                                is DeduplicationVerdict.MergeByReference -> dedupVerdict.merged
                                is DeduplicationVerdict.MergeCrossChannel -> dedupVerdict.merged
                                is DeduplicationVerdict.MergeSameAccount -> dedupVerdict.merged
                                else -> error("Unexpected dedup verdict")
                            }
                            // Re-classify merged transaction if merchant/VPA improved and wasn't user-verified
                            val merged = enrichMergedTransactionIfHelpful(
                                merged = mergedTarget,
                                candidate = candidate,
                                senderCode = senderKey,
                                enabledRules = enabledRules,
                                aliasesByKey = aliasesByKey,
                                merchantsById = merchantsById,
                                contacts = contacts,
                            )
                            transactionRepository.upsert(merged)
                            mergedIds += merged.id
                            duplicateCount++
                            // Still record balance snapshot if this second alert carries an available balance for a confirmed account
                            val reportedBal = candidate.availableBalanceMinor ?: outcome.reportedBalanceMinor
                            if (!isStagedUnconfirmed && reportedBal != null && !updatedBalance) {
                                recordBalanceSnapshot(
                                    account = account,
                                    reportedBalanceMinor = reportedBal,
                                    sourceSmsId = smsId,
                                    recordedAtEpochMs = candidate.occurredAtEpochMs,
                                    now = now,
                                    batchCache = batchCache,
                                )
                                updatedBalance = true
                            }
                            continue
                        }

                        is DeduplicationVerdict.SuppressFuzzyDuplicate -> {
                            duplicateCount++
                            continue
                        }

                        is DeduplicationVerdict.PossibleDuplicateNeedsReview,
                        DeduplicationVerdict.Unique,
                        -> Unit
                    }

                    val possibleDuplicate = dedupVerdict is DeduplicationVerdict.PossibleDuplicateNeedsReview

                    // Stage 7: Transfer, Credit Card Settlement & Refund/Reversal matching
                    val allAccountsById = batchCache?.accountsById ?: accountRepository.getAll().associateBy { it.id }
                    val lookbackMs = if (candidate.transactionType == TransactionType.REFUND ||
                        candidate.transactionType == TransactionType.REVERSAL ||
                        SmsSignalFlag.REFUND_REVERSAL in candidate.signalFlags
                    ) {
                        TransferAndSettlementMatcher.REFUND_LOOKBACK_MS
                    } else {
                        TransferAndSettlementMatcher.CC_SETTLEMENT_WINDOW_MS
                    }
                    val matchingCandidates = transactionRepository.getInTimeWindow(
                        fromEpochMs = candidate.occurredAtEpochMs - lookbackMs,
                        toEpochMs = candidate.occurredAtEpochMs + TransferAndSettlementMatcher.CC_SETTLEMENT_WINDOW_MS,
                    )
                    val transferMatch = TransferAndSettlementMatcher.match(
                        candidate = candidate,
                        resolvedAccount = account,
                        allAccountsById = allAccountsById,
                        recentTransactions = matchingCandidates,
                    )

                    // Stage 8: Deterministic Classification & Confidence Rubric
                    val effectiveCandidate = if (!isStagedUnconfirmed &&
                        account.accountType == AccountType.MEAL_BENEFIT &&
                        candidate.direction == TransactionDirection.CREDIT &&
                        candidate.transactionType == TransactionType.INCOME
                    ) {
                        candidate.copy(
                            transactionType = TransactionType.EMPLOYER_BENEFIT,
                            signalFlags = candidate.signalFlags + SmsSignalFlag.MEAL_BENEFIT_HINT,
                        )
                    } else {
                        candidate
                    }
                    val decision = TransactionClassificationEngine.classify(
                        candidate = effectiveCandidate,
                        senderCode = senderKey,
                        enabledRulesOrdered = enabledRules,
                        aliasesByNormalizedKey = aliasesByKey,
                        merchantsById = merchantsById,
                        transferMatch = transferMatch,
                        possibleDuplicate = possibleDuplicate,
                    )
                    minConfidence = minOf(minConfidence, decision.confidenceScore)

                    val txnId = UUID.randomUUID().toString()
                    val counterpartyAccountId = when (transferMatch) {
                        is TransferSettlementMatch.InternalTransferPaired -> transferMatch.counterpartyAccountId
                        is TransferSettlementMatch.InternalTransferSingleLeg -> transferMatch.counterpartyAccountId
                        is TransferSettlementMatch.CreditCardSettlement -> transferMatch.creditCardAccountId
                        is TransferSettlementMatch.LoanSettlement -> transferMatch.loanAccountId
                        else -> null
                    }
                    val linkedTxnId = when (transferMatch) {
                        is TransferSettlementMatch.InternalTransferPaired -> transferMatch.counterpartyTransaction.id
                        is TransferSettlementMatch.CreditCardSettlement -> transferMatch.counterpartyTransaction?.id
                        is TransferSettlementMatch.LoanSettlement -> transferMatch.counterpartyTransaction?.id
                        is TransferSettlementMatch.RefundOrReversalLinked -> transferMatch.originalDebit.id
                        else -> null
                    }

                    val fingerprint = SmsAmountAndDateExtractor.sha256Hex(
                        "${account.id}|${candidate.amountMinor}|${candidate.direction}|${candidate.localDate}|${candidate.referenceNumber ?: smsId}",
                    )
                    val effectiveVerificationStatus = if (isStagedUnconfirmed) {
                        VerificationStatus.PENDING_CLARIFICATION
                    } else {
                        decision.verificationStatus
                    }
                    val needsClarification = isStagedUnconfirmed || decision.needsClarification
                    val clarificationReason = if (isStagedUnconfirmed) {
                        ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP
                    } else {
                        decision.clarificationReason ?: ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY
                    }

                    val matchedContact = if (decision.merchantId == null) {
                        ContactMatcher.match(
                            rawCounterpartyName = candidate.counterpartyName ?: candidate.rawMerchantText,
                            upiVpa = candidate.upiVpa,
                            contacts = contacts,
                        )?.matchedDisplayName
                    } else {
                        null
                    }
                    val resolvedCounterparty = candidate.counterpartyName
                        ?: decision.merchantDisplayName
                        ?: matchedContact

                    val transaction = FinancialTransaction(
                        id = txnId,
                        amountMinor = candidate.amountMinor,
                        currency = candidate.currency,
                        transactionType = decision.transactionType,
                        direction = candidate.direction,
                        occurredAtEpochMs = candidate.occurredAtEpochMs,
                        localDate = candidate.localDate,
                        accountId = account.id,
                        counterpartyAccountId = counterpartyAccountId,
                        merchantId = decision.merchantId,
                        rawMerchantText = candidate.rawMerchantText,
                        recipientName = decision.merchantDisplayName ?: matchedContact,
                        recipientUpiVpa = candidate.upiVpa,
                        categoryId = decision.categoryId,
                        description = candidate.description,
                        referenceNumber = candidate.referenceNumber,
                        sourceSmsId = smsId,
                        sourceAppCode = candidateSourceAppCode,
                        sourceType = sourceType,
                        confidenceLevel = decision.confidenceLevel,
                        confidenceScore = decision.confidenceScore,
                        verificationStatus = effectiveVerificationStatus,
                        linkedTransactionId = linkedTxnId,
                        dedupFingerprint = fingerprint,
                        isExcludedFromTotals = decision.isExcludedFromTotals,
                        counterpartyName = resolvedCounterparty,
                        matchedContactName = matchedContact,
                        upiNarration = candidate.upiNarration,
                        principalMinor = candidate.principalMinor,
                        interestMinor = candidate.interestMinor,
                        detectedAccountHint = detectedHint,
                        messageCategory = candidate.messageCategory,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                    )
                    transactionRepository.upsert(transaction)
                    createdIds += txnId

                    // Bidirectional link & reclassification for paired counterparty transaction
                    if (!isStagedUnconfirmed) {
                        applyCounterpartyLink(transferMatch, transaction, now)
                    }

                    // Update matched merchant rule hit count
                    decision.matchedRuleId?.let { ruleId ->
                        merchantRepository.incrementRuleHitCount(ruleId, now)
                    }

                    // Update confirmed account calculated balance authoritatively via AccountBalanceReconciler
                    val updatedAccount = if (isStagedUnconfirmed) {
                        account
                    } else {
                        val reconciledAccount = AccountBalanceReconciler.reconcileAndPersistAccountBalance(
                            accountId = account.id,
                            accountRepository = accountRepository,
                            transactionRepository = transactionRepository,
                            nowEpochMs = now,
                        ) ?: account
                        val withLimit = if (candidate.availableCreditLimitMinor != null &&
                            reconciledAccount.accountType == AccountType.CREDIT_CARD
                        ) {
                            val updatedLimit = reconciledAccount.copy(
                                availableCreditLimitMinor = candidate.availableCreditLimitMinor,
                                updatedAtEpochMs = now,
                            )
                            accountRepository.upsert(updatedLimit)
                            updatedLimit
                        } else {
                            reconciledAccount
                        }
                        batchCache?.putAccount(withLimit)
                        withLimit
                    }

                    // Create PendingClarification for Unconfirmed Account Ownership, Medium/Low confidence, or Possible Duplicate
                    if (needsClarification) {
                        val clarification = PendingClarification(
                            id = UUID.randomUUID().toString(),
                            transactionId = txnId,
                            promptReason = clarificationReason,
                            suggestedCategoryIds = decision.suggestedCategoryIds,
                            status = ClarificationStatus.OPEN,
                            interactionChannel = if (triggerSource == SmsProcessingTriggerSource.HISTORICAL_IMPORT) {
                                ClarificationChannel.IN_APP
                            } else {
                                ClarificationChannel.NOTIFICATION
                            },
                            createdAtEpochMs = now,
                        )
                        clarificationRepository.upsert(clarification)
                        pendingClarificationIds += clarification.id

                        // Only trigger live notification for real-time / intake drain (never spam during historical import!)
                        if (triggerSource != SmsProcessingTriggerSource.HISTORICAL_IMPORT) {
                            clarificationDispatcher.onClarificationCreated(
                                clarification = clarification,
                                transaction = transaction,
                                account = updatedAccount,
                            )
                        }
                    }

                    // Update balance snapshot if trailing available balance was parsed for a confirmed owned account
                    val reportedBal = candidate.availableBalanceMinor ?: outcome.reportedBalanceMinor
                    if (!isStagedUnconfirmed && reportedBal != null && !updatedBalance) {
                        recordBalanceSnapshot(
                            account = updatedAccount,
                            reportedBalanceMinor = reportedBal,
                            sourceSmsId = smsId,
                            recordedAtEpochMs = candidate.occurredAtEpochMs,
                            now = now,
                            batchCache = batchCache,
                        )
                        updatedBalance = true
                    }
                }

                val finalStatus = when {
                    createdIds.isEmpty() && duplicateCount > 0 -> SmsProcessingStatus.DUPLICATE
                    createdIds.isEmpty() && ignoredByAccountRuleCount > 0 -> SmsProcessingStatus.IGNORED
                    createdIds.isNotEmpty() -> SmsProcessingStatus.PARSED
                    else -> SmsProcessingStatus.PARTIAL
                }

                smsAuditRepository.insertProcessingHistory(
                    SmsProcessingHistoryRecord(
                        id = UUID.randomUUID().toString(),
                        smsMessageId = smsId,
                        processingRunId = processingRunId,
                        triggerSource = triggerSource,
                        parserRuleId = outcome.candidates.firstOrNull()?.parserRuleId,
                        parserVersion = SmsParsingEngine.PARSER_VERSION,
                        status = finalStatus,
                        extractedTxnCount = createdIds.size,
                        confidenceScore = if (createdIds.isNotEmpty()) minConfidence else 80,
                        processedAtEpochMs = now,
                    ),
                )

                SmsIngestionResult(
                    status = finalStatus,
                    createdTransactionIds = createdIds,
                    mergedTransactionIds = mergedIds,
                    pendingClarificationIds = pendingClarificationIds,
                    updatedBalanceSnapshot = updatedBalance,
                    duplicateSkipped = finalStatus == SmsProcessingStatus.DUPLICATE,
                )
            }
        }
    }

    private suspend fun applyCounterpartyLink(
        match: TransferSettlementMatch,
        newTxn: FinancialTransaction,
        now: Long,
    ) {
        when (match) {
            is TransferSettlementMatch.InternalTransferPaired -> {
                val other = match.counterpartyTransaction
                transactionRepository.upsert(
                    other.copy(
                        transactionType = TransactionType.INTERNAL_TRANSFER,
                        categoryId = TransactionClassificationEngine.CAT_INTERNAL_TRANSFER,
                        counterpartyAccountId = newTxn.accountId,
                        linkedTransactionId = newTxn.id,
                        isExcludedFromTotals = true,
                        updatedAtEpochMs = now,
                    ),
                )
                transactionRepository.linkTransactions(
                    primaryTransactionId = newTxn.id,
                    linkedTransactionId = other.id,
                    excludeFromTotals = true,
                    updatedAtEpochMs = now,
                )
            }

            is TransferSettlementMatch.CreditCardSettlement -> {
                val other = match.counterpartyTransaction ?: return
                transactionRepository.upsert(
                    other.copy(
                        transactionType = TransactionType.CREDIT_CARD_PAYMENT,
                        categoryId = TransactionClassificationEngine.CAT_CC_SETTLEMENT,
                        counterpartyAccountId = newTxn.accountId,
                        linkedTransactionId = newTxn.id,
                        isExcludedFromTotals = match.excludeFromTotals,
                        updatedAtEpochMs = now,
                    ),
                )
                transactionRepository.linkTransactions(
                    primaryTransactionId = newTxn.id,
                    linkedTransactionId = other.id,
                    excludeFromTotals = match.excludeFromTotals,
                    updatedAtEpochMs = now,
                )
            }

            is TransferSettlementMatch.LoanSettlement -> {
                val other = match.counterpartyTransaction ?: return
                transactionRepository.upsert(
                    other.copy(
                        transactionType = if (match.isDisbursement) {
                            TransactionType.LOAN_DISBURSEMENT
                        } else {
                            TransactionType.LOAN_REPAYMENT
                        },
                        counterpartyAccountId = newTxn.accountId,
                        linkedTransactionId = newTxn.id,
                        isExcludedFromTotals = true,
                        updatedAtEpochMs = now,
                    ),
                )
                transactionRepository.linkTransactions(
                    primaryTransactionId = newTxn.id,
                    linkedTransactionId = other.id,
                    excludeFromTotals = match.isDisbursement,
                    updatedAtEpochMs = now,
                )
            }

            is TransferSettlementMatch.RefundOrReversalLinked -> {
                transactionRepository.linkTransactions(
                    primaryTransactionId = newTxn.id,
                    linkedTransactionId = match.originalDebit.id,
                    excludeFromTotals = false,
                    updatedAtEpochMs = now,
                )
            }

            is TransferSettlementMatch.InternalTransferSingleLeg,
            TransferSettlementMatch.None,
            -> Unit
        }
    }

    private fun enrichMergedTransactionIfHelpful(
        merged: FinancialTransaction,
        candidate: ParsedTransactionCandidate,
        senderCode: String,
        enabledRules: List<com.cashflow.core.model.MerchantRule>,
        aliasesByKey: Map<String, com.cashflow.core.model.MerchantAlias>,
        merchantsById: Map<String, com.cashflow.core.model.Merchant>,
        contacts: List<LocalContactEntry>,
    ): FinancialTransaction {
        val matchedContact = merged.matchedContactName ?: if (merged.merchantId == null) {
            ContactMatcher.match(
                rawCounterpartyName = merged.counterpartyName ?: merged.rawMerchantText ?: candidate.counterpartyName,
                upiVpa = merged.recipientUpiVpa ?: candidate.upiVpa,
                contacts = contacts,
            )?.matchedDisplayName
        } else {
            null
        }
        val enrichedBase = merged.copy(
            matchedContactName = matchedContact,
            upiNarration = merged.upiNarration ?: candidate.upiNarration,
            counterpartyName = merged.counterpartyName ?: candidate.counterpartyName ?: matchedContact,
            recipientName = merged.recipientName ?: matchedContact,
        )
        if (enrichedBase.categoryId != null && enrichedBase.merchantId != null) return enrichedBase
        val reDecision = TransactionClassificationEngine.classify(
            candidate = candidate.copy(
                rawMerchantText = enrichedBase.rawMerchantText,
                upiVpa = enrichedBase.recipientUpiVpa,
                description = enrichedBase.description,
            ),
            senderCode = senderCode,
            enabledRulesOrdered = enabledRules,
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
        )
        return enrichedBase.copy(
            merchantId = enrichedBase.merchantId ?: reDecision.merchantId,
            recipientName = enrichedBase.recipientName ?: reDecision.merchantDisplayName ?: matchedContact,
            categoryId = enrichedBase.categoryId ?: reDecision.categoryId,
            confidenceScore = maxOf(enrichedBase.confidenceScore, reDecision.confidenceScore),
            confidenceLevel = if (reDecision.confidenceScore > enrichedBase.confidenceScore) {
                reDecision.confidenceLevel
            } else {
                enrichedBase.confidenceLevel
            },
        )
    }

    private suspend fun resolveAccountIdentity(
        institutionName: String?,
        canonicalInstitutionKey: String?,
        maskedSuffix: String?,
        accountType: AccountType,
        batchCache: BatchCatalogCache? = null,
    ): AccountResolutionResult {
        val accounts = batchCache?.accountsById?.values ?: accountRepository.getAll()
        val ignoredReferences = batchCache?.ignoredReferences ?: ignoredAccountReferenceRepository.getAll()
        return AccountIdentityResolver.resolve(
            institutionName = institutionName,
            canonicalInstitutionKey = canonicalInstitutionKey,
            maskedSuffix = maskedSuffix,
            accountTypeHint = accountType,
            accounts = accounts,
            ignoredReferences = ignoredReferences,
        )
    }

    private suspend fun getOrCreateUnassignedStagingAccount(
        currency: CurrencyCode,
        now: Long,
        batchCache: BatchCatalogCache? = null,
    ): Account {
        batchCache?.accountsById?.get(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)?.let { return it }
        accountRepository.getById(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)?.let { existing ->
            batchCache?.putAccount(existing)
            return existing
        }
        val created = AccountIdentityResolver.createUnassignedStagingAccount(
            currency = currency,
            nowEpochMs = now,
        )
        accountRepository.upsert(created)
        batchCache?.putAccount(created)
        return created
    }

    private suspend fun recordBalanceSnapshot(
        account: Account,
        reportedBalanceMinor: Long,
        sourceSmsId: String,
        recordedAtEpochMs: Long,
        now: Long,
        batchCache: BatchCatalogCache? = null,
    ) {
        balanceSnapshotRepository.insert(
            BalanceSnapshot(
                id = UUID.randomUUID().toString(),
                accountId = account.id,
                reportedBalanceMinor = reportedBalanceMinor,
                calculatedBalanceAtTimeMinor = account.calculatedBalanceMinor,
                source = BalanceSnapshotSource.SMS_REPORTED,
                sourceSmsId = sourceSmsId,
                recordedAtEpochMs = recordedAtEpochMs,
            ),
        )
        // Only update the account's latest reported balance if this snapshot is at least as recent
        val existingReportedAt = account.lastReportedBalanceAtEpochMs
        if (existingReportedAt == null || recordedAtEpochMs >= existingReportedAt) {
            accountRepository.updateReportedBalance(
                accountId = account.id,
                reportedBalanceMinor = reportedBalanceMinor,
                reportedAtEpochMs = recordedAtEpochMs,
                updatedAtEpochMs = now,
            )
            batchCache?.putAccount(
                account.copy(
                    lastReportedBalanceMinor = reportedBalanceMinor,
                    lastReportedBalanceAtEpochMs = recordedAtEpochMs,
                    updatedAtEpochMs = now,
                ),
            )
        }
    }
}
