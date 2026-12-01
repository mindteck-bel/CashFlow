package com.cashflow.core.sms

import com.cashflow.core.model.AccountType

/**
 * Stage 1: Indian TRAI DLT Sender ID normalization, DLT category tag extraction,
 * and canonical financial institution identification.
 *
 * Handles standard DLT headers such as `VM-HDFCBK`, `AD-ICICIB-S`, `JX-SBIINB-T`,
 * `AD-HDFCBK-P` (promotional), `CP-AXISBK`, `AX-PAYTMB`, as well as NBFC/lender headers
 * and international/short-code financial senders.
 */
object SmsSenderClassifier {

    private data class SenderRule(
        val prefixes: List<String>,
        val bankName: String,
        val institutionKey: String,
        val category: SmsSenderCategory,
        val defaultAccountType: AccountType,
    )

    // Strip standard 2-char Indian DLT operator/circle prefix (e.g., VM-, AD-, JX-, CP-, BP-, AX-)
    // and capture optional trailing DLT category tag (-S service, -T transactional, -P promotional, -G govt).
    private val DLT_PREFIX_REGEX = Regex("^[A-Z]{2}[- ]")
    private val DLT_SUFFIX_REGEX = Regex("-(S|T|P|G)$")
    private val NON_ALNUM_REGEX = Regex("[^A-Z0-9]")

