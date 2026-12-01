package com.cashflow.core.intelligence

/**
 * Minimal in-memory projection of a local device contact.
 * Never persisted to disk or logged — used solely to resolve friendly display names
 * for peer-to-peer UPI / bank transfers when the user explicitly opts into Contact Matching.
 */
data class LocalContactEntry(
    val displayName: String,
    val phoneNumbers: List<String> = emptyList(),
) {
    override fun toString(): String = "LocalContactEntry(displayName=[REDACTED], phones=${phoneNumbers.size})"
}

enum class ContactMatchReason {
    EXACT_PHONE,
    EXACT_NAME,
    MULTI_TOKEN_NAME,
}

data class ContactMatchResult(
    val matchedDisplayName: String,
    val reason: ContactMatchReason,
)

/**
 * Local-only provider for device contacts. Implementations must return [emptyList]
 * whenever the user has not explicitly enabled Contact Matching or has not granted
 * `READ_CONTACTS`.
 */
interface LocalContactsLookup {
    suspend fun getContactsIfPermitted(): List<LocalContactEntry>

    companion object {
        val NoOp: LocalContactsLookup = object : LocalContactsLookup {
            override suspend fun getContactsIfPermitted(): List<LocalContactEntry> = emptyList()
        }
    }
}

/**
 * Pure-Kotlin deterministic local contact matcher for Indian UPI & P2P bank transfers.
 *
 * Matching precedence:
 * 1. Exact 10-digit Indian mobile phone number extracted from UPI VPA (e.g. `9876543210@ybl`,
 *    `919876543210@okicici`) or raw counterparty text.
 * 2. Exact normalized display-name match against counterparty name or VPA local-part
 *    (excluding well-known commercial merchants, banks, and payment aggregators).
 * 3. Multi-word token containment match (>= 2 distinct words, >= 6 characters) so
 *    `"RAVI KUMAR SHARMA"` resolves to `"Ravi Kumar"` without single-first-name collisions.
 */
object ContactMatcher {

