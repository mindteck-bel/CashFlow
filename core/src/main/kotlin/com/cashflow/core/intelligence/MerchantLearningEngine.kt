package com.cashflow.core.intelligence

import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.TransactionType
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.time.WallClock
import java.util.UUID

sealed interface LearningEligibility {
    data class Eligible(
        val normalizedKey: String,
        val matchField: MerchantRuleMatchField,
        val defaultRememberChecked: Boolean,
        val displayLabel: String,
    ) : LearningEligibility

    data class OptInScopedOnly(
        val normalizedVpa: String,
        val defaultRememberChecked: Boolean = false,
        val reason: String,
    ) : LearningEligibility

    data class BlockedAggregator(
        val aggregatorName: String,
        val reason: String,
    ) : LearningEligibility

    data class NotEligible(
        val reason: String,
    ) : LearningEligibility
}

data class LearningResult(
    val merchant: Merchant?,
    val createdAlias: MerchantAlias?,
    val createdRule: MerchantRule?,
    val blockedReason: String? = null,
)

/**
 * Local Merchant Learning & Rule Management Engine (Section 7.3).
 *
 * Enforces anti-over-generalization guards:
 * - Payment aggregators (`isAggregator = true`, e.g., Razorpay, PayU, BillDesk, Cashfree)
 *   NEVER auto-create broad merchant rules unless scoped to a specific sub-merchant or unique VPA.
 * - Personal P2P UPI VPAs (`rahul.sharma@okicici`) default to saving contact name only, requiring
 *   explicit opt-in (and optional amount bounds) before creating a category rule.
 * - 100% local, zero external AI, full user edit/toggle/delete support.
 */
