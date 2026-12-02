package com.cashflow.core.sms

import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.money.CurrencyCode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale

data class ExtractedAmount(
    val amountMinor: Long,
    val currency: CurrencyCode,
    val matchStart: Int,
    val matchEnd: Int,
)

data class ExtractedAmounts(
    val allAmounts: List<ExtractedAmount>,
    val primaryTransactionAmount: ExtractedAmount?,
    val availableBalance: Pair<Long, CurrencyCode>?,
    val availableCreditLimit: Pair<Long, CurrencyCode>?,
    val totalDue: Pair<Long, CurrencyCode>?,
    val minimumDue: Pair<Long, CurrencyCode>?,
    val principalMinor: Long?,
    val interestMinor: Long?,
)

data class ExtractedAccountMasks(
    val subjectMask: String?,
    val beneficiaryMask: String?,
)

/**
 * Decimal-safe monetary, multi-amount disambiguation, date, subject/beneficiary account mask,
 * UPI VPA, UPI narration, reference number, balance/limit, SHA-256 hash, and redacted snippet
 * extractors for Indian & international financial messages.
 *
 * Never parses money through IEEE-754 `Double` or `Float`.
 */
object SmsAmountAndDateExtractor {

    private const val AMOUNT_PATTERN = """(\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)"""
    private const val CURRENCY_PATTERN = """(?:INR|RS\.?|₹|USD|\$|EUR|€)"""

    private val CURRENCY_AMOUNT_REGEX = Regex(
        """(?i)(?:(?<curr>INR|RS\.?|₹|USD|\$|EUR|€)\s*(?<amt1>\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)|(?<amt2>\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?<curr2>INR|RS\.?|USD|EUR))\b""",
    )

    // Indian bank SMS fallback for real-world formats that omit Rs./INR/₹ after an explicit
    // bank debit/credit verb (e.g., SBI UPI: "A/C X1234 credited by 10.0 on date 01Dec26" or
    // "debited by 500.00"). Strictly anchored to bank settlement verbs so dates, masks, OTPs,
    // and reference numbers are never mistaken for amounts.
    private val BARE_BANK_VERB_AMOUNT_REGEX = Regex(
        """(?i)\b(?:credited\s+(?:by|with|for)|debited\s+(?:by|with|for)|auto[- ]?debited\s+(?:by|for)|deposited\s+(?:with|by))\s+(?<amt>\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d{1,7}(?:\.\d{1,2})?)(?![\d/-])""",
    )

    // Bank / wallet available balance ONLY (strictly excludes credit card `Avl Lmt` / credit limit)
    private val BANK_BALANCE_CLAUSE_REGEX = Regex(
        """(?i)(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|clear\s+bal(?:ance)?|closing\s+bal(?:ance)?|updated\s+bal(?:ance)?|account\s+bal(?:ance)?|a/c\s+bal(?:ance)?|wallet\s+bal(?:ance)?|bal(?:ance)?\s*(?:is|:|now))\s*(?:(?:[^.\n]{0,60}?\b(?:is|:)\s*)$CURRENCY_PATTERN\s*|(?:is|:)?\s*$CURRENCY_PATTERN?\s*)$AMOUNT_PATTERN(?!\d)""",
    )

    // Credit card available credit limit ONLY (never merged into bank available balance)
    private val CREDIT_LIMIT_CLAUSE_REGEX = Regex(
        """(?i)(?:avl\.?\s*(?:credit\s+)?(?:lmt|limit)|available\s+(?:credit\s+)?(?:lmt|limit)|remaining\s+(?:credit\s+)?(?:lmt|limit)|credit\s+(?:lmt|limit)\s*(?:available|left|remaining)?\s*(?:is|:)?|total\s+credit\s+limit)\s*(?:(?:[^.\n]{0,40}?\b(?:is|:)\s*)$CURRENCY_PATTERN\s*|(?:is|:)?\s*$CURRENCY_PATTERN?\s*)$AMOUNT_PATTERN(?!\d)""",
    )

