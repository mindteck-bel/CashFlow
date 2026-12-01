package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import java.time.ZoneId

data class SmsSegmentContext(
    val segmentText: String,
    val fullNormalizedBody: String,
    val senderInfo: CanonicalSenderInfo,
    val receivedAtEpochMs: Long,
    val inheritedAccountSuffix: String?,
    val inheritedAvailableBalanceMinor: Long?,
    val zoneId: ZoneId,
)

interface SmsParserRule {
    val ruleId: String
    val priority: Int
    fun matches(context: SmsSegmentContext): Boolean
    fun parse(context: SmsSegmentContext): ParsedTransactionCandidate?
}

/**
 * Shared structured extraction utilities used across modular SMS parser rule packs.
 */
internal object SmsRuleExtractors {

    private val CREDIT_VERB_REGEX = Regex(
        """(?i)\b(?:credited|received|deposited|refunded|reversed|reversal|cashback\s+credited|payment\s+received|money\s+received|upi/cr|(?:upi|imps|neft|rtgs)\s+credit)\b""",
    )

    private val DEBIT_VERB_REGEX = Regex(
        """(?i)\b(?:debited|spent|paid|withdrawn|deducted|charged|purchased|sent|transferred|auto[- ]?debited|auto[- ]?paid|upi/dr|(?:upi|imps|neft|rtgs)\s+debit|emi\s+of|bill\s+payment|payment\s+of\s+(?:rs\.?|inr|₹|\$|€))\b""",
    )

    private val REFUND_REGEX = Regex("""(?i)\b(?:refund(?:ed)?|chargeback|returned)\b""")
    private val REVERSAL_REGEX = Regex("""(?i)\b(?:revers(?:al|ed)|auto[- ]?revers(?:al|ed))\b""")
    private val EMI_REGEX = Regex("""(?i)\b(?:emi|nach|ecs\s+debit|loan\s+(?:emi|repayment|installment)|auto[- ]?debit\s+for\s+loan)\b""")
    private val SUBSCRIPTION_REGEX = Regex("""(?i)\b(?:standing\s+instruction|si\s+debit|auto[- ]?pay|autopay|e-?mandate|subscription|recurring\s+payment|netflix|spotify|youtube\s+premium|amazon\s+prime|hotstar|apple\s+services)\b""")
    private val SALARY_REGEX = Regex("""(?i)\b(?:salary|payroll|sal\s+cr|monthly\s+sal|neft.*salary)\b""")
    private val INVESTMENT_REGEX = Regex("""(?i)\b(?:sip|mutual\s+fund|zerodha|groww|upstox|kuvera|coin\s+by\s+zerodha|ppf|nps|iccl|bse\s+star)\b""")
    private val CREDIT_CARD_SETTLEMENT_REGEX = Regex(
        """(?i)\b(?:credit\s+card\s+(?:bill\s+)?payment|card\s+bill\s+payment|towards\s+.*credit\s+card|cc\s+bill|cred\s+club|payment\s+(?:received\s+)?(?:on|towards)\s+(?:your\s+)?(?:credit\s+)?card)\b""",
    )
    private val SELF_TRANSFER_REGEX = Regex("""(?i)\b(?:self\s+transfer|own\s+a/c|own\s+account|linked\s+a/c|linked\s+account|to\s+self)\b""")
    private val ATM_CASH_REGEX = Regex("""(?i)\b(?:atm\s+(?:wdl|withdrawal|cash)|cash\s+withdrawn|withdrawn\s+at\s+atm)\b""")

    private val CREDIT_CARD_INDICATOR_REGEX = Regex("""(?i)\b(?:credit\s+card|cc\s+xx|card\s+ending|amex|sbi\s+card|hdfc\s+bank\s+card|icici\s+bank\s+card|axis\s+bank\s+card)\b""")
    private val DEBIT_CARD_INDICATOR_REGEX = Regex("""(?i)\b(?:debit\s+card|dc\s+xx|pos\s+txn)\b""")
    private val UPI_INDICATOR_REGEX = Regex("""(?i)\b(?:upi|vpa|@ok|@ybl|@ibl|@axl|@paytm|@upi|@hdfcbank|@icici|@sbi|phonepe|google\s*pay|gpay)\b""")
    private val WALLET_INDICATOR_REGEX = Regex("""(?i)\b(?:paytm\s+wallet|amazon\s+pay\s+balance|phonepe\s+wallet|mobikwik\s+wallet|wallet\s+bal)\b""")
    private val BANK_RAIL_REGEX = Regex("""(?i)\b(?:neft|imps|rtgs|a/c|acct|account)\b""")

