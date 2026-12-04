package com.cashflow.core.model

import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import kotlinx.serialization.Serializable

data class UserSecurityProfile(
    val id: Int = 1,
    val pinVerifierHash: ByteArray,
    val pinSalt: ByteArray,
    val kdfAlgorithm: String = "ARGON2ID",
    val kdfMemoryKib: Int,
    val kdfIterations: Int,
    val kdfParallelism: Int,
    val minPinLength: Int = 8,
    val failedAttempts: Int = 0,
    val lockoutUntilElapsedMs: Long = 0L,
    val lockoutUntilEpochMs: Long = 0L,
    val biometricEnabled: Boolean = false,
    val deviceCredentialFallbackEnabled: Boolean = false,
    val inactivityTimeoutSec: Int = 60,
    val keyVersion: Int = 1,
    val recoveryKeyConfigured: Boolean = false,
    val recoveryKeyCreatedAtEpochMs: Long? = null,
    val dbKeyRotatedAtEpochMs: Long? = null,
    val intakePublicKeySpki: ByteArray? = null,
    val wrappedIntakePrivateKey: ByteArray? = null,
    val updatedAtEpochMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UserSecurityProfile) return false
        return id == other.id &&
            pinVerifierHash.contentEquals(other.pinVerifierHash) &&
            pinSalt.contentEquals(other.pinSalt) &&
            kdfAlgorithm == other.kdfAlgorithm &&
            kdfMemoryKib == other.kdfMemoryKib &&
            kdfIterations == other.kdfIterations &&
            kdfParallelism == other.kdfParallelism &&
            minPinLength == other.minPinLength &&
            failedAttempts == other.failedAttempts &&
            lockoutUntilElapsedMs == other.lockoutUntilElapsedMs &&
            lockoutUntilEpochMs == other.lockoutUntilEpochMs &&
            biometricEnabled == other.biometricEnabled &&
            deviceCredentialFallbackEnabled == other.deviceCredentialFallbackEnabled &&
            inactivityTimeoutSec == other.inactivityTimeoutSec &&
            keyVersion == other.keyVersion &&
            recoveryKeyConfigured == other.recoveryKeyConfigured &&
            recoveryKeyCreatedAtEpochMs == other.recoveryKeyCreatedAtEpochMs &&
            dbKeyRotatedAtEpochMs == other.dbKeyRotatedAtEpochMs &&
            intakePublicKeySpki.contentEquals(other.intakePublicKeySpki) &&
            wrappedIntakePrivateKey.contentEquals(other.wrappedIntakePrivateKey) &&
            updatedAtEpochMs == other.updatedAtEpochMs
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + pinVerifierHash.contentHashCode()
        result = 31 * result + pinSalt.contentHashCode()
        result = 31 * result + kdfAlgorithm.hashCode()
        result = 31 * result + kdfMemoryKib
        result = 31 * result + kdfIterations
        result = 31 * result + kdfParallelism
        result = 31 * result + minPinLength
        result = 31 * result + failedAttempts
        result = 31 * result + lockoutUntilElapsedMs.hashCode()
        result = 31 * result + lockoutUntilEpochMs.hashCode()
        result = 31 * result + biometricEnabled.hashCode()
        result = 31 * result + deviceCredentialFallbackEnabled.hashCode()
        result = 31 * result + inactivityTimeoutSec
        result = 31 * result + keyVersion
        result = 31 * result + recoveryKeyConfigured.hashCode()
        result = 31 * result + (recoveryKeyCreatedAtEpochMs?.hashCode() ?: 0)
        result = 31 * result + (dbKeyRotatedAtEpochMs?.hashCode() ?: 0)
        result = 31 * result + (intakePublicKeySpki?.contentHashCode() ?: 0)
        result = 31 * result + (wrappedIntakePrivateKey?.contentHashCode() ?: 0)
        result = 31 * result + updatedAtEpochMs.hashCode()
        return result
    }
}

