package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType

/**
 * Centralized structured field extractor for classified Indian banking, credit card,
 * UPI, wallet, refund/reversal, and loan/EMI financial messages.
 *
 * Responsibilities:
 * - Multi-amount disambiguation (primary amount vs bank balance vs credit limit vs principal/interest)
 * - Subject vs beneficiary account mask separation
 * - Credit card purchase vs repayment disambiguation (both bank-debit and card-credit legs)
 * - Loan disbursement & EMI/repayment extraction
 * - UPI VPA, counterparty/merchant name, UTR/RRN reference, and UPI narration extraction
 */
object FinancialMessageExtractor {

    private val INCOMING_P2P_CREDIT_REGEX = Regex(
        """(?i)\b(?:paid\s+you|sent\s+you|transferred\s+(?:to\s+)?you|has\s+sent\s+you|has\s+paid\s+you)\b""",
    )

    private val CREDIT_VERB_REGEX = Regex(
        """(?i)\b(?:credited|loaded|reloaded|topped\s+up|received|deposited|refunded|reversed|reversal|disbursed|cashback\s+credited|payment\s+received|money\s+received|paid\s+you|sent\s+you|upi/cr|(?:upi|imps|neft|rtgs)\s+credit|credit\s+of\s+(?:rs\.?|inr|₹|\$|€))\b""",
    )

    private val DEBIT_VERB_REGEX = Regex(
        """(?i)\b(?:debited|spent|paid(?!\s+you\b)|withdrawn|deducted|charged|purchased|sent(?!\s+you\b)|transferred(?!\s+(?:to\s+)?you\b)|auto[- ]?debited|auto[- ]?paid|upi/dr|(?:upi|imps|neft|rtgs)\s+debit|bill\s+payment|(?:payment|debit)\s+of\s+(?:rs\.?|inr|₹|\$|€))\b""",
    )

    private val CARD_PAYMENT_RECEIVED_REGEX = Regex(
        """(?i)(?:\bpayment\s+(?:of\s+(?:rs\.?|inr|₹|\$|€)\s*[\d,.]+\s+)?(?:is\s+|has\s+been\s+)?received\b|\bthank\s+you\s+for\s+(?:your\s+)?(?:credit\s+card\s+|card\s+)?payment\b|\bcredited\s+to\s+(?:your\s+)?(?:[^.\n]{0,25})?(?:credit\s+)?card\b)""",
    )

    private val REFUND_REGEX = Regex("""(?i)\b(?:refund(?:ed)?|chargeback|returned|cashback\s+(?:of\s+(?:rs\.?|inr|₹)\s*[\d,.]+\s+)?(?:has\s+been\s+|is\s+)?credited)\b""")
    private val REVERSAL_REGEX = Regex("""(?i)\b(?:revers(?:al|ed)|auto[- ]?revers(?:al|ed))\b""")
    private val EMI_REGEX = Regex("""(?i)\b(?:emi|nach|ecs\s+debit|loan\s+(?:emi|installment|instalment)|auto[- ]?debit\s+for\s+loan)\b""")
    private val LOAN_PREPAYMENT_OR_REPAYMENT_REGEX = Regex("""(?i)\b(?:loan\s+(?:repayment|prepayment|foreclosure|part[- ]?payment)|principal\s+repayment)\b""")
    private val LOAN_DISBURSEMENT_REGEX = Regex("""(?i)\b(?:loan\s+(?:disburs(?:al|ed|ement)|credited)|disbursed\b)""")
    private val SUBSCRIPTION_REGEX = Regex("""(?i)\b(?:standing\s+instruction|si\s+debit|auto[- ]?pay|autopay|e-?mandate|subscription|recurring\s+payment|netflix|spotify|youtube\s+premium|amazon\s+prime|hotstar|apple\s+services)\b""")
    private val SALARY_REGEX = Regex("""(?i)\b(?:salary|payroll|sal\s+cr|monthly\s+sal|neft.*salary)\b""")
    private val INVESTMENT_REGEX = Regex("""(?i)\b(?:sip|mutual\s+fund|zerodha|groww|upstox|kuvera|coin\s+by\s+zerodha|ppf|nps|iccl|bse\s+star)\b""")
    private val CREDIT_CARD_SETTLEMENT_REGEX = Regex(
        """(?i)\b(?:credit\s+card\s+(?:bill\s+)?payment|card\s+bill\s+payment|towards\s+[^.\n]{0,35}credit\s+card|cc\s+bill|cred\s+club|payment\s+(?:of\s+(?:rs\.?|inr|₹|\$|€)\s*[\d,.]+\s+)?(?:is\s+|has\s+been\s+)?received\s+(?:on|towards|for)\s+(?:your\s+)?(?:[^.\n]{0,30})?(?:credit\s+)?card|thank\s+you\s+for\s+(?:your\s+)?(?:credit\s+)?card\s+payment)\b""",
    )
    private val SELF_TRANSFER_REGEX = Regex("""(?i)\b(?:self\s+transfer|own\s+a/c|own\s+account|linked\s+a/c|linked\s+account|to\s+self|between\s+own\s+accounts)\b""")
    private val ATM_CASH_REGEX = Regex("""(?i)\b(?:atm\s+(?:wdl|withdrawal|cash)|cash\s+withdrawn|withdrawn\s+at\s+atm)\b""")

