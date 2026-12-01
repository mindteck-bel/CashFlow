package com.cashflow.core.intelligence

import java.util.Locale

/**
 * Deterministic local merchant descriptor & UPI VPA normalization pipeline (Section 7.2).
 *
 * Strips rail/gateway prefixes (`UPI/`, `RAZORPAY*`, `POS `, etc.), trailing city/terminal
 * suffixes, and flags generic payment aggregators or personal P2P VPAs so CashFlow never
 * over-generalizes learned rules.
 */
object MerchantNormalizer {

    private val GATEWAY_PREFIX_REGEX = Regex(
        """^(?:UPI/|IMPS/|NEFT/|RTGS/|POS\s+|ECOM\s+|RAZORPAY\*|RZP\*|PAYU\*|BILLDESK\*|CCA\*|CCAVENUE\*|CF\*|CASHFREE\*|PYTM\*|PAYTM\*|BHARATPE\*|PHONEPE\*)""",
        RegexOption.IGNORE_CASE,
    )

    private val TRAILING_NOISE_REGEX = Regex(
        """(?i)(?:\s+(?:BANGALORE|BENGALURU|MUMBAI|DELHI|NEW\s+DELHI|HYDERABAD|CHENNAI|PUNE|KOLKATA|GURUGRAM|GURGAON|NOIDA|INDIA|PVT\s+LTD|PRIVATE\s+LIMITED|LIMITED|LTD|LLP|SYSTEMS|TECHNOLOGIES|SERVICES|ORDER|TXN|STORE|BRANCH|MERCHANT))+$""",
    )

    private val TRAILING_TERMINAL_ID_REGEX = Regex("""(?:\s+#?\d{3,8}|\s+[A-Z0-9]{1,2}\d{4,})$""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    val KNOWN_AGGREGATOR_TOKENS: Set<String> = setOf(
        "razorpay",
        "razorpay software",
        "payu",
        "payu payments",
        "billdesk",
        "cashfree",
        "cashfree payments",
        "ccavenue",
        "juspay",
        "google pay",
        "gpay",
        "phonepe",
        "paytm",
        "bharatpe",
        "atm",
        "upi",
        "imps",
        "neft",
        "rtgs",
    )

    private val PERSONAL_VPA_HANDLES: Set<String> = setOf(
        "okicici", "okhdfcbank", "oksbi", "okaxis", "ybl", "ibl", "axl",
        "upi", "apl", "paytm", "pthdfc", "ptsbi", "ptyes", "ptaxis",
    )

    private val BRANDED_MERCHANT_VPA_HINTS: Set<String> = setOf(
        "swiggy", "zomato", "uber", "ola", "amazon", "flipkart", "netflix", "spotify",
        "jio", "airtel", "blinkit", "zepto", "bigbasket", "myntra", "bookmyshow",
        "cred", "irctc", "youtube", "hotstar", "apollo", "pharmeasy", "zerodha", "groww",
    )

    fun normalizeDescriptor(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var working = raw.trim()
        // Strip repeated gateway prefixes (e.g., "UPI/RAZORPAY*BLUE TOKAI" -> "BLUE TOKAI")
        repeat(3) {
            val next = working.replace(GATEWAY_PREFIX_REGEX, "").trim()
            if (next == working) return@repeat
            working = next
        }
        working = working
            .replace(TRAILING_TERMINAL_ID_REGEX, "")
            .replace(TRAILING_NOISE_REGEX, "")
            .replace(TRAILING_TERMINAL_ID_REGEX, "")
            .replace(Regex("""[^\p{L}\p{N}\s.&'-]"""), " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return working.lowercase(Locale.ROOT)
    }

    fun normalizeVpa(vpa: String?): String? {
        val cleaned = vpa?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (!cleaned.contains('@')) return null
        return cleaned
    }

    /**
     * Extracts sub-merchant when a payment gateway prefix wraps a real merchant
     * (e.g., `"RAZORPAY*BLUE TOKAI"` -> `"blue tokai"`), returning `null` if the descriptor
     * is ONLY the aggregator itself (`"RAZORPAY"`).
     */
    fun extractSubMerchantFromGateway(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (!GATEWAY_PREFIX_REGEX.containsMatchIn(trimmed)) return null
        val stripped = normalizeDescriptor(trimmed)
        if (stripped.isEmpty() || stripped in KNOWN_AGGREGATOR_TOKENS) return null
        return stripped
    }

    fun isAggregatorOnlyDescriptor(raw: String?): Boolean {
        val norm = normalizeDescriptor(raw)
        if (norm.isEmpty()) return false
        return norm in KNOWN_AGGREGATOR_TOKENS
    }

    fun looksLikePersonalP2pVpa(vpa: String?): Boolean {
        val norm = normalizeVpa(vpa) ?: return false
        val local = norm.substringBefore('@')
        val handle = norm.substringAfter('@')
        if (BRANDED_MERCHANT_VPA_HINTS.any { local.contains(it) }) return false
        if (handle !in PERSONAL_VPA_HANDLES) return false
        return local.all { it.isDigit() } ||
            local.contains('.') ||
            local.contains('_') ||
            Regex("^[a-z]+[0-9]{2,4}$").matches(local)
    }
}
