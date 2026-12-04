package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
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
     * UPI/wallet/bank app push notification within ±5 minutes with identical amount, direction, and
     * compatible merchant/VPA/counterparty without conflicting UTRs.
     */
    data class MergeCrossChannel(
        val existing: FinancialTransaction,
        val merged: FinancialTransaction,
    ) : DeduplicationVerdict

    /**
     * Layer 3a same-account match with compatible merchants: enrich the existing row (e.g. fill
     * missing UPI app attribution / merchant / VPA) instead of creating a second ledger entry.
     */
    data class MergeSameAccount(
        val existing: FinancialTransaction,
        val merged: FinancialTransaction,
    ) : DeduplicationVerdict

    /**
     * Layer 3 (fuzzy window) exact twin on same account + amount + direction within ±120s
     * with no complementary fields to apply -> suppress duplicate silently.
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
 * - Layer 3a: Same `accountId` + exact `amountMinor` + `direction` within ±120s with merchant compatibility check.
 * - Layer 3b: Cross-channel Bank SMS + UPI/wallet push within ±5m with VPA/name/aggregator overlap check.
 *   Never collapses two transactions carrying distinct UTR/RRN reference numbers.
 */
object DeduplicationEngine {

    const val REFERENCE_WINDOW_MS: Long = 24L * 60L * 60L * 1000L // ±24 hours
    const val FUZZY_WINDOW_MS: Long = 120_000L // ±120 seconds (same account)
    const val CROSS_CHANNEL_WINDOW_MS: Long = 300_000L // ±5 minutes (SMS + UPI push)