    private val TOTAL_DUE_CLAUSE_REGEX = Regex(
        """(?i)(?:total\s+(?:amount\s+)?due|total\s+outst(?:anding)?|outstanding\s+(?:bal(?:ance)?|amt|amount)|tad|amount\s+due)\s*(?:is|:|=)?\s*$CURRENCY_PATTERN?\s*$AMOUNT_PATTERN(?!\d)""",
    )

    private val MIN_DUE_CLAUSE_REGEX = Regex(
        """(?i)(?:min(?:imum)?\s+(?:amount\s+)?due|mad)\s*(?:is|:|=)?\s*$CURRENCY_PATTERN?\s*$AMOUNT_PATTERN(?!\d)""",
    )

    private val PRINCIPAL_CLAUSE_REGEX = Regex(
        """(?i)\bprincipal\s*(?:amt|amount)?\s*(?:is|:|=|-|of)?\s*$CURRENCY_PATTERN?\s*$AMOUNT_PATTERN(?!\d)""",
    )

    private val INTEREST_CLAUSE_REGEX = Regex(
        """(?i)\binterest\s*(?:amt|amount)?\s*(?:is|:|=|-|of)?\s*$CURRENCY_PATTERN?\s*$AMOUNT_PATTERN(?!\d)""",
    )

    private val SECONDARY_FEE_OR_REWARD_CLAUSE_REGEX = Regex(
        """(?i)\b(?:convenience\s+fee|processing\s+fee|forex\s+markup|markup\s+fee|service\s+charge|gst|cgst|sgst|igst|tax|reward\s+(?:points?\s+)?worth|cashback\s+of|save\s+up\s+to|up\s+to|upto)\s*(?:is|:|=|of)?\s*$CURRENCY_PATTERN\s*$AMOUNT_PATTERN(?!\d)""",
    )

    // Verb proximity check to select the settled transaction amount when multiple amounts exist
    private val PRIMARY_TXN_VERB_NEAR_REGEX = Regex(
        """(?i)\b(?:debited|credited|loaded|reloaded|topped\s+up|spent|paid|withdrawn|deducted|received|deposited|transferred|charged|purchased|sent|refunded|reversed|auto[- ]?debited|auto[- ]?paid|disbursed|payment\s+of|debit\s+of|credit\s+of|transfer\s+of)\b""",
    )

    private val ACCOUNT_MASK_CANDIDATE_REGEX = Regex(
        """(?i)(?:(?:a/c|acct|account|ac)\s*(?:no\.?|number|#)?\s*(?:ending(?:\s+(?:with|in))?\s*)?(?:[xX*•]{1,12})?(\d{3,4})\b|(?:credit\s+card|debit\s+card|prepaid\s+card|meal\s+card|food\s+card|benefit\s+card|card)\s*(?:no\.?|#)?\s*(?:ending(?:\s+(?:with|in))?\s*)?(?:[xX*•]{1,12})?(\d{4})\b|\b(?:xx+|x{2,}|\*{2,}|•{2,})(\d{3,4})\b)""",
    )

    private val BENEFICIARY_MASK_PREFIX_REGEX = Regex(
        """(?i)(?:beneficiary|payee|recipient|receiver|destination|dest\.?|trf\s+to|transferred\s+to|credited\s+to\s+beneficiary|credit\s+to\s+beneficiary)\s*(?:[a-z]+\s+){0,3}$""",
    )

    private val TO_MASK_PREFIX_REGEX = Regex(
        """(?i)\b(?:to|into)\s+(?:[a-z]+\s+){0,2}$""",
    )

    private val FROM_MASK_PREFIX_REGEX = Regex(
        """(?i)\b(?:from|debited\s+from|paid\s+from|withdrawn\s+from|deducted\s+from)\s+(?:your\s+)?(?:[a-z]+\s+){0,3}$""",
    )

