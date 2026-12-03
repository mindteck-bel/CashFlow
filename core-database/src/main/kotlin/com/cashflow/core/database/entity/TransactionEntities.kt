package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.ClarificationChannel
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["counterparty_account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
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
            entity = SmsMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_sms_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["linked_transaction_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscription_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(
            value = ["occurred_at_epoch_ms"],
            orders = [Index.Order.DESC],
            name = "index_transactions_occurred_desc",
        ),
        Index(
            value = ["local_date", "transaction_type", "is_excluded_from_totals"],
            name = "index_transactions_date_type_excluded",
        ),
        Index(
            value = ["account_id", "occurred_at_epoch_ms"],
            orders = [Index.Order.ASC, Index.Order.DESC],
            name = "index_transactions_account_occurred_desc",
        ),
        Index(value = ["category_id", "local_date"], name = "index_transactions_category_date"),
        Index(
            value = ["merchant_id", "occurred_at_epoch_ms"],
            orders = [Index.Order.ASC, Index.Order.DESC],
            name = "index_transactions_merchant_occurred_desc",
        ),
        Index(value = ["reference_number"], name = "index_transactions_reference_number"),
        Index(value = ["dedup_fingerprint"], name = "index_transactions_dedup_fingerprint"),
        Index(value = ["verification_status"], name = "index_transactions_verification_status"),
        Index(value = ["source_sms_id"], name = "index_transactions_source_sms_id"),
        Index(value = ["counterparty_account_id"], name = "index_transactions_counterparty_account_id"),
        Index(value = ["linked_transaction_id"], name = "index_transactions_linked_transaction_id"),
        Index(value = ["subscription_id"], name = "index_transactions_subscription_id"),
        Index(value = ["source_type"], name = "index_transactions_source_type"),
    ],
)
data class TransactionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "amount_minor")
    val amountMinor: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "transaction_type")
    val transactionType: TransactionType,
    @ColumnInfo(name = "direction")
    val direction: TransactionDirection,
    @ColumnInfo(name = "occurred_at_epoch_ms")
    val occurredAtEpochMs: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "counterparty_account_id")
    val counterpartyAccountId: String? = null,
    @ColumnInfo(name = "merchant_id")
    val merchantId: String? = null,
    @ColumnInfo(name = "raw_merchant_text")
    val rawMerchantText: String? = null,
    @ColumnInfo(name = "recipient_name")
    val recipientName: String? = null,
    @ColumnInfo(name = "recipient_upi_vpa")
    val recipientUpiVpa: String? = null,
    @ColumnInfo(name = "category_id")
    val categoryId: String? = null,
    @ColumnInfo(name = "description")
    val description: String? = null,
    @ColumnInfo(name = "reference_number")
    val referenceNumber: String? = null,
    @ColumnInfo(name = "source_sms_id")
    val sourceSmsId: String? = null,
    @ColumnInfo(name = "source_app_code")
    val sourceAppCode: String? = null,
    @ColumnInfo(name = "source_type")
    val sourceType: TransactionSourceType,
    @ColumnInfo(name = "confidence_level")
    val confidenceLevel: ConfidenceLevel,
    @ColumnInfo(name = "confidence_score")
    val confidenceScore: Int,
    @ColumnInfo(name = "verification_status")
    val verificationStatus: VerificationStatus,
    @ColumnInfo(name = "linked_transaction_id")
    val linkedTransactionId: String? = null,
    @ColumnInfo(name = "subscription_id")
    val subscriptionId: String? = null,
    @ColumnInfo(name = "dedup_fingerprint")
    val dedupFingerprint: String,
    @ColumnInfo(name = "is_excluded_from_totals")
    val isExcludedFromTotals: Boolean = false,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "counterparty_name")
    val counterpartyName: String? = null,
    @ColumnInfo(name = "matched_contact_name")
    val matchedContactName: String? = null,
    @ColumnInfo(name = "upi_narration")
    val upiNarration: String? = null,
    @ColumnInfo(name = "user_note")
    val userNote: String? = null,
    @ColumnInfo(name = "principal_minor")
    val principalMinor: Long? = null,
    @ColumnInfo(name = "interest_minor")
    val interestMinor: Long? = null,
    @ColumnInfo(name = "detected_account_hint")
    val detectedAccountHint: String? = null,
    @ColumnInfo(name = "message_category")
    val messageCategory: FinancialMessageCategory? = null,
)

@Entity(
    tableName = "pending_clarifications",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["transaction_id"], unique = true, name = "index_pending_clarifications_transaction_id"),
        Index(value = ["status", "snooze_until_epoch_ms"], name = "index_pending_clarifications_status_snooze"),
    ],
)
data class PendingClarificationEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "transaction_id")
    val transactionId: String,
    @ColumnInfo(name = "prompt_reason")
    val promptReason: ClarificationPromptReason,
    @ColumnInfo(name = "suggested_category_ids_json")
    val suggestedCategoryIdsJson: String = "[]",
    @ColumnInfo(name = "status")
    val status: ClarificationStatus = ClarificationStatus.OPEN,
    @ColumnInfo(name = "interaction_channel")
    val interactionChannel: ClarificationChannel = ClarificationChannel.IN_APP,
    @ColumnInfo(name = "snooze_until_epoch_ms")
    val snoozeUntilEpochMs: Long? = null,
    @ColumnInfo(name = "prompt_count")
    val promptCount: Int = 0,
    @ColumnInfo(name = "last_prompted_at_epoch_ms")
    val lastPromptedAtEpochMs: Long? = null,
    @ColumnInfo(name = "resolved_at_epoch_ms")
    val resolvedAtEpochMs: Long? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
)
