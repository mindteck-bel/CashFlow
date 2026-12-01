package com.cashflow.core.intelligence

import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.sms.ParsedTransactionCandidate
import kotlin.math.abs

sealed interface DeduplicationVerdict {
    data object Unique : DeduplicationVerdict

    /**
     * Layer 2 (UTR/RRN) match: same transaction reported by two alerts (e.g. Bank SMS + UPI app).
     * Merge complementary fields into [existing] rather than creating a second transaction.
     */
    data class MergeByReference(
        val existing: FinancialTransaction,
        val merged: FinancialTransaction,
    ) : DeduplicationVerdict

    /**
     * Layer 3b cross-channel match: same transaction reported by both an SMS notification and a
     * UPI/wallet/bank app push notification within ±120s with identical amount, direction, and
     * compatible merchant across different source accounts.
     */
    data class MergeCrossChannel(
        val existing: FinancialTransaction,
        val merged: FinancialTransaction,
    ) : DeduplicationVerdict

    /**
     * Layer 3 (fuzzy window) exact twin on same account + amount + direction within ±120s
     * with compatible merchant descriptor -> suppress duplicate silently.
     */
    data class SuppressFuzzyDuplicate(
        val existing: FinancialTransaction,
    ) : DeduplicationVerdict

    /**
     * Layer 3 collision with divergent merchants -> save flagged for user review
     * (`ClarificationPromptReason.POSSIBLE_DUPLICATE`).
     */
    data class PossibleDuplicateNeedsReview(
        val existing: FinancialTransaction,
    ) : DeduplicationVerdict
}

/**
 * Deterministic 3-Layer Transaction Deduplication Engine (Section 6 Stage 6):
 * - Layer 1 (handled at SMS storage level): `(sender_address, body_sha256, received_minute_bucket)` + `android_sms_id`.
 * - Layer 2: UTR/RRN `referenceNumber` + exact `amountMinor` + `direction` within ±24h with field enrichment merge.
 * - Layer 3: Same `accountId` + exact `amountMinor` + `direction` within ±120s with merchant compatibility check.
 */
object DeduplicationEngine {

    const val REFERENCE_WINDOW_MS: Long = 24L * 60L * 60L * 1000L // ±24 hours
    const val FUZZY_WINDOW_MS: Long = 120_000L // ±120 seconds