    private val KNOWN_SENDERS = listOf(
        SenderRule(listOf("HDFCCC"), "HDFC Bank", "hdfc_bank", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("HDFCBK", "HDFC"), "HDFC Bank", "hdfc_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("ICICIC"), "ICICI Bank", "icici_bank", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("ICICIB", "ICICI"), "ICICI Bank", "icici_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("SBICRD", "SBICAR"), "SBI Card", "sbi_card", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("SBIINB", "SBIPSG", "CBSSBI", "SBIBNK", "SBIUPI", "ATMSBI", "SBMSBI", "SBYONO", "SBI"), "State Bank of India", "sbi", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("AXISCC"), "Axis Bank", "axis_bank", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("AXISBK", "AXISB", "AXIS"), "Axis Bank", "axis_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("KOTAKB", "KMBL", "KOTAK"), "Kotak Mahindra Bank", "kotak_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("IDFCFB", "IDFCBK", "IDFC"), "IDFC FIRST Bank", "idfc_first_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("YESBNK", "YESBK", "YESB"), "Yes Bank", "yes_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("INDUSB", "INDUS"), "IndusInd Bank", "indusind_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("PNBSMS", "PNBBNK", "PUNBNK"), "Punjab National Bank", "pnb", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("BOBTXN", "BOBSMS", "BARODA", "BOBCRD"), "Bank of Baroda", "bank_of_baroda", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("CANBNK", "CANARA"), "Canara Bank", "canara_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("FEDBNK", "FEDERL"), "Federal Bank", "federal_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("UNIONB", "UBOI", "UBIN"), "Union Bank of India", "union_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("INDBNK", "INDNBK"), "Indian Bank", "indian_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("RBLBNK", "RBLCRD"), "RBL Bank", "rbl_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("AUBANK", "AUBNK"), "AU Small Finance Bank", "au_small_finance_bank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("SCBANK", "STANCH"), "Standard Chartered", "standard_chartered", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("HSBCIN", "HSBC"), "HSBC", "hsbc", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("CITIBK", "CITI"), "Citibank", "citibank", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("AMEXIN", "AMEX"), "American Express", "american_express", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("ONECAR", "ONECARD"), "OneCard", "onecard", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        SenderRule(listOf("PAYTMB", "PYTMBK", "PAYTM", "PYTM"), "Paytm", "paytm", SmsSenderCategory.WALLET, AccountType.UPI_LINKED),
        SenderRule(listOf("PHONPE", "PHONEP"), "PhonePe", "phonepe", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("GPAY", "GOOGLP"), "Google Pay", "google_pay", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("BHIMUPI", "BHIM"), "BHIM UPI", "bhim_upi", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("CREDIN", "CREDCL", "CRED"), "CRED", "cred", SmsSenderCategory.CREDIT_CARD, AccountType.UPI_LINKED),
        SenderRule(listOf("AMZPAY", "AZPAY", "AMZNP"), "Amazon Pay", "amazon_pay", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("MBKWIK", "MOBIKW"), "MobiKwik", "mobikwik", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("FREECH"), "Freecharge", "freecharge", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("BHARATPE"), "BharatPe", "bharatpe", SmsSenderCategory.UPI_APP, AccountType.UPI_LINKED),
        SenderRule(listOf("FAMPAY"), "FamPay", "fampay", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("AIRTEL"), "Airtel Payments Bank", "airtel_payments_bank", SmsSenderCategory.WALLET, AccountType.UPI_LINKED),
        SenderRule(listOf("JIOPAY"), "JioPay", "jiopay", SmsSenderCategory.WALLET, AccountType.WALLET),
        SenderRule(listOf("FIMONY", "FIBANK"), "Fi Money", "fi_money", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("JUPITR"), "Jupiter", "jupiter", SmsSenderCategory.BANK, AccountType.SAVINGS),
        SenderRule(listOf("SLICEI", "SLICE"), "Slice", "slice", SmsSenderCategory.CREDIT_CARD, AccountType.CREDIT_CARD),
        // Major Indian NBFCs & Digital Loan Lenders
        SenderRule(listOf("BAJAJF", "BAJFIN", "BFLFIN", "BAJAJL"), "Bajaj Finserv", "bajaj_finserv", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("TATACP", "TATACAP"), "Tata Capital", "tata_capital", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("HDBFIN", "HDBFS"), "HDB Financial Services", "hdb_financial", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("LTFIN", "LNTFIN"), "L&T Finance", "l_and_t_finance", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("NAVIFN", "NAVI"), "Navi Finserv", "navi_finserv", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("KREDTB", "KRDTBE"), "KreditBee", "kreditbee", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("CHOLAF", "CHOLA"), "Cholamandalam Finance", "cholamandalam", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("ABFLIN", "ADITYA"), "Aditya Birla Finance", "aditya_birla_finance", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("MUTHOT"), "Muthoot Finance", "muthoot_finance", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("PIRAML"), "Piramal Finance", "piramal_finance", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("MONEYV", "MNYTAP"), "Moneyview", "moneyview", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("CASHE", "KISSHT", "FIBEIN", "EARLYSL"), "Digital Lender", "digital_lender", SmsSenderCategory.NBFC_LENDER, AccountType.LOAN),
        SenderRule(listOf("LAZYPAY", "SIMPLP"), "BNPL Wallet", "bnpl_wallet", SmsSenderCategory.WALLET, AccountType.CREDIT_CARD),
    )

    private val BODY_BANK_HINTS = listOf(
        "HDFC BANK" to ("HDFC Bank" to "hdfc_bank"),
        "HDFC" to ("HDFC Bank" to "hdfc_bank"),
        "ICICI BANK" to ("ICICI Bank" to "icici_bank"),
        "ICICI" to ("ICICI Bank" to "icici_bank"),
        "SBI CARD" to ("SBI Card" to "sbi_card"),
        "STATE BANK" to ("State Bank of India" to "sbi"),
        "SBI " to ("State Bank of India" to "sbi"),
        "AXIS BANK" to ("Axis Bank" to "axis_bank"),
        "KOTAK" to ("Kotak Mahindra Bank" to "kotak_bank"),
        "IDFC FIRST" to ("IDFC FIRST Bank" to "idfc_first_bank"),
        "YES BANK" to ("Yes Bank" to "yes_bank"),
        "INDUSIND" to ("IndusInd Bank" to "indusind_bank"),
        "FEDERAL BANK" to ("Federal Bank" to "federal_bank"),
        "BANK OF BARODA" to ("Bank of Baroda" to "bank_of_baroda"),
        "PUNJAB NATIONAL" to ("Punjab National Bank" to "pnb"),
        "CANARA BANK" to ("Canara Bank" to "canara_bank"),
        "AMERICAN EXPRESS" to ("American Express" to "american_express"),
        "AMEX" to ("American Express" to "american_express"),
        "AMAZON PAY" to ("Amazon Pay" to "amazon_pay"),
        "PAYTM" to ("Paytm" to "paytm"),
        "PHONEPE" to ("PhonePe" to "phonepe"),
        "BAJAJ FINSERV" to ("Bajaj Finserv" to "bajaj_finserv"),
        "TATA CAPITAL" to ("Tata Capital" to "tata_capital"),
    )

    fun extractDltCategory(rawSender: String): DltCategory {
        val trimmed = rawSender.trim().uppercase()
        val match = DLT_SUFFIX_REGEX.find(trimmed) ?: return DltCategory.UNKNOWN
        return when (match.groupValues[1]) {
            "T" -> DltCategory.TRANSACTIONAL
            "S" -> DltCategory.SERVICE
            "P" -> DltCategory.PROMOTIONAL
            "G" -> DltCategory.GOVERNMENT
            else -> DltCategory.UNKNOWN
        }
    }

    fun normalizeSenderCode(rawSender: String): String {
        val trimmed = rawSender.trim().uppercase()
        val withoutPrefix = trimmed.replace(DLT_PREFIX_REGEX, "")
        val withoutSuffix = withoutPrefix.replace(DLT_SUFFIX_REGEX, "")
        return withoutSuffix.replace(NON_ALNUM_REGEX, "")
    }

    fun canonicalizeInstitutionKey(institutionName: String?): String? {
        val trimmed = institutionName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return trimmed.replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { null }
    }

    fun classify(rawSender: String, bodyHint: String = ""): CanonicalSenderInfo {
        val dltCategory = extractDltCategory(rawSender)
        val normalized = normalizeSenderCode(rawSender)
        for (rule in KNOWN_SENDERS) {
            if (rule.prefixes.any { prefix -> normalized.startsWith(prefix) }) {
                return CanonicalSenderInfo(
                    rawSender = rawSender.trim(),
                    normalizedCode = normalized,
                    bankName = rule.bankName,
                    category = rule.category,
                    defaultAccountType = rule.defaultAccountType,
                    canonicalInstitutionKey = rule.institutionKey,
                    dltCategory = dltCategory,
                )
            }
        }

        // Fallback: infer bank name from body if sender is an unfamiliar DLT header or shortcode
        val upperBody = bodyHint.uppercase()
        val bodyBankMatch = BODY_BANK_HINTS.firstOrNull { (token, _) -> upperBody.contains(token) }?.second
        val isCardBody = upperBody.contains("CREDIT CARD") || upperBody.contains("CARD ENDING")
        return CanonicalSenderInfo(
            rawSender = rawSender.trim(),
            normalizedCode = normalized,
            bankName = bodyBankMatch?.first,
            category = when {
                isCardBody -> SmsSenderCategory.CREDIT_CARD
                bodyBankMatch != null -> SmsSenderCategory.BANK
                else -> SmsSenderCategory.UNKNOWN
            },
            defaultAccountType = if (isCardBody) AccountType.CREDIT_CARD else AccountType.SAVINGS,
            canonicalInstitutionKey = bodyBankMatch?.second,
            dltCategory = dltCategory,
        )
    }

    fun isKnownFinancialSender(rawSender: String): Boolean {
        val normalized = normalizeSenderCode(rawSender)
        return KNOWN_SENDERS.any { rule -> rule.prefixes.any { normalized.startsWith(it) } }
    }
}