    private val MEAL_BENEFIT_INDICATOR_REGEX = Regex(
        """(?i)\b(?:meal\s+card|food\s+card|foodplus|food\s+plus|meal\s+wallet|meal\s+voucher|meal\s+pass|benefit\s+card|prepaid\s+(?:meal\s+|food\s+)?card|sodexo|pluxee|zeta|edenred|happay|qwikcilver|pine\s+perks)\b""",
    )
    private val CREDIT_CARD_INDICATOR_REGEX = Regex("""(?i)\b(?:credit\s+card|cc\s+xx|card\s+ending|amex|sbi\s+card|hdfc\s+bank\s+card|icici\s+bank\s+card|axis\s+bank\s+card|onecard)\b""")
    private val DEBIT_CARD_INDICATOR_REGEX = Regex("""(?i)\b(?:debit\s+card|dc\s+xx|pos\s+txn)\b""")
    private val UPI_INDICATOR_REGEX = Regex("""(?i)\b(?:upi|vpa|@ok|@ybl|@ibl|@axl|@paytm|@upi|@hdfcbank|@icici|@sbi|phonepe|google\s*pay|gpay)\b""")
    private val WALLET_INDICATOR_REGEX = Regex("""(?i)\b(?:paytm\s+wallet|amazon\s+pay\s+balance|phonepe\s+wallet|mobikwik\s+wallet|wallet\s+bal)\b""")
    private val BANK_RAIL_REGEX = Regex("""(?i)\b(?:neft|imps|rtgs|a/c|acct|account)\b""")
    private val BANK_ACCOUNT_TOKEN_REGEX = Regex("""(?i)\b(?:a/c|acct|account)\b""")

