package com.cashflow.core.intelligence

import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.sms.SmsAmountAndDateExtractor
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class SubscriptionPortfolioSummary(
    val currency: CurrencyCode,
    val monthlyNormalizedTotal: Money,
    val yearlyNormalizedTotal: Money,
    val activeCount: Int,
    val pausedCount: Int,
    val cancelledCount: Int,
)

/**
 * Pure-Kotlin deterministic recurring payment & subscription detection engine.
 *
 * Guarantees:
 * - Detects Monthly, Quarterly, Half-Yearly, Annual, and Custom recurring schedules with
 *   explicit day-window and amount-variance tolerances.
 * - Strict false-positive guards prevent irregular everyday spending (food delivery, groceries,
 *   coffee, ride-hailing) from being classified as subscriptions.
 * - Never auto-activates a subscription: outputs [RecurringPaymentPattern] candidates with
 *   [RecurringApprovalStatus.DETECTED_PENDING_REVIEW] requiring explicit user approval.
 * - All monetary totals use exact minor-unit `Long` + `BigDecimal` (`HALF_EVEN`).
 */
object SubscriptionDetectionEngine {

    private val HIGH_FREQUENCY_EVERYDAY_CATEGORIES = setOf(
        "cat_food_dining",
        "cat_groceries",
        "cat_transportation",
        "cat_shopping",
    )

    private val UTILITY_CATEGORIES = setOf(
        "cat_bills_utilities",
    )

    private val SUBSCRIPTION_HINT_CATEGORIES = setOf(
        "cat_subscriptions",
        "cat_rent_housing",
        "cat_emi_loans",
    )

    private val EVERYDAY_IRREGULAR_MERCHANT_TOKENS = setOf(
        "swiggy",
        "zomato",
        "blinkit",
        "zepto",
        "bigbasket",
        "instamart",
        "uber",
        "ola",
        "rapido",
        "starbucks",
        "blue tokai",
        "cafe",
        "dmart",
        "reliance fresh",
    )

    private val KNOWN_SUBSCRIPTION_MERCHANT_TOKENS = setOf(
        "netflix",
        "spotify",
        "youtube",
        "amazon prime",
        "prime video",
        "hotstar",
        "jiohotstar",
        "apple",
        "icloud",
        "google one",
        "jio",
        "airtel",
        "act fibernet",
        "tata play",
        "chatgpt",
        "openai",
        "adobe",
        "microsoft",
        "cult",
        "gym",
    )

    private val DAYS_PER_YEAR = BigDecimal("365")
    private val STANDARD_TOLERANCE_BPS = 500 // ±5%
    private val UTILITY_TOLERANCE_BPS = 1500 // ±15%
    private val MIN_ABSOLUTE_FLOOR_MINOR = 1_000L // ₹10.00 minor-unit floor for minor tax/FX drift

