package com.cashflow.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cashflow.core.model.AccountGroup
import com.cashflow.core.model.AssetLiabilityKind
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.DepositCompounding
import com.cashflow.core.model.FnoPositionStatus
import com.cashflow.core.model.FnoTradeSide
import com.cashflow.core.model.InstrumentKind
import com.cashflow.core.model.SipScheduleStatus
import com.cashflow.core.model.ValuationSource
import com.cashflow.core.money.CurrencyCode

@Entity(
    tableName = "custom_account_types",
    indices = [
        Index(value = ["name"], unique = true, name = "index_custom_account_types_name"),
        Index(value = ["is_archived"], name = "index_custom_account_types_archived"),
        Index(value = ["parent_type_id"], name = "index_custom_account_types_parent"),
    ],
)
data class CustomAccountTypeEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "account_group")
    val accountGroup: AccountGroup = AccountGroup.CUSTOM,
    @ColumnInfo(name = "asset_liability_kind")
    val assetLiabilityKind: AssetLiabilityKind = AssetLiabilityKind.ASSET,
    @ColumnInfo(name = "is_payment_source_eligible", defaultValue = "0")
    val isPaymentSourceEligible: Boolean = false,
    @ColumnInfo(name = "icon_key")
    val iconKey: String = "custom",
    @ColumnInfo(name = "color_token")
    val colorToken: String = "teal",
    @ColumnInfo(name = "parent_type_id")
    val parentTypeId: String? = null,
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
    tableName = "deposit_terms",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["account_id"], unique = true, name = "index_deposit_terms_account")],
)
data class DepositTermsEntity(
    @PrimaryKey
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "principal_minor")
    val principalMinor: Long,
    @ColumnInfo(name = "interest_rate_bps")
    val interestRateBps: Int? = null,
    @ColumnInfo(name = "start_date_local")
    val startDateLocal: String? = null,
    @ColumnInfo(name = "maturity_date_local")
    val maturityDateLocal: String? = null,
    @ColumnInfo(name = "compounding")
    val compounding: DepositCompounding = DepositCompounding.QUARTERLY,
    @ColumnInfo(name = "rd_installment_minor")
    val rdInstallmentMinor: Long? = null,
    @ColumnInfo(name = "bank_name")
    val bankName: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "retirement_scheme_details",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["account_id"], unique = true, name = "index_retirement_scheme_account")],
)
data class RetirementSchemeDetailsEntity(
    @PrimaryKey
    @ColumnInfo(name = "account_id")
    val accountId: String,
    /** For NPS this stores the PRAN; for EPF/PF it may store UAN / member ID. */
    @ColumnInfo(name = "scheme_account_number")
    val schemeAccountNumber: String? = null,
    @ColumnInfo(name = "employer_name")
    val employerName: String? = null,
    @ColumnInfo(name = "contribution_day")
    val contributionDay: Int? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "investment_holdings",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["account_id"], name = "index_investment_holdings_account"),
        Index(value = ["is_archived"], name = "index_investment_holdings_archived"),
    ],
)
data class InvestmentHoldingEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "instrument_kind")
    val instrumentKind: InstrumentKind,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "symbol_or_isin")
    val symbolOrIsin: String? = null,
    @ColumnInfo(name = "folio_or_demat_ref")
    val folioOrDematRef: String? = null,
    @ColumnInfo(name = "quantity_micro")
    val quantityMicro: Long = 0L,
    @ColumnInfo(name = "cost_basis_minor")
    val costBasisMinor: Long = 0L,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "holding_valuations",
    foreignKeys = [
        ForeignKey(
            entity = InvestmentHoldingEntity::class,
            parentColumns = ["id"],
            childColumns = ["holding_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            value = ["holding_id", "as_of_epoch_ms"],
            orders = [Index.Order.ASC, Index.Order.DESC],
            name = "index_holding_valuations_holding_asof",
        ),
    ],
)
data class HoldingValuationEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "holding_id")
    val holdingId: String,
    @ColumnInfo(name = "as_of_epoch_ms")
    val asOfEpochMs: Long,
    @ColumnInfo(name = "value_minor")
    val valueMinor: Long,
    @ColumnInfo(name = "unit_price_minor")
    val unitPriceMinor: Long? = null,
    @ColumnInfo(name = "source")
    val source: ValuationSource,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "recorded_at_epoch_ms")
    val recordedAtEpochMs: Long,
)

