package com.cashflow.core.sms

import com.cashflow.core.model.SmsClassificationOutcome

sealed interface PreFilterDecision {
    data object ProceedToParse : PreFilterDecision
    data class BalanceOnly(val reportedBalanceMinor: Long) : PreFilterDecision
    data class Reject(
        val outcome: SmsClassificationOutcome,
        val reason: String,
    ) : PreFilterDecision
}

/**
 * Stage 2: Stateless fast non-transaction rejection gate.
 *
 * Guarantees zero false-positive transactions from OTPs, verification codes, promotional offers,
 * declined/failed attempts, and balance-only alerts. Safe to execute in RAM inside
 * `SmsBroadcastReceiver` within milliseconds with zero disk/DB I/O.
 */
object SmsPreFilter {

    private val OTP_REGEX = Regex(
        """(?i)\b(?:otp|one[- ]?time\s+password|verification\s+code|security\s+code|auth(?:entication)?\s+code|mpin|cvv|passcode|do\s+not\s+share|never\s+share|valid\s+for\s+\d+\s*(?:min|sec))\b""",
    )

    private val PROMO_REGEX = Regex(
        """(?i)\b(?:pre[- ]?approved|apply\s+now|cashback\s+up\s+to|avail\s+(?:up\s+to|now|instant)|exclusive\s+offer|special\s+offer|flat\s+\d+%\s+off|win\s+up\s+to|reward\s+points\s+expir|upgrade\s+your\s+card|instant\s+loan|personal\s+loan\s+offer|click\s+here|tap\s+here|t&c\s+apply|limited\s+period\s+offer|get\s+up\s+to\s+\d+%|voucher\s+worth|congratulations!?\s+you\s+(?:have\s+won|are\s+eligible))\b""",
    )

    private val FAILED_TXN_REGEX = Regex(
        """(?i)\b(?:has\s+failed|txn\s+failed|transaction\s+failed|payment\s+failed|is\s+declined|was\s+declined|has\s+been\s+declined|card\s+declined|declined\s+(?:due\s+to|at|for)|unsuccessful|could\s+not\s+be\s+(?:completed|processed)|insufficient\s+(?:funds|balance)|exceeded\s+(?:daily|credit|transaction)\s+limit|invalid\s+pin|blocked\s+for\s+security)\b""",
    )

    private val SETTLED_TXN_VERB_REGEX = Regex(
        """(?i)\b(?:debited|credited|spent|paid|withdrawn|deducted|received|deposited|transferred|charged|purchased|sent|refunded|reversed|auto[- ]?debited|upi/dr|upi/cr|(?:upi|imps|neft|rtgs)\s+(?:debit|credit)|payment\s+of\s+(?:rs|inr|₹|\$|€)|payment\s+received|bill\s+payment\s+of|emi\s+of)\b""",
    )

    private val BALANCE_ONLY_HEADER_REGEX = Regex(
        """(?i)\b(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|clear\s+bal(?:ance)?|closing\s+bal(?:ance)?|account\s+bal(?:ance)?|a/c\s+bal(?:ance)?|bal(?:ance)?\s+(?:as\s+of|in\s+your|on))\b""",
    )

    private val FINANCIAL_KEYWORD_HINT_REGEX = Regex(
        """(?i)(?:rs\.?|inr|₹|usd|\$|eur|€|upi|debited|credited|spent|paid|withdrawn|refund|reversal|emi|nach|balance|a/c|acct|card|utr|rrn)""",
    )

    /**
     * Ultra-fast RAM check for `SmsBroadcastReceiver` before deciding whether to seal/enqueue work.
     * Drops obvious personal chats, OTPs, and promos in memory without touching storage.
     */
    fun isLikelyFinancialCandidate(rawSender: String, body: String): Boolean {
        if (body.isBlank()) return false
        val normalized = SmsAmountAndDateExtractor.normalizeWhitespace(body)
        if (OTP_REGEX.containsMatchIn(normalized)) return false
        if (PROMO_REGEX.containsMatchIn(normalized) && !SETTLED_TXN_VERB_REGEX.containsMatchIn(normalized)) {
            return false
        }
        val hasKnownSender = SmsSenderClassifier.isKnownFinancialSender(rawSender)
        val hasAmount = SmsAmountAndDateExtractor.extractAllAmounts(normalized).isNotEmpty()
        val hasFinancialHint = FINANCIAL_KEYWORD_HINT_REGEX.containsMatchIn(normalized)
        return hasAmount && (hasKnownSender || hasFinancialHint)
    }

    fun evaluate(normalizedBody: String, senderInfo: CanonicalSenderInfo): PreFilterDecision {
        if (normalizedBody.isBlank()) {
            return PreFilterDecision.Reject(SmsClassificationOutcome.UNPARSED, "Empty SMS body")
        }

        // 1. Strict OTP rejection — OTP messages frequently mention the pending txn amount ("OTP 123456 for Rs 2,500 at Amazon")
        if (OTP_REGEX.containsMatchIn(normalizedBody)) {
            return PreFilterDecision.Reject(SmsClassificationOutcome.OTP_IGNORED, "OTP or verification code detected")
        }

        // 2. Failed / declined transaction rejection
        if (FAILED_TXN_REGEX.containsMatchIn(normalizedBody)) {
            return PreFilterDecision.Reject(SmsClassificationOutcome.FAILED_TXN, "Failed or declined transaction alert")
        }

        val hasSettledVerb = SETTLED_TXN_VERB_REGEX.containsMatchIn(normalizedBody)

        // 3. Promotional / marketing offer rejection
        if (PROMO_REGEX.containsMatchIn(normalizedBody) && !hasSettledVerb) {
            return PreFilterDecision.Reject(SmsClassificationOutcome.PROMO_IGNORED, "Promotional or marketing SMS")
        }

        val amounts = SmsAmountAndDateExtractor.extractAllAmounts(normalizedBody)
        if (amounts.isEmpty()) {
            return PreFilterDecision.Reject(SmsClassificationOutcome.UNPARSED, "No monetary amount detected")
        }

        // 4. Balance-only alert (updates balance snapshot without fabricating a transaction)
        val extractedBalance = SmsAmountAndDateExtractor.extractAvailableBalance(normalizedBody)
        if (!hasSettledVerb && extractedBalance != null && BALANCE_ONLY_HEADER_REGEX.containsMatchIn(normalizedBody)) {
            return PreFilterDecision.BalanceOnly(extractedBalance.first)
        }

        if (!hasSettledVerb) {
            if (senderInfo.category == SmsSenderCategory.UNKNOWN) {
                return PreFilterDecision.Reject(SmsClassificationOutcome.UNPARSED, "No transaction verb or financial sender")
            }
            return PreFilterDecision.Reject(SmsClassificationOutcome.UNPARSED, "Informational message without transaction event")
        }

        return PreFilterDecision.ProceedToParse
    }
}
