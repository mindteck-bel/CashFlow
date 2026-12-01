package com.cashflow.feature.transactions.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.intelligence.MerchantNormalizer
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local management of custom transaction categories, merchants, aliases, and learned rules.
 */
@Singleton
class CategoryAndMerchantManagementUseCase @Inject constructor(
    private val categoryRepository: CategoryRepository,
    private val merchantRepository: MerchantRepository,
    private val merchantLearningEngine: MerchantLearningEngine,
    private val wallClock: WallClock,
) {
    suspend fun createCustomCategory(
        name: String,
        kind: CategoryKind,
        iconKey: String = "category",
        colorToken: String = "teal",
    ): AppResult<TransactionCategory> {
        val cleaned = name.trim()
        if (cleaned.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Category name must be at least 2 characters"))
        }
        val duplicate = categoryRepository.getAll().any {
            !it.isArchived && it.name.equals(cleaned, ignoreCase = true) && it.kind == kind
        }
        if (duplicate) {
            return AppResult.Failure(AppError.ValidationError("DUPLICATE_CATEGORY", "A category named '$cleaned' already exists"))
        }
        val now = wallClock.nowEpochMs()
        val category = TransactionCategory(
            id = "cat_custom_${UUID.randomUUID().toString().take(10)}",
            name = cleaned,
            kind = kind,
            iconKey = iconKey,
            colorToken = colorToken,
            isSystemDefault = false,
            isArchived = false,
            sortOrder = 500,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        categoryRepository.upsert(category)
        return AppResult.Success(category)
    }

    suspend fun updateCustomCategory(
        categoryId: String,
        newName: String,
        newKind: CategoryKind,
        newColorToken: String,
    ): AppResult<TransactionCategory> {
        val existing = categoryRepository.getById(categoryId)
            ?: return AppResult.Failure(AppError.NotFound("Category not found"))
        val cleaned = newName.trim()
        if (cleaned.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Category name must be at least 2 characters"))
        }
        val updated = existing.copy(
            name = cleaned,
            kind = if (existing.isSystemDefault) existing.kind else newKind,
            colorToken = newColorToken,
            updatedAtEpochMs = wallClock.nowEpochMs(),
        )
        categoryRepository.upsert(updated)
        return AppResult.Success(updated)
    }

    suspend fun deleteCustomCategory(categoryId: String): Boolean =
        categoryRepository.deleteCustomCategory(categoryId)

    suspend fun saveMerchant(
        merchantId: String?,
        canonicalName: String,
        defaultCategoryId: String?,
        notes: String? = null,
    ): AppResult<Merchant> {
        val cleaned = canonicalName.trim()
        if (cleaned.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_MERCHANT", "Merchant name must be at least 2 characters"))
        }
        val now = wallClock.nowEpochMs()
        val existing = merchantId?.let { merchantRepository.getMerchantById(it) }
        val target = existing?.copy(
            canonicalName = cleaned,
            defaultCategoryId = if (existing.isAggregator) null else defaultCategoryId,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            updatedAtEpochMs = now,
        ) ?: Merchant(
            id = "merch_user_${UUID.randomUUID().toString().take(10)}",
            canonicalName = cleaned,
            defaultCategoryId = defaultCategoryId,
            isSeeded = false,
            isAggregator = MerchantNormalizer.isAggregatorOnlyDescriptor(cleaned),
            isPersonalContact = false,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        merchantRepository.upsertMerchant(target)
        return AppResult.Success(target)
    }

    suspend fun addAliasForMerchant(
        merchantId: String,
        rawAlias: String,
        isUpiVpa: Boolean = false,
    ): AppResult<MerchantAlias> {
        val normalized = if (isUpiVpa) {
            MerchantNormalizer.normalizeVpa(rawAlias)
        } else {
            MerchantNormalizer.normalizeDescriptor(rawAlias).takeIf { it.isNotEmpty() }
        } ?: return AppResult.Failure(AppError.ValidationError("INVALID_ALIAS", "Alias cannot be blank"))

        val alias = MerchantAlias(
            id = "alias_user_${UUID.randomUUID().toString().take(10)}",
            merchantId = merchantId,
            rawAlias = rawAlias.trim(),
            normalizedAlias = normalized,
            matchType = if (isUpiVpa) MerchantAliasMatchType.UPI_VPA else MerchantAliasMatchType.EXACT,
            source = MerchantAliasSource.USER_LEARNED,
            createdAtEpochMs = wallClock.nowEpochMs(),
        )
        merchantRepository.upsertAlias(alias)
        return AppResult.Success(alias)
    }

    suspend fun createOrUpdateRule(
        existingRuleId: String?,
        ruleName: String,
        matchField: MerchantRuleMatchField,
        matchOperator: MerchantRuleMatchOperator,
        matchPattern: String,
        targetMerchantId: String?,
        targetCategoryId: String?,
        priority: Int = 100,
        isEnabled: Boolean = true,
    ): AppResult<MerchantRule> {
        val cleanedPattern = matchPattern.trim().lowercase()
        if (cleanedPattern.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_PATTERN", "Rule pattern must be at least 2 characters"))
        }
        // Anti-over-generalization guard: block creating a broad merchant-descriptor rule matching only a payment aggregator
        if (matchField == MerchantRuleMatchField.MERCHANT_NORMALIZED &&
            cleanedPattern in MerchantNormalizer.KNOWN_AGGREGATOR_TOKENS
        ) {
            return AppResult.Failure(
                AppError.ValidationError(
                    "AGGREGATOR_RULE_BLOCKED",
                    "Cannot create a broad rule on payment aggregator '$cleanedPattern'; scope by a specific merchant or VPA.",
                ),
            )
        }

        val now = wallClock.nowEpochMs()
        val existing = existingRuleId?.let { id ->
            merchantRepository.getAllRules().firstOrNull { it.id == id }
        }
        val rule = MerchantRule(
            id = existing?.id ?: "rule_user_${UUID.randomUUID().toString().take(10)}",
            ruleName = ruleName.trim().ifEmpty { "Match $cleanedPattern" },
            matchField = matchField,
            matchOperator = matchOperator,
            matchPattern = cleanedPattern,
            targetMerchantId = targetMerchantId,
            targetCategoryId = targetCategoryId,
            priority = priority,
            isEnabled = isEnabled,
            isUserCreated = true,
            hitCount = existing?.hitCount ?: 0,
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now,
        )
        merchantLearningEngine.updateRule(rule)
        return AppResult.Success(rule)
    }

    suspend fun setRuleEnabled(rule: MerchantRule, enabled: Boolean): MerchantRule =
        merchantLearningEngine.setRuleEnabled(rule, enabled)

    suspend fun deleteRule(ruleId: String) {
        merchantLearningEngine.deleteRule(ruleId)
    }
}
