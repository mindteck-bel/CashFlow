package com.cashflow.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AccountType {
    SAVINGS,
    SALARY,
    CREDIT_CARD,
    CASH,
    UPI_LINKED,
    WALLET,
    CUSTOM,
}

@Serializable
enum class CategoryKind {
    INCOME,
    EXPENSE,
    TRANSFER,
    SYSTEM,
}

@Serializable
enum class MerchantAliasMatchType {
    EXACT,
    PREFIX,
    CONTAINS,
    UPI_VPA,
}

@Serializable
enum class MerchantAliasSource {
    SEEDED,
    USER_LEARNED,
}

@Serializable
enum class MerchantRuleMatchField {
    MERCHANT_NORMALIZED,
    UPI_VPA,
    DESCRIPTION,
    SENDER_ID,
}

@Serializable
enum class MerchantRuleMatchOperator {
    EQUALS,
    STARTS_WITH,
    CONTAINS,
}

@Serializable
enum class SmsRetentionState {
    REDACTED,
    PURGED,
}

@Serializable
enum class SmsClassificationOutcome {
    TRANSACTION,
    BALANCE_ONLY,
    OTP_IGNORED,
    PROMO_IGNORED,
    FAILED_TXN,
    UNPARSED,
}

@Serializable
enum class SmsProcessingTriggerSource {
    REALTIME_BROADCAST,
    INTAKE_DRAIN,
    HISTORICAL_IMPORT,
    MANUAL_REPARSE,
}

@Serializable
enum class SmsProcessingStatus {
    PARSED,
    PARTIAL,
    DUPLICATE,
    IGNORED,
    FAILED,
}

@Serializable
enum class TransactionType {
    INCOME,
    EXPENSE,
    INTERNAL_TRANSFER,
    REFUND,
    REVERSAL,
    CREDIT_CARD_PAYMENT,
    EMI,
    INVESTMENT,
    OTHER,
}

@Serializable
enum class TransactionDirection {
    CREDIT,
    DEBIT,
}

@Serializable
enum class TransactionSourceType {
    SMS_AUTO,
    SMS_IMPORT,
    MANUAL,
}

@Serializable
enum class ConfidenceLevel {
    HIGH,
    MEDIUM,
    LOW,
}

@Serializable
enum class VerificationStatus {
    AUTO_CATEGORIZED,
    USER_VERIFIED,
    PENDING_CLARIFICATION,
    MANUALLY_ENTERED,
    IGNORED,
}

@Serializable
enum class ClarificationPromptReason {
    UNKNOWN_MERCHANT,
    LOW_CONFIDENCE_CATEGORY,
    AMBIGUOUS_TRANSFER,
    POSSIBLE_DUPLICATE,
    MISSING_ACCOUNT,
}

@Serializable
enum class ClarificationStatus {
    OPEN,
    SNOOZED,
    RESOLVED,
    DISMISSED,
}

@Serializable
enum class ClarificationChannel {
    SMART_POPUP,
    NOTIFICATION,
    IN_APP,
}

@Serializable
enum class BillingCycle {
    WEEKLY,
    MONTHLY,
    QUARTERLY,
    HALF_YEARLY,
    ANNUAL,
    CUSTOM_DAYS,
}

@Serializable
enum class SubscriptionStatus {
    ACTIVE,
    PAUSED,
    CANCELLED,
}

@Serializable
enum class RecurringApprovalStatus {
    DETECTED_PENDING_REVIEW,
    APPROVED,
    REJECTED_NOT_SUBSCRIPTION,
}

@Serializable
enum class BudgetPeriodType {
    MONTHLY,
    QUARTERLY,
    YEARLY,
}

@Serializable
enum class FinancialGoalStatus {
    ACTIVE,
    COMPLETED,
    PAUSED,
    ARCHIVED,
}

@Serializable
enum class BalanceSnapshotSource {
    SMS_REPORTED,
    MANUAL_ADJUSTMENT,
    OPENING_BALANCE,
}

@Serializable
enum class BackupOperationType {
    ENCRYPTED_BACKUP_EXPORT,
    ENCRYPTED_BACKUP_RESTORE,
    CSV_EXPORT,
    MONTHLY_REPORT_EXPORT,
}

@Serializable
enum class BackupVerificationStatus {
    VERIFIED,
    FAILED_TAMPERED,
    FAILED_AUTH,
    CANCELLED,
}
