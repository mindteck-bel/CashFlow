package com.cashflow.core.intelligence

import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.SmsSignalFlag

enum class MerchantMatchSource {
    USER_RULE,
    EXACT_ALIAS,
    CATALOG_EXACT,
    CATALOG_TOKEN,
    NONE,
}

data class ClassificationDecision(
    val transactionType: TransactionType,
    val merchantId: String?,
    val merchantDisplayName: String?,
    val categoryId: String?,
    val matchedRuleId: String?,
    val matchSource: MerchantMatchSource,
    val confidenceScore: Int,
    val confidenceLevel: ConfidenceLevel,
    val verificationStatus: VerificationStatus,
    val needsClarification: Boolean,
    val clarificationReason: ClarificationPromptReason?,
    val suggestedCategoryIds: List<String>,
    val isExcludedFromTotals: Boolean,
    val isAggregatorOnly: Boolean,
    val isPersonalP2p: Boolean,
)

/**
 * Deterministic Local Transaction Classification & Confidence Scoring Engine (Section 6 Stage 8).
 *
 * Resolution priority:
 * 1. Enabled `MerchantRule`s sorted by `priority DESC` (user rules outrank seeded rules).
 * 2. Exact `MerchantAlias` match on normalized UPI VPA, then normalized merchant descriptor.
 * 3. Exact canonical `Merchant` match, then safe token match (never matching aggregators broadly).
 *
 * Confidence Routing:
 * - HIGH (`80..100`): auto-save & auto-categorize (`AUTO_CATEGORIZED`).
 * - MEDIUM (`50..79`): save with `PENDING_CLARIFICATION` + Smart Transaction Assistant prompt.
 * - LOW (`0..49`): save with `PENDING_CLARIFICATION` routed to manual review.
 */
object TransactionClassificationEngine {

    // Canonical seeded category IDs (aligned with DatabaseSeeder)
    const val CAT_FOOD_DINING = "cat_food_dining"
    const val CAT_GROCERIES = "cat_groceries"
    const val CAT_SHOPPING = "cat_shopping"
    const val CAT_TRANSPORTATION = "cat_transportation"
    const val CAT_BILLS_UTILITIES = "cat_bills_utilities"
    const val CAT_ENTERTAINMENT = "cat_entertainment"
    const val CAT_HEALTHCARE = "cat_healthcare"
    const val CAT_PERSONAL_TRANSFER = "cat_personal_transfer"
    const val CAT_OTHER_EXPENSE = "cat_other_expense"
    const val CAT_SALARY = "cat_income_salary"
    const val CAT_REFUND_CASHBACK = "cat_income_refunds"
    const val CAT_OTHER_INCOME = "cat_income_other"
    const val CAT_INTERNAL_TRANSFER = "cat_transfer_internal"
    const val CAT_CC_SETTLEMENT = "cat_transfer_cc_settlement"
    const val CAT_EMI_LOANS = "cat_emi_loans"
    const val CAT_LOAN_INTEREST = "cat_loan_interest"
    const val CAT_LOAN_PRINCIPAL = "cat_transfer_loan_principal"
    const val CAT_LOAN_DISBURSEMENT = "cat_transfer_loan_disbursement"
    const val CAT_INVESTMENTS = "cat_investments"
    const val CAT_SUBSCRIPTIONS = "cat_subscriptions"

    val QUICK_CLARIFICATION_CATEGORY_IDS: List<String> = listOf(
        CAT_FOOD_DINING,
        CAT_SHOPPING,
        CAT_TRANSPORTATION,
        CAT_BILLS_UTILITIES,
        CAT_ENTERTAINMENT,
        CAT_HEALTHCARE,
        CAT_PERSONAL_TRANSFER,
        CAT_OTHER_EXPENSE,
    )