    private val MERCHANT_PATTERNS = listOf(
        // NPCI UPI slash format: UPI/DR/123456789012/SWIGGY/UTIB or Info: UPI/P2M/123456/ZOMATO
        Regex("""(?i)UPI/(?:DR|CR|P2M|P2A)/\d{6,20}/([A-Za-z0-9 &*'_-]{2,45}?)(?=/|\.|,|;|\s+(?:on|via|ref|utr|rrn|avl|bal)\b|$)"""),
        // "to VPA swiggy@axisbank (SWIGGY)" or "to VPA rahul@okicici"
        Regex("""(?i)\b(?:to|from)\s+VPA\s+[a-zA-Z0-9._-]+@[a-zA-Z0-9.-]+\s*\(([^)]{2,45})\)"""),
        // "Info: SWIGGY BANGALORE" / "Merchant: ZOMATO" / "Payee: UBER"
        Regex("""(?i)\b(?:merchant|payee|beneficiary|info)\s*[:;-]\s*([A-Za-z0-9 .&*'/@_-]{2,48}?)(?=\s*(?:\.|,|;|\b(?:on|via|ref|utr|rrn|avl|bal|not\s+you|call|if)\b|$))"""),
        // "at SWIGGY on 01-Dec" / "Paid Rs. 250 at Uber from HDFC Bank"
        Regex("""(?i)\bat\s+([A-Za-z0-9 .&*'_-]{2,45}?)(?=\s*(?:\.|,|;|\b(?:on|for|via|from|ref|utr|rrn|avl|bal|using|through|successful|succeeded|completed|confirmed|not\s+you|if\s+not|call)\b|$))"""),
        // "paid to ZOMATO" / "Payment of ₹1,200 to Zomato successful" / "sent to RAHUL SHARMA" / "towards NETFLIX"
        Regex("""(?i)\b(?:paid\s+to|trf\s+to|transferred\s+to|sent\s+to|debited\s+(?:for|towards)|towards|to)\s+([A-Za-z0-9 .&*'@_-]{2,45}?)(?=\s*(?:\.|,|;|\b(?:on|via|ref|utr|rrn|avl|bal|using|through|from|a/c|acct|account|upi\s+ref|successful|succeeded|completed|confirmed|not\s+you|if\s+not|call)\b|$))"""),
        // Credit source: "received from ACME CORP" / "credited by EMPLOYER"
        Regex("""(?i)\b(?:received\s+from|credited\s+by|refund\s+from|from)\s+([A-Za-z0-9 .&*'@_-]{2,45}?)(?=\s*(?:\.|,|;|\b(?:on|via|to|in|into|ref|utr|rrn|avl|bal|a/c|acct|account|successful|succeeded|completed)\b|$))"""),
        // Push notification title prefix: "Swiggy: You paid ₹450" / "Zomato: Payment of ₹320 successful"
        Regex("""(?i)^([A-Za-z0-9 .&*'_-]{2,40}?)\s*:\s*(?:you\s+)?(?:paid|sent|received|refunded|debited|credited|payment\s+of)\b"""),
    )

    private val MERCHANT_NOISE_PREFIX_REGEX = Regex("""(?i)^(?:vpa\s+|upi[-/]|imps[-/]|neft[-/]|pos\s+|ecom\s+)""")
    private val GENERIC_NON_MERCHANT_TOKENS = setOf(
        "your", "your account", "your a/c", "a/c", "acct", "account", "card", "credit card",
        "debit card", "bank", "upi", "vpa", "the", "this", "an", "a", "you", "us",
    )

    // Personal P2P VPA handle hints (common consumer UPI handles)
    private val PERSONAL_VPA_HANDLES = setOf(
        "okicici", "okhdfcbank", "oksbi", "okaxis", "ybl", "ibl", "axl", "upi", "apl", "paytm", "pthdfc", "ptsbi",
    )

