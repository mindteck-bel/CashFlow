package com.cashflow.core.database.converter

import androidx.room.TypeConverter
import com.cashflow.core.model.AccountGroup
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.AssetLiabilityKind
import com.cashflow.core.model.BackupOperationType
import com.cashflow.core.model.BackupVerificationStatus
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.ClarificationChannel
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.DepositCompounding
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.FinancialObligationKind
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.FnoPositionStatus
import com.cashflow.core.model.FnoTradeSide
import com.cashflow.core.model.InstrumentKind
import com.cashflow.core.model.LoanKind
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.SipScheduleStatus
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.SmsRetentionState
import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.ValuationSource
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import java.time.Instant

class DatabaseConverters {

    @TypeConverter
    fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun toInstant(epochMs: Long?): Instant? = epochMs?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun fromCurrencyCode(value: CurrencyCode?): String? = value?.isoCode

    @TypeConverter
    fun toCurrencyCode(isoCode: String?): CurrencyCode? =
        isoCode?.let(CurrencyCode::fromIsoCode)

    @TypeConverter
    fun fromSecurityEventType(value: SecurityEventType?): String? = value?.name

    @TypeConverter
    fun toSecurityEventType(name: String?): SecurityEventType? =
        name?.let { enumValueOf<SecurityEventType>(it) }

    @TypeConverter
    fun fromSecurityEventSeverity(value: SecurityEventSeverity?): String? = value?.name

    @TypeConverter
    fun toSecurityEventSeverity(name: String?): SecurityEventSeverity? =
        name?.let { enumValueOf<SecurityEventSeverity>(it) }

    @TypeConverter
    fun fromAccountType(value: AccountType?): String? = value?.name

    @TypeConverter
    fun toAccountType(name: String?): AccountType? = name?.let { enumValueOf<AccountType>(it) }

    @TypeConverter
    fun fromCategoryKind(value: CategoryKind?): String? = value?.name

    @TypeConverter
    fun toCategoryKind(name: String?): CategoryKind? = name?.let { enumValueOf<CategoryKind>(it) }

    @TypeConverter
    fun fromMerchantAliasMatchType(value: MerchantAliasMatchType?): String? = value?.name

    @TypeConverter
    fun toMerchantAliasMatchType(name: String?): MerchantAliasMatchType? =
        name?.let { enumValueOf<MerchantAliasMatchType>(it) }

    @TypeConverter
    fun fromMerchantAliasSource(value: MerchantAliasSource?): String? = value?.name

    @TypeConverter
    fun toMerchantAliasSource(name: String?): MerchantAliasSource? =
        name?.let { enumValueOf<MerchantAliasSource>(it) }

    @TypeConverter
    fun fromMerchantRuleMatchField(value: MerchantRuleMatchField?): String? = value?.name

    @TypeConverter
    fun toMerchantRuleMatchField(name: String?): MerchantRuleMatchField? =
        name?.let { enumValueOf<MerchantRuleMatchField>(it) }

    @TypeConverter
    fun fromMerchantRuleMatchOperator(value: MerchantRuleMatchOperator?): String? = value?.name

    @TypeConverter
    fun toMerchantRuleMatchOperator(name: String?): MerchantRuleMatchOperator? =
        name?.let { enumValueOf<MerchantRuleMatchOperator>(it) }

    @TypeConverter
    fun fromSmsRetentionState(value: SmsRetentionState?): String? = value?.name

    @TypeConverter
    fun toSmsRetentionState(name: String?): SmsRetentionState? =
        name?.let { enumValueOf<SmsRetentionState>(it) }

    @TypeConverter
    fun fromSmsClassificationOutcome(value: SmsClassificationOutcome?): String? = value?.name

    @TypeConverter
    fun toSmsClassificationOutcome(name: String?): SmsClassificationOutcome? =
        name?.let { enumValueOf<SmsClassificationOutcome>(it) }

    @TypeConverter
    fun fromSmsProcessingTriggerSource(value: SmsProcessingTriggerSource?): String? = value?.name

    @TypeConverter
    fun toSmsProcessingTriggerSource(name: String?): SmsProcessingTriggerSource? =
        name?.let { enumValueOf<SmsProcessingTriggerSource>(it) }

