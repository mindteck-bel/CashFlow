package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.LoanKind
import com.cashflow.core.money.CurrencyCode

@Entity(
    tableName = "accounts",
    indices = [
        Index(
            value = ["institution_name", "masked_number", "account_type"],
            unique = true,
            name = "index_accounts_institution_masked_type",
        ),
        Index(value = ["is_archived"], name = "index_accounts_is_archived"),
        Index(
            value = ["canonical_institution_key", "masked_number"],
            name = "index_accounts_canonical_inst_mask",
        ),
        Index(value = ["ownership_status"], name = "index_accounts_ownership_status"),
        Index(value = ["custom_account_type_id"], name = "index_accounts_custom_type"),
    ],
)
data class AccountEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "account_type")
    val accountType: AccountType,
    @ColumnInfo(name = "institution_name")
    val institutionName: String? = null,
    @ColumnInfo(name = "masked_number")
    val maskedNumber: String? = null,
    @ColumnInfo(name = "upi_handle_suffix")
    val upiHandleSuffix: String? = null,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "opening_balance_minor")
    val openingBalanceMinor: Long = 0L,
    @ColumnInfo(name = "calculated_balance_minor")
    val calculatedBalanceMinor: Long = 0L,
    @ColumnInfo(name = "last_reported_balance_minor")
    val lastReportedBalanceMinor: Long? = null,
    @ColumnInfo(name = "last_reported_balance_at_epoch_ms")
    val lastReportedBalanceAtEpochMs: Long? = null,
    @ColumnInfo(name = "credit_limit_minor")
    val creditLimitMinor: Long? = null,
    @ColumnInfo(name = "track_card_purchases_individually")
    val trackCardPurchasesIndividually: Boolean = true,
    @ColumnInfo(name = "billing_cycle_day")
    val billingCycleDay: Int? = null,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "ownership_status", defaultValue = "CONFIRMED")
    val ownershipStatus: AccountOwnershipStatus = AccountOwnershipStatus.CONFIRMED,
    @ColumnInfo(name = "is_auto_created", defaultValue = "0")
    val isAutoCreated: Boolean = false,
    @ColumnInfo(name = "canonical_institution_key")
    val canonicalInstitutionKey: String? = null,
    @ColumnInfo(name = "available_credit_limit_minor")
    val availableCreditLimitMinor: Long? = null,
    @ColumnInfo(name = "credit_card_outstanding_minor")
    val creditCardOutstandingMinor: Long? = null,
    @ColumnInfo(name = "loan_original_principal_minor")
    val loanOriginalPrincipalMinor: Long? = null,
    @ColumnInfo(name = "loan_interest_rate_bps")
    val loanInterestRateBps: Int? = null,
    @ColumnInfo(name = "loan_emi_amount_minor")
    val loanEmiAmountMinor: Long? = null,
    @ColumnInfo(name = "loan_emi_day")
    val loanEmiDay: Int? = null,
    @ColumnInfo(name = "loan_kind")
    val loanKind: LoanKind? = null,
    @ColumnInfo(name = "custom_account_type_id")
    val customAccountTypeId: String? = null,
)

@Entity(
    tableName = "ignored_account_references",
    indices = [
        Index(
            value = ["canonical_institution_key", "masked_number", "account_type"],
            unique = true,
            name = "index_ignored_account_refs_inst_mask_type",
        ),
    ],
)
data class IgnoredAccountReferenceEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "canonical_institution_key")
    val canonicalInstitutionKey: String? = null,
    @ColumnInfo(name = "masked_number")
    val maskedNumber: String? = null,
    @ColumnInfo(name = "account_type")
    val accountType: AccountType,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "balance_snapshots",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = SmsMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_sms_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(
            value = ["account_id", "recorded_at_epoch_ms"],
            orders = [Index.Order.ASC, Index.Order.DESC],
            name = "index_balance_snapshots_account_recorded_desc",
        ),
        Index(value = ["source_sms_id"], name = "index_balance_snapshots_source_sms_id"),
    ],
)
data class BalanceSnapshotEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "reported_balance_minor")
    val reportedBalanceMinor: Long,
    @ColumnInfo(name = "calculated_balance_at_time_minor")
    val calculatedBalanceAtTimeMinor: Long,
    @ColumnInfo(name = "discrepancy_minor")
    val discrepancyMinor: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "source")
    val source: BalanceSnapshotSource,
    @ColumnInfo(name = "source_sms_id")
    val sourceSmsId: String? = null,
    @ColumnInfo(name = "recorded_at_epoch_ms")
    val recordedAtEpochMs: Long,
)
