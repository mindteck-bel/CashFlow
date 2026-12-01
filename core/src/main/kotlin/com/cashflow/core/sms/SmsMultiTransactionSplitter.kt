package com.cashflow.core.sms

/**
 * Stage 3: Multi-transaction SMS splitter.
 *
 * Detects consolidated bank alerts that report multiple independent transactions in a single SMS
 * (e.g., line-separated or numbered/semicolon-separated debit/credit clauses) while ensuring
 * single-transaction alerts with an `Avl Bal` tail are NEVER erroneously split.
 */
object SmsMultiTransactionSplitter {

    private val TXN_VERB_REGEX = Regex(
        """(?i)\b(?:debited|credited|spent|paid|withdrawn|deducted|received|deposited|transferred|charged|refunded|reversed|upi/dr|upi/cr)\b""",
    )

    private val NUMBERED_ITEM_SPLIT_REGEX = Regex("""(?=(?:^|\n|\s)\d+\)\s)""")

    fun splitSegments(normalizedBody: String): List<String> {
        // 1. Check line-by-line split when 2+ lines independently carry a transaction verb + amount
        val lines = normalizedBody.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (lines.size >= 2) {
            val txnLines = lines.filter { hasIndependentTransaction(it) }
            if (txnLines.size >= 2) {
                return txnLines
            }
        }

        // 2. Check numbered inline items like "1) Rs 200 debited ... 2) Rs 450 credited ..."
        val numberedParts = normalizedBody.split(NUMBERED_ITEM_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (numberedParts.size >= 2 && numberedParts.count { hasIndependentTransaction(it) } >= 2) {
            return numberedParts.filter { hasIndependentTransaction(it) }
        }

        // 3. Check semicolon-separated distinct transactions (excluding trailing Avl Bal clauses)
        val semiParts = normalizedBody.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (semiParts.size >= 2) {
            val txnParts = semiParts.filter { hasIndependentTransaction(it) }
            if (txnParts.size >= 2) {
                return txnParts
            }
        }

        return listOf(normalizedBody)
    }

    private fun hasIndependentTransaction(segment: String): Boolean {
        if (!TXN_VERB_REGEX.containsMatchIn(segment)) return false
        return SmsAmountAndDateExtractor.extractPrimaryTransactionAmount(segment) != null
    }
}
