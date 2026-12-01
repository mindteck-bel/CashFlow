package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.TransactionType

@Entity(
    tableName = "transaction_categories",
    foreignKeys = [
        ForeignKey(
            entity = TransactionCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["parent_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["name", "kind"], unique = true, name = "index_transaction_categories_name_kind"),
        Index(value = ["parent_category_id"], name = "index_transaction_categories_parent_category_id"),
    ],
)
data class TransactionCategoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "parent_category_id")
    val parentCategoryId: String? = null,
    @ColumnInfo(name = "kind")
    val kind: CategoryKind,
    @ColumnInfo(name = "icon_key")
    val iconKey: String,
    @ColumnInfo(name = "color_token")
    val colorToken: String,
    @ColumnInfo(name = "is_system_default")
    val isSystemDefault: Boolean = false,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "merchants",
    foreignKeys = [
        ForeignKey(
            entity = TransactionCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["default_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["canonical_name"], unique = true, name = "index_merchants_canonical_name"),
        Index(value = ["default_category_id"], name = "index_merchants_default_category_id"),
    ],
)
data class MerchantEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "canonical_name", collate = ColumnInfo.NOCASE)
    val canonicalName: String,
    @ColumnInfo(name = "default_category_id")
    val defaultCategoryId: String? = null,
    @ColumnInfo(name = "is_seeded")
    val isSeeded: Boolean = false,
    @ColumnInfo(name = "is_aggregator")
    val isAggregator: Boolean = false,
    @ColumnInfo(name = "is_personal_contact")
    val isPersonalContact: Boolean = false,
    @ColumnInfo(name = "is_subscription_candidate")
    val isSubscriptionCandidate: Boolean = false,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "merchant_aliases",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchant_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["normalized_alias"], unique = true, name = "index_merchant_aliases_normalized_alias"),
        Index(value = ["merchant_id"], name = "index_merchant_aliases_merchant_id"),
    ],
)
data class MerchantAliasEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "merchant_id")
    val merchantId: String,
    @ColumnInfo(name = "raw_alias")
    val rawAlias: String,
    @ColumnInfo(name = "normalized_alias")
    val normalizedAlias: String,
    @ColumnInfo(name = "match_type")
    val matchType: MerchantAliasMatchType,
    @ColumnInfo(name = "source")
    val source: MerchantAliasSource,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "merchant_rules",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["target_merchant_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = TransactionCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["target_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(
            value = ["is_enabled", "priority"],
            orders = [Index.Order.ASC, Index.Order.DESC],
            name = "index_merchant_rules_enabled_priority_desc",
        ),
        Index(value = ["match_field", "match_pattern"], name = "index_merchant_rules_field_pattern"),
        Index(value = ["target_merchant_id"], name = "index_merchant_rules_target_merchant_id"),
        Index(value = ["target_category_id"], name = "index_merchant_rules_target_category_id"),
    ],
)
data class MerchantRuleEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "rule_name")
    val ruleName: String,
    @ColumnInfo(name = "match_field")
    val matchField: MerchantRuleMatchField,
    @ColumnInfo(name = "match_operator")
    val matchOperator: MerchantRuleMatchOperator,
    @ColumnInfo(name = "match_pattern")
    val matchPattern: String,
    @ColumnInfo(name = "target_merchant_id")
    val targetMerchantId: String? = null,
    @ColumnInfo(name = "target_category_id")
    val targetCategoryId: String? = null,
    @ColumnInfo(name = "target_transaction_type")
    val targetTransactionType: TransactionType? = null,
    @ColumnInfo(name = "min_amount_minor")
    val minAmountMinor: Long? = null,
    @ColumnInfo(name = "max_amount_minor")
    val maxAmountMinor: Long? = null,
    @ColumnInfo(name = "priority")
    val priority: Int = 100,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean = true,
    @ColumnInfo(name = "is_user_created")
    val isUserCreated: Boolean = true,
    @ColumnInfo(name = "hit_count")
    val hitCount: Int = 0,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)
