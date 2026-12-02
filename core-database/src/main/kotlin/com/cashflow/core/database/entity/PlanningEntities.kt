package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialObligationKind
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.money.CurrencyCode

@Entity(
    tableName = "subscriptions",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchant_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = TransactionCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["status", "next_due_date_local"], name = "index_subscriptions_status_due"),
        Index(value = ["merchant_id"], name = "index_subscriptions_merchant_id"),
        Index(value = ["category_id"], name = "index_subscriptions_category_id"),
        Index(value = ["account_id"], name = "index_subscriptions_account_id"),
    ],
)
data class SubscriptionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "merchant_id")
    val merchantId: String? = null,
    @ColumnInfo(name = "category_id")
    val categoryId: String? = null,
    @ColumnInfo(name = "account_id")
    val accountId: String? = null,
    @ColumnInfo(name = "amount_minor")
    val amountMinor: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "billing_cycle")
    val billingCycle: BillingCycle,
    @ColumnInfo(name = "custom_interval_days")
    val customIntervalDays: Int? = null,
    @ColumnInfo(name = "status")
    val status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
    @ColumnInfo(name = "start_date_local")
    val startDateLocal: String,
    @ColumnInfo(name = "next_due_date_local")
    val nextDueDateLocal: String,
    @ColumnInfo(name = "last_charged_at_epoch_ms")
    val lastChargedAtEpochMs: Long? = null,
    @ColumnInfo(name = "reminder_days_before")
    val reminderDaysBefore: Int = 3,
    @ColumnInfo(name = "reminders_enabled")
    val remindersEnabled: Boolean = true,
    @ColumnInfo(name = "is_auto_detected")
    val isAutoDetected: Boolean = false,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "recurring_payment_patterns",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchant_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["promoted_subscription_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["cluster_key"], unique = true, name = "index_recurring_patterns_cluster_key"),
        Index(value = ["approval_status"], name = "index_recurring_patterns_approval_status"),
        Index(value = ["merchant_id"], name = "index_recurring_patterns_merchant_id"),
        Index(value = ["account_id"], name = "index_recurring_patterns_account_id"),
        Index(value = ["promoted_subscription_id"], name = "index_recurring_patterns_promoted_sub_id"),
    ],
)
data class RecurringPaymentPatternEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "cluster_key")
    val clusterKey: String,
    @ColumnInfo(name = "merchant_id")
    val merchantId: String? = null,
    @ColumnInfo(name = "normalized_descriptor")
    val normalizedDescriptor: String,
    @ColumnInfo(name = "account_id")
    val accountId: String? = null,
    @ColumnInfo(name = "detected_cadence")
    val detectedCadence: BillingCycle,
    @ColumnInfo(name = "interval_days_median")
    val intervalDaysMedian: Int,
    @ColumnInfo(name = "interval_jitter_days")
    val intervalJitterDays: Int,
    @ColumnInfo(name = "expected_amount_minor")
    val expectedAmountMinor: Long,
    @ColumnInfo(name = "amount_tolerance_bps")
    val amountToleranceBps: Int = 500,
    @ColumnInfo(name = "occurrence_count")
    val occurrenceCount: Int,
    @ColumnInfo(name = "sample_transaction_ids_json")
    val sampleTransactionIdsJson: String = "[]",
    @ColumnInfo(name = "first_seen_at_epoch_ms")
    val firstSeenAtEpochMs: Long,
    @ColumnInfo(name = "last_seen_at_epoch_ms")
    val lastSeenAtEpochMs: Long,
    @ColumnInfo(name = "next_expected_date_local")
    val nextExpectedDateLocal: String,
    @ColumnInfo(name = "approval_status")
    val approvalStatus: RecurringApprovalStatus = RecurringApprovalStatus.DETECTED_PENDING_REVIEW,
    @ColumnInfo(name = "promoted_subscription_id")
    val promotedSubscriptionId: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "budgets",
    foreignKeys = [
        ForeignKey(
            entity = TransactionCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["is_active", "period_type", "category_id"], name = "index_budgets_active_period_category"),
        Index(value = ["category_id"], name = "index_budgets_category_id"),
    ],
)
data class BudgetEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "category_id")
    val categoryId: String? = null,
    @ColumnInfo(name = "period_type")
    val periodType: BudgetPeriodType,
    @ColumnInfo(name = "period_key")
    val periodKey: String? = null,
    @ColumnInfo(name = "is_recurring_template")
    val isRecurringTemplate: Boolean = true,
    @ColumnInfo(name = "limit_amount_minor")
    val limitAmountMinor: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "warning_threshold_pct")
    val warningThresholdPct: Int = 80,
    @ColumnInfo(name = "alerts_enabled")
    val alertsEnabled: Boolean = true,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "financial_goals",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["linked_account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["status", "target_date_local"], name = "index_financial_goals_status_target_date"),
        Index(value = ["linked_account_id"], name = "index_financial_goals_linked_account_id"),
    ],
)
data class FinancialGoalEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "target_amount_minor")
    val targetAmountMinor: Long,
    @ColumnInfo(name = "current_amount_minor")
    val currentAmountMinor: Long = 0L,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "linked_account_id")
    val linkedAccountId: String? = null,
    @ColumnInfo(name = "target_date_local")
    val targetDateLocal: String? = null,
    @ColumnInfo(name = "status")
    val status: FinancialGoalStatus = FinancialGoalStatus.ACTIVE,
    @ColumnInfo(name = "icon_key")
    val iconKey: String,
    @ColumnInfo(name = "color_token")
    val colorToken: String,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "financial_obligations",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["linked_transaction_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["status", "due_date_local"], name = "index_financial_obligations_status_due"),
        Index(value = ["kind"], name = "index_financial_obligations_kind"),
        Index(value = ["account_id"], name = "index_financial_obligations_account_id"),
        Index(value = ["linked_transaction_id"], name = "index_financial_obligations_linked_txn"),
    ],
)
data class FinancialObligationEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "kind")
    val kind: FinancialObligationKind,
    @ColumnInfo(name = "status")
    val status: FinancialObligationStatus = FinancialObligationStatus.UPCOMING,
    @ColumnInfo(name = "amount_minor")
    val amountMinor: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "due_date_local")
    val dueDateLocal: String,
    @ColumnInfo(name = "account_id")
    val accountId: String? = null,
    @ColumnInfo(name = "linked_transaction_id")
    val linkedTransactionId: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "paid_at_epoch_ms")
    val paidAtEpochMs: Long? = null,
)
