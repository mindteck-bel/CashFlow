package com.cashflow.core.model

import kotlinx.serialization.Serializable

/**
 * System-defined account types. UI labels such as SIP and PRAN are **not** types:
 * SIP is a [SipScheduleStatus] schedule; PRAN is a field on NPS retirement details.
 */
@Serializable
enum class AccountType {
    BANK,
    SAVINGS,
    SALARY,
    CURRENT,
    FIXED_DEPOSIT,
    RECURRING_DEPOSIT,
    CREDIT_CARD,
    LOAN,
    OTHER_BORROWING,
    EPF,
    VPF,
    PPF,
    NPS,
    APY,
    SSY,
    OTHER_PENSION,
    MUTUAL_FUND,
    BROKERAGE,
    BOND,
    SGB,
    GOLD,
    FNO_DERIVATIVES,
    OTHER_INVESTMENT,
    CASH,
    UPI_LINKED,
    WALLET,
    MEAL_BENEFIT,
    CUSTOM,
    ;

    val accountGroup: AccountGroup
        get() = when (this) {
            BANK, SAVINGS, SALARY, CURRENT, FIXED_DEPOSIT, RECURRING_DEPOSIT, UPI_LINKED ->
                AccountGroup.BANKING
            CREDIT_CARD, LOAN, OTHER_BORROWING ->
                AccountGroup.CREDIT_AND_LIABILITIES
            EPF, VPF, PPF, NPS, APY, SSY, OTHER_PENSION ->
                AccountGroup.RETIREMENT_AND_GOVERNMENT
            MUTUAL_FUND, BROKERAGE, BOND, SGB, GOLD, FNO_DERIVATIVES, OTHER_INVESTMENT ->
                AccountGroup.INVESTMENTS
            MEAL_BENEFIT, WALLET, CASH ->
                AccountGroup.EVERYDAY_MONEY
            CUSTOM ->
                AccountGroup.CUSTOM
        }

    val isBankAccount: Boolean
        get() = this == BANK || this == SAVINGS || this == SALARY || this == CURRENT || this == UPI_LINKED

    val isDeposit: Boolean
        get() = this == FIXED_DEPOSIT || this == RECURRING_DEPOSIT

    val isMealBenefit: Boolean
        get() = this == MEAL_BENEFIT

    val isLiability: Boolean
        get() = this == CREDIT_CARD || this == LOAN || this == OTHER_BORROWING

    val isRetirement: Boolean
        get() = accountGroup == AccountGroup.RETIREMENT_AND_GOVERNMENT

    val isInvestment: Boolean
        get() = accountGroup == AccountGroup.INVESTMENTS

    val isEverydayMoney: Boolean
        get() = accountGroup == AccountGroup.EVERYDAY_MONEY

    /**
     * Real bank/cash balances for portfolio "Bank & cash".
     * Includes wallets and cash; excludes meal/benefit cards (tracked separately),
     * deposits (rolled in by the portfolio calculator), retirement, investments, and liabilities.
     */
    val isBankOrCashBalance: Boolean
        get() = isBankAccount || this == WALLET || this == CASH

    /**
     * Whether this system type can be used as a payment source for an Expense.
     * [CUSTOM] is never inherently eligible — custom types need an explicit flag.
     */
    val isPaymentCapableSource: Boolean
        get() = when (this) {
            BANK, SAVINGS, SALARY, CURRENT, UPI_LINKED,
            CASH, WALLET, MEAL_BENEFIT, CREDIT_CARD,
            -> true
            FIXED_DEPOSIT, RECURRING_DEPOSIT,
            LOAN, OTHER_BORROWING,
            EPF, VPF, PPF, NPS, APY, SSY, OTHER_PENSION,
            MUTUAL_FUND, BROKERAGE, BOND, SGB, GOLD, FNO_DERIVATIVES, OTHER_INVESTMENT,
            CUSTOM,
            -> false
        }

    /**
     * Accounts overview / detail-list presentation groups.
     * Credit cards and loans stay separate; investments and retirement stay separate.
     */
    val accountsListGroup: AccountsListGroup
        get() = when (this) {
            BANK, SAVINGS, SALARY, CURRENT, FIXED_DEPOSIT, RECURRING_DEPOSIT,
            UPI_LINKED, WALLET, CASH, CUSTOM,
            -> AccountsListGroup.BANK_AND_CASH
            MEAL_BENEFIT -> AccountsListGroup.MEAL_AND_BENEFIT
            CREDIT_CARD -> AccountsListGroup.CREDIT_CARDS
            LOAN, OTHER_BORROWING -> AccountsListGroup.LOANS
            EPF, VPF, PPF, NPS, APY, SSY, OTHER_PENSION,
            -> AccountsListGroup.RETIREMENT
            MUTUAL_FUND, BROKERAGE, BOND, SGB, GOLD, FNO_DERIVATIVES, OTHER_INVESTMENT,
            -> AccountsListGroup.INVESTMENTS
        }
}

/**
 * Presentation groups for the Accounts page. Independent of persisted [AccountGroup]
 * so custom-type metadata can keep legacy enum values without a destructive remap.
 */