    fun detectDirection(text: String): TransactionDirection? {
        val creditMatch = CREDIT_VERB_REGEX.find(text)
        val debitMatch = DEBIT_VERB_REGEX.find(text)
        return when {
            creditMatch != null && debitMatch == null -> TransactionDirection.CREDIT
            debitMatch != null && creditMatch == null -> TransactionDirection.DEBIT
            creditMatch != null && debitMatch != null -> {
                // Refund/reversal explicitly referencing an earlier debit is still a CREDIT
                if (REFUND_REGEX.containsMatchIn(text) || REVERSAL_REGEX.containsMatchIn(text)) {
                    TransactionDirection.CREDIT
                } else if (creditMatch.range.first < debitMatch.range.first) {
                    TransactionDirection.CREDIT
                } else {
                    TransactionDirection.DEBIT
                }
            }
            else -> null
        }
    }

    fun detectAccountType(text: String, senderInfo: CanonicalSenderInfo): AccountType = when {
        WALLET_INDICATOR_REGEX.containsMatchIn(text) -> AccountType.WALLET
        CREDIT_CARD_INDICATOR_REGEX.containsMatchIn(text) && !DEBIT_CARD_INDICATOR_REGEX.containsMatchIn(text) ->
            AccountType.CREDIT_CARD
        senderInfo.category == SmsSenderCategory.CREDIT_CARD -> AccountType.CREDIT_CARD
        senderInfo.category == SmsSenderCategory.WALLET -> AccountType.WALLET
        else -> senderInfo.defaultAccountType
    }

    fun extractMerchantText(text: String, upiVpa: String?): String? {
        for (regex in MERCHANT_PATTERNS) {
            val match = regex.find(text) ?: continue
            val raw = match.groupValues[1]
                .replace(MERCHANT_NOISE_PREFIX_REGEX, "")
                .trim(' ', '-', '/', ':', '.', ',', ';', '*')
            if (raw.length < 2) continue
            if (raw.lowercase() in GENERIC_NON_MERCHANT_TOKENS) continue
            if (raw.all { it.isDigit() || it == 'x' || it == 'X' || it == '*' }) continue
            return raw.take(60)
        }
        // Fallback: derive readable name from VPA local part if present
        if (!upiVpa.isNullOrBlank()) {
            val localPart = upiVpa.substringBefore('@')
                .replace('.', ' ')
                .replace('_', ' ')
                .trim()
            if (localPart.length >= 2 && !localPart.all { it.isDigit() }) {
                return localPart.take(60)
            }
        }
        return null
    }

    fun collectSignalFlags(
        text: String,
        senderInfo: CanonicalSenderInfo,
        upiVpa: String?,
        direction: TransactionDirection,
    ): Set<SmsSignalFlag> {
        val flags = mutableSetOf<SmsSignalFlag>()
        if (UPI_INDICATOR_REGEX.containsMatchIn(text) || upiVpa != null || senderInfo.category == SmsSenderCategory.UPI_APP) {
            flags += SmsSignalFlag.UPI
        }
        if (CREDIT_CARD_INDICATOR_REGEX.containsMatchIn(text) || senderInfo.category == SmsSenderCategory.CREDIT_CARD) {
            flags += SmsSignalFlag.CREDIT_CARD
        }
        if (DEBIT_CARD_INDICATOR_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.DEBIT_CARD
        }
        if (BANK_RAIL_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.BANK_TRANSFER
        }
        if (WALLET_INDICATOR_REGEX.containsMatchIn(text) || senderInfo.category == SmsSenderCategory.WALLET) {
            flags += SmsSignalFlag.WALLET
        }
        if (ATM_CASH_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.ATM_CASH
        }
        if (EMI_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.EMI_MANDATE
        }
        if (SUBSCRIPTION_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.SUBSCRIPTION_HINT
        }
        if (REFUND_REGEX.containsMatchIn(text) || REVERSAL_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.REFUND_REVERSAL
        }
        if (direction == TransactionDirection.CREDIT && SALARY_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.SALARY_HINT
        }
        if (CREDIT_CARD_SETTLEMENT_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT
        }
        if (SELF_TRANSFER_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.SELF_TRANSFER_HINT
        }
        if (upiVpa != null) {
            val handle = upiVpa.substringAfter('@', "")
            val user = upiVpa.substringBefore('@')
            val looksPersonal = handle in PERSONAL_VPA_HANDLES &&
                (user.all { it.isDigit() } || user.contains('.') || Regex("^[a-z]+[0-9]{2,4}$").matches(user))
            if (looksPersonal) {
                flags += SmsSignalFlag.PERSONAL_P2P_HINT
            }
        }
        return flags
    }