    fun classify(
        candidate: ParsedTransactionCandidate,
        senderCode: String,
        enabledRulesOrdered: List<MerchantRule>,
        aliasesByNormalizedKey: Map<String, MerchantAlias>,
        merchantsById: Map<String, Merchant>,
        transferMatch: TransferSettlementMatch = TransferSettlementMatch.None,
        possibleDuplicate: Boolean = false,
    ): ClassificationDecision {
        val rawText = candidate.rawMerchantText.orEmpty()
        val normalizedVpa = MerchantNormalizer.normalizeVpa(candidate.upiVpa)
        val subMerchant = MerchantNormalizer.extractSubMerchantFromGateway(rawText)
        val normalizedDesc = subMerchant ?: MerchantNormalizer.normalizeDescriptor(rawText)
        val isPersonalP2p = SmsSignalFlag.PERSONAL_P2P_HINT in candidate.signalFlags ||
            MerchantNormalizer.looksLikePersonalP2pVpa(normalizedVpa)

        // Step 1: Resolve Transfer / CC Settlement / Refund overrides
        var resolvedType = candidate.transactionType
        var isExcluded = false
        var overrideCategoryId: String? = null
        when (transferMatch) {
            is TransferSettlementMatch.InternalTransferPaired -> {
                resolvedType = TransactionType.INTERNAL_TRANSFER
                isExcluded = true
                overrideCategoryId = CAT_INTERNAL_TRANSFER
            }
            is TransferSettlementMatch.InternalTransferSingleLeg -> {
                resolvedType = TransactionType.INTERNAL_TRANSFER
                isExcluded = true
                overrideCategoryId = CAT_INTERNAL_TRANSFER
            }
            is TransferSettlementMatch.CreditCardSettlement -> {
                resolvedType = TransactionType.CREDIT_CARD_PAYMENT
                isExcluded = transferMatch.excludeFromTotals
                overrideCategoryId = CAT_CC_SETTLEMENT
            }
            is TransferSettlementMatch.LoanSettlement -> {
                if (transferMatch.isDisbursement) {
                    resolvedType = TransactionType.LOAN_DISBURSEMENT
                    isExcluded = true
                    overrideCategoryId = CAT_LOAN_DISBURSEMENT
                } else {
                    resolvedType = if (candidate.transactionType == TransactionType.EMI) {
                        TransactionType.EMI
                    } else {
                        TransactionType.LOAN_REPAYMENT
                    }
                    isExcluded = false
                    overrideCategoryId = if (candidate.interestMinor != null && candidate.interestMinor > 0L) {
                        CAT_LOAN_INTEREST
                    } else {
                        CAT_EMI_LOANS
                    }
                }
            }
            is TransferSettlementMatch.RefundOrReversalLinked -> {
                overrideCategoryId = transferMatch.originalDebit.categoryId ?: CAT_REFUND_CASHBACK
            }
            TransferSettlementMatch.None -> Unit
        }
        if (resolvedType == TransactionType.LOAN_DISBURSEMENT || resolvedType == TransactionType.EMPLOYER_BENEFIT) {
            isExcluded = true
        }

        // Step 2: Merchant & Rule resolution (Rules -> VPA Alias -> Descriptor Alias -> Catalog)
        var matchedRule: MerchantRule? = null
        var matchedMerchant: Merchant? = null
        var matchSource = MerchantMatchSource.NONE

        for (rule in enabledRulesOrdered) {
            if (!rule.isEnabled) continue
            if (matchesRule(rule, candidate, normalizedDesc, normalizedVpa, senderCode)) {
                matchedRule = rule
                matchedMerchant = rule.targetMerchantId?.let { merchantsById[it] }
                matchSource = MerchantMatchSource.USER_RULE
                break
            }
        }

        if (matchedRule == null) {
            val vpaAlias = normalizedVpa?.let { aliasesByNormalizedKey[it] }
            val descAlias = normalizedDesc.takeIf { it.isNotEmpty() }?.let { aliasesByNormalizedKey[it] }
            val alias = vpaAlias ?: descAlias
            if (alias != null) {
                matchedMerchant = merchantsById[alias.merchantId]
                if (matchedMerchant != null) {
                    matchSource = MerchantMatchSource.EXACT_ALIAS
                }
            }
        }

        if (matchedMerchant == null && normalizedDesc.isNotEmpty()) {
            val exactCatalog = merchantsById.values.firstOrNull {
                it.canonicalName.equals(normalizedDesc, ignoreCase = true)
            }
            if (exactCatalog != null) {
                matchedMerchant = exactCatalog
                matchSource = MerchantMatchSource.CATALOG_EXACT
            } else {
                // Safe token match only on non-aggregator merchants with >= 4 char canonical name
                val tokenMatch = merchantsById.values.firstOrNull { merch ->
                    !merch.isAggregator &&
                        merch.canonicalName.length >= 4 &&
                        normalizedDesc.contains(merch.canonicalName.lowercase())
                }
                if (tokenMatch != null) {
                    matchedMerchant = tokenMatch
                    matchSource = MerchantMatchSource.CATALOG_TOKEN
                }
            }
        }

        val isAggregatorOnly = (matchedMerchant?.isAggregator == true && subMerchant == null && matchedRule == null) ||
            (matchedMerchant == null && MerchantNormalizer.isAggregatorOnlyDescriptor(rawText))

        // Step 3: Resolve category
        var categoryId: String? = overrideCategoryId
            ?: matchedRule?.targetCategoryId
            ?: if (!isAggregatorOnly) matchedMerchant?.defaultCategoryId else null

        if (categoryId == null) {
            categoryId = when {
                resolvedType == TransactionType.EMI || resolvedType == TransactionType.LOAN_REPAYMENT -> CAT_EMI_LOANS
                resolvedType == TransactionType.CREDIT_CARD_PAYMENT -> CAT_CC_SETTLEMENT
                resolvedType == TransactionType.INVESTMENT -> CAT_INVESTMENTS
                resolvedType == TransactionType.REFUND || resolvedType == TransactionType.REVERSAL -> CAT_REFUND_CASHBACK
                resolvedType == TransactionType.LOAN_DISBURSEMENT -> CAT_LOAN_DISBURSEMENT
                resolvedType == TransactionType.EMPLOYER_BENEFIT -> CAT_INTERNAL_TRANSFER
                resolvedType == TransactionType.INCOME && SmsSignalFlag.SALARY_HINT in candidate.signalFlags -> CAT_SALARY
                resolvedType == TransactionType.INCOME -> CAT_OTHER_INCOME
                else -> null
            }
        }

        // Step 4: Deterministic Confidence Rubric (0..100)
        var score = 0
        // Bank/UPI specific rule vs generic fallback
        score += if (!candidate.isGenericFallback) 30 else 10
        // Unambiguous positive amount & direction
        score += 25
        // Account mask resolved
        score += if (!candidate.maskedAccountSuffix.isNullOrBlank()) 15 else 8
        // Merchant recognition quality
        score += when {
            isAggregatorOnly -> 0
            matchSource == MerchantMatchSource.USER_RULE -> 20
            matchSource == MerchantMatchSource.EXACT_ALIAS -> 20
            matchSource == MerchantMatchSource.CATALOG_EXACT -> 20
            matchSource == MerchantMatchSource.CATALOG_TOKEN -> 12
            transferMatch is TransferSettlementMatch.InternalTransferPaired ||
                transferMatch is TransferSettlementMatch.CreditCardSettlement ||
                transferMatch is TransferSettlementMatch.LoanSettlement ||
                transferMatch is TransferSettlementMatch.RefundOrReversalLinked -> 20
            SmsSignalFlag.SALARY_HINT in candidate.signalFlags ||
                resolvedType == TransactionType.EMPLOYER_BENEFIT ||
                resolvedType == TransactionType.EMI ||
                resolvedType == TransactionType.LOAN_REPAYMENT ||
                resolvedType == TransactionType.LOAN_DISBURSEMENT -> 15
            else -> 0
        }
        // Category resolved
        if (categoryId != null) score += 10

        // Penalties
        if (candidate.isGenericFallback) score -= 15
        if (isAggregatorOnly) score -= 25
        if (isPersonalP2p && matchSource != MerchantMatchSource.USER_RULE &&
            transferMatch !is TransferSettlementMatch.InternalTransferPaired
        ) {
            score -= 25
        }
        if (possibleDuplicate) score -= 30

        val clampedScore = score.coerceIn(0, 100)
        val confidenceLevel = when {
            clampedScore >= 80 -> ConfidenceLevel.HIGH
            clampedScore >= 50 -> ConfidenceLevel.MEDIUM
            else -> ConfidenceLevel.LOW
        }

        val needsClarification = possibleDuplicate || confidenceLevel != ConfidenceLevel.HIGH || categoryId == null
        val clarificationReason = if (!needsClarification) {
            null
        } else {
            when {
                possibleDuplicate -> ClarificationPromptReason.POSSIBLE_DUPLICATE
                transferMatch is TransferSettlementMatch.InternalTransferSingleLeg -> ClarificationPromptReason.AMBIGUOUS_TRANSFER
                isAggregatorOnly -> ClarificationPromptReason.UNKNOWN_MERCHANT
                isPersonalP2p -> ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY
                matchedMerchant == null -> ClarificationPromptReason.UNKNOWN_MERCHANT
                else -> ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY
            }
        }

        val suggestedCategories = buildSuggestedCategories(
            primaryCategoryId = categoryId,
            direction = candidate.direction,
            isPersonalP2p = isPersonalP2p,
            isSubscriptionHint = SmsSignalFlag.SUBSCRIPTION_HINT in candidate.signalFlags,
        )

        return ClassificationDecision(
            transactionType = matchedRule?.targetTransactionType ?: resolvedType,
            merchantId = if (isAggregatorOnly) null else matchedMerchant?.id,
            merchantDisplayName = if (isAggregatorOnly) null else matchedMerchant?.canonicalName,
            categoryId = categoryId,
            matchedRuleId = matchedRule?.id,
            matchSource = matchSource,
            confidenceScore = clampedScore,
            confidenceLevel = confidenceLevel,
            verificationStatus = if (needsClarification) {
                VerificationStatus.PENDING_CLARIFICATION
            } else {
                VerificationStatus.AUTO_CATEGORIZED
            },
            needsClarification = needsClarification,
            clarificationReason = clarificationReason,
            suggestedCategoryIds = suggestedCategories,
            isExcludedFromTotals = isExcluded,
            isAggregatorOnly = isAggregatorOnly,
            isPersonalP2p = isPersonalP2p,
        )
    }