@Serializable
enum class AccountsListGroup {
    BANK_AND_CASH,
    MEAL_AND_BENEFIT,
    INVESTMENTS,
    RETIREMENT,
    CREDIT_CARDS,
    LOANS,
}

fun AccountGroup.toAccountsListGroup(): AccountsListGroup = when (this) {
    AccountGroup.BANKING, AccountGroup.EVERYDAY_MONEY, AccountGroup.CUSTOM ->
        AccountsListGroup.BANK_AND_CASH
    // Custom liability types without a loan/CC subtype default to the credit-cards list.
    AccountGroup.CREDIT_AND_LIABILITIES -> AccountsListGroup.CREDIT_CARDS
    AccountGroup.RETIREMENT_AND_GOVERNMENT -> AccountsListGroup.RETIREMENT
    AccountGroup.INVESTMENTS -> AccountsListGroup.INVESTMENTS
}

@Serializable
enum class AccountGroup {
    BANKING,
    CREDIT_AND_LIABILITIES,
    RETIREMENT_AND_GOVERNMENT,
    INVESTMENTS,
    EVERYDAY_MONEY,
    CUSTOM,
}

@Serializable
enum class LoanKind {
    PERSONAL,
    HOME,
    VEHICLE,
    OTHER,
}

@Serializable
enum class AssetLiabilityKind {
    ASSET,
    LIABILITY,
}

@Serializable
enum class InstrumentKind {
    MUTUAL_FUND_SCHEME,
    STOCK_EQUITY,
    ETF,
    BOND,
    SGB,
    GOLD,
    OTHER,
}

@Serializable
enum class ValuationSource {
    MANUAL,
    STATEMENT_IMPORT,
    NAV_ASOF,
    BROKER_FEED,
    COST_BASIS_FALLBACK,
}

@Serializable
enum class SipScheduleStatus {
    ACTIVE,
    PAUSED,
    COMPLETED,
    CANCELLED,
}

@Serializable
enum class DepositCompounding {
    SIMPLE,
    QUARTERLY,
    MONTHLY,
    ANNUAL,
    AT_MATURITY,
}

@Serializable
enum class FnoTradeSide {
    BUY,
    SELL,
}

@Serializable
enum class FnoPositionStatus {
    OPEN,
    CLOSED,
}

@Serializable
enum class AccountOwnershipStatus {
    CONFIRMED,
    PENDING_CONFIRMATION,
    UNASSIGNED_SYSTEM,
}

@Serializable
enum class FinancialMessageCategory {
    OTP_AUTH,
    FAILED_DECLINED_PAYMENT,
    LOAN_ADVERTISEMENT,
    PROMOTIONAL_MARKETING,
    BILL_REMINDER,
    MANDATE_OR_INFO_NOTICE,
    BALANCE_ALERT,
    CREDIT_CARD_PURCHASE,
    CREDIT_CARD_REPAYMENT,
    LOAN_DISBURSEMENT,
    LOAN_REPAYMENT_EMI,
    REFUND_REVERSAL,
    OWN_ACCOUNT_TRANSFER,
    TRANSACTION_ALERT,
    NON_FINANCIAL_INFO,
}

@Serializable
enum class SmsSourceChannel {
    SMS_INBOX,
    NOTIFICATION_SMS,
    NOTIFICATION_UPI,
    NOTIFICATION_BANK,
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
    BILL_REMINDER_IGNORED,
    LOAN_AD_IGNORED,
    STATEMENT_IGNORED,
    MANDATE_NOTICE_IGNORED,
    FAILED_TXN,
    UNPARSED,
}

@Serializable
enum class SmsProcessingTriggerSource {
    REALTIME_BROADCAST,
    INTAKE_DRAIN,
    // Retained for Room/backup backward compatibility with legacy records.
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
    LOAN_DISBURSEMENT,
    LOAN_REPAYMENT,
    INVESTMENT,
    EMPLOYER_BENEFIT,
    OTHER,
}

@Serializable
enum class FinancialObligationKind {
    UTILITY_BILL,
    LOAN_EMI,
    CREDIT_CARD_PAYMENT,
    INSURANCE_PREMIUM,
    SUBSCRIPTION_RENEWAL,
    OTHER,
}

@Serializable
enum class FinancialObligationStatus {
    UPCOMING,
    OVERDUE,
    PAID,
    CANCELLED,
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
    CONFIRM_ACCOUNT_OWNERSHIP,
    CONFIRM_LOAN_OR_EMI,
    CONFIRM_CC_REPAYMENT,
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
    MANUAL_VALUATION,
    STATEMENT_IMPORT,
}

@Serializable
enum class BackupOperationType {
    ENCRYPTED_BACKUP_EXPORT,
    ENCRYPTED_BACKUP_RESTORE,
    CSV_EXPORT,
    MONTHLY_REPORT_EXPORT,
    PDF_EXPORT,
    XLSX_EXPORT,
}

@Serializable
enum class BackupVerificationStatus {
    VERIFIED,
    FAILED_TAMPERED,
    FAILED_AUTH,
    CANCELLED,
}