    private val NON_DIGITS_REGEX = Regex("""\D+""")
    private val NON_ALNUM_SPACE_REGEX = Regex("""[^a-z0-9\s]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val TEN_DIGIT_INDIAN_MOBILE_REGEX = Regex("""(?<!\d)(?:\+?91[\s-]?)?([6-9]\d{9})(?!\d)""")

    // Commercial brands, payment gateways, and banks must never accidentally match a personal contact
    private val COMMERCIAL_EXCLUSION_TOKENS = setOf(
        "swiggy", "zomato", "uber", "ola", "rapido", "amazon", "flipkart", "myntra", "blinkit",
        "zepto", "instamart", "bigbasket", "dmart", "netflix", "spotify", "hotstar", "jio",
        "airtel", "vi", "bsnl", "paytm", "phonepe", "gpay", "google pay", "cred", "razorpay",
        "cashfree", "payu", "billdesk", "ccavenue", "bharatpe", "hdfc", "icici", "sbi", "axis",
        "kotak", "idfc", "indusind", "yes bank", "rbl", "federal", "amex", "irctc", "makemytrip",
        "bookmyshow", "nykaa", "ajio", "meesho", "urban company", "apollo", "pharmeasy", "1mg",
        "dominos", "mcdonalds", "starbucks", "kfc", "pizza hut", "electricity", "bescom", "tata",
    )

    fun normalizeIndianPhone(raw: String): String? {
        val digits = NON_DIGITS_REGEX.replace(raw, "")
        return when {
            digits.length == 10 && digits[0] in '6'..'9' -> digits
            digits.length == 11 && digits.startsWith("0") && digits[1] in '6'..'9' -> digits.substring(1)
            digits.length == 12 && digits.startsWith("91") && digits[2] in '6'..'9' -> digits.substring(2)
            digits.length == 13 && digits.startsWith("091") && digits[3] in '6'..'9' -> digits.substring(3)
            digits.length == 14 && digits.startsWith("0091") && digits[4] in '6'..'9' -> digits.substring(4)
            digits.length in 10..15 -> digits
            else -> null
        }
    }

    fun extractPhoneDigitsFromCounterparty(
        rawCounterpartyName: String?,
        upiVpa: String?,
    ): String? {
        if (!upiVpa.isNullOrBlank()) {
            val localPart = upiVpa.substringBefore('@')
            TEN_DIGIT_INDIAN_MOBILE_REGEX.find(localPart)?.groupValues?.getOrNull(1)?.let { return it }
            normalizeIndianPhone(localPart)?.let { return it }
        }
        if (!rawCounterpartyName.isNullOrBlank()) {
            TEN_DIGIT_INDIAN_MOBILE_REGEX.find(rawCounterpartyName)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    fun normalizeName(raw: String): String =
        NON_ALNUM_SPACE_REGEX.replace(raw.lowercase(), " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    fun match(
        rawCounterpartyName: String?,
        upiVpa: String?,
        contacts: List<LocalContactEntry>,
    ): ContactMatchResult? {
        if (contacts.isEmpty()) return null

        // 1. Exact phone match from VPA or counterparty text
        val extractedPhone = extractPhoneDigitsFromCounterparty(rawCounterpartyName, upiVpa)
        if (extractedPhone != null) {
            for (contact in contacts) {
                val cleanDisplay = contact.displayName.trim()
                if (cleanDisplay.isEmpty()) continue
                val hasPhone = contact.phoneNumbers.any { rawNum ->
                    normalizeIndianPhone(rawNum) == extractedPhone
                }
                if (hasPhone) {
                    return ContactMatchResult(
                        matchedDisplayName = cleanDisplay,
                        reason = ContactMatchReason.EXACT_PHONE,
                    )
                }
            }
        }

        val candidateNames = buildCandidateNames(rawCounterpartyName, upiVpa)
        if (candidateNames.isEmpty()) return null

        // Never match obvious commercial brands or payment gateways against personal contacts
        if (candidateNames.any { isCommercialEntity(it) }) {
            return null
        }

        // 2. Exact normalized full-name match
        val normalizedContacts = contacts.mapNotNull { entry ->
            val clean = entry.displayName.trim()
            val norm = normalizeName(clean)
            if (clean.isEmpty() || norm.length < 3) null else Triple(clean, norm, norm.split(' ').filter { it.length >= 2 })
        }

        for (candidate in candidateNames) {
            if (candidate.length < 4) continue
            val exact = normalizedContacts.firstOrNull { (_, norm, _) -> norm == candidate }
            if (exact != null) {
                return ContactMatchResult(
                    matchedDisplayName = exact.first,
                    reason = ContactMatchReason.EXACT_NAME,
                )
            }
        }

        // 3. Multi-token match (requires >= 2 distinct words matching and unambiguous single contact)
        for (candidate in candidateNames) {
            val candTokens = candidate.split(' ').filter { it.length >= 2 }.toSet()
            if (candTokens.size < 2 || candidate.length < 6) continue
            val matches = normalizedContacts.filter { (_, _, contactTokens) ->
                if (contactTokens.size < 2) return@filter false
                val contactSet = contactTokens.toSet()
                val overlap = candTokens.intersect(contactSet)
                overlap.size >= 2 && (contactSet.all { it in candTokens } || candTokens.all { it in contactSet })
            }
            if (matches.size == 1) {
                return ContactMatchResult(
                    matchedDisplayName = matches.first().first,
                    reason = ContactMatchReason.MULTI_TOKEN_NAME,
                )
            }
        }

        return null
    }

    private fun buildCandidateNames(rawCounterpartyName: String?, upiVpa: String?): List<String> {
        val list = LinkedHashSet<String>()
        rawCounterpartyName?.let { raw ->
            val norm = normalizeName(raw)
            if (norm.length >= 3 && !norm.all { it.isDigit() || it == ' ' }) {
                list += norm
            }
        }
        upiVpa?.let { vpa ->
            val localPart = vpa.substringBefore('@')
            // Strip trailing numeric discriminator on consumer handles like "ravi.kumar92@okicici"
            val stripped = localPart.replace(Regex("""\d{1,4}$"""), "")
            val norm = normalizeName(stripped.replace('.', ' ').replace('_', ' '))
            if (norm.length >= 4 && !norm.all { it.isDigit() || it == ' ' }) {
                list += norm
            }
        }
        return list.toList()
    }

    private fun isCommercialEntity(normalizedCandidate: String): Boolean {
        if (normalizedCandidate in COMMERCIAL_EXCLUSION_TOKENS) return true
        return COMMERCIAL_EXCLUSION_TOKENS.any { token ->
            token.length >= 4 && Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(normalizedCandidate)
        }
    }
}