    fun detectCandidates(
        transactions: List<FinancialTransaction>,
        merchantsById: Map<String, Merchant> = emptyMap(),
        existingPatternsByClusterKey: Map<String, RecurringPaymentPattern> = emptyMap(),
        nowEpochMs: Long,
    ): List<RecurringPaymentPattern> {
        val eligible = transactions.filter { txn ->
            txn.direction == TransactionDirection.DEBIT &&
                (txn.transactionType == TransactionType.EXPENSE || txn.transactionType == TransactionType.EMI) &&
                txn.verificationStatus != VerificationStatus.IGNORED &&
                !txn.isExcludedFromTotals &&
                txn.subscriptionId == null &&
                txn.amountMinor > 0L
        }

        // Group by canonical merchant identity (merchantId or normalized descriptor) + currency
        val groups = eligible.groupBy { txn ->
            val merchant = txn.merchantId?.let(merchantsById::get)
            val descriptor = resolveDescriptor(txn, merchant)
            Triple(txn.merchantId ?: descriptor, descriptor, txn.currency)
        }

        val detected = mutableListOf<RecurringPaymentPattern>()

        for ((groupKey, groupTxns) in groups) {
            val descriptor = groupKey.second
            if (descriptor.isBlank() || MerchantNormalizer.isAggregatorOnlyDescriptor(descriptor)) continue
            if (groupTxns.size < 2) continue

            val sampleMerchant = groupTxns.firstNotNullOfOrNull { it.merchantId?.let(merchantsById::get) }
            val dominantCategory = groupTxns.mapNotNull { it.categoryId }.groupingBy { it }.eachCount()
                .maxByOrNull { it.value }?.key

            // Exclude personal P2P contacts unless explicitly tagged Rent or EMI
            if (sampleMerchant?.isPersonalContact == true &&
                dominantCategory != "cat_rent_housing" &&
                dominantCategory != "cat_emi_loans"
            ) {
                continue
            }

            val isEverydayIrregular = dominantCategory in HIGH_FREQUENCY_EVERYDAY_CATEGORIES ||
                EVERYDAY_IRREGULAR_MERCHANT_TOKENS.any { token -> descriptor.contains(token) }
            val isUtility = dominantCategory in UTILITY_CATEGORIES
            val isKnownSubMerchant = dominantCategory in SUBSCRIPTION_HINT_CATEGORIES ||
                KNOWN_SUBSCRIPTION_MERCHANT_TOKENS.any { token -> descriptor.contains(token) }

            val toleranceBps = when {
                isEverydayIrregular -> STANDARD_TOLERANCE_BPS
                isUtility -> UTILITY_TOLERANCE_BPS
                else -> STANDARD_TOLERANCE_BPS
            }

            // Partition merchant's debits into stable amount clusters
            val amountClusters = clusterByAmount(
                txns = groupTxns,
                toleranceBps = toleranceBps,
                allowFloor = !isEverydayIrregular,
            )

            for (cluster in amountClusters) {
                if (cluster.size < 2) continue

                // Deduplicate same-day charges (e.g. two Swiggy orders on the same day -> irregular spend)
                val sortedByDate = cluster
                    .mapNotNull { txn -> parseLocalDate(txn.localDate)?.let { d -> txn to d } }
                    .sortedBy { it.second }
                if (sortedByDate.size < 2) continue

                val distinctDateCount = sortedByDate.map { it.second }.distinct().size
                if (distinctDateCount < sortedByDate.size) {
                    // Multiple same-day transactions of same amount strongly indicate irregular repeat purchases
                    if (isEverydayIrregular) continue
                }

                val intervals = sortedByDate.zipWithNext { a, b ->
                    ChronoUnit.DAYS.between(a.second, b.second).toInt()
                }.filter { it > 0 }
                if (intervals.isEmpty()) continue

                val medianInterval = medianInt(intervals)
                val jitter = intervals.maxOf { abs(it - medianInterval) }

                // Everyday irregular guard: if this merchant has lots of irregular noise orders
                // (e.g. Swiggy/coffee ordered at varied amounts across random days), reject unless
                // the cluster itself is a super-tight recurring fee (>= 3 strict occurrences, jitter <= 2d,
                // amount spread <= 2%, and distinct recurring amount not buried in frequent random charges).
                if (isEverydayIrregular) {
                    val clusterAmounts = sortedByDate.map { it.first.amountMinor }
                    val minAmt = clusterAmounts.min()
                    val maxAmt = clusterAmounts.max()
                    val spreadPct = if (minAmt > 0) ((maxAmt - minAmt) * 10_000L) / minAmt else Long.MAX_VALUE
                    if (sortedByDate.size < 3 || jitter > 2 || spreadPct > 200L) {
                        continue
                    }
                    // Reject if total merchant cadence has erratic multi-per-week irregular bursts
                    val allMerchantDates = groupTxns.mapNotNull { parseLocalDate(it.localDate) }.sorted()
                    val shortBursts = allMerchantDates.zipWithNext { a, b ->
                        ChronoUnit.DAYS.between(a, b).toInt()
                    }.count { it in 1..10 }
                    if (shortBursts >= 2 && sortedByDate.size < groupTxns.size) {
                        continue
                    }
                }

                val cadence = classifyCadence(
                    medianIntervalDays = medianInterval,
                    maxJitterDays = jitter,
                    occurrenceCount = sortedByDate.size,
                    isKnownSubscriptionMerchant = isKnownSubMerchant,
                    isUtility = isUtility,
                ) ?: continue

                val expectedAmountMinor = medianLong(sortedByDate.map { it.first.amountMinor })
                val lastPair = sortedByDate.last()
                val nextExpectedDate = computeNextExpectedDate(
                    lastDate = lastPair.second,
                    billingCycle = cadence,
                    customIntervalDays = if (cadence == BillingCycle.CUSTOM_DAYS) medianInterval else null,
                ).toString()

                val amountBucket = expectedAmountMinor / 1_000L // grouped in ₹10 buckets for stable cluster key
                val clusterKey = SmsAmountAndDateExtractor.sha256Hex(
                    "${groupKey.first}|$cadence|$amountBucket|${groupKey.third}",
                ).take(24)

                // Respect prior user decisions (approved or explicitly dismissed as not a subscription)
                val existing = existingPatternsByClusterKey[clusterKey]
                if (existing != null &&
                    (existing.approvalStatus == RecurringApprovalStatus.REJECTED_NOT_SUBSCRIPTION ||
                        existing.approvalStatus == RecurringApprovalStatus.APPROVED)
                ) {
                    continue
                }

                val dominantAccountId = sortedByDate.map { it.first.accountId }.groupingBy { it }.eachCount()
                    .maxByOrNull { it.value }?.key

                detected += RecurringPaymentPattern(
                    id = existing?.id ?: "rpat_$clusterKey",
                    clusterKey = clusterKey,
                    merchantId = sampleMerchant?.id,
                    normalizedDescriptor = descriptor,
                    accountId = dominantAccountId,
                    detectedCadence = cadence,
                    intervalDaysMedian = medianInterval,
                    intervalJitterDays = jitter,
                    expectedAmountMinor = expectedAmountMinor,
                    amountToleranceBps = toleranceBps,
                    occurrenceCount = sortedByDate.size,
                    sampleTransactionIds = sortedByDate.map { it.first.id },
                    firstSeenAtEpochMs = sortedByDate.first().first.occurredAtEpochMs,
                    lastSeenAtEpochMs = lastPair.first.occurredAtEpochMs,
                    nextExpectedDateLocal = nextExpectedDate,
                    approvalStatus = RecurringApprovalStatus.DETECTED_PENDING_REVIEW,
                    promotedSubscriptionId = null,
                    createdAtEpochMs = existing?.createdAtEpochMs ?: nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                )
            }
        }

        return detected.sortedBy { it.nextExpectedDateLocal }
    }