    @TypeConverter
    fun fromSmsProcessingStatus(value: SmsProcessingStatus?): String? = value?.name

    @TypeConverter
    fun toSmsProcessingStatus(name: String?): SmsProcessingStatus? =
        name?.let { enumValueOf<SmsProcessingStatus>(it) }

    @TypeConverter
    fun fromTransactionType(value: TransactionType?): String? = value?.name

    @TypeConverter
    fun toTransactionType(name: String?): TransactionType? =
        name?.let { enumValueOf<TransactionType>(it) }

    @TypeConverter
    fun fromTransactionDirection(value: TransactionDirection?): String? = value?.name

    @TypeConverter
    fun toTransactionDirection(name: String?): TransactionDirection? =
        name?.let { enumValueOf<TransactionDirection>(it) }

    @TypeConverter
    fun fromTransactionSourceType(value: TransactionSourceType?): String? = value?.name

    @TypeConverter
    fun toTransactionSourceType(name: String?): TransactionSourceType? =
        name?.let { enumValueOf<TransactionSourceType>(it) }

    @TypeConverter
    fun fromConfidenceLevel(value: ConfidenceLevel?): String? = value?.name

    @TypeConverter
    fun toConfidenceLevel(name: String?): ConfidenceLevel? =
        name?.let { enumValueOf<ConfidenceLevel>(it) }

    @TypeConverter
    fun fromVerificationStatus(value: VerificationStatus?): String? = value?.name

    @TypeConverter
    fun toVerificationStatus(name: String?): VerificationStatus? =
        name?.let { enumValueOf<VerificationStatus>(it) }

    @TypeConverter
    fun fromClarificationPromptReason(value: ClarificationPromptReason?): String? = value?.name

    @TypeConverter
    fun toClarificationPromptReason(name: String?): ClarificationPromptReason? =
        name?.let { enumValueOf<ClarificationPromptReason>(it) }

    @TypeConverter
    fun fromClarificationStatus(value: ClarificationStatus?): String? = value?.name

    @TypeConverter
    fun toClarificationStatus(name: String?): ClarificationStatus? =
        name?.let { enumValueOf<ClarificationStatus>(it) }

    @TypeConverter
    fun fromClarificationChannel(value: ClarificationChannel?): String? = value?.name

    @TypeConverter
    fun toClarificationChannel(name: String?): ClarificationChannel? =
        name?.let { enumValueOf<ClarificationChannel>(it) }

    @TypeConverter
    fun fromBillingCycle(value: BillingCycle?): String? = value?.name

    @TypeConverter
    fun toBillingCycle(name: String?): BillingCycle? =
        name?.let { enumValueOf<BillingCycle>(it) }

    @TypeConverter
    fun fromSubscriptionStatus(value: SubscriptionStatus?): String? = value?.name

    @TypeConverter
    fun toSubscriptionStatus(name: String?): SubscriptionStatus? =
        name?.let { enumValueOf<SubscriptionStatus>(it) }

    @TypeConverter
    fun fromRecurringApprovalStatus(value: RecurringApprovalStatus?): String? = value?.name

    @TypeConverter
    fun toRecurringApprovalStatus(name: String?): RecurringApprovalStatus? =
        name?.let { enumValueOf<RecurringApprovalStatus>(it) }

    @TypeConverter
    fun fromBudgetPeriodType(value: BudgetPeriodType?): String? = value?.name

    @TypeConverter
    fun toBudgetPeriodType(name: String?): BudgetPeriodType? =
        name?.let { enumValueOf<BudgetPeriodType>(it) }

    @TypeConverter
    fun fromFinancialGoalStatus(value: FinancialGoalStatus?): String? = value?.name

    @TypeConverter
    fun toFinancialGoalStatus(name: String?): FinancialGoalStatus? =
        name?.let { enumValueOf<FinancialGoalStatus>(it) }

    @TypeConverter
    fun fromBalanceSnapshotSource(value: BalanceSnapshotSource?): String? = value?.name

    @TypeConverter
    fun toBalanceSnapshotSource(name: String?): BalanceSnapshotSource? =
        name?.let { enumValueOf<BalanceSnapshotSource>(it) }

    @TypeConverter
    fun fromBackupOperationType(value: BackupOperationType?): String? = value?.name

