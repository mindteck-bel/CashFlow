package com.cashflow.core.finance

import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParseOutcome
import com.cashflow.core.sms.SmsParsingEngine
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.system.measureTimeMillis

/**
 * Phase 19 deterministic pure-JVM stress tests covering:
 * - 3,000 mixed bank/UPI/CC/OTP/promo/failed/balance SMS parsing throughput & accuracy
 * - 5,500-transaction ledger reconciliation, insights, subscription detection, and budget evaluation
 */
class Phase19PerformanceStressTest {

    @Test
    fun `3000 mixed SMS messages parse with high throughput and zero OTP or promo misclassification`() {
        val engine = SmsParsingEngine()
        val baseEpochMs = 1_760_000_000_000L
        val messages = ArrayList<RawSmsInput>(3_000)

        var expectedTxns = 0
        var expectedBalanceOnly = 0
        var expectedRejected = 0

        for (i in 0 until 3_000) {
            val ts = baseEpochMs + i * 60_000L
            when (i % 10) {
                0, 1, 2 -> {
                    expectedTxns++
                    val amt = 100 + (i % 900)
                    messages += RawSmsInput(
                        senderAddress = "VM-HDFCBK",
                        body = "Rs.$amt.00 debited from A/c XX4321 on 12-05-26 to Swiggy. Ref 6140${100000 + i}. Avl Bal Rs.95000.00",
                        receivedAtEpochMs = ts,
                        androidSmsId = i.toLong() + 1L,
                    )
                }
                3 -> {
                    expectedTxns++
                    val amt = 500 + (i % 1500)
                    messages += RawSmsInput(
                        senderAddress = "AD-ICICIB",
                        body = "Spent Rs.$amt.50 on ICICI Bank Credit Card XX8899 at Amazon India on 14-05-26. Avl Lmt Rs.1,85,000.00",
                        receivedAtEpochMs = ts,
                        androidSmsId = i.toLong() + 1L,
                    )
                }
                4 -> {
                    expectedTxns++
                    messages += RawSmsInput(
                        senderAddress = "AX-SBIINB",
                        body = "Dear Customer, Your A/c X7788 is credited by Rs.5000.00 on 15-05-26 by UPI Ref 6145${100000 + i}.",
                        receivedAtEpochMs = ts,
                        androidSmsId = i.toLong() + 1L,
                    )
                }
                5, 6 -> {
                    expectedRejected++
                    messages += RawSmsInput(
                        senderAddress = "VM-HDFCBK",
                        body = "Your OTP for HDFC NetBanking login is ${100000 + (i % 899999)}. Do not share with anyone.",
                        receivedAtEpochMs = ts,
                        androidSmsId = i.toLong() + 1L,
                    )
                }
                7, 8 -> {
                    expectedRejected++
                    messages += RawSmsInput(
                        senderAddress = "AD-BJAJFN",
                        body = "Pre-approved personal loan up to Rs.5,00,000! Apply now for instant approval and cashback offers.",
                        receivedAtEpochMs = ts,
                        androidSmsId = i.toLong() + 1L,
                    )
                }
                else -> {
                    expectedBalanceOnly++
                    messages += RawSmsInput(
                        senderAddress = "VM-HDFCBK",
                        body = "Available Balance in your HDFC Bank A/c XX4321 as of today is Rs.92500.75.",
                        receivedAtEpochMs = ts,
                        androidSmsId = i.toLong() + 1L,
                    )
                }
            }
        }

        var parsedTxns = 0
        var parsedBalance = 0
        var rejected = 0

        val elapsedMs = measureTimeMillis {
            for (msg in messages) {
                when (val out = engine.parse(msg)) {
                    is SmsParseOutcome.ParsedTransactions -> {
                        parsedTxns += out.candidates.size
                    }
                    is SmsParseOutcome.BalanceAlertOnly -> {
                        parsedBalance++
                    }
                    is SmsParseOutcome.RejectedNonTransaction -> {
                        rejected++
                    }
                }
            }
        }

        assertThat(parsedTxns).isEqualTo(expectedTxns)
        assertThat(parsedBalance).isEqualTo(expectedBalanceOnly)
        assertThat(rejected).isEqualTo(expectedRejected)
        // Must comfortably complete 3,000 SMS parses in under 5 seconds even on loaded CI runners
        assertThat(elapsedMs).isLessThan(5_000L)
    }