class MerchantLearningEngine(
    private val merchantRepository: MerchantRepository,
    private val wallClock: WallClock,
) {
    fun evaluateEligibility(
        rawMerchantText: String?,
        upiVpa: String?,
        existingMerchant: Merchant? = null,
    ): LearningEligibility {
        val normVpa = MerchantNormalizer.normalizeVpa(upiVpa)
        val subMerchant = MerchantNormalizer.extractSubMerchantFromGateway(rawMerchantText)
        val normDesc = subMerchant ?: MerchantNormalizer.normalizeDescriptor(rawMerchantText)

        // Guard 1: Payment aggregator without specific sub-merchant or unique VPA
        val isAggregator = existingMerchant?.isAggregator == true ||
            (subMerchant == null && MerchantNormalizer.isAggregatorOnlyDescriptor(rawMerchantText))
        if (isAggregator) {
            if (normVpa != null && !MerchantNormalizer.looksLikePersonalP2pVpa(normVpa) &&
                !MerchantNormalizer.KNOWN_AGGREGATOR_TOKENS.any { normVpa.substringBefore('@') == it }
            ) {
                return LearningEligibility.Eligible(
                    normalizedKey = normVpa,
                    matchField = MerchantRuleMatchField.UPI_VPA,
                    defaultRememberChecked = false,
                    displayLabel = normVpa,
                )
            }
            return LearningEligibility.BlockedAggregator(
                aggregatorName = existingMerchant?.canonicalName ?: rawMerchantText.orEmpty().ifBlank { "Payment Gateway" },
                reason = "Payment aggregators serve many unrelated merchants; category applies to this transaction only.",
            )
        }

        // Guard 2: Personal P2P UPI VPA (never auto-checked)
        if (normVpa != null && MerchantNormalizer.looksLikePersonalP2pVpa(normVpa)) {
            return LearningEligibility.OptInScopedOnly(
                normalizedVpa = normVpa,
                defaultRememberChecked = false,
                reason = "Personal UPI transfers can have different purposes each time; opt in only for fixed recurring payments.",
            )
        }

        // Commercial merchant with branded VPA or clean descriptor
        if (normDesc.length >= 2) {
            return LearningEligibility.Eligible(
                normalizedKey = normDesc,
                matchField = MerchantRuleMatchField.MERCHANT_NORMALIZED,
                defaultRememberChecked = true,
                displayLabel = rawMerchantText?.trim()?.takeIf { it.isNotEmpty() } ?: normDesc,
            )
        }

        if (normVpa != null) {
            return LearningEligibility.Eligible(
                normalizedKey = normVpa,
                matchField = MerchantRuleMatchField.UPI_VPA,
                defaultRememberChecked = true,
                displayLabel = normVpa,
            )
        }

        return LearningEligibility.NotEligible("Not enough merchant or VPA information to create a local rule.")
    }

    /**
     * Applies a user correction from Clarification or Edit Transaction, respecting all
     * anti-over-generalization guards.
     */
    suspend fun learnFromUserCorrection(
        canonicalMerchantName: String?,
        rawMerchantText: String?,
        upiVpa: String?,
        selectedCategoryId: String,
        targetTransactionType: TransactionType? = null,
        rememberForFuture: Boolean,
        minAmountMinor: Long? = null,
        maxAmountMinor: Long? = null,
    ): LearningResult {
        val now = wallClock.nowEpochMs()
        val existingByName = canonicalMerchantName?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { merchantRepository.findByCanonicalName(it) }

        val eligibility = evaluateEligibility(
            rawMerchantText = rawMerchantText ?: canonicalMerchantName,
            upiVpa = upiVpa,
            existingMerchant = existingByName,
        )

        if (eligibility is LearningEligibility.BlockedAggregator) {
            return LearningResult(
                merchant = existingByName,
                createdAlias = null,
                createdRule = null,
                blockedReason = eligibility.reason,
            )
        }

        // Create or update canonical Merchant if a clean name is supplied (never overwrite aggregator flag)
        val cleanName = canonicalMerchantName?.trim()?.takeIf { it.isNotEmpty() }
        val merchant: Merchant? = when {
            existingByName != null -> existingByName
            cleanName != null && !MerchantNormalizer.isAggregatorOnlyDescriptor(cleanName) -> {
                val created = Merchant(
                    id = "merch_user_${UUID.randomUUID().toString().take(10)}",
                    canonicalName = cleanName,
                    defaultCategoryId = if (rememberForFuture && eligibility is LearningEligibility.Eligible) {
                        selectedCategoryId
                    } else {
                        null
                    },
                    isSeeded = false,
                    isAggregator = false,
                    isPersonalContact = eligibility is LearningEligibility.OptInScopedOnly,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                )
                merchantRepository.upsertMerchant(created)
                created
            }
            else -> null
        }

        if (!rememberForFuture) {
            return LearningResult(merchant = merchant, createdAlias = null, createdRule = null)
        }

        val (matchField, matchPattern) = when (eligibility) {
            is LearningEligibility.Eligible -> eligibility.matchField to eligibility.normalizedKey
            is LearningEligibility.OptInScopedOnly -> MerchantRuleMatchField.UPI_VPA to eligibility.normalizedVpa
            is LearningEligibility.NotEligible -> return LearningResult(
                merchant = merchant,
                createdAlias = null,
                createdRule = null,
                blockedReason = eligibility.reason,
            )
            is LearningEligibility.BlockedAggregator -> return LearningResult(
                merchant = merchant,
                createdAlias = null,
                createdRule = null,
                blockedReason = eligibility.reason,
            )
        }

        var createdAlias: MerchantAlias? = null
        if (merchant != null && merchantRepository.findAliasByNormalized(matchPattern) == null) {
            val alias = MerchantAlias(
                id = "alias_user_${UUID.randomUUID().toString().take(10)}",
                merchantId = merchant.id,
                rawAlias = rawMerchantText?.trim()?.takeIf { it.isNotEmpty() } ?: matchPattern,
                normalizedAlias = matchPattern,
                matchType = if (matchField == MerchantRuleMatchField.UPI_VPA) {
                    MerchantAliasMatchType.UPI_VPA
                } else {
                    MerchantAliasMatchType.EXACT
                },
                source = MerchantAliasSource.USER_LEARNED,
                createdAtEpochMs = now,
            )
            merchantRepository.upsertAlias(alias)
            createdAlias = alias
        }

        val rule = MerchantRule(
            id = "rule_user_${UUID.randomUUID().toString().take(10)}",
            ruleName = "Remember ${merchant?.canonicalName ?: matchPattern}",
            matchField = matchField,
            matchOperator = MerchantRuleMatchOperator.EQUALS,
            matchPattern = matchPattern,
            minAmountMinor = minAmountMinor,
            maxAmountMinor = maxAmountMinor,
            targetMerchantId = merchant?.id,
            targetCategoryId = selectedCategoryId,
            targetTransactionType = targetTransactionType,
            priority = 100,
            isEnabled = true,
            isUserCreated = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        merchantRepository.upsertRule(rule)

        return LearningResult(
            merchant = merchant,
            createdAlias = createdAlias,
            createdRule = rule,
        )
    }

    suspend fun updateRule(rule: MerchantRule): MerchantRule {
        val updated = rule.copy(updatedAtEpochMs = wallClock.nowEpochMs())
        merchantRepository.upsertRule(updated)
        return updated
    }

    suspend fun setRuleEnabled(rule: MerchantRule, enabled: Boolean): MerchantRule {
        return updateRule(rule.copy(isEnabled = enabled))
    }

    suspend fun deleteRule(ruleId: String) {
        merchantRepository.deleteRule(ruleId)
    }

    suspend fun getActiveRulesOrdered(): List<MerchantRule> =
        merchantRepository.getEnabledRulesOrderedByPriority()
}