    fun evaluate(
        candidate: ParsedTransactionCandidate,
        resolvedAccountId: String,
        existingByReference: List<FinancialTransaction>,
        recentWindowTransactions: List<FinancialTransaction>,
        nowEpochMs: Long,
    ): DeduplicationVerdict {
        // Layer 2: Exact reference number (UTR / RRN) match within ±24h
        val ref = candidate.referenceNumber?.trim()?.takeIf { it.length >= 6 }
        if (ref != null) {
            val refMatch = existingByReference.firstOrNull { existing ->
                existing.referenceNumber.equals(ref, ignoreCase = true) &&
                    existing.currency == candidate.currency &&
                    existing.amountMinor == candidate.amountMinor &&
                    existing.direction == candidate.direction &&
                    abs(existing.occurredAtEpochMs - candidate.occurredAtEpochMs) <= REFERENCE_WINDOW_MS
            }
            if (refMatch != null) {
                val merged = mergeComplementaryFields(refMatch, candidate, nowEpochMs)
                return DeduplicationVerdict.MergeByReference(existing = refMatch, merged = merged)
            }
        }

        // Layer 3: Same account + exact amount + direction within ±120 seconds.
        // Never collapse two transactions that carry distinct UTR/RRN reference numbers.
        val fuzzyMatch = recentWindowTransactions.firstOrNull { existing ->
            val existingRef = existing.referenceNumber?.trim()?.takeIf { it.length >= 6 }
            val hasConflictingReference =
                ref != null && existingRef != null && !existingRef.equals(ref, ignoreCase = true)
            !hasConflictingReference &&
                existing.accountId == resolvedAccountId &&
                existing.currency == candidate.currency &&
                existing.amountMinor == candidate.amountMinor &&
                existing.direction == candidate.direction &&
                abs(existing.occurredAtEpochMs - candidate.occurredAtEpochMs) <= FUZZY_WINDOW_MS
        }

        if (fuzzyMatch != null) {
            val existingNorm = MerchantNormalizer.normalizeDescriptor(fuzzyMatch.rawMerchantText)
            val candidateNorm = MerchantNormalizer.normalizeDescriptor(candidate.rawMerchantText)
            val merchantsCompatible = existingNorm.isEmpty() ||
                candidateNorm.isEmpty() ||
                existingNorm == candidateNorm ||
                existingNorm.contains(candidateNorm) ||
                candidateNorm.contains(existingNorm)

            return if (merchantsCompatible) {
                DeduplicationVerdict.SuppressFuzzyDuplicate(fuzzyMatch)
            } else {
                DeduplicationVerdict.PossibleDuplicateNeedsReview(fuzzyMatch)
            }
        }

        // Layer 3b: Cross-channel SMS + UPI/wallet app push deduplication within ±120 seconds.
        // Handles the common case where a Bank SMS alert resolves to "HDFC Bank ••••4821" with a UTR
        // and a Google Pay/PhonePe/Paytm push notification resolves to a UPI app account without UTR.
        val candidateNorm = MerchantNormalizer.normalizeDescriptor(candidate.rawMerchantText)
        if (candidateNorm.isNotEmpty()) {
            val crossChannelMatch = recentWindowTransactions.firstOrNull { existing ->
                val existingRef = existing.referenceNumber?.trim()?.takeIf { it.length >= 6 }
                val hasConflictingReference =
                    ref != null && existingRef != null && !existingRef.equals(ref, ignoreCase = true)
                val existingNorm = MerchantNormalizer.normalizeDescriptor(existing.rawMerchantText)
                val merchantsCompatible = existingNorm.isNotEmpty() && (
                    existingNorm == candidateNorm ||
                        existingNorm.contains(candidateNorm) ||
                        candidateNorm.contains(existingNorm)
                    )
                !hasConflictingReference &&
                    existing.accountId != resolvedAccountId &&
                    existing.currency == candidate.currency &&
                    existing.amountMinor == candidate.amountMinor &&
                    existing.direction == candidate.direction &&
                    abs(existing.occurredAtEpochMs - candidate.occurredAtEpochMs) <= FUZZY_WINDOW_MS &&
                    merchantsCompatible
            }
            if (crossChannelMatch != null) {
                val merged = mergeComplementaryFields(crossChannelMatch, candidate, nowEpochMs)
                return DeduplicationVerdict.MergeCrossChannel(
                    existing = crossChannelMatch,
                    merged = merged,
                )
            }
        }

        return DeduplicationVerdict.Unique
    }

    private fun mergeComplementaryFields(
        existing: FinancialTransaction,
        candidate: ParsedTransactionCandidate,
        nowEpochMs: Long,
    ): FinancialTransaction {
        val betterRawMerchant = when {
            existing.rawMerchantText.isNullOrBlank() -> candidate.rawMerchantText
            MerchantNormalizer.isAggregatorOnlyDescriptor(existing.rawMerchantText) &&
                !candidate.rawMerchantText.isNullOrBlank() &&
                !MerchantNormalizer.isAggregatorOnlyDescriptor(candidate.rawMerchantText) -> candidate.rawMerchantText
            else -> existing.rawMerchantText
        }
        val betterVpa = existing.recipientUpiVpa ?: candidate.upiVpa
        val betterReference = existing.referenceNumber ?: candidate.referenceNumber
        val betterDescription = existing.description ?: candidate.description
        return existing.copy(
            rawMerchantText = betterRawMerchant,
            recipientUpiVpa = betterVpa,
            referenceNumber = betterReference,
            description = betterDescription,
            updatedAtEpochMs = nowEpochMs,
        )
    }
}