    private val OWNER_MASK_PREFIX_REGEX = Regex(
        """(?i)\b(?:your|my|spent\s+on|used\s+on|charged\s+on|loaded\s+(?:to|into|on)\s+(?:your\s+)?|on\s+(?:your\s+)?(?:[a-z]+\s+){0,2}(?:credit|debit|prepaid|meal|food|benefit)?\s*card|credited\s+to\s+(?:your\s+)?|deposited\s+(?:in|to)\s+your|refunded\s+to\s+(?:your\s+)?|reversed\s+to\s+(?:your\s+)?)\s*(?:[a-z]+\s+){0,3}$""",
    )

    private val UPI_VPA_REGEX = Regex(
        """\b([a-zA-Z0-9._-]{2,64}@[a-zA-Z][a-zA-Z0-9.-]{1,30})\b""",
    )

    private val UPI_NARRATION_PATTERNS = listOf(
        Regex("""(?i)\b(?:remarks?|narration|note|msg|message|desc(?:ription)?)\s*[:\-]\s*([^.;\n]{2,80})"""),
        Regex("""(?i)(?:for|note|remark)\s+"([^"]{2,80})""""),
        Regex("""-\s*"([^"]{2,80})""""),
        // NPCI slash format: UPI/DR/123456789012/MERCHANT/BANKCODE/REMARK
        Regex("""(?i)UPI/(?:DR|CR|P2M|P2A)/\d{6,20}/[^/\n]{2,45}/[A-Z0-9]{3,16}/([^/.;\n]{2,60})"""),
    )

    private val IGNORED_UPI_NARRATION_TOKENS = setOf(
        "upi", "na", "n/a", "none", "null", "payment", "pay", "transfer", "sent", "paid",
        "ok", "imps", "neft", "rtgs", "p2p", "p2m", "p2a", "dr", "cr", "upi payment",
    )

    private val REFERENCE_REGEXES = listOf(
        Regex("""(?i)(?:utr|rrn|upi\s*ref(?:\s*no\.?)?|ref(?:\s*no\.?|\s*id|#)?|txn\s*id|im?ps\s*ref)\s*[:#-]?\s*([A-Z0-9]{8,22})\b"""),
        Regex("""(?i)UPI/(?:DR|CR|P2M|P2A)/(\d{10,16})\b"""),
    )

    // Date patterns ordered from most specific to shortest
    private val DATE_CANDIDATE_REGEXES = listOf(
        Regex("""\b(\d{4}-\d{2}-\d{2})\b"""),
        Regex("""\b(\d{1,2}[-/][A-Za-z]{3}[-/]\d{2,4})\b"""),
        Regex("""\b(\d{1,2}\s+[A-Za-z]{3}\s+\d{2,4})\b"""),
        Regex("""\b(\d{1,2}[A-Za-z]{3}\d{2,4})\b"""),
        Regex("""\b([A-Za-z]{3}\s+\d{1,2},\s*\d{4})\b"""),
        Regex("""\b(\d{1,2}[-/]\d{1,2}[-/]\d{2,4})\b"""),
    )

    private val DATE_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        formatter("d-MMM-yyyy"),
        formatter("d/MMM/yyyy"),
        formatter("d-MMM-yy"),
        formatter("d/MMM/yy"),
        formatter("d MMM yyyy"),
        formatter("d MMM yy"),
        formatter("dMMMyyyy"),
        formatter("dMMMyy"),
        formatter("MMM d, yyyy"),
        formatter("d-M-yyyy"),
        formatter("d/M/yyyy"),
        formatter("d-M-yy"),
        formatter("d/M/yy"),
    )

    private val LONG_DIGIT_SCRUB_REGEX = Regex("""\b\d{6,}\b""")
    private val OTP_SCRUB_REGEX = Regex("""(?i)\b(otp|code|pin|cvv|hsp|passcode)\s*[:#-]?\s*\d{4,8}\b""")

    private fun formatter(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)

    fun normalizeWhitespace(text: String): String =
        text.replace('\u00A0', ' ')
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("[ \t]+"), " ")
            .trim()

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.toString()
    }

    /**
     * Parses a decimal amount string (with optional Indian or Western commas) directly into
     * exact minor-unit `Long` (e.g. `"1,25,000.50"` -> `12_500_050L`, `"350"` -> `35_000L`).
     */
    fun parseMinorUnits(rawNumber: String): Long? {
        val cleaned = rawNumber.replace(",", "").trim()
        if (cleaned.isEmpty()) return null
        val dotIndex = cleaned.indexOf('.')
        return try {
            if (dotIndex < 0) {
                val major = cleaned.toLong()
                if (major < 0L) return null
                Math.multiplyExact(major, 100L)
            } else {
                val majorStr = cleaned.substring(0, dotIndex).ifEmpty { "0" }
                val fracRaw = cleaned.substring(dotIndex + 1)
                if (fracRaw.length > 2 || fracRaw.any { !it.isDigit() }) return null
                val major = majorStr.toLong()
                val frac = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 10L
                    2 -> fracRaw.toLong()
                    else -> return null
                }
                if (major < 0L) return null
                Math.addExact(Math.multiplyExact(major, 100L), frac)
            }
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun resolveCurrency(token: String?): CurrencyCode {
        val norm = token?.trim()?.uppercase()?.trimEnd('.') ?: return CurrencyCode.INR
        return when (norm) {
            "INR", "RS", "₹" -> CurrencyCode.INR
            "USD", "$" -> CurrencyCode.USD
            "EUR", "€" -> CurrencyCode.EUR
            else -> CurrencyCode.INR
        }
    }

    private fun resolveCurrencyFromSnippet(snippet: String): CurrencyCode = when {
        snippet.contains("USD", ignoreCase = true) || snippet.contains("$") -> CurrencyCode.USD
        snippet.contains("EUR", ignoreCase = true) || snippet.contains("€") -> CurrencyCode.EUR
        else -> CurrencyCode.INR
    }

    fun extractAllAmounts(text: String): List<ExtractedAmount> {
        val results = mutableListOf<ExtractedAmount>()
        for (match in CURRENCY_AMOUNT_REGEX.findAll(text)) {
            val currToken = match.groups["curr"]?.value ?: match.groups["curr2"]?.value
            val amtToken = match.groups["amt1"]?.value ?: match.groups["amt2"]?.value ?: continue
            val minor = parseMinorUnits(amtToken) ?: continue
            if (minor > 0L) {
                results += ExtractedAmount(
                    amountMinor = minor,
                    currency = resolveCurrency(currToken),
                    matchStart = match.range.first,
                    matchEnd = match.range.last + 1,
                )
            }
        }
        if (results.isEmpty()) {
            for (match in BARE_BANK_VERB_AMOUNT_REGEX.findAll(text)) {
                val amtGroup = match.groups["amt"] ?: continue
                val minor = parseMinorUnits(amtGroup.value) ?: continue
                if (minor > 0L) {
                    results += ExtractedAmount(
                        amountMinor = minor,
                        currency = CurrencyCode.INR,
                        matchStart = amtGroup.range.first,
                        matchEnd = amtGroup.range.last + 1,
                    )
                }
            }
        }
        return results
    }

    /**
     * Disambiguates all monetary values present in a message so the primary transaction amount
     * is never confused with available bank balance, available credit limit, total/min due,
     * principal/interest breakdown, or secondary fee/cashback amounts.
     */
    fun extractStructuredAmounts(text: String): ExtractedAmounts {
        val allAmounts = extractAllAmounts(text)

        val balanceMatch = BANK_BALANCE_CLAUSE_REGEX.find(text)
        val availableBalance = balanceMatch?.let { m ->
            parseMinorUnits(m.groupValues[1])?.let { it to resolveCurrencyFromSnippet(m.value) }
        }

        val creditLimitMatch = CREDIT_LIMIT_CLAUSE_REGEX.find(text)
        val availableCreditLimit = creditLimitMatch?.let { m ->
            parseMinorUnits(m.groupValues[1])?.let { it to resolveCurrencyFromSnippet(m.value) }
        }

        val totalDueMatch = TOTAL_DUE_CLAUSE_REGEX.find(text)
        val totalDue = totalDueMatch?.let { m ->
            parseMinorUnits(m.groupValues[1])?.let { it to resolveCurrencyFromSnippet(m.value) }
        }

        val minDueMatch = MIN_DUE_CLAUSE_REGEX.find(text)
        val minimumDue = minDueMatch?.let { m ->
            parseMinorUnits(m.groupValues[1])?.let { it to resolveCurrencyFromSnippet(m.value) }
        }

        val principalMatch = PRINCIPAL_CLAUSE_REGEX.find(text)
        val principalMinor = principalMatch?.let { parseMinorUnits(it.groupValues[1]) }

        val interestMatch = INTEREST_CLAUSE_REGEX.find(text)
        val interestMinor = interestMatch?.let { parseMinorUnits(it.groupValues[1]) }

        val hardExcludedRanges = listOfNotNull(
            balanceMatch?.range,
            creditLimitMatch?.range,
            totalDueMatch?.range,
            minDueMatch?.range,
            principalMatch?.range,
            interestMatch?.range,
        )

        val softExcludedRanges = SECONDARY_FEE_OR_REWARD_CLAUSE_REGEX.findAll(text).map { it.range }.toList()

        fun ExtractedAmount.insideAny(ranges: List<IntRange>): Boolean =
            ranges.any { range -> matchStart >= range.first && matchStart <= range.last }

        val nonBalanceAmounts = allAmounts.filterNot { it.insideAny(hardExcludedRanges) }
        val strictCandidates = nonBalanceAmounts.filterNot { it.insideAny(softExcludedRanges) }

        val primaryCandidates = strictCandidates.ifEmpty { nonBalanceAmounts }
        val primary = pickClosestToSettledVerb(text, primaryCandidates)

        return ExtractedAmounts(
            allAmounts = allAmounts,
            primaryTransactionAmount = primary,
            availableBalance = availableBalance,
            availableCreditLimit = availableCreditLimit,
            totalDue = totalDue,
            minimumDue = minimumDue,
            principalMinor = principalMinor,
            interestMinor = interestMinor,
        )
    }

    private fun pickClosestToSettledVerb(
        text: String,
        candidates: List<ExtractedAmount>,
    ): ExtractedAmount? {
        if (candidates.size <= 1) return candidates.firstOrNull()
        val verbMatches = PRIMARY_TXN_VERB_NEAR_REGEX.findAll(text).toList()
        if (verbMatches.isEmpty()) return candidates.first()

        var best: ExtractedAmount = candidates.first()
        var bestDistance = Int.MAX_VALUE
        for (candidate in candidates) {
            val dist = verbMatches.minOf { verb ->
                when {
                    candidate.matchStart >= verb.range.last -> candidate.matchStart - verb.range.last
                    verb.range.first >= candidate.matchEnd -> verb.range.first - candidate.matchEnd
                    else -> 0
                }
            }
            if (dist < bestDistance) {
                bestDistance = dist
                best = candidate
            }
        }
        return best
    }

    /**
     * Extracts the primary transaction amount, strictly excluding available balance,
     * available credit limit, total/min due, principal/interest breakdown, and secondary clauses.
     */
    fun extractPrimaryTransactionAmount(text: String): ExtractedAmount? =
        extractStructuredAmounts(text).primaryTransactionAmount

    fun extractAvailableBalance(text: String): Pair<Long, CurrencyCode>? =
        extractStructuredAmounts(text).availableBalance

    fun extractAvailableCreditLimit(text: String): Pair<Long, CurrencyCode>? =
        extractStructuredAmounts(text).availableCreditLimit

    /**
     * Separates the owner's subject account mask (e.g., `from A/c XX4821`, `Your A/c XX4821`,
     * `Credit Card ending 8899`) from any counterparty/beneficiary account mask
     * (`to beneficiary A/c XX9988`, `credited to A/c XX9988` on a debit alert).
     */
    fun extractAccountMasks(
        text: String,
        direction: TransactionDirection? = null,
    ): ExtractedAccountMasks {
        data class MaskMatch(
            val digits: String,
            val start: Int,
            val isOwnerExplicit: Boolean,
            val isBeneficiaryExplicit: Boolean,
            val isFromContext: Boolean,
            val isToContext: Boolean,
        )

        val matches = mutableListOf<MaskMatch>()
        for (match in ACCOUNT_MASK_CANDIDATE_REGEX.findAll(text)) {
            val rawDigits = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: continue
            val digits = rawDigits.filter { it.isDigit() }
            if (digits.length !in 3..4) continue
            val prefixStart = (match.range.first - 40).coerceAtLeast(0)
            val prefix = text.substring(prefixStart, match.range.first)

            val isBeneficiary = BENEFICIARY_MASK_PREFIX_REGEX.containsMatchIn(prefix)
            val isOwner = !isBeneficiary && OWNER_MASK_PREFIX_REGEX.containsMatchIn(prefix)
            val isFrom = !isBeneficiary && FROM_MASK_PREFIX_REGEX.containsMatchIn(prefix)
            val isTo = !isBeneficiary && !isOwner && TO_MASK_PREFIX_REGEX.containsMatchIn(prefix)

            matches += MaskMatch(
                digits = digits,
                start = match.range.first,
                isOwnerExplicit = isOwner,
                isBeneficiaryExplicit = isBeneficiary,
                isFromContext = isFrom,
                isToContext = isTo,
            )
        }

        if (matches.isEmpty()) return ExtractedAccountMasks(subjectMask = null, beneficiaryMask = null)

        var subject: MaskMatch? = null
        var beneficiary: MaskMatch? = null

        when (direction) {
            TransactionDirection.DEBIT -> {
                subject = matches.firstOrNull { it.isFromContext || it.isOwnerExplicit }
                    ?: matches.firstOrNull { !it.isBeneficiaryExplicit && !it.isToContext }
                beneficiary = matches.firstOrNull {
                    it != subject && (it.isBeneficiaryExplicit || it.isToContext)
                }
            }
            TransactionDirection.CREDIT -> {
                subject = matches.firstOrNull { it.isOwnerExplicit || it.isToContext }
                    ?: matches.firstOrNull { !it.isBeneficiaryExplicit && !it.isFromContext }
                beneficiary = matches.firstOrNull {
                    it != subject && (it.isBeneficiaryExplicit || it.isFromContext)
                }
            }
            null -> {
                subject = matches.firstOrNull { it.isOwnerExplicit || it.isFromContext }
                    ?: matches.firstOrNull { !it.isBeneficiaryExplicit && !it.isToContext }
                    ?: matches.firstOrNull { !it.isBeneficiaryExplicit }
                beneficiary = matches.firstOrNull {
                    it != subject && (it.isBeneficiaryExplicit || it.isToContext)
                }
            }
        }

        // Guard: never emit a mask explicitly marked as beneficiary/payee as the owner's subject mask
        val resolvedSubject = subject?.takeUnless { it.isBeneficiaryExplicit }?.digits
        val resolvedBeneficiary = beneficiary?.digits?.takeUnless { it == resolvedSubject }
        return ExtractedAccountMasks(
            subjectMask = resolvedSubject,
            beneficiaryMask = resolvedBeneficiary,
        )
    }

    fun extractMaskedAccountSuffix(
        text: String,
        direction: TransactionDirection? = null,
    ): String? = extractAccountMasks(text, direction).subjectMask

    fun extractUpiVpa(text: String): String? {
        val match = UPI_VPA_REGEX.find(text) ?: return null
        val candidate = match.groupValues[1].lowercase(Locale.ROOT)
        // Exclude common email domains that appear in bank support footers (e.g., support@hdfcbank.com)
        if (candidate.endsWith(".com") || candidate.endsWith(".in") || candidate.endsWith(".co") || candidate.endsWith(".org")) {
            return null
        }
        return candidate
    }

    fun extractUpiNarration(text: String): String? {
        for (regex in UPI_NARRATION_PATTERNS) {
            val match = regex.find(text) ?: continue
            val cleaned = match.groupValues[1]
                .replace(Regex("""(?i)\b(?:avl\.?\s*bal|ref(?:\s*no\.?)?|utr|rrn|not\s+you|call\s+1800).*$"""), "")
                .trim(' ', '-', ':', ';', '.', ',', '"', '\'')
            if (cleaned.length < 2) continue
            if (cleaned.lowercase(Locale.ROOT) in IGNORED_UPI_NARRATION_TOKENS) continue
            if (cleaned.all { it.isDigit() }) continue
            return cleaned.take(80)
        }
        return null
    }

    fun extractReferenceNumber(text: String): String? {
        for (regex in REFERENCE_REGEXES) {
            val match = regex.find(text)
            if (match != null) {
                return match.groupValues[1].trim()
            }
        }
        return null
    }

    fun extractLocalDate(
        text: String,
        fallbackEpochMs: Long,
        zoneId: ZoneId = ZoneId.of("Asia/Kolkata"),
    ): Pair<String, Long> {
        for (regex in DATE_CANDIDATE_REGEXES) {
            for (match in regex.findAll(text)) {
                val raw = match.groupValues[1].trim()
                val parsed = parseDateString(raw)
                if (parsed != null && parsed.year in 2015..2040) {
                    val fallbackInstant = Instant.ofEpochMilli(fallbackEpochMs)
                    val fallbackDate = fallbackInstant.atZone(zoneId).toLocalDate()
                    val epochMs = if (parsed == fallbackDate) {
                        fallbackEpochMs
                    } else {
                        parsed.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    }
                    return parsed.toString() to epochMs
                }
            }
        }
        val fallbackDate = Instant.ofEpochMilli(fallbackEpochMs).atZone(zoneId).toLocalDate()
        return fallbackDate.toString() to fallbackEpochMs
    }

    private fun parseDateString(raw: String): LocalDate? {
        for (fmt in DATE_FORMATTERS) {
            try {
                val accessor = fmt.parse(raw)
                val year = accessor.get(ChronoField.YEAR)
                val normalizedYear = if (year < 100) 2000 + year else year
                val month = accessor.get(ChronoField.MONTH_OF_YEAR)
                val day = accessor.get(ChronoField.DAY_OF_MONTH)
                return LocalDate.of(normalizedYear, month, day)
            } catch (_: Throwable) {
                // Try next pattern
            }
        }
        return null
    }

    /**
     * Produces a minimal redacted snippet (<= 160 chars) suitable for audit display:
     * removes OTPs, long numeric identifiers (full account/card numbers/phone numbers),
     * and preserves only high-level transaction summary context.
     */
    fun buildRedactedSnippet(normalizedBody: String, maxLength: Int = 160): String {
        val singleLine = normalizedBody.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        val scrubbedOtp = OTP_SCRUB_REGEX.replace(singleLine) { "${it.groupValues[1]} [REDACTED]" }
        val scrubbedDigits = LONG_DIGIT_SCRUB_REGEX.replace(scrubbedOtp) { match ->
            val digits = match.value
            if (digits.length >= 8) "****${digits.takeLast(4)}" else "******"
        }
        return if (scrubbedDigits.length <= maxLength) {
            scrubbedDigits
        } else {
            scrubbedDigits.take(maxLength - 1).trimEnd() + "…"
        }
    }
}