    private val MERCHANT_PATTERNS = listOf(
        // NPCI UPI slash format: UPI/DR/123456789012/SWIGGY/UTIB or Info: UPI/P2M/123456/ZOMATO
        Regex("""(?i)UPI/(?:DR|CR|P2M|P2A)/\d{6,20}/([A-Za-z0-9 &*'_-]{2,45}?)(?=/|\.|,|;|\s+(?:on|via|ref|utr|rrn|avl|bal)\b|$)"""),
        // "to VPA swiggy@axisbank (SWIGGY)" or "to VPA rahul@okicici"
        Regex("""(?i)\b(?:to|from)\s+VPA\s+[a-zA-Z0-9._-]+@[a-zA-Z0-9.-]+\s*\(([^)]{2,45})\)"""),
        // "Info: SWIGGY BANGALORE" / "Merchant: ZOMATO" / "Payee: UBER"
        Regex("""(?i)\b(?:merchant|payee|beneficiary|info)\s*[:;-]\s*([A-Za-z0-9 .&*'/@_-]{2,48}?)(?=\s*(?:\.|,|;|\b(?:on|via|ref|refno|utr|rrn|avl|bal|remarks?|note|not\s+you|call|if)\b|$))"""),
        // "at SWIGGY on 01-Dec" / "Paid Rs. 250 at Uber from HDFC Bank"
        Regex("""(?i)\bat\s+([A-Za-z0-9 .&*'_-]{2,45}?)(?=\s*(?:\.|,|;|\b(?:on|for|via|from|ref|refno|utr|rrn|avl|bal|remarks?|note|using|through|successful|succeeded|completed|confirmed|not\s+you|if\s+not|call)\b|$))"""),
        // "paid to ZOMATO" / "Payment of ₹1,200 to Zomato successful" / "sent to RAHUL SHARMA" / "towards NETFLIX"
        Regex("""(?i)\b(?:paid\s+to|trf\s+to|transferred\s+to|sent\s+to|debited\s+(?:for|towards)|towards|to)\s+([A-Za-z0-9 .&*'@_-]{2,45}?)(?=\s*(?:\.|,|;|-|\b(?:on|via|ref|refno|utr|rrn|avl|bal|remarks?|note|using|through|from|a/c|acct|account|upi\s+ref|successful|succeeded|completed|confirmed|not\s+you|if\s+not|call)\b|$))"""),
        // Credit source: "received from ACME CORP" / "credited by EMPLOYER"
        Regex("""(?i)\b(?:received\s+from|credited\s+by|refund\s+from|from)\s+([A-Za-z0-9 .&*'@_-]{2,45}?)(?=\s*(?:\.|,|;|\b(?:on|via|to|in|into|ref|refno|utr|rrn|avl|bal|remarks?|note|a/c|acct|account|successful|succeeded|completed)\b|$))"""),
        // Push notification incoming P2P: "Ravi Kumar paid you ₹10" / "Ravi Kumar sent you ₹250"
        Regex("""(?i)^([A-Za-z0-9 .&*'_-]{2,40}?)\s+(?:has\s+)?(?:paid|sent)\s+you\b"""),
        // Push notification title prefix: "Swiggy: You paid ₹450" / "Zomato: Payment of ₹320 successful"
        Regex("""(?i)^([A-Za-z0-9 .&*'_-]{2,40}?)\s*:\s*(?:you\s+)?(?:paid|sent|received|refunded|debited|credited|payment\s+of)\b"""),
    )

    private val MERCHANT_NOISE_PREFIX_REGEX = Regex("""(?i)^(?:vpa\s+|upi[-/]|imps[-/]|neft[-/]|pos\s+|ecom\s+)""")
    private val GENERIC_NON_MERCHANT_TOKENS = setOf(
        "your", "your account", "your a/c", "a/c", "acct", "account", "card", "credit card",
        "debit card", "bank", "upi", "vpa", "the", "this", "an", "a", "you", "us",
        "beneficiary", "beneficiary a/c", "beneficiary account",
    )

    // Personal P2P VPA handle hints (common consumer UPI handles)
    private val PERSONAL_VPA_HANDLES = setOf(
        "okicici", "okhdfcbank", "oksbi", "okaxis", "ybl", "ibl", "axl", "upi", "apl", "paytm", "pthdfc", "ptsbi",
    )