    @TypeConverter
    fun toBackupOperationType(name: String?): BackupOperationType? =
        name?.let { enumValueOf<BackupOperationType>(it) }

    @TypeConverter
    fun fromBackupVerificationStatus(value: BackupVerificationStatus?): String? = value?.name

    @TypeConverter
    fun toBackupVerificationStatus(name: String?): BackupVerificationStatus? =
        name?.let { enumValueOf<BackupVerificationStatus>(it) }

    @TypeConverter
    fun fromAccountOwnershipStatus(value: AccountOwnershipStatus?): String? = value?.name

    @TypeConverter
    fun toAccountOwnershipStatus(name: String?): AccountOwnershipStatus? =
        name?.let { enumValueOf<AccountOwnershipStatus>(it) }

    @TypeConverter
    fun fromFinancialMessageCategory(value: FinancialMessageCategory?): String? = value?.name

    @TypeConverter
    fun toFinancialMessageCategory(name: String?): FinancialMessageCategory? =
        name?.let { enumValueOf<FinancialMessageCategory>(it) }

    @TypeConverter
    fun fromSmsSourceChannel(value: SmsSourceChannel?): String? = value?.name

    @TypeConverter
    fun toSmsSourceChannel(name: String?): SmsSourceChannel? =
        name?.let { enumValueOf<SmsSourceChannel>(it) }

    @TypeConverter
    fun fromFinancialObligationKind(value: FinancialObligationKind?): String? = value?.name

    @TypeConverter
    fun toFinancialObligationKind(name: String?): FinancialObligationKind? =
        name?.let { enumValueOf<FinancialObligationKind>(it) }

    @TypeConverter
    fun fromFinancialObligationStatus(value: FinancialObligationStatus?): String? = value?.name

    @TypeConverter
    fun toFinancialObligationStatus(name: String?): FinancialObligationStatus? =
        name?.let { enumValueOf<FinancialObligationStatus>(it) }

    @TypeConverter
    fun fromAccountGroup(value: AccountGroup?): String? = value?.name

    @TypeConverter
    fun toAccountGroup(name: String?): AccountGroup? =
        name?.let { enumValueOf<AccountGroup>(it) }

    @TypeConverter
    fun fromLoanKind(value: LoanKind?): String? = value?.name

    @TypeConverter
    fun toLoanKind(name: String?): LoanKind? =
        name?.let { enumValueOf<LoanKind>(it) }

    @TypeConverter
    fun fromAssetLiabilityKind(value: AssetLiabilityKind?): String? = value?.name

    @TypeConverter
    fun toAssetLiabilityKind(name: String?): AssetLiabilityKind? =
        name?.let { enumValueOf<AssetLiabilityKind>(it) }

    @TypeConverter
    fun fromInstrumentKind(value: InstrumentKind?): String? = value?.name

    @TypeConverter
    fun toInstrumentKind(name: String?): InstrumentKind? =
        name?.let { enumValueOf<InstrumentKind>(it) }

    @TypeConverter
    fun fromValuationSource(value: ValuationSource?): String? = value?.name

    @TypeConverter
    fun toValuationSource(name: String?): ValuationSource? =
        name?.let { enumValueOf<ValuationSource>(it) }

    @TypeConverter
    fun fromSipScheduleStatus(value: SipScheduleStatus?): String? = value?.name

    @TypeConverter
    fun toSipScheduleStatus(name: String?): SipScheduleStatus? =
        name?.let { enumValueOf<SipScheduleStatus>(it) }

    @TypeConverter
    fun fromDepositCompounding(value: DepositCompounding?): String? = value?.name

    @TypeConverter
    fun toDepositCompounding(name: String?): DepositCompounding? =
        name?.let { enumValueOf<DepositCompounding>(it) }

    @TypeConverter
    fun fromFnoTradeSide(value: FnoTradeSide?): String? = value?.name

    @TypeConverter
    fun toFnoTradeSide(name: String?): FnoTradeSide? =
        name?.let { enumValueOf<FnoTradeSide>(it) }

    @TypeConverter
    fun fromFnoPositionStatus(value: FnoPositionStatus?): String? = value?.name

    @TypeConverter
    fun toFnoPositionStatus(name: String?): FnoPositionStatus? =
        name?.let { enumValueOf<FnoPositionStatus>(it) }
}