    fun computeNextExpectedDate(
        lastDate: LocalDate,
        billingCycle: BillingCycle,
        customIntervalDays: Int? = null,
    ): LocalDate = when (billingCycle) {
        BillingCycle.WEEKLY -> lastDate.plusWeeks(1)
        BillingCycle.MONTHLY -> lastDate.plusMonths(1)
        BillingCycle.QUARTERLY -> lastDate.plusMonths(3)
        BillingCycle.HALF_YEARLY -> lastDate.plusMonths(6)
        BillingCycle.ANNUAL -> lastDate.plusYears(1)
        BillingCycle.CUSTOM_DAYS -> lastDate.plusDays((customIntervalDays ?: 30).toLong())
    }

    fun yearlyNormalizedAmount(subscription: Subscription): Money {
        val raw = BigDecimal.valueOf(subscription.amountMinor)
        val yearlyMinor = when (subscription.billingCycle) {
            BillingCycle.WEEKLY -> raw.multiply(BigDecimal.valueOf(52)).longValueExact()
            BillingCycle.MONTHLY -> raw.multiply(BigDecimal.valueOf(12)).longValueExact()
            BillingCycle.QUARTERLY -> raw.multiply(BigDecimal.valueOf(4)).longValueExact()
            BillingCycle.HALF_YEARLY -> raw.multiply(BigDecimal.valueOf(2)).longValueExact()
            BillingCycle.ANNUAL -> subscription.amountMinor
            BillingCycle.CUSTOM_DAYS -> {
                val interval = requireNotNull(subscription.customIntervalDays) {
                    "customIntervalDays required for CUSTOM_DAYS billing cycle"
                }
                raw.multiply(DAYS_PER_YEAR, MathContext.DECIMAL64)
                    .divide(BigDecimal.valueOf(interval.toLong()), 0, RoundingMode.HALF_EVEN)
                    .longValueExact()
            }
        }
        return Money(yearlyMinor, subscription.currency)
    }