@Serializable
data class Account(
    val id: String,
    val name: String,
    val accountType: AccountType,
    val institutionName: String? = null,
    val maskedNumber: String? = null,
    val upiHandleSuffix: String? = null,
    val currency: CurrencyCode = CurrencyCode.INR,
    val openingBalanceMinor: Long = 0L,
    val calculatedBalanceMinor: Long = 0L,
    val lastReportedBalanceMinor: Long? = null,
    val lastReportedBalanceAtEpochMs: Long? = null,
    val creditLimitMinor: Long? = null,
    val trackCardPurchasesIndividually: Boolean = true,
    val billingCycleDay: Int? = null,
    val isArchived: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val ownershipStatus: AccountOwnershipStatus = AccountOwnershipStatus.CONFIRMED,
    val isAutoCreated: Boolean = false,
    val canonicalInstitutionKey: String? = null,
    val availableCreditLimitMinor: Long? = null,
    val creditCardOutstandingMinor: Long? = null,
    val loanOriginalPrincipalMinor: Long? = null,
    val loanInterestRateBps: Int? = null,
    val loanEmiAmountMinor: Long? = null,
    val loanEmiDay: Int? = null,
    /** Present when [accountType] is [AccountType.LOAN]; Personal / Home / Vehicle / Other. */
    val loanKind: LoanKind? = null,
    /** Optional FK to a user-defined type when [accountType] is [AccountType.CUSTOM]. */
    val customAccountTypeId: String? = null,
) {
    init {
        require(maskedNumber == null || maskedNumber.length <= 4) {
            "maskedNumber must contain at most 4 trailing digits"
        }
        require(billingCycleDay == null || billingCycleDay in 1..31) {
            "billingCycleDay must be in 1..31"
        }
        require(loanEmiDay == null || loanEmiDay in 1..31) {
            "loanEmiDay must be in 1..31"
        }
        require(loanInterestRateBps == null || loanInterestRateBps >= 0) {
            "loanInterestRateBps must be non-negative"
        }
    }

    val openingBalance: Money get() = Money(openingBalanceMinor, currency)
    val calculatedBalance: Money get() = Money(calculatedBalanceMinor, currency)
    val lastReportedBalance: Money? get() = lastReportedBalanceMinor?.let { Money(it, currency) }
    val creditLimit: Money? get() = creditLimitMinor?.let { Money(it, currency) }
    val availableCreditLimit: Money? get() = availableCreditLimitMinor?.let { Money(it, currency) }
    val creditCardOutstanding: Money? get() = creditCardOutstandingMinor?.let { Money(it, currency) }
    val loanOriginalPrincipal: Money? get() = loanOriginalPrincipalMinor?.let { Money(it, currency) }
    val loanEmiAmount: Money? get() = loanEmiAmountMinor?.let { Money(it, currency) }
}

@Serializable
data class IgnoredAccountReference(
    val id: String,
    val canonicalInstitutionKey: String? = null,
    val maskedNumber: String? = null,
    val accountType: AccountType,
    val createdAtEpochMs: Long,
) {
    init {
        require(maskedNumber == null || maskedNumber.length <= 4) {
            "maskedNumber must contain at most 4 trailing digits"
        }
    }
}

