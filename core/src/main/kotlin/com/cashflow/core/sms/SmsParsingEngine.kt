package com.cashflow.core.sms

import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.SmsClassificationOutcome
import java.time.ZoneId

/**
 * Pure-Kotlin deterministic financial message parsing engine (Stages 1–5 of CashFlow's pipeline).
 *
 * Shared by BOTH live notification capture and historical `READ_SMS` inbox import:
 * 1. Normalize whitespace & classify TRAI DLT sender header + category tag (`SmsSenderClassifier`).
 * 2. Classify message with strict rejection precedence (`FinancialMessageClassifier`).
 * 3. Split consolidated multi-transaction messages into independent segments (`SmsMultiTransactionSplitter`).
 * 4. Evaluate modular prioritized Indian banking/UPI/card/wallet/loan/EMI/refund rule packs (`SmsParserRuleRegistry`).
 * 5. Extract decimal-safe `Long` minor units, disambiguated balance vs credit limit, subject vs
 *    beneficiary account masks, UPI narration, principal/interest split, SHA-256 hash, and redacted snippet.
 *
 * Zero network dependencies, zero external AI, 100% deterministic.
 */
class SmsParsingEngine(
    private val rules: List<SmsParserRule> = SmsParserRuleRegistry.defaultRules,
    private val zoneId: ZoneId = ZoneId.of("Asia/Kolkata"),
) {
    companion object {
        const val PARSER_VERSION: Int = 2
    }

    fun parse(input: RawSmsInput): SmsParseOutcome {
        val normalizedBody = SmsAmountAndDateExtractor.normalizeWhitespace(input.body)
        val bodySha256 = SmsAmountAndDateExtractor.sha256Hex("${input.senderAddress.trim().uppercase()}|$normalizedBody")
        val senderInfo = SmsSenderClassifier.classify(input.senderAddress, normalizedBody)

        val classification = FinancialMessageClassifier.classifyNormalized(normalizedBody, senderInfo)
        when {
            !classification.shouldCreateTransaction && classification.shouldUpdateBalance &&
                classification.balanceAlertMinor != null -> {
                return SmsParseOutcome.BalanceAlertOnly(
                    senderInfo = senderInfo,
                    bodySha256 = bodySha256,
                    maskedAccountSuffix = SmsAmountAndDateExtractor.extractMaskedAccountSuffix(normalizedBody),
                    redactedSnippet = SmsAmountAndDateExtractor.buildRedactedSnippet(normalizedBody),
                    reportedBalanceMinor = classification.balanceAlertMinor,
                    currency = classification.balanceAlertCurrency,
                    accountTypeHint = FinancialMessageExtractor.detectAccountType(
                        text = normalizedBody,
                        senderInfo = senderInfo,
                        messageCategory = classification.category,
                    ),
                    messageCategory = classification.category,
                    isCreditLimitAlert = classification.isCreditLimitAlert,
                )
            }

            !classification.shouldCreateTransaction -> {
                return SmsParseOutcome.RejectedNonTransaction(
                    senderInfo = senderInfo,
                    bodySha256 = bodySha256,
                    classificationOutcome = classification.smsOutcome,
                    reason = classification.reason,
                    messageCategory = classification.category,
                )
            }
        }

        val overallDirection = FinancialMessageExtractor.detectDirection(normalizedBody, classification.category)
        val overallMasks = SmsAmountAndDateExtractor.extractAccountMasks(normalizedBody, overallDirection)
        val overallAmounts = SmsAmountAndDateExtractor.extractStructuredAmounts(normalizedBody)
        val segments = SmsMultiTransactionSplitter.splitSegments(normalizedBody)

        val candidates = mutableListOf<ParsedTransactionCandidate>()
        for (segment in segments) {
            val segmentCategory = if (segments.size > 1) {
                FinancialMessageClassifier.classifyNormalized(segment, senderInfo).category
                    .takeIf { it != FinancialMessageCategory.NON_FINANCIAL_INFO }
                    ?: classification.category
            } else {
                classification.category
            }
            val ctx = SmsSegmentContext(
                segmentText = segment,
                fullNormalizedBody = normalizedBody,
                senderInfo = senderInfo,
                receivedAtEpochMs = input.receivedAtEpochMs,
                inheritedAccountSuffix = overallMasks.subjectMask,
                inheritedAvailableBalanceMinor = if (segments.size == 1) overallAmounts.availableBalance?.first else null,
                zoneId = zoneId,
                messageCategory = segmentCategory,
                inheritedAvailableCreditLimitMinor = if (segments.size == 1) overallAmounts.availableCreditLimit?.first else null,
            )
            val parsed = parseSegment(ctx)
            if (parsed != null) {
                candidates += parsed
            }
        }

        if (candidates.isEmpty()) {
            return SmsParseOutcome.RejectedNonTransaction(
                senderInfo = senderInfo,
                bodySha256 = bodySha256,
                classificationOutcome = SmsClassificationOutcome.UNPARSED,
                reason = "Could not extract valid transaction amount and direction",
                messageCategory = FinancialMessageCategory.NON_FINANCIAL_INFO,
            )
        }

        val redactedSnippet = SmsAmountAndDateExtractor.buildRedactedSnippet(normalizedBody)
        return SmsParseOutcome.ParsedTransactions(
            senderInfo = senderInfo,
            bodySha256 = bodySha256,
            maskedAccountSuffix = overallMasks.subjectMask ?: candidates.first().maskedAccountSuffix,
            redactedSnippet = redactedSnippet,
            candidates = candidates,
            reportedBalanceMinor = overallAmounts.availableBalance?.first
                ?: candidates.lastNotNullOfOrNull { it.availableBalanceMinor },
            reportedBalanceCurrency = overallAmounts.availableBalance?.second ?: candidates.first().currency,
            reportedAccountTypeHint = candidates.first().accountTypeHint,
            messageCategory = classification.category,
            reportedAvailableCreditLimitMinor = overallAmounts.availableCreditLimit?.first
                ?: candidates.lastNotNullOfOrNull { it.availableCreditLimitMinor },
        )
    }

    private fun parseSegment(context: SmsSegmentContext): ParsedTransactionCandidate? {
        for (rule in rules) {
            if (rule.matches(context)) {
                val parsed = rule.parse(context)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private inline fun <T, R : Any> List<T>.lastNotNullOfOrNull(transform: (T) -> R?): R? {
        for (i in lastIndex downTo 0) {
            val v = transform(this[i])
            if (v != null) return v
        }
        return null
    }
}