    /**
     * Computes exact monthly & yearly normalized totals over ACTIVE subscriptions only,
     * strictly excluding PAUSED and CANCELLED subscriptions.
     */
    fun summarizePortfolio(
        subscriptions: List<Subscription>,
        currency: CurrencyCode = CurrencyCode.INR,
    ): SubscriptionPortfolioSummary {
        var monthlyMinor = 0L
        var yearlyMinor = 0L
        var activeCount = 0
        var pausedCount = 0
        var cancelledCount = 0

        for (sub in subscriptions) {
            if (sub.currency != currency) continue
            when (sub.status) {
                SubscriptionStatus.ACTIVE -> {
                    activeCount++
                    monthlyMinor = Math.addExact(
                        monthlyMinor,
                        FinancialSummaryCalculator.monthlyNormalizedAmount(sub).amountMinor,
                    )
                    yearlyMinor = Math.addExact(
                        yearlyMinor,
                        yearlyNormalizedAmount(sub).amountMinor,
                    )
                }
                SubscriptionStatus.PAUSED -> pausedCount++
                SubscriptionStatus.CANCELLED -> cancelledCount++
            }
        }

        return SubscriptionPortfolioSummary(
            currency = currency,
            monthlyNormalizedTotal = Money(monthlyMinor, currency),
            yearlyNormalizedTotal = Money(yearlyMinor, currency),
            activeCount = activeCount,
            pausedCount = pausedCount,
            cancelledCount = cancelledCount,
        )
    }

    private fun classifyCadence(
        medianIntervalDays: Int,
        maxJitterDays: Int,
        occurrenceCount: Int,
        isKnownSubscriptionMerchant: Boolean,
        isUtility: Boolean,
    ): BillingCycle? {
        if (isUtility && maxJitterDays > 4) return null

        return when {
            medianIntervalDays in 27..32 && maxJitterDays <= 4 -> {
                val minOccurrences = if (isKnownSubscriptionMerchant) 2 else 3
                if (occurrenceCount >= minOccurrences) BillingCycle.MONTHLY else null
            }
            medianIntervalDays in 85..96 && maxJitterDays <= 8 && occurrenceCount >= 2 -> {
                BillingCycle.QUARTERLY
            }
            medianIntervalDays in 174..190 && maxJitterDays <= 10 && occurrenceCount >= 2 -> {
                BillingCycle.HALF_YEARLY
            }
            medianIntervalDays in 355..375 && maxJitterDays <= 14 && occurrenceCount >= 2 -> {
                BillingCycle.ANNUAL
            }
            medianIntervalDays in 10..400 -> {
                val maxAllowedJitter = maxOf(2, (medianIntervalDays * 10) / 100)
                val minOccurrences = if (medianIntervalDays >= 45 && isKnownSubscriptionMerchant) 2 else 3
                if (maxJitterDays <= maxAllowedJitter && occurrenceCount >= minOccurrences) {
                    BillingCycle.CUSTOM_DAYS
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun clusterByAmount(
        txns: List<FinancialTransaction>,
        toleranceBps: Int,
        allowFloor: Boolean,
    ): List<List<FinancialTransaction>> {
        val sorted = txns.sortedBy { it.amountMinor }
        val clusters = mutableListOf<MutableList<FinancialTransaction>>()
        for (txn in sorted) {
            val match = clusters.firstOrNull { cluster ->
                val anchor = medianLong(cluster.map { it.amountMinor })
                withinAmountTolerance(txn.amountMinor, anchor, toleranceBps, allowFloor)
            }
            if (match != null) {
                match += txn
            } else {
                clusters += mutableListOf(txn)
            }
        }
        return clusters
    }

    private fun withinAmountTolerance(
        candidateMinor: Long,
        anchorMinor: Long,
        toleranceBps: Int,
        allowFloor: Boolean,
    ): Boolean {
        val pctTolerance = (anchorMinor * toleranceBps.toLong()) / 10_000L
        val allowedDelta = if (allowFloor) maxOf(pctTolerance, MIN_ABSOLUTE_FLOOR_MINOR) else pctTolerance
        return abs(candidateMinor - anchorMinor) <= allowedDelta
    }

    private fun resolveDescriptor(txn: FinancialTransaction, merchant: Merchant?): String {
        if (merchant != null) return merchant.canonicalName.trim().lowercase()
        return MerchantNormalizer.normalizeDescriptor(txn.rawMerchantText ?: txn.recipientName)
    }

    private fun parseLocalDate(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw.trim()) }.getOrNull()

    private fun medianInt(values: List<Int>): Int {
        val s = values.sorted()
        return s[s.size / 2]
    }

    private fun medianLong(values: List<Long>): Long {
        val s = values.sorted()
        return s[s.size / 2]
    }
}
