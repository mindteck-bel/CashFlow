package com.cashflow.core.sms

import com.cashflow.core.model.SmsClassificationOutcome
import java.time.ZoneId

/**
 * Pure-Kotlin deterministic SMS Parsing Engine (Stages 1–5 of CashFlow's 8-stage pipeline).
 *
 * Stages:
 * 1. Normalize whitespace & classify DLT sender code (`SmsSenderClassifier`).
 * 2. Reject OTPs, promotional messages, failed/declined alerts, and route balance-only alerts (`SmsPreFilter`).
 * 3. Split consolidated multi-transaction SMS into independent segments (`SmsMultiTransactionSplitter`).
 * 4. Evaluate modular, prioritized bank/UPI/card/wallet/EMI/refund rule packs (`SmsParserRuleRegistry`).
 * 5. Extract decimal-safe `Long` minor units, dates, account masks, UPI VPAs, UTR/RRN refs,
 *    available balance, SHA-256 hash, and minimal redacted snippet (`<= 160` chars).
 *
 * Zero network dependencies, zero external AI, 100% deterministic.
 */
class SmsParsingEngine(
    private val rules: List<SmsParserRule> = SmsParserRuleRegistry.defaultRules,
    private val zoneId: ZoneId = ZoneId.of("Asia/Kolkata"),
) {
    companion object {
        const val PARSER_VERSION: Int = 1
    }

    fun parse(input: RawSmsInput): SmsParseOutcome {
        val normalizedBody = SmsAmountAndDateExtractor.normalizeWhitespace(input.body)
        val bodySha256 = SmsAmountAndDateExtractor.sha256Hex("${input.senderAddress.trim().uppercase()}|$normalizedBody")
        val senderInfo = SmsSenderClassifier.classify(input.senderAddress, normalizedBody)

        when (val decision = SmsPreFilter.evaluate(normalizedBody, senderInfo)) {
            is PreFilterDecision.Reject -> {
                return SmsParseOutcome.RejectedNonTransaction(
                    senderInfo = senderInfo,
                    bodySha256 = bodySha256,
                    classificationOutcome = decision.outcome,
                    reason = decision.reason,
                )
            }

            is PreFilterDecision.BalanceOnly -> {
                val balPair = SmsAmountAndDateExtractor.extractAvailableBalance(normalizedBody)
                val currency = balPair?.second ?: com.cashflow.core.money.CurrencyCode.INR
                return SmsParseOutcome.BalanceAlertOnly(
                    senderInfo = senderInfo,
                    bodySha256 = bodySha256,
                    maskedAccountSuffix = SmsAmountAndDateExtractor.extractMaskedAccountSuffix(normalizedBody),
                    redactedSnippet = SmsAmountAndDateExtractor.buildRedactedSnippet(normalizedBody),
                    reportedBalanceMinor = decision.reportedBalanceMinor,
                    currency = currency,
                    accountTypeHint = SmsRuleExtractors.detectAccountType(normalizedBody, senderInfo),
                )
            }

            PreFilterDecision.ProceedToParse -> Unit
        }

        val inheritedMask = SmsAmountAndDateExtractor.extractMaskedAccountSuffix(normalizedBody)
        val overallBalance = SmsAmountAndDateExtractor.extractAvailableBalance(normalizedBody)
        val segments = SmsMultiTransactionSplitter.splitSegments(normalizedBody)

        val candidates = mutableListOf<ParsedTransactionCandidate>()
        for (segment in segments) {
            val ctx = SmsSegmentContext(
                segmentText = segment,
                fullNormalizedBody = normalizedBody,
                senderInfo = senderInfo,
                receivedAtEpochMs = input.receivedAtEpochMs,
                inheritedAccountSuffix = inheritedMask,
                inheritedAvailableBalanceMinor = if (segments.size == 1) overallBalance?.first else null,
                zoneId = zoneId,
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
            )
        }

        val redactedSnippet = SmsAmountAndDateExtractor.buildRedactedSnippet(normalizedBody)
        return SmsParseOutcome.ParsedTransactions(
            senderInfo = senderInfo,
            bodySha256 = bodySha256,
            maskedAccountSuffix = inheritedMask ?: candidates.first().maskedAccountSuffix,
            redactedSnippet = redactedSnippet,
            candidates = candidates,
            reportedBalanceMinor = overallBalance?.first ?: candidates.lastNotNullOfOrNull { it.availableBalanceMinor },
            reportedBalanceCurrency = overallBalance?.second ?: candidates.first().currency,
            reportedAccountTypeHint = candidates.first().accountTypeHint,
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