    fun inferTransactionType(
        text: String,
        direction: TransactionDirection,
        flags: Set<SmsSignalFlag>,
    ): TransactionType = when {
        REVERSAL_REGEX.containsMatchIn(text) -> TransactionType.REVERSAL
        REFUND_REGEX.containsMatchIn(text) -> TransactionType.REFUND
        SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT in flags -> TransactionType.CREDIT_CARD_PAYMENT
        SmsSignalFlag.SELF_TRANSFER_HINT in flags -> TransactionType.INTERNAL_TRANSFER
        SmsSignalFlag.EMI_MANDATE in flags && direction == TransactionDirection.DEBIT -> TransactionType.EMI
        INVESTMENT_REGEX.containsMatchIn(text) && direction == TransactionDirection.DEBIT -> TransactionType.INVESTMENT
        direction == TransactionDirection.CREDIT -> TransactionType.INCOME
        else -> TransactionType.EXPENSE
    }

    fun buildCandidate(
        context: SmsSegmentContext,
        ruleId: String,
        forcedType: TransactionType? = null,
        forcedAccountType: AccountType? = null,
        isGenericFallback: Boolean = false,
    ): ParsedTransactionCandidate? {
        val text = context.segmentText
        val amount = SmsAmountAndDateExtractor.extractPrimaryTransactionAmount(text) ?: return null
        val direction = detectDirection(text) ?: return null
        val upiVpa = SmsAmountAndDateExtractor.extractUpiVpa(text)
        val flags = collectSignalFlags(text, context.senderInfo, upiVpa, direction)
        val accountSuffix = SmsAmountAndDateExtractor.extractMaskedAccountSuffix(text)
            ?: context.inheritedAccountSuffix
        val balance = SmsAmountAndDateExtractor.extractAvailableBalance(text)?.first
            ?: context.inheritedAvailableBalanceMinor
        val (localDate, occurredAt) = SmsAmountAndDateExtractor.extractLocalDate(
            text = text,
            fallbackEpochMs = context.receivedAtEpochMs,
            zoneId = context.zoneId,
        )
        val merchant = extractMerchantText(text, upiVpa)
        val reference = SmsAmountAndDateExtractor.extractReferenceNumber(text)
        val txnType = forcedType ?: inferTransactionType(text, direction, flags)
        val accountType = forcedAccountType ?: detectAccountType(text, context.senderInfo)

        return ParsedTransactionCandidate(
            amountMinor = amount.amountMinor,
            currency = amount.currency,
            transactionType = txnType,
            direction = direction,
            occurredAtEpochMs = occurredAt,
            localDate = localDate,
            bankName = context.senderInfo.bankName,
            accountTypeHint = accountType,
            maskedAccountSuffix = accountSuffix,
            rawMerchantText = merchant,
            upiVpa = upiVpa,
            referenceNumber = reference,
            availableBalanceMinor = balance,
            description = buildDescription(txnType, merchant, reference),
            parserRuleId = ruleId,
            isGenericFallback = isGenericFallback,
            signalFlags = flags,
        )
    }

    private fun buildDescription(
        type: TransactionType,
        merchant: String?,
        reference: String?,
    ): String? {
        val parts = mutableListOf<String>()
        if (!merchant.isNullOrBlank()) parts += merchant
        if (!reference.isNullOrBlank()) parts += "Ref $reference"
        if (parts.isEmpty()) return type.name.lowercase().replace('_', ' ')
        return parts.joinToString(" • ").take(120)
    }
}

/**
 * Modular, prioritized Indian Bank / UPI / Card / Wallet / EMI / Refund parser rules.
 */
object SmsParserRuleRegistry {