    @Test
    fun `5500-transaction ledger reconciliation, insights, subscription detection, and budget evaluation complete rapidly with exact totals`() {
        val anchorDate = LocalDate.of(2026, 5, 20)
        val anchorEpochMs = anchorDate.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        val savings = Account(
            id = "acc_sav",
            name = "HDFC Savings",
            accountType = AccountType.SAVINGS,
            institutionName = "HDFC Bank",
            maskedNumber = "4321",
            openingBalanceMinor = 10_000_000L,
            calculatedBalanceMinor = 10_000_000L,
            createdAtEpochMs = anchorEpochMs,
            updatedAtEpochMs = anchorEpochMs,
        )
        val card = Account(
            id = "acc_cc",
            name = "ICICI Credit Card",
            accountType = AccountType.CREDIT_CARD,
            institutionName = "ICICI Bank",
            maskedNumber = "8899",
            openingBalanceMinor = 0L,
            calculatedBalanceMinor = 0L,
            trackCardPurchasesIndividually = true,
            createdAtEpochMs = anchorEpochMs,
            updatedAtEpochMs = anchorEpochMs,
        )
        val wallet = Account(
            id = "acc_wal",
            name = "UPI Wallet",
            accountType = AccountType.WALLET,
            institutionName = "Paytm",
            maskedNumber = "0001",
            openingBalanceMinor = 500_000L,
            calculatedBalanceMinor = 500_000L,
            createdAtEpochMs = anchorEpochMs,
            updatedAtEpochMs = anchorEpochMs,
        )
        val accounts = listOf(savings, card, wallet)

        val categories = listOf(
            TransactionCategory("cat_food_dining", "Food & Dining", kind = CategoryKind.EXPENSE, iconKey = "food", colorToken = "coral", isSystemDefault = true, createdAtEpochMs = anchorEpochMs, updatedAtEpochMs = anchorEpochMs),
            TransactionCategory("cat_shopping", "Shopping", kind = CategoryKind.EXPENSE, iconKey = "bag", colorToken = "amber", isSystemDefault = true, createdAtEpochMs = anchorEpochMs, updatedAtEpochMs = anchorEpochMs),
            TransactionCategory("cat_subscriptions", "Subscriptions", kind = CategoryKind.EXPENSE, iconKey = "repeat", colorToken = "indigo", isSystemDefault = true, createdAtEpochMs = anchorEpochMs, updatedAtEpochMs = anchorEpochMs),
            TransactionCategory("cat_income_salary", "Salary", kind = CategoryKind.INCOME, iconKey = "wallet", colorToken = "emerald", isSystemDefault = true, createdAtEpochMs = anchorEpochMs, updatedAtEpochMs = anchorEpochMs),
        )

        val txns = ArrayList<FinancialTransaction>(5_500)
        var expectedSavingsDelta = 0L
        var expectedCardDelta = 0L
        var expectedWalletDelta = 0L

        // 1. Add 12 months of exact monthly recurring Netflix (₹649) and Spotify (₹119) debits
        for (m in 0 until 12) {
            val d = anchorDate.minusMonths(m.toLong()).withDayOfMonth(5)
            val ts = d.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            txns += FinancialTransaction(
                id = "t_nf_$m",
                amountMinor = 64_900L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = ts,
                localDate = d.toString(),
                accountId = card.id,
                rawMerchantText = "NETFLIX",
                recipientName = "Netflix",
                categoryId = "cat_subscriptions",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 96,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "fp_nf_$m",
                createdAtEpochMs = ts,
                updatedAtEpochMs = ts,
            )
            expectedCardDelta -= 64_900L

            txns += FinancialTransaction(
                id = "t_sp_$m",
                amountMinor = 11_900L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = ts + 60_000L,
                localDate = d.toString(),
                accountId = card.id,
                rawMerchantText = "SPOTIFY INDIA",
                recipientName = "Spotify",
                categoryId = "cat_subscriptions",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 95,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "fp_sp_$m",
                createdAtEpochMs = ts,
                updatedAtEpochMs = ts,
            )
            expectedCardDelta -= 11_900L
        }

        // 2. Add 12 monthly salaries (₹1,00,000 each)
        for (m in 0 until 12) {
            val d = anchorDate.minusMonths(m.toLong()).withDayOfMonth(1)
            val ts = d.atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            txns += FinancialTransaction(
                id = "t_sal_$m",
                amountMinor = 10_000_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.INCOME,
                direction = TransactionDirection.CREDIT,
                occurredAtEpochMs = ts,
                localDate = d.toString(),
                accountId = savings.id,
                rawMerchantText = "ACME PAYROLL",
                recipientName = "ACME Payroll",
                categoryId = "cat_income_salary",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 98,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "fp_sal_$m",
                createdAtEpochMs = ts,
                updatedAtEpochMs = ts,
            )
            expectedSavingsDelta += 10_000_000L
        }

        // 3. Fill remaining ~5,464 transactions with mixed everyday expenses, refunds, & internal transfers
        val remaining = 5_500 - txns.size
        for (i in 0 until remaining) {
            val daysAgo = i % 360
            val d = anchorDate.minusDays(daysAgo.toLong())
            val ts = d.atTime(10 + (i % 12), i % 60).toInstant(ZoneOffset.UTC).toEpochMilli()
            when (i % 8) {
                0, 1, 2 -> {
                    // Irregular everyday Swiggy spending (must NOT trigger recurring false positive!)
                    val amt = 18_500L + (i % 17) * 4_300L
                    txns += FinancialTransaction(
                        id = "t_sw_$i",
                        amountMinor = amt,
                        currency = CurrencyCode.INR,
                        transactionType = TransactionType.EXPENSE,
                        direction = TransactionDirection.DEBIT,
                        occurredAtEpochMs = ts,
                        localDate = d.toString(),
                        accountId = savings.id,
                        rawMerchantText = "SWIGGY",
                        recipientName = "Swiggy",
                        categoryId = "cat_food_dining",
                        sourceType = TransactionSourceType.SMS_AUTO,
                        confidenceLevel = ConfidenceLevel.HIGH,
                        confidenceScore = 92,
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        dedupFingerprint = "fp_sw_$i",
                        createdAtEpochMs = ts,
                        updatedAtEpochMs = ts,
                    )
                    expectedSavingsDelta -= amt
                }
                3, 4 -> {
                    val amt = 45_000L + (i % 9) * 10_000L
                    txns += FinancialTransaction(
                        id = "t_amz_$i",
                        amountMinor = amt,
                        currency = CurrencyCode.INR,
                        transactionType = TransactionType.EXPENSE,
                        direction = TransactionDirection.DEBIT,
                        occurredAtEpochMs = ts,
                        localDate = d.toString(),
                        accountId = card.id,
                        rawMerchantText = "AMAZON",
                        recipientName = "Amazon",
                        categoryId = "cat_shopping",
                        sourceType = TransactionSourceType.SMS_AUTO,
                        confidenceLevel = ConfidenceLevel.HIGH,
                        confidenceScore = 90,
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        dedupFingerprint = "fp_amz_$i",
                        createdAtEpochMs = ts,
                        updatedAtEpochMs = ts,
                    )
                    expectedCardDelta -= amt
                }
                5 -> {
                    val amt = 15_000L
                    txns += FinancialTransaction(
                        id = "t_ref_$i",
                        amountMinor = amt,
                        currency = CurrencyCode.INR,
                        transactionType = TransactionType.REFUND,
                        direction = TransactionDirection.CREDIT,
                        occurredAtEpochMs = ts,
                        localDate = d.toString(),
                        accountId = card.id,
                        rawMerchantText = "AMAZON REFUND",
                        recipientName = "Amazon",
                        categoryId = "cat_shopping",
                        sourceType = TransactionSourceType.SMS_AUTO,
                        confidenceLevel = ConfidenceLevel.HIGH,
                        confidenceScore = 90,
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        dedupFingerprint = "fp_ref_$i",
                        createdAtEpochMs = ts,
                        updatedAtEpochMs = ts,
                    )
                    expectedCardDelta += amt
                }
                6 -> {
                    val amt = 50_000L
                    txns += FinancialTransaction(
                        id = "t_trout_$i",
                        amountMinor = amt,
                        currency = CurrencyCode.INR,
                        transactionType = TransactionType.INTERNAL_TRANSFER,
                        direction = TransactionDirection.DEBIT,
                        occurredAtEpochMs = ts,
                        localDate = d.toString(),
                        accountId = savings.id,
                        counterpartyAccountId = wallet.id,
                        sourceType = TransactionSourceType.SMS_AUTO,
                        confidenceLevel = ConfidenceLevel.HIGH,
                        confidenceScore = 95,
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        dedupFingerprint = "fp_trout_$i",
                        isExcludedFromTotals = true,
                        createdAtEpochMs = ts,
                        updatedAtEpochMs = ts,
                    )
                    expectedSavingsDelta -= amt
                }
                else -> {
                    val amt = 50_000L
                    txns += FinancialTransaction(
                        id = "t_trin_$i",
                        amountMinor = amt,
                        currency = CurrencyCode.INR,
                        transactionType = TransactionType.INTERNAL_TRANSFER,
                        direction = TransactionDirection.CREDIT,
                        occurredAtEpochMs = ts,
                        localDate = d.toString(),
                        accountId = wallet.id,
                        counterpartyAccountId = savings.id,
                        sourceType = TransactionSourceType.SMS_AUTO,
                        confidenceLevel = ConfidenceLevel.HIGH,
                        confidenceScore = 95,
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        dedupFingerprint = "fp_trin_$i",
                        isExcludedFromTotals = true,
                        createdAtEpochMs = ts,
                        updatedAtEpochMs = ts,
                    )
                    expectedWalletDelta += amt
                }
            }
        }
        assertThat(txns).hasSize(5_500)

        val reconcileMs = measureTimeMillis {
            val recs = AccountBalanceReconciler.reconcileAll(accounts, txns).associateBy { it.accountId }
            assertThat(recs[savings.id]!!.calculatedBalance.amountMinor).isEqualTo(10_000_000L + expectedSavingsDelta)
            assertThat(recs[card.id]!!.calculatedBalance.amountMinor).isEqualTo(expectedCardDelta)
            assertThat(recs[wallet.id]!!.calculatedBalance.amountMinor).isEqualTo(500_000L + expectedWalletDelta)
        }

        val insightsMs = measureTimeMillis {
            for (period in InsightsPeriod.entries) {
                val snap = FinancialInsightsEngine.compute(
                    transactions = txns,
                    accounts = accounts,
                    categories = categories,
                    subscriptions = listOf(
                        Subscription(
                            id = "s_nf",
                            name = "Netflix",
                            accountId = card.id,
                            categoryId = "cat_subscriptions",
                            amountMinor = 64_900L,
                            currency = CurrencyCode.INR,
                            billingCycle = BillingCycle.MONTHLY,
                            status = SubscriptionStatus.ACTIVE,
                            startDateLocal = "2025-05-05",
                            nextDueDateLocal = "2026-06-05",
                            createdAtEpochMs = anchorEpochMs,
                            updatedAtEpochMs = anchorEpochMs,
                        ),
                    ),
                    period = period,
                    anchorDate = anchorDate,
                )
                assertThat(snap.summary.grossIncome.amountMinor).isGreaterThan(0L)
                assertThat(snap.summary.netExpenses.amountMinor).isGreaterThan(0L)
            }
        }

        val subsMs = measureTimeMillis {
            val patterns = SubscriptionDetectionEngine.detectCandidates(
                transactions = txns,
                nowEpochMs = anchorEpochMs,
            )
            val descriptors = patterns.map { it.normalizedDescriptor }
            assertThat(descriptors).contains("netflix")
            assertThat(descriptors).contains("spotify")
            // Everyday irregular Swiggy spend MUST NOT trigger false subscription detection!
            assertThat(descriptors).doesNotContain("swiggy")
        }

        val budgetsMs = measureTimeMillis {
            val eval = BudgetAndGoalCalculator.evaluate(
                budgets = listOf(
                    Budget(
                        id = "b_overall",
                        name = "Monthly",
                        categoryId = null,
                        periodType = BudgetPeriodType.MONTHLY,
                        limitAmountMinor = 5_000_000L,
                        currency = CurrencyCode.INR,
                        warningThresholdPct = 80,
                        createdAtEpochMs = anchorEpochMs,
                        updatedAtEpochMs = anchorEpochMs,
                    ),
                    Budget(
                        id = "b_food",
                        name = "Food",
                        categoryId = "cat_food_dining",
                        periodType = BudgetPeriodType.MONTHLY,
                        limitAmountMinor = 1_500_000L,
                        currency = CurrencyCode.INR,
                        warningThresholdPct = 80,
                        createdAtEpochMs = anchorEpochMs,
                        updatedAtEpochMs = anchorEpochMs,
                    ),
                ),
                goals = emptyList(),
                transactions = txns,
                accounts = accounts,
                categories = categories,
                anchorDate = anchorDate,
            )
            assertThat(eval.allBudgets).hasSize(2)
        }

        assertThat(reconcileMs).isLessThan(1_500L)
        assertThat(insightsMs).isLessThan(3_000L)
        assertThat(subsMs).isLessThan(3_000L)
        assertThat(budgetsMs).isLessThan(1_500L)
    }
}