    fun evaluate(
        candidate: ParsedTransactionCandidate,
        resolvedAccountId: String,
        existingByReference: List<FinancialTransaction>,
        recentWindowTransactions: List<FinancialTransaction>,
        nowEpochMs: Long,
        candidateSourceAppCode: String? = null,
        accountsById: Map<String, Account> = emptyMap(),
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
                val merged = mergeComplementaryFields(
                    existing = refMatch,
                    candidate = candidate,
                    resolvedAccountId = resolvedAccountId,
                    candidateSourceAppCode = candidateSourceAppCode,
                    nowEpochMs = nowEpochMs,
                    accountsById = accountsById,
                )
                return DeduplicationVerdict.MergeByReference(existing = refMatch, merged = merged)
            }
        }

        // Layer 3a: Same account + exact amount + direction within ±120 seconds.
        // Never collapse two transactions that carry distinct UTR/RRN reference numbers.
        val fuzzyMatch = recentWindowTransactions.firstOrNull { existing ->
            !hasConflictingReference(existing, ref) &&
                existing.accountId == resolvedAccountId &&
                existing.currency == candidate.currency &&
                existing.amountMinor == candidate.amountMinor &&
                existing.direction == candidate.direction &&
                abs(existing.occurredAtEpochMs - candidate.occurredAtEpochMs) <= FUZZY_WINDOW_MS
        }

        if (fuzzyMatch != null) {
            val existingNorm = MerchantNormalizer.normalizeDescriptor(
                fuzzyMatch.rawMerchantText ?: fuzzyMatch.counterpartyName ?: fuzzyMatch.recipientName,
            )
            val candidateNorm = MerchantNormalizer.normalizeDescriptor(
                candidate.rawMerchantText ?: candidate.counterpartyName,
            )
            val merchantsCompatible = existingNorm.isEmpty() ||
                candidateNorm.isEmpty() ||
                areCounterpartiesCompatible(fuzzyMatch, candidate, allowAggregatorPairing = false)

            return if (merchantsCompatible) {
                val merged = mergeComplementaryFields(
                    existing = fuzzyMatch,
                    candidate = candidate,
                    resolvedAccountId = resolvedAccountId,
                    candidateSourceAppCode = candidateSourceAppCode,
                    nowEpochMs = nowEpochMs,
                    accountsById = accountsById,
                )
                if (hasEnrichment(fuzzyMatch, merged)) {
                    DeduplicationVerdict.MergeSameAccount(existing = fuzzyMatch, merged = merged)
                } else {
                    DeduplicationVerdict.SuppressFuzzyDuplicate(fuzzyMatch)
                }
            } else {
                DeduplicationVerdict.PossibleDuplicateNeedsReview(fuzzyMatch)
            }
        }

        // Layer 3b: Cross-channel SMS + UPI/wallet/bank app push deduplication within ±5 minutes.
        // Handles Bank SMS ("HDFC Bank ••••4821", UTR present) + Google Pay/PhonePe/Paytm push
        // (UPI app or different account bucket, UTR absent or matching) without ever collapsing distinct UTRs.
        val crossChannelMatch = recentWindowTransactions.firstOrNull { existing ->
            if (hasConflictingReference(existing, ref)) return@firstOrNull false
            if (existing.accountId == resolvedAccountId) return@firstOrNull false
            if (existing.currency != candidate.currency) return@firstOrNull false
            if (existing.amountMinor != candidate.amountMinor) return@firstOrNull false
            if (existing.direction != candidate.direction) return@firstOrNull false

            val deltaMs = abs(existing.occurredAtEpochMs - candidate.occurredAtEpochMs)
            if (deltaMs > CROSS_CHANNEL_WINDOW_MS) return@firstOrNull false

            // Require at least one side to be missing a UTR (if both had the same UTR, Layer 2 already matched)
            // and compatible counterparty/merchant/VPA overlap
            areCounterpartiesCompatible(
                existing = existing,
                candidate = candidate,
                allowAggregatorPairing = deltaMs <= FUZZY_WINDOW_MS,
            )
        }
        if (crossChannelMatch != null) {
            val merged = mergeComplementaryFields(
                existing = crossChannelMatch,
                candidate = candidate,
                resolvedAccountId = resolvedAccountId,
                candidateSourceAppCode = candidateSourceAppCode,
                nowEpochMs = nowEpochMs,
                accountsById = accountsById,
            )
            return DeduplicationVerdict.MergeCrossChannel(
                existing = crossChannelMatch,
                merged = merged,
            )
        }

        return DeduplicationVerdict.Unique
    }

    private fun hasConflictingReference(
        existing: FinancialTransaction,
        candidateRef: String?,
    ): Boolean {
        if (candidateRef == null) return false
        val existingRef = existing.referenceNumber?.trim()?.takeIf { it.length >= 6 } ?: return false
        return !existingRef.equals(candidateRef, ignoreCase = true)
    }

    private fun areCounterpartiesCompatible(
        existing: FinancialTransaction,
        candidate: ParsedTransactionCandidate,
        allowAggregatorPairing: Boolean,
    ): Boolean {
        val existingVpa = MerchantNormalizer.normalizeVpa(existing.recipientUpiVpa)
        val candidateVpa = MerchantNormalizer.normalizeVpa(candidate.upiVpa)
        if (existingVpa != null && candidateVpa != null && existingVpa == candidateVpa) {
            return true
        }

        val existingName = MerchantNormalizer.normalizeDescriptor(
            existing.rawMerchantText ?: existing.counterpartyName ?: existing.recipientName,
        )
        val candidateName = MerchantNormalizer.normalizeDescriptor(
            candidate.rawMerchantText ?: candidate.counterpartyName,
        )

        // VPA local-part overlap with merchant/person name (e.g. "rahul.sharma@okicici" <-> "Rahul Sharma")
        val existingVpaLocal = existingVpa?.substringBefore('@')?.replace(Regex("[._\\-]+"), " ")?.trim()
        val candidateVpaLocal = candidateVpa?.substringBefore('@')?.replace(Regex("[._\\-]+"), " ")?.trim()
        if (!existingVpaLocal.isNullOrBlank() && candidateName.isNotEmpty() &&
            tokensOverlap(existingVpaLocal, candidateName)
        ) {
            return true
        }
        if (!candidateVpaLocal.isNullOrBlank() && existingName.isNotEmpty() &&
            tokensOverlap(candidateVpaLocal, existingName)
        ) {
            return true
        }

        if (existingName.isNotEmpty() && candidateName.isNotEmpty()) {
            if (existingName == candidateName ||
                existingName.contains(candidateName) ||
                candidateName.contains(existingName) ||
                tokensOverlap(existingName, candidateName)
            ) {
                return true
            }
            if (allowAggregatorPairing) {
                val existingAgg = MerchantNormalizer.isAggregatorOnlyDescriptor(existing.rawMerchantText)
                val candidateAgg = MerchantNormalizer.isAggregatorOnlyDescriptor(candidate.rawMerchantText)
                if (existingAgg xor candidateAgg) {
                    return true
                }
            }
        }
        return false
    }

    private fun tokensOverlap(a: String, b: String): Boolean {
        val tokensA = a.lowercase().split(Regex("\\s+")).filter { it.length >= 4 && it !in GENERIC_TOKENS }.toSet()
        val tokensB = b.lowercase().split(Regex("\\s+")).filter { it.length >= 4 && it !in GENERIC_TOKENS }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return false
        return tokensA.any { ta ->
            tokensB.any { tb -> ta == tb || (ta.length >= 5 && tb.startsWith(ta)) || (tb.length >= 5 && ta.startsWith(tb)) }
        }
    }

    private fun mergeComplementaryFields(
        existing: FinancialTransaction,
        candidate: ParsedTransactionCandidate,
        resolvedAccountId: String,
        candidateSourceAppCode: String?,
        nowEpochMs: Long,
        accountsById: Map<String, Account> = emptyMap(),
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
        val betterCounterparty = existing.counterpartyName ?: candidate.counterpartyName
        val betterNarration = existing.upiNarration ?: candidate.upiNarration
        val betterPrincipal = existing.principalMinor ?: candidate.principalMinor
        val betterInterest = existing.interestMinor ?: candidate.interestMinor
        val betterCategory = existing.messageCategory ?: candidate.messageCategory
        val betterSourceApp = existing.sourceAppCode ?: candidateSourceAppCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val betterAccountId = preferConfirmedAccountId(
            existingAccountId = existing.accountId,
            candidateResolvedAccountId = resolvedAccountId,
            accountsById = accountsById,
        )

        return existing.copy(
            accountId = betterAccountId,
            rawMerchantText = betterRawMerchant,
            recipientUpiVpa = betterVpa,
            referenceNumber = betterReference,
            description = betterDescription,
            counterpartyName = betterCounterparty,
            upiNarration = betterNarration,
            principalMinor = betterPrincipal,
            interestMinor = betterInterest,
            messageCategory = betterCategory,
            sourceAppCode = betterSourceApp,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    /**
     * Account preference for SMS↔UPI merge attribution.
     *
     * Rules (stable, documented):
     * 1. Prefer any confirmed account over the shared unconfirmed staging inbox.
     * 2. When both sides are confirmed, prefer bank/cash operating accounts over wallets
     *    (and wallets over other types) so the ledger reflects where money actually moved.
     * 3. On equal preference, keep the existing account id (first-seen stability).
     */
    fun preferConfirmedAccountId(
        existingAccountId: String,
        candidateResolvedAccountId: String,
        accountsById: Map<String, Account> = emptyMap(),
    ): String {
        val staging = AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID
        return when {
            existingAccountId == staging && candidateResolvedAccountId != staging ->
                candidateResolvedAccountId
            existingAccountId != staging && candidateResolvedAccountId == staging ->
                existingAccountId
            existingAccountId == candidateResolvedAccountId ->
                existingAccountId
            else -> {
                val existingRank = confirmedAccountPreferenceRank(accountsById[existingAccountId]?.accountType)
                val candidateRank = confirmedAccountPreferenceRank(accountsById[candidateResolvedAccountId]?.accountType)
                if (candidateRank < existingRank) candidateResolvedAccountId else existingAccountId
            }
        }
    }

    /** Lower rank = more preferred for cross-channel merge attribution. */
    fun confirmedAccountPreferenceRank(accountType: AccountType?): Int = when {
        accountType == null -> 100
        accountType.isBankAccount -> 0 // BANK / SAVINGS / SALARY / CURRENT / UPI_LINKED
        accountType == AccountType.CASH -> 1
        accountType == AccountType.WALLET -> 2
        accountType == AccountType.MEAL_BENEFIT -> 3
        else -> 50
    }

    private fun hasEnrichment(
        before: FinancialTransaction,
        after: FinancialTransaction,
    ): Boolean {
        return before.accountId != after.accountId ||
            before.rawMerchantText != after.rawMerchantText ||
            before.recipientUpiVpa != after.recipientUpiVpa ||
            before.referenceNumber != after.referenceNumber ||
            before.description != after.description ||
            before.counterpartyName != after.counterpartyName ||
            before.upiNarration != after.upiNarration ||
            before.principalMinor != after.principalMinor ||
            before.interestMinor != after.interestMinor ||
            before.messageCategory != after.messageCategory ||
            before.sourceAppCode != after.sourceAppCode
    }

    private val GENERIC_TOKENS = setOf(
        "india", "private", "limited", "services", "payments", "payment",
        "store", "online", "bank", "retail", "technologies", "solutions",
    )
}