    val defaultRules: List<SmsParserRule> = listOf(
        RefundAndReversalParserRule,
        EmiAndMandateParserRule,
        CreditCardParserRule,
        UpiParserRule,
        WalletParserRule,
        BankAccountParserRule,
        GenericFallbackParserRule,
    ).sortedByDescending { it.priority }
}

private object RefundAndReversalParserRule : SmsParserRule {
    override val ruleId: String = "IN_REFUND_REVERSAL_V1"
    override val priority: Int = 120
    private val trigger = Regex("""(?i)\b(?:refund(?:ed)?|revers(?:al|ed)|chargeback|returned)\b""")

    override fun matches(context: SmsSegmentContext): Boolean = trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        SmsRuleExtractors.buildCandidate(context, ruleId)
}

private object EmiAndMandateParserRule : SmsParserRule {
    override val ruleId: String = "IN_EMI_MANDATE_V1"
    override val priority: Int = 115
    private val trigger = Regex("""(?i)\b(?:emi|nach|ecs\s+debit|standing\s+instruction|auto[- ]?pay|autopay|e-?mandate|loan\s+repayment)\b""")

    override fun matches(context: SmsSegmentContext): Boolean = trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        SmsRuleExtractors.buildCandidate(context, ruleId)
}

private object CreditCardParserRule : SmsParserRule {
    override val ruleId: String = "IN_CREDIT_CARD_V1"
    override val priority: Int = 110
    private val trigger = Regex("""(?i)\b(?:credit\s+card|card\s+ending|cc\s+xx|cred\s+club|card\s+bill|sbi\s+card|amex)\b""")

    override fun matches(context: SmsSegmentContext): Boolean =
        context.senderInfo.category == SmsSenderCategory.CREDIT_CARD || trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        SmsRuleExtractors.buildCandidate(
            context = context,
            ruleId = ruleId,
            forcedAccountType = if (context.segmentText.contains("a/c", ignoreCase = true) &&
                context.segmentText.contains("card", ignoreCase = true)
            ) {
                // Bank A/c paying a credit card bill -> debit belongs to bank account
                AccountType.SAVINGS
            } else {
                AccountType.CREDIT_CARD
            },
        )
}

private object UpiParserRule : SmsParserRule {
    override val ruleId: String = "IN_UPI_GENERIC_V1"
    override val priority: Int = 105
    private val trigger = Regex("""(?i)\b(?:upi|vpa|phonepe|google\s*pay|gpay)\b|@[a-zA-Z]{2,}""")

    override fun matches(context: SmsSegmentContext): Boolean =
        context.senderInfo.category == SmsSenderCategory.UPI_APP || trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        SmsRuleExtractors.buildCandidate(context, ruleId)
}

private object WalletParserRule : SmsParserRule {
    override val ruleId: String = "IN_WALLET_V1"
    override val priority: Int = 100
    private val trigger = Regex("""(?i)\b(?:paytm\s+wallet|amazon\s+pay|phonepe\s+wallet|mobikwik|wallet\s+bal)\b""")

    override fun matches(context: SmsSegmentContext): Boolean =
        context.senderInfo.category == SmsSenderCategory.WALLET || trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        SmsRuleExtractors.buildCandidate(
            context = context,
            ruleId = ruleId,
            forcedAccountType = AccountType.WALLET,
        )
}

private object BankAccountParserRule : SmsParserRule {
    override val ruleId: String = "IN_BANK_ACCOUNT_V1"
    override val priority: Int = 95

    override fun matches(context: SmsSegmentContext): Boolean =
        context.senderInfo.category == SmsSenderCategory.BANK ||
            context.senderInfo.bankName != null

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? {
        val bankSuffix = context.senderInfo.normalizedCode.take(6).ifEmpty { "BANK" }
        return SmsRuleExtractors.buildCandidate(
            context = context,
            ruleId = "IN_BANK_${bankSuffix}_V1",
        )
    }
}

private object GenericFallbackParserRule : SmsParserRule {
    override val ruleId: String = "GENERIC_FALLBACK_V1"
    override val priority: Int = 10

    override fun matches(context: SmsSegmentContext): Boolean = true

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        SmsRuleExtractors.buildCandidate(
            context = context,
            ruleId = ruleId,
            isGenericFallback = true,
        )
}