    fun detectDirection(
        text: String,
        messageCategory: FinancialMessageCategory? = null,
    ): TransactionDirection? {
        if (messageCategory == FinancialMessageCategory.REFUND_REVERSAL) {
            return TransactionDirection.CREDIT
        }
        if (messageCategory == FinancialMessageCategory.LOAN_DISBURSEMENT) {
            return TransactionDirection.CREDIT
        }
        if (messageCategory == FinancialMessageCategory.CREDIT_CARD_REPAYMENT) {
            if (CARD_PAYMENT_RECEIVED_REGEX.containsMatchIn(text)) {
                return TransactionDirection.CREDIT
            }
            if (DEBIT_VERB_REGEX.containsMatchIn(text)) {
                return TransactionDirection.DEBIT
            }
        }

        if (INCOMING_P2P_CREDIT_REGEX.containsMatchIn(text)) {
            return TransactionDirection.CREDIT
        }
        val creditMatch = CREDIT_VERB_REGEX.find(text)
        val debitMatch = DEBIT_VERB_REGEX.find(text)
        return when {
            creditMatch != null && debitMatch == null -> TransactionDirection.CREDIT
            debitMatch != null && creditMatch == null -> TransactionDirection.DEBIT
            creditMatch != null && debitMatch != null -> {
                if (REFUND_REGEX.containsMatchIn(text) || REVERSAL_REGEX.containsMatchIn(text)) {
                    TransactionDirection.CREDIT
                } else if (CARD_PAYMENT_RECEIVED_REGEX.containsMatchIn(text)) {
                    TransactionDirection.CREDIT
                } else if (creditMatch.range.first < debitMatch.range.first) {
                    TransactionDirection.CREDIT
                } else {
                    TransactionDirection.DEBIT
                }
            }
            else -> when {
                Regex("""(?i)\b(?:payment|transfer)\s+(?:successful|completed|complete)\b""").containsMatchIn(text) -> {
                    if (Regex("""(?i)\bfrom\b""").containsMatchIn(text) && !Regex("""(?i)\bto\b""").containsMatchIn(text)) {
                        TransactionDirection.CREDIT
                    } else {
                        TransactionDirection.DEBIT
                    }
                }
                else -> null
            }
        }
    }

    fun detectAccountType(
        text: String,
        senderInfo: CanonicalSenderInfo,
        messageCategory: FinancialMessageCategory? = null,
        direction: TransactionDirection? = null,
    ): AccountType {
        if (MEAL_BENEFIT_INDICATOR_REGEX.containsMatchIn(text) ||
            senderInfo.defaultAccountType == AccountType.MEAL_BENEFIT
        ) {
            return AccountType.MEAL_BENEFIT
        }
        if (WALLET_INDICATOR_REGEX.containsMatchIn(text)) {
            return AccountType.WALLET
        }
        if (messageCategory == FinancialMessageCategory.CREDIT_CARD_REPAYMENT) {
            return if (direction == TransactionDirection.CREDIT ||
                (!BANK_ACCOUNT_TOKEN_REGEX.containsMatchIn(text) && CREDIT_CARD_INDICATOR_REGEX.containsMatchIn(text))
            ) {
                AccountType.CREDIT_CARD
            } else {
                AccountType.SAVINGS
            }
        }
        if (messageCategory == FinancialMessageCategory.LOAN_DISBURSEMENT) {
            return if (BANK_ACCOUNT_TOKEN_REGEX.containsMatchIn(text) || senderInfo.category == SmsSenderCategory.BANK) {
                AccountType.SAVINGS
            } else {
                AccountType.LOAN
            }
        }
        if (messageCategory == FinancialMessageCategory.LOAN_REPAYMENT_EMI) {
            return if (BANK_ACCOUNT_TOKEN_REGEX.containsMatchIn(text) && senderInfo.category != SmsSenderCategory.NBFC_LENDER) {
                AccountType.SAVINGS
            } else if (senderInfo.category == SmsSenderCategory.NBFC_LENDER) {
                AccountType.LOAN
            } else {
                senderInfo.defaultAccountType
            }
        }
        return when {
            CREDIT_CARD_INDICATOR_REGEX.containsMatchIn(text) && !DEBIT_CARD_INDICATOR_REGEX.containsMatchIn(text) ->
                AccountType.CREDIT_CARD
            senderInfo.category == SmsSenderCategory.CREDIT_CARD -> AccountType.CREDIT_CARD
            senderInfo.category == SmsSenderCategory.WALLET -> AccountType.WALLET
            else -> senderInfo.defaultAccountType
        }
    }