@Entity(
    tableName = "sip_schedules",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = InvestmentHoldingEntity::class,
            parentColumns = ["id"],
            childColumns = ["holding_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["funding_account_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["account_id"], name = "index_sip_schedules_account"),
        Index(value = ["holding_id"], name = "index_sip_schedules_holding"),
        Index(value = ["status"], name = "index_sip_schedules_status"),
        Index(value = ["funding_account_id"], name = "index_sip_schedules_funding"),
    ],
)
data class SipScheduleEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "holding_id")
    val holdingId: String? = null,
    @ColumnInfo(name = "amount_minor")
    val amountMinor: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "cadence")
    val cadence: BillingCycle = BillingCycle.MONTHLY,
    @ColumnInfo(name = "day_of_period")
    val dayOfPeriod: Int? = null,
    @ColumnInfo(name = "next_due_date_local")
    val nextDueDateLocal: String? = null,
    @ColumnInfo(name = "status")
    val status: SipScheduleStatus = SipScheduleStatus.ACTIVE,
    @ColumnInfo(name = "funding_account_id")
    val fundingAccountId: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "fno_positions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["account_id"], name = "index_fno_positions_account"),
        Index(value = ["status"], name = "index_fno_positions_status"),
    ],
)
data class FnoPositionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "underlying_symbol")
    val underlyingSymbol: String,
    @ColumnInfo(name = "instrument_label")
    val instrumentLabel: String,
    @ColumnInfo(name = "quantity")
    val quantity: Long,
    @ColumnInfo(name = "average_price_minor")
    val averagePriceMinor: Long,
    @ColumnInfo(name = "margin_blocked_minor")
    val marginBlockedMinor: Long? = null,
    @ColumnInfo(name = "status")
    val status: FnoPositionStatus = FnoPositionStatus.OPEN,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "opened_at_epoch_ms")
    val openedAtEpochMs: Long,
    @ColumnInfo(name = "closed_at_epoch_ms")
    val closedAtEpochMs: Long? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "fno_trades",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = FnoPositionEntity::class,
            parentColumns = ["id"],
            childColumns = ["position_id"],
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
        Index(value = ["account_id"], name = "index_fno_trades_account"),
        Index(value = ["position_id"], name = "index_fno_trades_position"),
        Index(value = ["linked_transaction_id"], name = "index_fno_trades_linked_txn"),
        Index(value = ["traded_at_epoch_ms"], name = "index_fno_trades_traded_at"),
    ],
)
data class FnoTradeEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "position_id")
    val positionId: String? = null,
    @ColumnInfo(name = "trade_side")
    val tradeSide: FnoTradeSide,
    @ColumnInfo(name = "underlying_symbol")
    val underlyingSymbol: String,
    @ColumnInfo(name = "instrument_label")
    val instrumentLabel: String,
    @ColumnInfo(name = "quantity")
    val quantity: Long,
    @ColumnInfo(name = "price_minor")
    val priceMinor: Long,
    @ColumnInfo(name = "brokerage_minor")
    val brokerageMinor: Long = 0L,
    @ColumnInfo(name = "charges_minor")
    val chargesMinor: Long = 0L,
    @ColumnInfo(name = "realized_pnl_minor")
    val realizedPnlMinor: Long? = null,
    @ColumnInfo(name = "traded_at_epoch_ms")
    val tradedAtEpochMs: Long,
    @ColumnInfo(name = "currency_code")
    val currencyCode: CurrencyCode = CurrencyCode.INR,
    @ColumnInfo(name = "linked_transaction_id")
    val linkedTransactionId: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
)
