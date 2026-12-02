package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialMessageCategory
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
    val messageCategory: FinancialMessageCategory = FinancialMessageCategory.TRANSACTION_ALERT,
    val inheritedAvailableCreditLimitMinor: Long? = null,
)

interface SmsParserRule {
    val ruleId: String
    val priority: Int
    fun matches(context: SmsSegmentContext): Boolean
    fun parse(context: SmsSegmentContext): ParsedTransactionCandidate?
}

/**
 * Compatibility facade delegating structured extraction to [FinancialMessageExtractor].
 */
internal object SmsRuleExtractors {
    fun detectDirection(text: String): TransactionDirection? =
        FinancialMessageExtractor.detectDirection(text)

    fun detectAccountType(text: String, senderInfo: CanonicalSenderInfo): AccountType =
        FinancialMessageExtractor.detectAccountType(text, senderInfo)

    fun buildCandidate(
        context: SmsSegmentContext,
        ruleId: String,
        forcedType: TransactionType? = null,
        forcedAccountType: AccountType? = null,
        isGenericFallback: Boolean = false,
    ): ParsedTransactionCandidate? = FinancialMessageExtractor.buildCandidate(
        context = context,
        ruleId = ruleId,
        forcedType = forcedType,
        forcedAccountType = forcedAccountType,
        isGenericFallback = isGenericFallback,
    )
}

/**
 * Modular, prioritized Indian Bank / UPI / Card / Wallet / Loan / EMI / Refund parser rules.
 */
object SmsParserRuleRegistry {

    val defaultRules: List<SmsParserRule> = listOf(
        RefundAndReversalParserRule,
        LoanDisbursementParserRule,
        EmiAndMandateParserRule,
        MealBenefitParserRule,
        CreditCardParserRule,
        UpiParserRule,
        WalletParserRule,
        BankAccountParserRule,
        GenericFallbackParserRule,
    ).sortedByDescending { it.priority }
}

private fun isMealBenefitContext(context: SmsSegmentContext): Boolean {
    if (context.senderInfo.defaultAccountType == AccountType.MEAL_BENEFIT) {
        return true
    }
    return FinancialMessageExtractor.detectAccountType(
        text = context.segmentText,
        senderInfo = context.senderInfo,
        messageCategory = context.messageCategory,
    ) == AccountType.MEAL_BENEFIT
}

private object MealBenefitParserRule : SmsParserRule {
    override val ruleId: String = "IN_MEAL_BENEFIT_V2"
    // Above CreditCard (110) / Wallet (100) so "Prepaid Card ending …" and Zeta/Pluxee
    // loads are not forced into CREDIT_CARD / WALLET by lower-priority rules.
    override val priority: Int = 112

    override fun matches(context: SmsSegmentContext): Boolean = isMealBenefitContext(context)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(
            context = context,
            ruleId = ruleId,
            forcedAccountType = AccountType.MEAL_BENEFIT,
        )
}

private object RefundAndReversalParserRule : SmsParserRule {
    override val ruleId: String = "IN_REFUND_REVERSAL_V2"
    override val priority: Int = 125
    private val trigger = Regex("""(?i)\b(?:refund(?:ed)?|revers(?:al|ed)|chargeback|returned|cashback\s+(?:of\s+(?:rs\.?|inr|₹)\s*[\d,.]+\s+)?credited)\b""")

    override fun matches(context: SmsSegmentContext): Boolean =
        context.messageCategory == FinancialMessageCategory.REFUND_REVERSAL ||
            trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(context, ruleId)
}

private object LoanDisbursementParserRule : SmsParserRule {
    override val ruleId: String = "IN_LOAN_DISBURSEMENT_V2"
    override val priority: Int = 120

    override fun matches(context: SmsSegmentContext): Boolean =
        context.messageCategory == FinancialMessageCategory.LOAN_DISBURSEMENT

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(
            context = context,
            ruleId = ruleId,
            forcedType = TransactionType.LOAN_DISBURSEMENT,
        )
}

private object EmiAndMandateParserRule : SmsParserRule {
    override val ruleId: String = "IN_EMI_MANDATE_V2"
    override val priority: Int = 115
    private val trigger = Regex("""(?i)\b(?:emi|nach|ecs\s+debit|standing\s+instruction|auto[- ]?pay|autopay|e-?mandate|loan\s+(?:repayment|prepayment|foreclosure))\b""")

