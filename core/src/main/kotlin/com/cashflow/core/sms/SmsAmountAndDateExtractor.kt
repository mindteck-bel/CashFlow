package com.cashflow.core.sms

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

/**
 * Decimal-safe monetary, date, account mask, UPI VPA, reference number, balance,
 * SHA-256 hash, and redacted snippet extractors for Indian & international SMS.
 *
 * Never parses money through IEEE-754 `Double` or `Float`.
 */
object SmsAmountAndDateExtractor {

    private val CURRENCY_AMOUNT_REGEX = Regex(
        """(?i)(?:(?<curr>INR|RS\.?|₹|USD|\$|EUR|€)\s*(?<amt1>\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)|(?<amt2>\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)\s*(?<curr2>INR|RS\.?|USD|EUR))\b""",
    )

    private val BALANCE_CLAUSE_REGEX = Regex(
        """(?i)(?:avl\.?\s*(?:bal(?:ance)?|lmt|limit)|available\s+(?:bal(?:ance)?|limit)|clear\s+bal(?:ance)?|closing\s+bal(?:ance)?|updated\s+bal(?:ance)?|account\s+bal(?:ance)?|a/c\s+bal(?:ance)?|bal(?:ance)?\s*(?:is|:|now))\s*(?:(?:[^.\n]{0,60}?\b(?:is|:)\s*)(?:INR|RS\.?|₹|USD|\$|EUR|€)\s*|(?:is|:)?\s*(?:INR|RS\.?|₹|USD|\$|EUR|€)?\s*)(\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)(?!\d)""",
    )

    private val ACCOUNT_MASK_REGEXES = listOf(
        Regex("""(?i)(?:a/c|acct|account|ac)\s*(?:no\.?|number|#)?\s*(?:ending(?:\s+(?:with|in))?\s*)?(?:[xX*•]{1,12})?(\d{3,4})\b"""),
        Regex("""(?i)(?:credit\s+card|debit\s+card|card)\s*(?:no\.?|#)?\s*(?:ending(?:\s+(?:with|in))?\s*)?(?:[xX*•]{1,12})?(\d{4})\b"""),
        Regex("""(?i)\b(?:xx+|x{2,}|\*{2,}|•{2,})(\d{3,4})\b"""),
    )

    private val UPI_VPA_REGEX = Regex(
        """\b([a-zA-Z0-9._-]{2,64}@[a-zA-Z][a-zA-Z0-9.-]{1,30})\b""",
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
    private val OTP_SCRUB_REGEX = Regex("""(?i)\b(otp|code|pin|cvv)\s*[:#-]?\s*\d{4,8}\b""")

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
        return results
    }

    /**
     * Extracts the primary transaction amount, excluding any amount that belongs strictly
     * inside an available/closing balance tail clause.
     */
    fun extractPrimaryTransactionAmount(text: String): ExtractedAmount? {
        val balanceMatch = BALANCE_CLAUSE_REGEX.find(text)
        val balanceRange = balanceMatch?.range
        val amounts = extractAllAmounts(text)
        return amounts.firstOrNull { amt ->
            balanceRange == null || amt.matchStart < balanceRange.first || amt.matchStart > balanceRange.last
        } ?: amounts.firstOrNull()
    }

    fun extractAvailableBalance(text: String): Pair<Long, CurrencyCode>? {
        val match = BALANCE_CLAUSE_REGEX.find(text) ?: return null
        val numToken = match.groupValues[1]
        val minor = parseMinorUnits(numToken) ?: return null
        val snippet = match.value
        val currency = when {
            snippet.contains("USD", ignoreCase = true) || snippet.contains("$") -> CurrencyCode.USD
            snippet.contains("EUR", ignoreCase = true) || snippet.contains("€") -> CurrencyCode.EUR
            else -> CurrencyCode.INR
        }
        return minor to currency
    }

    fun extractMaskedAccountSuffix(text: String): String? {
        for (regex in ACCOUNT_MASK_REGEXES) {
            val match = regex.find(text)
            if (match != null) {
                val digits = match.groupValues[1].filter { it.isDigit() }
                if (digits.length in 3..4) return digits
            }
        }
        return null
    }

    fun extractUpiVpa(text: String): String? {
        val match = UPI_VPA_REGEX.find(text) ?: return null
        val candidate = match.groupValues[1].lowercase(Locale.ROOT)
        // Exclude common email domains that appear in bank support footers (e.g., support@hdfcbank.com)
        if (candidate.endsWith(".com") || candidate.endsWith(".in") || candidate.endsWith(".co") || candidate.endsWith(".org")) {
            return null
        }
        return candidate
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
