package com.cashflow.feature.subscriptions.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ManualSubscriptionInput(
    val name: String,
    val amountInput: String,
    val currency: CurrencyCode = CurrencyCode.INR,
    val billingCycle: BillingCycle,
    val customIntervalDays: Int? = null,
    val nextDueDateLocal: String,
    val accountId: String? = null,
    val categoryId: String? = "cat_subscriptions",
    val reminderDaysBefore: Int = 3,
    val remindersEnabled: Boolean = true,
    val notes: String? = null,
)

/**
 * Orchestrates recurring pattern detection, mandatory user approval/dismissal,
 * manual subscription creation, lifecycle state transitions, and reminder preferences.
 */
@Singleton
class SubscriptionManagementUseCase @Inject constructor(
    private val subscriptionRepository: SubscriptionRepository,
    private val transactionRepository: TransactionRepository,
    private val merchantRepository: MerchantRepository,
    private val wallClock: WallClock,
) {
    /**
     * Runs deterministic [SubscriptionDetectionEngine] across local history and stores
     * candidate patterns in [RecurringApprovalStatus.DETECTED_PENDING_REVIEW].
     * Never automatically activates a subscription without user approval.
     */
    suspend fun scanAndPersistCandidates(): List<RecurringPaymentPattern> {
        val now = wallClock.nowEpochMs()
        val allTxns = transactionRepository.observeTransactions(TransactionQueryFilter()).first()
        val merchantsById = merchantRepository.getAllMerchants().associateBy { it.id }
        val existingByCluster = subscriptionRepository.observePatterns().first().associateBy { it.clusterKey }

        val detected = SubscriptionDetectionEngine.detectCandidates(
            transactions = allTxns,
            merchantsById = merchantsById,
            existingPatternsByClusterKey = existingByCluster,
            nowEpochMs = now,
        )
        detected.forEach { subscriptionRepository.upsertPattern(it) }
        return detected
    }

    suspend fun approvePattern(
        pattern: RecurringPaymentPattern,
        customName: String? = null,
        categoryId: String? = "cat_subscriptions",
        reminderDaysBefore: Int = 3,
    ): AppResult<Subscription> {
        val now = wallClock.nowEpochMs()
        val merchantName = pattern.merchantId?.let { merchantRepository.getMerchantById(it)?.canonicalName }
        val displayName = customName?.trim()?.takeIf { it.isNotEmpty() }
            ?: merchantName
            ?: pattern.normalizedDescriptor.replaceFirstChar { it.uppercaseChar() }

        val subId = "sub_${UUID.randomUUID().toString().take(12)}"
        val startLocalDate = runCatching {
            java.time.Instant.ofEpochMilli(pattern.firstSeenAtEpochMs)
                .atZone(java.time.ZoneOffset.UTC)
                .toLocalDate()
                .toString()
        }.getOrDefault(LocalDate.now().toString())

        val subscription = Subscription(
            id = subId,
            name = displayName,
            merchantId = pattern.merchantId,
            categoryId = categoryId,
            accountId = pattern.accountId,
            amountMinor = pattern.expectedAmountMinor,
            currency = CurrencyCode.INR,
            billingCycle = pattern.detectedCadence,
            customIntervalDays = if (pattern.detectedCadence == BillingCycle.CUSTOM_DAYS) {
                pattern.intervalDaysMedian
            } else {
                null
            },
            status = SubscriptionStatus.ACTIVE,
            startDateLocal = startLocalDate,
            nextDueDateLocal = pattern.nextExpectedDateLocal,
            lastChargedAtEpochMs = pattern.lastSeenAtEpochMs,
            reminderDaysBefore = reminderDaysBefore.coerceIn(0, 30),
            remindersEnabled = true,
            isAutoDetected = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        subscriptionRepository.upsertSubscription(subscription)
        subscriptionRepository.upsertPattern(
            pattern.copy(
                approvalStatus = RecurringApprovalStatus.APPROVED,
                promotedSubscriptionId = subId,
                updatedAtEpochMs = now,
            ),
        )

        // Link historical matching transactions to this approved subscription
        for (txnId in pattern.sampleTransactionIds) {
            val txn = transactionRepository.getById(txnId) ?: continue
            transactionRepository.upsert(
                txn.copy(
                    subscriptionId = subId,
                    updatedAtEpochMs = now,
                ),
            )
        }

        return AppResult.Success(subscription)
    }

    suspend fun dismissPattern(pattern: RecurringPaymentPattern) {
        subscriptionRepository.upsertPattern(
            pattern.copy(
                approvalStatus = RecurringApprovalStatus.REJECTED_NOT_SUBSCRIPTION,
                updatedAtEpochMs = wallClock.nowEpochMs(),
            ),
        )
    }

    suspend fun createManualSubscription(input: ManualSubscriptionInput): AppResult<Subscription> {
        val cleanName = input.name.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Subscription name must be at least 2 characters"))
        }
        val parsedMoney = when (val res = Money.parse(input.amountInput, input.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (!parsedMoney.isPositive) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "Subscription amount must be greater than zero"))
        }
        if (input.billingCycle == BillingCycle.CUSTOM_DAYS && (input.customIntervalDays == null || input.customIntervalDays <= 0)) {
            return AppResult.Failure(AppError.ValidationError("INVALID_INTERVAL", "Custom cycle requires positive interval days"))
        }
        val normalizedNextDue = CashFlowDateFormatter.parseToIso(input.nextDueDateLocal)
            ?: return AppResult.Failure(
                AppError.ValidationError("INVALID_DATE", "Pick a valid next due date (dd/mm/yyyy)"),
            )

        val now = wallClock.nowEpochMs()
        val sub = Subscription(
            id = "sub_manual_${UUID.randomUUID().toString().take(10)}",
            name = cleanName,
            categoryId = input.categoryId,
            accountId = input.accountId,
            amountMinor = parsedMoney.amountMinor,
            currency = input.currency,
            billingCycle = input.billingCycle,
            customIntervalDays = if (input.billingCycle == BillingCycle.CUSTOM_DAYS) input.customIntervalDays else null,
            status = SubscriptionStatus.ACTIVE,
            startDateLocal = LocalDate.now().toString(),
            nextDueDateLocal = normalizedNextDue,
            reminderDaysBefore = input.reminderDaysBefore.coerceIn(0, 30),
            remindersEnabled = input.remindersEnabled,
            isAutoDetected = false,
            notes = input.notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        subscriptionRepository.upsertSubscription(sub)
        return AppResult.Success(sub)
    }

    suspend fun setStatus(subscriptionId: String, status: SubscriptionStatus): AppResult<Subscription> {
        val existing = subscriptionRepository.getById(subscriptionId)
            ?: return AppResult.Failure(AppError.NotFound("Subscription not found"))
        val updated = existing.copy(
            status = status,
            updatedAtEpochMs = wallClock.nowEpochMs(),
        )
        subscriptionRepository.upsertSubscription(updated)
        return AppResult.Success(updated)
    }

    suspend fun updateSubscription(
        subscriptionId: String,
        name: String,
        amountInput: String,
        billingCycle: BillingCycle,
        customIntervalDays: Int?,
        nextDueDateLocal: String,
        reminderDaysBefore: Int,
        remindersEnabled: Boolean,
        notes: String?,
    ): AppResult<Subscription> {
        val existing = subscriptionRepository.getById(subscriptionId)
            ?: return AppResult.Failure(AppError.NotFound("Subscription not found"))
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Name must be at least 2 characters"))
        }
        val parsedMoney = when (val res = Money.parse(amountInput, existing.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (!parsedMoney.isPositive) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "Amount must be greater than zero"))
        }
        if (billingCycle == BillingCycle.CUSTOM_DAYS && (customIntervalDays == null || customIntervalDays <= 0)) {
            return AppResult.Failure(AppError.ValidationError("INVALID_INTERVAL", "Custom cycle requires positive interval days"))
        }
        val normalizedNextDue = CashFlowDateFormatter.parseToIso(nextDueDateLocal)
            ?: return AppResult.Failure(
                AppError.ValidationError("INVALID_DATE", "Pick a valid next due date (dd/mm/yyyy)"),
            )

        val updated = existing.copy(
            name = cleanName,
            amountMinor = parsedMoney.amountMinor,
            billingCycle = billingCycle,
            customIntervalDays = if (billingCycle == BillingCycle.CUSTOM_DAYS) customIntervalDays else null,
            nextDueDateLocal = normalizedNextDue,
            reminderDaysBefore = reminderDaysBefore.coerceIn(0, 30),
            remindersEnabled = remindersEnabled,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            updatedAtEpochMs = wallClock.nowEpochMs(),
        )
        subscriptionRepository.upsertSubscription(updated)
        return AppResult.Success(updated)
    }

    suspend fun deleteSubscription(subscriptionId: String) {
        subscriptionRepository.deleteSubscription(subscriptionId)
    }
}
