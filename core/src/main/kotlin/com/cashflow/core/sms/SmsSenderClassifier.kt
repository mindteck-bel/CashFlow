package com.cashflow.core.sms

import com.cashflow.core.model.AccountType

/**
 * Stage 1: Indian TRAI DLT Sender ID normalization and financial institution identification.
 *
 * Handles standard DLT headers such as `VM-HDFCBK`, `AD-ICICIB-S`, `JX-SBIINB-T`, `CP-AXISBK`,
 * `AX-PAYTMB`, etc., as well as international/short-code financial senders.
 */
object SmsSenderClassifier {

    private data class SenderRule(
        val prefixes: List<String>,
        val bankName: String,
        val category: SmsSenderCategory,
        val defaultAccountType: AccountType,
    )

    // Strip standard 2-char Indian DLT operator/circle prefix (e.g., VM-, AD-, JX-, CP-, BP-, AX-)
    // and optional trailing DLT category tag (-S service, -T transactional, -P promotional, -G govt).
    private val DLT_PREFIX_REGEX = Regex("^[A-Z]{2}[- ]")
    private val DLT_SUFFIX_REGEX = Regex("-(S|T|P|G)$")
    private val NON_ALNUM_REGEX = Regex("[^A-Z0-9]")

    private val KNOWN_SENDERS = listOf(
        SenderRule(listOf("HDFCCC"), "HDFC Bank", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("HDFCBK", "HDFC"), "HDFC Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("ICICIC"), "ICICI Bank", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("ICICIB", "ICICI"), "ICICI Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("SBICRD", "SBICAR"), "SBI Card", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("SBIINB", "SBIPSG", "CBSSBI", "SBIBNK", "SBIUPI", "ATMSBI", "SBMSBI", "SBYONO", "SBI"), "State Bank of India", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("AXISCC"), "Axis Bank", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("AXISBK", "AXISB", "AXIS"), "Axis Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("KOTAKB", "KMBL", "KOTAK"), "Kotak Mahindra Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("IDFCFB", "IDFCBK", "IDFC"), "IDFC FIRST Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("YESBNK", "YESBK", "YESB"), "Yes Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("INDUSB", "INDUS"), "IndusInd Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("PNBSMS", "PNBBNK", "PUNBNK"), "Punjab National Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("BOBTXN", "BOBSMS", "BARODA", "BOBCRD"), "Bank of Baroda", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("CANBNK", "CANARA"), "Canara Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("FEDBNK", "FEDERL"), "Federal Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("UNIONB", "UBOI", "UBIN"), "Union Bank of India", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("INDBNK", "INDNBK"), "Indian Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("RBLBNK", "RBLCRD"), "RBL Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("AUBANK", "AUBNK"), "AU Small Finance Bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("SCBANK", "STANCH"), "Standard Chartered", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("HSBCIN", "HSBC"), "HSBC", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("CITIBK", "CITI"), "Citibank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("AMEXIN", "AMEX"), "American Express", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("ONECAR", "ONECARD"), "OneCard", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("PAYTMB", "PYTMBK", "PAYTM", "PYTM"), "Paytm", SmsSenderCategory.WALLET, AccountType.UPI_LINKED),
        SenderRule(listOf("PHONPE", "PHONEP"), "PhonePe", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("GPAY", "GOOGLP"), "Google Pay", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("BHIMUPI", "BHIM"), "BHIM UPI", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("CREDIN", "CREDCL", "CRED"), "CRED", SmsSenderCategory.CREDIT_CARD, AccountType.UPI_LINKED),
        SenderRule(listOf("AMZPAY", "AZPAY", "AMZNP"), "Amazon Pay", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("MBKWIK", "MOBIKW"), "MobiKwik", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("FREECH"), "Freecharge", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("BHARATPE"), "BharatPe", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("FAMPAY"), "FamPay", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("AIRTEL"), "Airtel Payments Bank", SmsSenderCategory.WALLET, AccountType.UPI_LINKED),
        SenderRule(listOf("JIOPAY"), "JioPay", SmsSenderCategory.WALLET, AccountType.UPI_LINKED),
        SenderRule(listOf("FIMONY", "FIBANK"), "Fi Money", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("JUPITR"), "Jupiter", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("SLICEI", "SLICE"), "Slice", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
    )

    private val BODY_BANK_HINTS = listOf(
        "HDFC BANK" to "HDFC Bank",
        "HDFC" to "HDFC Bank",
        "ICICI BANK" to "ICICI Bank",
        "ICICI" to "ICICI Bank",
        "SBI CARD" to "SBI Card",
        "STATE BANK" to "State Bank of India",
        "SBI " to "State Bank of India",
        "AXIS BANK" to "Axis Bank",
        "KOTAK" to "Kotak Mahindra Bank",
        "IDFC FIRST" to "IDFC FIRST Bank",
        "YES BANK" to "Yes Bank",
        "INDUSIND" to "IndusInd Bank",
        "FEDERAL BANK" to "Federal Bank",
        "BANK OF BARODA" to "Bank of Baroda",
        "PUNJAB NATIONAL" to "Punjab National Bank",
        "CANARA BANK" to "Canara Bank",
        "AMERICAN EXPRESS" to "American Express",
        "AMEX" to "American Express",
        "AMAZON PAY" to "Amazon Pay",
        "PAYTM" to "Paytm",
        "PHONEPE" to "PhonePe",
    )

    fun normalizeSenderCode(rawSender: String): String {
        val trimmed = rawSender.trim().uppercase()
        val withoutPrefix = trimmed.replace(DLT_PREFIX_REGEX, "")
        val withoutSuffix = withoutPrefix.replace(DLT_SUFFIX_REGEX, "")
        return withoutSuffix.replace(NON_ALNUM_REGEX, "")
    }

    fun classify(rawSender: String, bodyHint: String = ""): CanonicalSenderInfo {
        val normalized = normalizeSenderCode(rawSender)
        for (rule in KNOWN_SENDERS) {
            if (rule.prefixes.any { prefix -> normalized.startsWith(prefix) }) {
                return CanonicalSenderInfo(
                    rawSender = rawSender.trim(),
                    normalizedCode = normalized,
                    bankName = rule.bankName,
                    category = rule.category,
                    defaultAccountType = rule.defaultAccountType,
                )
            }
        }

        // Fallback: infer bank name from body if sender is an unfamiliar DLT header or shortcode
        val upperBody = bodyHint.uppercase()
        val bodyBank = BODY_BANK_HINTS.firstOrNull { (token, _) -> upperBody.contains(token) }?.second
        val isCardBody = upperBody.contains("CREDIT CARD") || upperBody.contains("CARD ENDING")
        return CanonicalSenderInfo(
            rawSender = rawSender.trim(),
            normalizedCode = normalized,
            bankName = bodyBank,
            category = when {
                isCardBody -> SmsSenderCategory.CREDIT_CARD
                bodyBank != null -> SmsSenderCategory.BANK
                else -> SmsSenderCategory.UNKNOWN
            },
            defaultAccountType = if (isCardBody) AccountType.CREDIT_CARD else AccountType.SAVINGS,
        )
    }

    fun isKnownFinancialSender(rawSender: String): Boolean {
        val normalized = normalizeSenderCode(rawSender)
        return KNOWN_SENDERS.any { rule -> rule.prefixes.any { normalized.startsWith(it) } }
    }
}