    private fun matchesRule(
        rule: MerchantRule,
        candidate: ParsedTransactionCandidate,
        normalizedDesc: String,
        normalizedVpa: String?,
        senderCode: String,
    ): Boolean {
        if (rule.minAmountMinor != null && candidate.amountMinor < rule.minAmountMinor!!) return false
        if (rule.maxAmountMinor != null && candidate.amountMinor > rule.maxAmountMinor!!) return false

        val fieldValue = when (rule.matchField) {
            MerchantRuleMatchField.MERCHANT_NORMALIZED -> normalizedDesc
            MerchantRuleMatchField.UPI_VPA -> normalizedVpa.orEmpty()
            MerchantRuleMatchField.DESCRIPTION -> (candidate.description ?: candidate.rawMerchantText).orEmpty().lowercase()
            MerchantRuleMatchField.SENDER_ID -> senderCode.lowercase()
        }
        if (fieldValue.isBlank()) return false
        val pattern = rule.matchPattern.trim().lowercase()
        if (pattern.isEmpty()) return false

        return when (rule.matchOperator) {
            MerchantRuleMatchOperator.EQUALS -> fieldValue == pattern
            MerchantRuleMatchOperator.CONTAINS -> fieldValue.contains(pattern)
            MerchantRuleMatchOperator.STARTS_WITH -> fieldValue.startsWith(pattern)
        }
    }

    private fun buildSuggestedCategories(
        primaryCategoryId: String?,
        direction: TransactionDirection,
        isPersonalP2p: Boolean,
        isSubscriptionHint: Boolean,
    ): List<String> {
        val list = LinkedHashSet<String>()
        if (primaryCategoryId != null) list += primaryCategoryId
        if (isPersonalP2p) list += CAT_PERSONAL_TRANSFER
        if (isSubscriptionHint) list += CAT_SUBSCRIPTIONS
        if (direction == TransactionDirection.CREDIT) {
            list += CAT_SALARY
            list += CAT_REFUND_CASHBACK
            list += CAT_OTHER_INCOME
        } else {
            list += CAT_FOOD_DINING
            list += CAT_SHOPPING
            list += CAT_TRANSPORTATION
            list += CAT_BILLS_UTILITIES
        }
        return list.take(4)
    }
}
