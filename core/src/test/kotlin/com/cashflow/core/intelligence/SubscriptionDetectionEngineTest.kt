package com.cashflow.core.intelligence

import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class SubscriptionDetectionEngineTest {

    private val now = 1_764_500_000_000L

    private fun debitTxn(
        id: String,
        date: String,
        amountMinor: Long,
        merchantId: String? = null,
        rawMerchant: String,
        categoryId: String? = "cat_subscriptions",
        type: TransactionType = TransactionType.EXPENSE,
    ): FinancialTransaction {
        val epoch = LocalDate.parse(date).atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        return FinancialTransaction(
            id = id,
            amountMinor = amountMinor,
            currency = CurrencyCode.INR,
            transactionType = type,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = epoch,
            localDate = date,
            accountId = "acc_hdfc",
            merchantId = merchantId,
            rawMerchantText = rawMerchant,
            recipientName = rawMerchant,
            categoryId = categoryId,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 95,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_$id",
            createdAtEpochMs = epoch,
            updatedAtEpochMs = epoch,
        )
    }

    @Test
    fun detectsAllFiveScheduleCadencesAndOutputsPendingApprovalPatterns() {
        val txns = listOf(
            // Monthly: Netflix ₹649 on the 5th of 3 months (minor ₹5 drift tolerated)
            debitTxn("n1", "2026-09-05", 64_900L, rawMerchant = "NETFLIX"),
            debitTxn("n2", "2026-10-05", 64_900L, rawMerchant = "NETFLIX"),
            debitTxn("n3", "2026-11-05", 65_400L, rawMerchant = "NETFLIX"),

            // Quarterly: Adobe Creative Cloud every 3 months
            debitTxn("q1", "2026-06-10", 450_000L, rawMerchant = "ADOBE"),
            debitTxn("q2", "2026-09-10", 450_000L, rawMerchant = "ADOBE"),

            // Half-Yearly: Cult Fit 6-month plan
            debitTxn("h1", "2026-01-15", 899_900L, rawMerchant = "CULT FIT"),
            debitTxn("h2", "2026-07-16", 899_900L, rawMerchant = "CULT FIT"),

            // Annual: Amazon Prime yearly
            debitTxn("a1", "2025-11-01", 149_900L, rawMerchant = "AMAZON PRIME"),
            debitTxn("a2", "2026-11-01", 149_900L, rawMerchant = "AMAZON PRIME"),

            // Custom 84-day prepaid Jio recharge (3 occurrences)
            debitTxn("c1", "2026-04-01", 79_900L, rawMerchant = "JIO PREPAID"),
            debitTxn("c2", "2026-06-24", 79_900L, rawMerchant = "JIO PREPAID"),
            debitTxn("c3", "2026-09-16", 79_900L, rawMerchant = "JIO PREPAID"),
        )

        val candidates = SubscriptionDetectionEngine.detectCandidates(
            transactions = txns,
            nowEpochMs = now,
        )

        val byName = candidates.associateBy { it.normalizedDescriptor }
        assertThat(byName.keys).containsAtLeast("netflix", "adobe", "cult fit", "amazon prime", "jio prepaid")

        assertThat(byName["netflix"]!!.detectedCadence).isEqualTo(BillingCycle.MONTHLY)
        assertThat(byName["netflix"]!!.nextExpectedDateLocal).isEqualTo("2026-12-05")
        assertThat(byName["netflix"]!!.approvalStatus).isEqualTo(RecurringApprovalStatus.DETECTED_PENDING_REVIEW)

        assertThat(byName["adobe"]!!.detectedCadence).isEqualTo(BillingCycle.QUARTERLY)
        assertThat(byName["adobe"]!!.nextExpectedDateLocal).isEqualTo("2026-12-10")

        assertThat(byName["cult fit"]!!.detectedCadence).isEqualTo(BillingCycle.HALF_YEARLY)
        assertThat(byName["cult fit"]!!.nextExpectedDateLocal).isEqualTo("2027-01-16")

        assertThat(byName["amazon prime"]!!.detectedCadence).isEqualTo(BillingCycle.ANNUAL)
        assertThat(byName["amazon prime"]!!.nextExpectedDateLocal).isEqualTo("2027-11-01")

        assertThat(byName["jio prepaid"]!!.detectedCadence).isEqualTo(BillingCycle.CUSTOM_DAYS)
        assertThat(byName["jio prepaid"]!!.intervalDaysMedian).isEqualTo(84)
        assertThat(byName["jio prepaid"]!!.nextExpectedDateLocal).isEqualTo("2026-12-09")
    }

    @Test
    fun falsePositiveGuard_neverClassifiesFrequentIrregularSwiggyOrGroceryOrCoffeeSpending() {
        val swiggyMerchant = Merchant(
            id = "m_swiggy",
            canonicalName = "Swiggy",
            defaultCategoryId = "cat_food_dining",
            isSeeded = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val irregularTxns = listOf(
            // Frequent irregular Swiggy meals (varying amounts and uneven days)
            debitTxn("s1", "2026-10-01", 24_500L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),
            debitTxn("s2", "2026-10-04", 51_000L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),
            debitTxn("s3", "2026-10-09", 38_900L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),
            debitTxn("s4", "2026-10-12", 25_000L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),
            debitTxn("s5", "2026-10-20", 62_000L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),
            debitTxn("s6", "2026-10-25", 24_800L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),
            debitTxn("s7", "2026-11-02", 44_000L, merchantId = "m_swiggy", rawMerchant = "SWIGGY", categoryId = "cat_food_dining"),

            // Frequent irregular coffee purchases
            debitTxn("cf1", "2026-10-02", 29_000L, rawMerchant = "BLUE TOKAI COFFEE", categoryId = "cat_food_dining"),
            debitTxn("cf2", "2026-10-05", 29_000L, rawMerchant = "BLUE TOKAI COFFEE", categoryId = "cat_food_dining"),
            debitTxn("cf3", "2026-10-14", 34_000L, rawMerchant = "BLUE TOKAI COFFEE", categoryId = "cat_food_dining"),
            debitTxn("cf4", "2026-10-29", 29_000L, rawMerchant = "BLUE TOKAI COFFEE", categoryId = "cat_food_dining"),

            // Irregular grocery orders
            debitTxn("g1", "2026-10-03", 120_000L, rawMerchant = "BLINKIT", categoryId = "cat_groceries"),
            debitTxn("g2", "2026-10-10", 85_000L, rawMerchant = "BLINKIT", categoryId = "cat_groceries"),
            debitTxn("g3", "2026-10-18", 160_000L, rawMerchant = "BLINKIT", categoryId = "cat_groceries"),
        )

        val candidates = SubscriptionDetectionEngine.detectCandidates(
            transactions = irregularTxns,
            merchantsById = mapOf("m_swiggy" to swiggyMerchant),
            nowEpochMs = now,
        )

        assertThat(candidates).isEmpty()
    }

    @Test
    fun portfolioSummary_normalizesMonthlyAndYearlyTotalsExcludingPausedAndCancelled() {
        val subs = listOf(
            // Active Monthly ₹500 -> ₹500/mo, ₹6,000/yr
            Subscription(
                id = "sub_1",
                name = "Netflix",
                amountMinor = 50_000L,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-01-01",
                nextDueDateLocal = "2026-12-01",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
            // Active Quarterly ₹3,000 -> ₹1,000/mo, ₹12,000/yr
            Subscription(
                id = "sub_2",
                name = "Adobe",
                amountMinor = 300_000L,
                billingCycle = BillingCycle.QUARTERLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-01-01",
                nextDueDateLocal = "2027-01-01",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
            // Active Annual ₹1,200 -> ₹100/mo, ₹1,200/yr
            Subscription(
                id = "sub_3",
                name = "Prime",
                amountMinor = 120_000L,
                billingCycle = BillingCycle.ANNUAL,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-01-01",
                nextDueDateLocal = "2027-01-01",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
            // Paused ₹999/mo -> MUST be excluded from totals
            Subscription(
                id = "sub_paused",
                name = "Gym",
                amountMinor = 99_900L,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.PAUSED,
                startDateLocal = "2026-01-01",
                nextDueDateLocal = "2026-12-15",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
            // Cancelled ₹499/mo -> MUST be excluded from totals
            Subscription(
                id = "sub_cancelled",
                name = "Old Music",
                amountMinor = 49_900L,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.CANCELLED,
                startDateLocal = "2025-01-01",
                nextDueDateLocal = "2026-06-01",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )

        val summary = SubscriptionDetectionEngine.summarizePortfolio(subs)
        assertThat(summary.activeCount).isEqualTo(3)
        assertThat(summary.pausedCount).isEqualTo(1)
        assertThat(summary.cancelledCount).isEqualTo(1)
        assertThat(summary.monthlyNormalizedTotal.amountMinor).isEqualTo(160_000L) // ₹1,600.00
        assertThat(summary.yearlyNormalizedTotal.amountMinor).isEqualTo(1_920_000L) // ₹19,200.00
    }
}
