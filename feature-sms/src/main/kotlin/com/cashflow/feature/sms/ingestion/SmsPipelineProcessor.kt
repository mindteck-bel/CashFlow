package com.cashflow.feature.sms.ingestion

import com.cashflow.core.model.Account
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.SmsRetentionState
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParseOutcome
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class SmsIngestionResult(
    val status: SmsProcessingStatus,
    val createdTransactionIds: List<String> = emptyList(),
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
}

/**
 * Default SMS ingestion pipeline: parses via [SmsParsingEngine], persists minimal redacted SMS audit
 * records (`SmsMessageRecord` + `SmsProcessingHistoryRecord`), updates `BalanceSnapshot` on balance
 * alerts or trailing balance clauses, and persists parsed transactions.
 */
@Singleton
class DefaultSmsPipelineProcessor @Inject constructor(
    private val parsingEngine: SmsParsingEngine,
    private val smsAuditRepository: SmsAuditRepository,
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val balanceSnapshotRepository: BalanceSnapshotRepository,
    private val wallClock: WallClock,
) : SmsPipelineProcessor {

    override suspend fun processSms(
        input: RawSmsInput,
        triggerSource: SmsProcessingTriggerSource,
        processingRunId: String,
    ): SmsIngestionResult {
        val now = wallClock.nowEpochMs()
        val outcome = parsingEngine.parse(input)

        // Layer 1 SMS delivery deduplication
        if (input.androidSmsId != null && smsAuditRepository.existsByAndroidSmsId(input.androidSmsId!!)) {
            return SmsIngestionResult(status = SmsProcessingStatus.DUPLICATE, duplicateSkipped = true)
        }
        val minuteBucket = input.receivedAtEpochMs / 60_000L
        val existingSms = smsAuditRepository.findByDeduplicationKey(
            senderAddress = outcome.senderInfo.normalizedCode.ifEmpty { input.senderAddress.trim() },
            bodySha256 = outcome.bodySha256,
            receivedMinuteBucket = minuteBucket,
        )
        if (existingSms != null) {
            return SmsIngestionResult(status = SmsProcessingStatus.DUPLICATE, duplicateSkipped = true)
        }

        val senderKey = outcome.senderInfo.normalizedCode.ifEmpty { input.senderAddress.trim() }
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
                        createdAtEpochMs = now,
                    ),
                )
                val account = resolveOrCreateAccount(
                    institutionName = outcome.senderInfo.bankName,
                    maskedSuffix = outcome.maskedAccountSuffix,
                    accountType = outcome.accountTypeHint,
                    currency = outcome.currency,
                    now = now,
                )
                recordBalanceSnapshot(
                    account = account,
                    reportedBalanceMinor = outcome.reportedBalanceMinor,
                    sourceSmsId = smsId,
                    recordedAtEpochMs = input.receivedAtEpochMs,
                    now = now,
                )
                smsAuditRepository.insertProcessingHistory(
                    SmsProcessingHistoryRecord(
                        id = UUID.randomUUID().toString(),
                        smsMessageId = smsId,
                        processingRunId = processingRunId,
                        triggerSource = triggerSource,
                        parserRuleId = "IN_BALANCE_ALERT_V1",
                        parserVersion = SmsParsingEngine.PARSER_VERSION,
                        status = SmsProcessingStatus.PARSED,
                        extractedTxnCount = 0,
                        confidenceScore = 90,
                        processedAtEpochMs = now,
                    ),
                )
                SmsIngestionResult(status = SmsProcessingStatus.PARSED, updatedBalanceSnapshot = true)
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
                        createdAtEpochMs = now,
                    ),
                )

                val createdIds = mutableListOf<String>()
                var updatedBalance = false
                for (candidate in outcome.candidates) {
                    val account = resolveOrCreateAccount(
                        institutionName = candidate.bankName ?: outcome.senderInfo.bankName,
                        maskedSuffix = candidate.maskedAccountSuffix ?: outcome.maskedAccountSuffix,
                        accountType = candidate.accountTypeHint,
                        currency = candidate.currency,
                        now = now,
                    )
                    val txnId = persistCandidate(candidate, account, smsId, now)
                    createdIds += txnId
                    val reportedBal = candidate.availableBalanceMinor ?: outcome.reportedBalanceMinor
                    if (reportedBal != null && !updatedBalance) {
                        recordBalanceSnapshot(
                            account = account,
                            reportedBalanceMinor = reportedBal,
                            sourceSmsId = smsId,
                            recordedAtEpochMs = candidate.occurredAtEpochMs,
                            now = now,
                        )
                        updatedBalance = true
                    }
                }

                smsAuditRepository.insertProcessingHistory(
                    SmsProcessingHistoryRecord(
                        id = UUID.randomUUID().toString(),
                        smsMessageId = smsId,
                        processingRunId = processingRunId,
                        triggerSource = triggerSource,
                        parserRuleId = outcome.candidates.firstOrNull()?.parserRuleId,
                        parserVersion = SmsParsingEngine.PARSER_VERSION,
                        status = SmsProcessingStatus.PARSED,
                        extractedTxnCount = createdIds.size,
                        confidenceScore = if (outcome.candidates.any { it.isGenericFallback }) 55 else 80,
                        processedAtEpochMs = now,
                    ),
                )
                SmsIngestionResult(
                    status = SmsProcessingStatus.PARSED,
                    createdTransactionIds = createdIds,
                    updatedBalanceSnapshot = updatedBalance,
                )
            }
        }
    }

    private suspend fun resolveOrCreateAccount(
        institutionName: String?,
        maskedSuffix: String?,
        accountType: com.cashflow.core.model.AccountType,
        currency: com.cashflow.core.money.CurrencyCode,
        now: Long,
    ): Account {
        val normalizedInstitution = institutionName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Bank"
        val normalizedMask = maskedSuffix?.trim()?.take(4)?.takeIf { it.isNotEmpty() }

        if (normalizedMask != null) {
            val exact = accountRepository.findByInstitutionAndMask(
                institutionName = normalizedInstitution,
                maskedNumber = normalizedMask,
                accountType = accountType,
            )
            if (exact != null) return exact
        }

        val fallbackMask = normalizedMask ?: "0000"
        val fallbackExisting = accountRepository.findByInstitutionAndMask(
            institutionName = normalizedInstitution,
            maskedNumber = fallbackMask,
            accountType = accountType,
        )
        if (fallbackExisting != null) return fallbackExisting

        val displayName = if (normalizedMask != null) {
            "$normalizedInstitution ••••$normalizedMask"
        } else {
            "$normalizedInstitution ${accountType.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }}"
        }
        val created = Account(
            id = "acc_${UUID.randomUUID().toString().take(12)}",
            name = displayName,
            accountType = accountType,
            institutionName = normalizedInstitution,
            maskedNumber = fallbackMask,
            currency = currency,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        accountRepository.upsert(created)
        return created
    }

    private suspend fun persistCandidate(
        candidate: ParsedTransactionCandidate,
        account: Account,
        smsId: String,
        now: Long,
    ): String {
        val txnId = UUID.randomUUID().toString()
        val confidenceScore = if (candidate.isGenericFallback) 55 else 75
        val confidenceLevel = if (confidenceScore >= 80) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM
        val fingerprint = com.cashflow.core.sms.SmsAmountAndDateExtractor.sha256Hex(
            "${account.id}|${candidate.amountMinor}|${candidate.direction}|${candidate.localDate}|${candidate.referenceNumber ?: smsId}",
        )
        transactionRepository.upsert(
            FinancialTransaction(
                id = txnId,
                amountMinor = candidate.amountMinor,
                currency = candidate.currency,
                transactionType = candidate.transactionType,
                direction = candidate.direction,
                occurredAtEpochMs = candidate.occurredAtEpochMs,
                localDate = candidate.localDate,
                accountId = account.id,
                rawMerchantText = candidate.rawMerchantText,
                recipientUpiVpa = candidate.upiVpa,
                description = candidate.description,
                referenceNumber = candidate.referenceNumber,
                sourceSmsId = smsId,
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = confidenceLevel,
                confidenceScore = confidenceScore,
                verificationStatus = if (confidenceLevel == ConfidenceLevel.HIGH) {
                    VerificationStatus.AUTO_CATEGORIZED
                } else {
                    VerificationStatus.PENDING_CLARIFICATION
                },
                dedupFingerprint = fingerprint,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        return txnId
    }

    private suspend fun recordBalanceSnapshot(
        account: Account,
        reportedBalanceMinor: Long,
        sourceSmsId: String,
        recordedAtEpochMs: Long,
        now: Long,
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
        accountRepository.updateReportedBalance(
            accountId = account.id,
            reportedBalanceMinor = reportedBalanceMinor,
            reportedAtEpochMs = recordedAtEpochMs,
            updatedAtEpochMs = now,
        )
    }
}