    override fun matches(context: SmsSegmentContext): Boolean =
        context.messageCategory == FinancialMessageCategory.LOAN_REPAYMENT_EMI ||
            trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(context, ruleId)
}

private object CreditCardParserRule : SmsParserRule {
    override val ruleId: String = "IN_CREDIT_CARD_V2"
    override val priority: Int = 110
    private val trigger = Regex("""(?i)\b(?:credit\s+card|card\s+ending|cc\s+xx|cred\s+club|card\s+bill|sbi\s+card|amex|onecard)\b""")

    override fun matches(context: SmsSegmentContext): Boolean {
        // "HDFC Bank Prepaid Card ending 9012" matches card-ending, but is a meal/benefit load.
        if (isMealBenefitContext(context)) return false
        return context.messageCategory == FinancialMessageCategory.CREDIT_CARD_PURCHASE ||
            context.messageCategory == FinancialMessageCategory.CREDIT_CARD_REPAYMENT ||
            context.senderInfo.category == SmsSenderCategory.CREDIT_CARD ||
            trigger.containsMatchIn(context.segmentText)
    }

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? {
        val direction = FinancialMessageExtractor.detectDirection(context.segmentText, context.messageCategory)
        val forcedAccountType = if (context.messageCategory == FinancialMessageCategory.CREDIT_CARD_REPAYMENT &&
            direction == TransactionDirection.CREDIT
        ) {
            AccountType.CREDIT_CARD
        } else if (context.segmentText.contains("a/c", ignoreCase = true) &&
            context.segmentText.contains("card", ignoreCase = true)
        ) {
            AccountType.SAVINGS
        } else {
            AccountType.CREDIT_CARD
        }
        return FinancialMessageExtractor.buildCandidate(
            context = context,
            ruleId = ruleId,
            forcedAccountType = forcedAccountType,
        )
    }
}

private object UpiParserRule : SmsParserRule {
    override val ruleId: String = "IN_UPI_GENERIC_V2"
    override val priority: Int = 105
    private val trigger = Regex("""(?i)\b(?:upi|vpa|phonepe|google\s*pay|gpay)\b|@[a-zA-Z]{2,}""")

    override fun matches(context: SmsSegmentContext): Boolean =
        context.senderInfo.category == SmsSenderCategory.UPI_APP || trigger.containsMatchIn(context.segmentText)

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(context, ruleId)
}

private object WalletParserRule : SmsParserRule {
    override val ruleId: String = "IN_WALLET_V2"
    override val priority: Int = 100
    private val trigger = Regex("""(?i)\b(?:paytm\s+wallet|amazon\s+pay|phonepe\s+wallet|mobikwik|wallet\s+bal)\b""")

    override fun matches(context: SmsSegmentContext): Boolean {
        // Zeta/Pluxee/Sodexo senders are categorized as WALLET but must stay MEAL_BENEFIT.
        if (isMealBenefitContext(context)) return false
        return context.senderInfo.category == SmsSenderCategory.WALLET ||
            trigger.containsMatchIn(context.segmentText)
    }

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(
            context = context,
            ruleId = ruleId,
            forcedAccountType = AccountType.WALLET,
        )
}

private object BankAccountParserRule : SmsParserRule {
    override val ruleId: String = "IN_BANK_ACCOUNT_V2"
    override val priority: Int = 95

    override fun matches(context: SmsSegmentContext): Boolean =
        context.senderInfo.category == SmsSenderCategory.BANK ||
            context.senderInfo.category == SmsSenderCategory.NBFC_LENDER ||
            context.senderInfo.bankName != null

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? {
        val bankSuffix = context.senderInfo.normalizedCode.take(6).ifEmpty { "BANK" }
        return FinancialMessageExtractor.buildCandidate(
            context = context,
            ruleId = "IN_BANK_${bankSuffix}_V2",
        )
    }
}

private object GenericFallbackParserRule : SmsParserRule {
    override val ruleId: String = "GENERIC_FALLBACK_V2"
    override val priority: Int = 10

    override fun matches(context: SmsSegmentContext): Boolean = true

    override fun parse(context: SmsSegmentContext): ParsedTransactionCandidate? =
        FinancialMessageExtractor.buildCandidate(
            context = context,
            ruleId = ruleId,
            isGenericFallback = true,
        )
}