    fun extractMerchantText(text: String, upiVpa: String?): String? {
        for (regex in MERCHANT_PATTERNS) {
            for (match in regex.findAll(text)) {
                val raw = match.groupValues[1]
                    .replace(MERCHANT_NOISE_PREFIX_REGEX, "")
                    .trim(' ', '-', '/', ':', '.', ',', ';', '*')
                if (raw.length < 2) continue
                if (raw.lowercase() in GENERIC_NON_MERCHANT_TOKENS) continue
                if (raw.startsWith("a/c", ignoreCase = true) || raw.startsWith("acct", ignoreCase = true)) continue
                if (raw.all { it.isDigit() || it == '.' || it == ',' || it == 'x' || it == 'X' || it == '*' }) continue
                return raw.take(60)
            }
        }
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
        messageCategory: FinancialMessageCategory? = null,
    ): Set<SmsSignalFlag> {
        val flags = mutableSetOf<SmsSignalFlag>()
        if (UPI_INDICATOR_REGEX.containsMatchIn(text) || upiVpa != null || senderInfo.category == SmsSenderCategory.UPI_APP) {
            flags += SmsSignalFlag.UPI
        }
        val isMealBenefit = MEAL_BENEFIT_INDICATOR_REGEX.containsMatchIn(text) ||
            senderInfo.defaultAccountType == AccountType.MEAL_BENEFIT
        if (isMealBenefit) {
            flags += SmsSignalFlag.MEAL_BENEFIT_HINT
        }
        if (!isMealBenefit && (CREDIT_CARD_INDICATOR_REGEX.containsMatchIn(text) || senderInfo.category == SmsSenderCategory.CREDIT_CARD)) {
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
        if (EMI_REGEX.containsMatchIn(text) || messageCategory == FinancialMessageCategory.LOAN_REPAYMENT_EMI) {
            flags += SmsSignalFlag.EMI_MANDATE
            flags += SmsSignalFlag.LOAN_REPAYMENT_HINT
        }
        if (LOAN_DISBURSEMENT_REGEX.containsMatchIn(text) || messageCategory == FinancialMessageCategory.LOAN_DISBURSEMENT) {
            flags += SmsSignalFlag.LOAN_DISBURSEMENT_HINT
        }
        if (SUBSCRIPTION_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.SUBSCRIPTION_HINT
        }
        if (REFUND_REGEX.containsMatchIn(text) || REVERSAL_REGEX.containsMatchIn(text) ||
            messageCategory == FinancialMessageCategory.REFUND_REVERSAL
        ) {
            flags += SmsSignalFlag.REFUND_REVERSAL
        }
        if (direction == TransactionDirection.CREDIT && SALARY_REGEX.containsMatchIn(text)) {
            flags += SmsSignalFlag.SALARY_HINT
        }
        if (CREDIT_CARD_SETTLEMENT_REGEX.containsMatchIn(text) ||
            messageCategory == FinancialMessageCategory.CREDIT_CARD_REPAYMENT
        ) {
            flags += SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT
        }
        if (messageCategory == FinancialMessageCategory.CREDIT_CARD_PURCHASE) {
            flags += SmsSignalFlag.CREDIT_CARD_PURCHASE_HINT
        }
        if (SELF_TRANSFER_REGEX.containsMatchIn(text) ||
            messageCategory == FinancialMessageCategory.OWN_ACCOUNT_TRANSFER
        ) {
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
        messageCategory: FinancialMessageCategory? = null,
    ): TransactionType = when {
        REVERSAL_REGEX.containsMatchIn(text) -> TransactionType.REVERSAL
        REFUND_REGEX.containsMatchIn(text) -> TransactionType.REFUND
        messageCategory == FinancialMessageCategory.LOAN_DISBURSEMENT ||
            (SmsSignalFlag.LOAN_DISBURSEMENT_HINT in flags && direction == TransactionDirection.CREDIT) ->
            TransactionType.LOAN_DISBURSEMENT
        messageCategory == FinancialMessageCategory.CREDIT_CARD_REPAYMENT ||
            SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT in flags ->
            TransactionType.CREDIT_CARD_PAYMENT
        messageCategory == FinancialMessageCategory.OWN_ACCOUNT_TRANSFER ||
            SmsSignalFlag.SELF_TRANSFER_HINT in flags ->
            TransactionType.INTERNAL_TRANSFER
        LOAN_PREPAYMENT_OR_REPAYMENT_REGEX.containsMatchIn(text) && !EMI_REGEX.containsMatchIn(text) ->
            TransactionType.LOAN_REPAYMENT
        (messageCategory == FinancialMessageCategory.LOAN_REPAYMENT_EMI || SmsSignalFlag.EMI_MANDATE in flags) &&
            direction == TransactionDirection.DEBIT ->
            TransactionType.EMI
        messageCategory == FinancialMessageCategory.LOAN_REPAYMENT_EMI && direction == TransactionDirection.CREDIT ->
            TransactionType.LOAN_REPAYMENT
        INVESTMENT_REGEX.containsMatchIn(text) && direction == TransactionDirection.DEBIT ->
            TransactionType.INVESTMENT
        SmsSignalFlag.MEAL_BENEFIT_HINT in flags && direction == TransactionDirection.CREDIT ->
            TransactionType.EMPLOYER_BENEFIT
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
        val structuredAmounts = SmsAmountAndDateExtractor.extractStructuredAmounts(text)
        val amount = structuredAmounts.primaryTransactionAmount ?: return null
        val category = context.messageCategory
        val direction = detectDirection(text, category) ?: return null
        val upiVpa = SmsAmountAndDateExtractor.extractUpiVpa(text)
        val upiNarration = SmsAmountAndDateExtractor.extractUpiNarration(text)
        val flags = collectSignalFlags(text, context.senderInfo, upiVpa, direction, category)

        val masks = SmsAmountAndDateExtractor.extractAccountMasks(text, direction)
        val accountSuffix = masks.subjectMask ?: context.inheritedAccountSuffix
        val beneficiaryMask = masks.beneficiaryMask

        val balance = structuredAmounts.availableBalance?.first
            ?: context.inheritedAvailableBalanceMinor
        val creditLimit = structuredAmounts.availableCreditLimit?.first
            ?: context.inheritedAvailableCreditLimitMinor

        val (localDate, occurredAt) = SmsAmountAndDateExtractor.extractLocalDate(
            text = text,
            fallbackEpochMs = context.receivedAtEpochMs,
            zoneId = context.zoneId,
        )
        val merchant = extractMerchantText(text, upiVpa)
        val reference = SmsAmountAndDateExtractor.extractReferenceNumber(text)
        val txnType = forcedType ?: inferTransactionType(text, direction, flags, category)
        val accountType = forcedAccountType ?: detectAccountType(text, context.senderInfo, category, direction)

        val detectedHint = buildDetectedAccountHint(
            bankName = context.senderInfo.bankName,
            accountType = accountType,
            mask = accountSuffix,
        )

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
            description = buildDescription(txnType, merchant, reference, upiNarration),
            parserRuleId = ruleId,
            isGenericFallback = isGenericFallback,
            signalFlags = flags,
            availableCreditLimitMinor = creditLimit,
            upiNarration = upiNarration,
            counterpartyName = merchant,
            beneficiaryAccountMask = beneficiaryMask,
            principalMinor = structuredAmounts.principalMinor,
            interestMinor = structuredAmounts.interestMinor,
            detectedAccountHint = detectedHint,
            messageCategory = category,
        )
    }

    private fun buildDetectedAccountHint(
        bankName: String?,
        accountType: AccountType,
        mask: String?,
    ): String? {
        val parts = mutableListOf<String>()
        bankName?.takeIf { it.isNotBlank() }?.let { parts += it }
        if (accountType == AccountType.CREDIT_CARD) parts += "Credit Card"
        if (accountType == AccountType.LOAN) parts += "Loan"
        if (accountType == AccountType.MEAL_BENEFIT) parts += "Meal / Benefit Card"
        if (!mask.isNullOrBlank()) parts += "••••$mask"
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private fun buildDescription(
        type: TransactionType,
        merchant: String?,
        reference: String?,
        upiNarration: String?,
    ): String? {
        val parts = mutableListOf<String>()
        if (!merchant.isNullOrBlank()) parts += merchant
        if (!upiNarration.isNullOrBlank() && !upiNarration.equals(merchant, ignoreCase = true)) {
            parts += upiNarration
        }
        if (!reference.isNullOrBlank()) parts += "Ref $reference"
        if (parts.isEmpty()) return type.name.lowercase().replace('_', ' ')
        return parts.joinToString(" • ").take(120)
    }
}