@Serializable
data class TransactionCategory(
    val id: String,
    val name: String,
    val parentCategoryId: String? = null,
    val kind: CategoryKind,
    val iconKey: String,
    val colorToken: String,
    val isSystemDefault: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class Merchant(
    val id: String,
    val canonicalName: String,
    val defaultCategoryId: String? = null,
    val isSeeded: Boolean = false,
    val isAggregator: Boolean = false,
    val isPersonalContact: Boolean = false,
    val isSubscriptionCandidate: Boolean = false,
    val notes: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class MerchantAlias(
    val id: String,
    val merchantId: String,
    val rawAlias: String,
    val normalizedAlias: String,
    val matchType: MerchantAliasMatchType,
    val source: MerchantAliasSource,
    val createdAtEpochMs: Long,
)

@Serializable
data class MerchantRule(
    val id: String,
    val ruleName: String,
    val matchField: MerchantRuleMatchField,
    val matchOperator: MerchantRuleMatchOperator,
    val matchPattern: String,
    val targetMerchantId: String? = null,
    val targetCategoryId: String? = null,
    val targetTransactionType: TransactionType? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val priority: Int = 100,
    val isEnabled: Boolean = true,
    val isUserCreated: Boolean = true,
    val hitCount: Int = 0,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * Minimal redacted SMS retention model.
 * Full raw SMS text is never persisted permanently.
 */
@Serializable
data class SmsMessageRecord(
    val id: String,
    val androidSmsId: Long? = null,
    val senderAddress: String,
    val maskedAccountSuffix: String? = null,
    val receivedAtEpochMs: Long,
    val receivedMinuteBucket: Long = receivedAtEpochMs / 60_000L,
    val bodySha256: String,
    val redactedSnippet: String? = null,
    val retentionState: SmsRetentionState = SmsRetentionState.REDACTED,
    val classificationOutcome: SmsClassificationOutcome,
    val createdAtEpochMs: Long,
    val messageCategory: FinancialMessageCategory? = null,
    val sourceChannel: SmsSourceChannel = SmsSourceChannel.SMS_INBOX,
) {
    init {
        require(maskedAccountSuffix == null || maskedAccountSuffix.length <= 4) {
            "maskedAccountSuffix must be at most 4 characters"
        }
        require(redactedSnippet == null || redactedSnippet.length <= MAX_REDACTED_SNIPPET_LENGTH) {
            "redactedSnippet must be <= $MAX_REDACTED_SNIPPET_LENGTH chars"
        }
    }

    companion object {
        const val MAX_REDACTED_SNIPPET_LENGTH = 160
    }
}

@Serializable
data class SmsProcessingHistoryRecord(
    val id: String,
    val smsMessageId: String,
    val processingRunId: String,
    val triggerSource: SmsProcessingTriggerSource,
    val parserRuleId: String? = null,
    val parserVersion: Int,
    val status: SmsProcessingStatus,
    val extractedTxnCount: Int = 0,
    val confidenceScore: Int = 0,
    val errorCode: String? = null,
    val processedAtEpochMs: Long,
) {
    init {
        require(confidenceScore in 0..100) { "confidenceScore must be in 0..100" }
    }
}

@Serializable
data class FinancialTransaction(
    val id: String,
    val amountMinor: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
    val transactionType: TransactionType,
    val direction: TransactionDirection,
    val occurredAtEpochMs: Long,
    val localDate: String,
    val accountId: String,
    val counterpartyAccountId: String? = null,
    val merchantId: String? = null,
    val rawMerchantText: String? = null,
    val recipientName: String? = null,
    val recipientUpiVpa: String? = null,
    val categoryId: String? = null,
    val description: String? = null,
    val referenceNumber: String? = null,
    val sourceSmsId: String? = null,
    /** Canonical UPI/wallet app code (e.g. GPAY, PHONPE, PAYTM); null for pure bank SMS / manual. */
    val sourceAppCode: String? = null,
    val sourceType: TransactionSourceType,
    val confidenceLevel: ConfidenceLevel,
    val confidenceScore: Int,
    val verificationStatus: VerificationStatus,
    val linkedTransactionId: String? = null,
    val subscriptionId: String? = null,
    val dedupFingerprint: String,
    val isExcludedFromTotals: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val counterpartyName: String? = null,
    val matchedContactName: String? = null,
    val upiNarration: String? = null,
    val userNote: String? = null,
    val principalMinor: Long? = null,
    val interestMinor: Long? = null,
    val detectedAccountHint: String? = null,
    val messageCategory: FinancialMessageCategory? = null,
) {
    init {
        require(amountMinor >= 0L) { "amountMinor must be non-negative" }
        require(confidenceScore in 0..100) { "confidenceScore must be in 0..100" }
        require(principalMinor == null || principalMinor >= 0L) { "principalMinor must be non-negative" }
        require(interestMinor == null || interestMinor >= 0L) { "interestMinor must be non-negative" }
    }

    val amount: Money get() = Money(amountMinor, currency)
}

@Serializable
data class PendingClarification(
    val id: String,
    val transactionId: String,
    val promptReason: ClarificationPromptReason,
    val suggestedCategoryIds: List<String> = emptyList(),
    val status: ClarificationStatus = ClarificationStatus.OPEN,
    val interactionChannel: ClarificationChannel = ClarificationChannel.IN_APP,
    val snoozeUntilEpochMs: Long? = null,
    val promptCount: Int = 0,
    val lastPromptedAtEpochMs: Long? = null,
    val resolvedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long,
)

@Serializable
data class Subscription(
    val id: String,
    val name: String,
    val merchantId: String? = null,
    val categoryId: String? = null,
    val accountId: String? = null,
    val amountMinor: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
    val billingCycle: BillingCycle,
    val customIntervalDays: Int? = null,
    val status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
    val startDateLocal: String,
    val nextDueDateLocal: String,
    val lastChargedAtEpochMs: Long? = null,
    val reminderDaysBefore: Int = 3,
    val remindersEnabled: Boolean = true,
    val isAutoDetected: Boolean = false,
    val notes: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    init {
        require(amountMinor >= 0L) { "amountMinor must be non-negative" }
        require(billingCycle != BillingCycle.CUSTOM_DAYS || (customIntervalDays != null && customIntervalDays > 0)) {
            "customIntervalDays must be positive when billingCycle is CUSTOM_DAYS"
        }
    }

    val amount: Money get() = Money(amountMinor, currency)
}

@Serializable
data class RecurringPaymentPattern(
    val id: String,
    val clusterKey: String,
    val merchantId: String? = null,
    val normalizedDescriptor: String,
    val accountId: String? = null,
    val detectedCadence: BillingCycle,
    val intervalDaysMedian: Int,
    val intervalJitterDays: Int,
    val expectedAmountMinor: Long,
    val amountToleranceBps: Int = 500,
    val occurrenceCount: Int,
    val sampleTransactionIds: List<String> = emptyList(),
    val firstSeenAtEpochMs: Long,
    val lastSeenAtEpochMs: Long,
    val nextExpectedDateLocal: String,
    val approvalStatus: RecurringApprovalStatus = RecurringApprovalStatus.DETECTED_PENDING_REVIEW,
    val promotedSubscriptionId: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class Budget(
    val id: String,
    val name: String,
    val categoryId: String? = null,
    val periodType: BudgetPeriodType,
    val periodKey: String? = null,
    val isRecurringTemplate: Boolean = true,
    val limitAmountMinor: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
    val warningThresholdPct: Int = 80,
    val alertsEnabled: Boolean = true,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    init {
        require(limitAmountMinor > 0L) { "limitAmountMinor must be > 0" }
        require(warningThresholdPct in 1..100) { "warningThresholdPct must be in 1..100" }
    }

    val limitAmount: Money get() = Money(limitAmountMinor, currency)
}

@Serializable
data class FinancialGoal(
    val id: String,
    val name: String,
    val targetAmountMinor: Long,
    val currentAmountMinor: Long = 0L,
    val currency: CurrencyCode = CurrencyCode.INR,
    val linkedAccountId: String? = null,
    val targetDateLocal: String? = null,
    val status: FinancialGoalStatus = FinancialGoalStatus.ACTIVE,
    val iconKey: String,
    val colorToken: String,
    val notes: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    init {
        require(targetAmountMinor > 0L) { "targetAmountMinor must be > 0" }
        require(currentAmountMinor >= 0L) { "currentAmountMinor must be >= 0" }
    }

    val targetAmount: Money get() = Money(targetAmountMinor, currency)
    val currentAmount: Money get() = Money(currentAmountMinor, currency)
}

@Serializable
data class BalanceSnapshot(
    val id: String,
    val accountId: String,
    val reportedBalanceMinor: Long,
    val calculatedBalanceAtTimeMinor: Long,
    val discrepancyMinor: Long = Math.subtractExact(reportedBalanceMinor, calculatedBalanceAtTimeMinor),
    val currency: CurrencyCode = CurrencyCode.INR,
    val source: BalanceSnapshotSource,
    val sourceSmsId: String? = null,
    val recordedAtEpochMs: Long,
) {
    val reportedBalance: Money get() = Money(reportedBalanceMinor, currency)
    val calculatedBalanceAtTime: Money get() = Money(calculatedBalanceAtTimeMinor, currency)
    val discrepancy: Money get() = Money(discrepancyMinor, currency)
}

@Serializable
data class FinancialObligation(
    val id: String,
    val title: String,
    val kind: FinancialObligationKind,
    val status: FinancialObligationStatus = FinancialObligationStatus.UPCOMING,
    val amountMinor: Long,
    val currency: CurrencyCode = CurrencyCode.INR,
    val dueDateLocal: String,
    val accountId: String? = null,
    val linkedTransactionId: String? = null,
    val notes: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val paidAtEpochMs: Long? = null,
) {
    init {
        require(amountMinor >= 0L) { "amountMinor must be non-negative" }
    }

    val amount: Money get() = Money(amountMinor, currency)
}

@Serializable
data class BackupMetadataRecord(
    val id: String,
    val operationType: BackupOperationType,
    val formatVersion: Int = 1,
    val fileDisplayName: String,
    val fileSha256: String,
    val kdfParamsJson: String? = null,
    val includesSmsHistory: Boolean = false,
    val recordCountSummaryJson: String,
    val verificationStatus: BackupVerificationStatus,
    val createdAtEpochMs: Long,
)

@Serializable
data class TransactionQueryFilter(
    val accountId: String? = null,
    val categoryId: String? = null,
    val merchantId: String? = null,
    val transactionTypes: Set<TransactionType> = emptySet(),
    val verificationStatuses: Set<VerificationStatus> = emptySet(),
    /** When non-empty, only transactions whose account has one of these types. */
    val accountTypes: Set<AccountType> = emptySet(),
    val fromLocalDate: String? = null,
    val toLocalDate: String? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val includeExcludedFromTotals: Boolean = true,
    val searchQuery: String? = null,
)

/**
 * Compact quick filters shown as a single horizontal chip row on the Transactions screen.
 * Combines with advanced [TransactionQueryFilter] fields (dates, amount, account, category).
 */
enum class TransactionQuickFilter(val label: String) {
    ALL("All"),
    EXPENSES("Expenses"),
    INCOME("Income"),
    TRANSFERS("Transfers"),
    EMI("EMI"),
    CREDIT_CARD("Credit Card"),
    NEEDS_REVIEW("Needs Review"),
}
