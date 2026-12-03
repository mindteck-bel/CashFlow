package com.cashflow.core.finance

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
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
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset

class FinancialInsightsEngineTest {

    private val now = 1_764_500_000_000L

    private fun cat(id: String, name: String) = TransactionCategory(
        id = id,
        name = name,
        kind = CategoryKind.EXPENSE,
        iconKey = "cat",
        colorToken = "teal",
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private fun txn(
        id: String,
        date: String,
        amountMinor: Long,
        type: TransactionType,
        direction: TransactionDirection,
        accountId: String = "acc_bank",
        categoryId: String? = "cat_food_dining",
        excluded: Boolean = false,
        counterpartyAccountId: String? = null,
    ): FinancialTransaction {
        val epoch = LocalDate.parse(date).atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        return FinancialTransaction(
            id = id,
            amountMinor = amountMinor,
            currency = CurrencyCode.INR,
            transactionType = type,
            direction = direction,
            occurredAtEpochMs = epoch,
            localDate = date,
            accountId = accountId,
            counterpartyAccountId = counterpartyAccountId,
            categoryId = categoryId,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 95,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_$id",
            isExcludedFromTotals = excluded,
            createdAtEpochMs = epoch,
            updatedAtEpochMs = epoch,
        )
    }

    @Test
    fun computesMetricsPeriodFiltersExcludesTransfersAndGeneratesDeterministicInsights() {
        val bank = Account("acc_bank", "HDFC", AccountType.SAVINGS, currency = CurrencyCode.INR, createdAtEpochMs = now, updatedAtEpochMs = now)
        val card = Account("acc_cc", "HDFC CC", AccountType.CREDIT_CARD, currency = CurrencyCode.INR, trackCardPurchasesIndividually = true, createdAtEpochMs = now, updatedAtEpochMs = now)
        val categories = listOf(
            cat("cat_food_dining", "Food & Dining"),
            cat("cat_shopping", "Shopping"),
            cat("cat_rent_housing", "Rent"),
        )
        val txns = listOf(
            // Prior 3 months baseline: ₹10,000/month Food
            txn("p1", "2026-09-10", 1_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining"),
            txn("p2", "2026-10-10", 1_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining"),
            txn("p3", "2026-11-10", 1_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining"),

            // Current month (2026-12): Income ₹20,000, Food ₹15,000 (+50% MoM), Shopping ₹10,000 -> total expenses ₹25,000 (> income!)
            txn("c_inc", "2026-12-01", 2_000_000L, TransactionType.INCOME, TransactionDirection.CREDIT, categoryId = "cat_income_salary"),
            txn("c_food", "2026-12-03", 1_500_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining"),
            txn("c_shop", "2026-12-05", 1_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = "acc_cc", categoryId = "cat_shopping"),

            // Excluded internal transfer & credit card settlement -> MUST NOT inflate income or expenses
            txn("x_tr", "2026-12-04", 5_000_000L, TransactionType.INTERNAL_TRANSFER, TransactionDirection.DEBIT, excluded = true),
            txn("x_cc", "2026-12-06", 1_000_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.DEBIT, counterpartyAccountId = "acc_cc", excluded = true),
        )
        val subs = listOf(
            Subscription(
                id = "sub_netflix",
                name = "Netflix",
                amountMinor = 64_900L,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-01-01",
                nextDueDateLocal = "2026-12-12",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )

        val monthly = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(bank, card),
            categories = categories,
            subscriptions = subs,
            pendingClarificationsCount = 2,
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.of(2026, 12, 7),
        )

        assertThat(monthly.summary.grossIncome.amountMinor).isEqualTo(2_000_000L)
        assertThat(monthly.summary.netExpenses.amountMinor).isEqualTo(2_500_000L)
        assertThat(monthly.summary.netCashFlow.amountMinor).isEqualTo(-500_000L)
        assertThat(monthly.summary.excludedTransferVolume.amountMinor).isEqualTo(5_000_000L)
        assertThat(monthly.summary.excludedCardSettlementVolume.amountMinor).isEqualTo(1_000_000L)
        assertThat(monthly.highestSpendingCategories.first().categoryName).isEqualTo("Food & Dining")
        assertThat(monthly.highestSpendingCategories.first().changePercent).isEqualTo(BigDecimal("50.00"))
        assertThat(monthly.monthOverMonth.expenseChangePercent).isEqualTo(BigDecimal("150.00"))
        assertThat(monthly.weeklySummary.totalExpenses.amountMinor).isEqualTo(2_500_000L)
        assertThat(monthly.upcomingRecurringPayments).hasSize(1)
        assertThat(monthly.pendingClarificationsCount).isEqualTo(2)

        val insightKinds = monthly.insights.map { it.kind }
        assertThat(insightKinds).containsAtLeast(
            InsightKind.EXPENSES_EXCEED_INCOME,
            InsightKind.TOP_CATEGORY,
            InsightKind.CATEGORY_CHANGE,
            InsightKind.UNUSUALLY_HIGH_SPEND,
            InsightKind.SUBSCRIPTION_SUMMARY,
            InsightKind.UPCOMING_RECURRING,
            InsightKind.PENDING_CLARIFICATIONS,
        )

        // Quarterly (Q4 2026 = Oct + Nov + Dec) -> ₹10k + ₹10k + ₹25k = ₹45k
        val quarterly = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(bank, card),
            categories = categories,
            period = InsightsPeriod.QUARTERLY,
            anchorDate = LocalDate.of(2026, 12, 7),
        )
        assertThat(quarterly.summary.netExpenses.amountMinor).isEqualTo(4_500_000L)

        // Yearly (2026 = Sep + Oct + Nov + Dec) -> ₹55k, 12 monthly trend points
        val yearly = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(bank, card),
            categories = categories,
            period = InsightsPeriod.YEARLY,
            anchorDate = LocalDate.of(2026, 12, 7),
        )
        assertThat(yearly.summary.netExpenses.amountMinor).isEqualTo(5_500_000L)
        assertThat(yearly.monthlyTrends).hasSize(12)
    }

    @Test
    fun computesPortfolioNetWorthExcludingStagingAccountsAndCountsPendingAccountConfirmations() {
        val savings = Account(
            id = "acc_sav",
            name = "HDFC Savings",
            accountType = AccountType.SAVINGS,
            openingBalanceMinor = 5_000_000L, // ₹50,000
            currency = CurrencyCode.INR,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val card = Account(
            id = "acc_cc",
            name = "ICICI Coral",
            accountType = AccountType.CREDIT_CARD,
            openingBalanceMinor = 0L,
            creditLimitMinor = 10_000_000L, // ₹1,00,000 limit
            currency = CurrencyCode.INR,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val loan = Account(
            id = "acc_loan",
            name = "Home Loan",
            accountType = AccountType.LOAN,
            openingBalanceMinor = 2_000_000L, // ₹20,000 principal
            currency = CurrencyCode.INR,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val staging = Account(
            id = com.cashflow.core.intelligence.AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID,
            name = "Unassigned Inbox",
            accountType = AccountType.CUSTOM,
            openingBalanceMinor = 9_999_900L, // Must NEVER affect assets or net worth
            ownershipStatus = com.cashflow.core.model.AccountOwnershipStatus.UNASSIGNED_SYSTEM,
            currency = CurrencyCode.INR,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        val txns = listOf(
            // ₹5,000 spend on credit card -> CC liability ₹5,000, available credit ₹95,000
            txn("cc_spend", "2026-12-02", 500_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = "acc_cc"),
            // Staged transaction on hidden inbox -> counts as 1 pending account confirmation
            txn("staged_1", "2026-12-03", 100_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = staging.id)
                .copy(detectedAccountHint = "Axis Bank ••••9988"),
            txn("staged_2", "2026-12-04", 200_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = staging.id)
                .copy(detectedAccountHint = "Axis Bank ••••9988"),
        )

        val snapshot = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(savings, card, loan, staging),
            anchorDate = LocalDate.of(2026, 12, 7),
        )

        assertThat(snapshot.portfolio.ownedAccountCount).isEqualTo(3)
        assertThat(snapshot.portfolio.totalAssets.amountMinor).isEqualTo(5_000_000L)
        assertThat(snapshot.portfolio.totalLiabilities.amountMinor).isEqualTo(2_500_000L) // ₹5k CC + ₹20k loan
        assertThat(snapshot.portfolio.netWorth.amountMinor).isEqualTo(2_500_000L) // ₹50k - ₹25k
        assertThat(snapshot.portfolio.totalAvailableCreditLimit.amountMinor).isEqualTo(9_500_000L) // ₹95k separate!
        assertThat(snapshot.pendingAccountConfirmationsCount).isEqualTo(1)
    }

    @Test
    fun merchantBreakdown_groupsByContactThenCounterpartyThenRawMerchantAndExcludesTransfersBenefits() {
        val bank = Account("acc_bank", "HDFC", AccountType.SAVINGS, currency = CurrencyCode.INR, createdAtEpochMs = now, updatedAtEpochMs = now)
        val categories = listOf(cat("cat_food_dining", "Food & Dining"), cat("cat_shopping", "Shopping"))
        val txns = listOf(
            txn("a", "2026-12-01", 500_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining")
                .copy(matchedContactName = "Ravi Kumar", rawMerchantText = "RAVI UPI"),
            txn("b", "2026-12-02", 300_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining")
                .copy(matchedContactName = "Ravi Kumar"),
            txn("c", "2026-12-03", 200_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping")
                .copy(counterpartyName = "Amazon", rawMerchantText = "AMZN"),
            txn("d", "2026-12-04", 150_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping")
                .copy(rawMerchantText = "Swiggy"),
            // Exclusions must not appear in merchant insights
            txn("x1", "2026-12-05", 9_000_000L, TransactionType.INTERNAL_TRANSFER, TransactionDirection.DEBIT, excluded = true)
                .copy(rawMerchantText = "Self Transfer"),
            txn("x2", "2026-12-05", 1_000_000L, TransactionType.EMPLOYER_BENEFIT, TransactionDirection.CREDIT, categoryId = null)
                .copy(rawMerchantText = "Sodexo"),
            txn("x3", "2026-12-05", 250_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping")
                .copy(
                    verificationStatus = VerificationStatus.IGNORED,
                    rawMerchantText = "Ignored Mart",
                ),
            txn("x4", "2026-12-05", 175_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping")
                .copy(
                    messageCategory = com.cashflow.core.model.FinancialMessageCategory.BILL_REMINDER,
                    rawMerchantText = "Electric Bill Reminder",
                ),
        )

        val snapshot = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(bank),
            categories = categories,
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.of(2026, 12, 7),
        )

        assertThat(snapshot.merchantSpending).isNotEmpty()
        assertThat(snapshot.merchantSpending.first().displayName).isEqualTo("Ravi Kumar")
        assertThat(snapshot.merchantSpending.first().spent.amountMinor).isEqualTo(800_000L)
        assertThat(snapshot.merchantSpending.first().transactionCount).isEqualTo(2)
        assertThat(snapshot.merchantSpending.map { it.displayName }).doesNotContain("Self Transfer")
        assertThat(snapshot.merchantSpending.map { it.displayName }).doesNotContain("Sodexo")
        assertThat(snapshot.merchantSpending.map { it.displayName }).doesNotContain("Ignored Mart")
        assertThat(snapshot.merchantSpending.map { it.displayName }).doesNotContain("Electric Bill Reminder")
        assertThat(snapshot.insights.map { it.kind }).containsAtLeast(
            InsightKind.MERCHANT_TOP,
            InsightKind.SAVINGS_OPPORTUNITY,
        )
    }

    @Test
    fun incompleteCategorizedData_emitsIncompleteInsightInsteadOfFakeCategoryConclusions() {
        val bank = Account("acc_bank", "HDFC", AccountType.SAVINGS, currency = CurrencyCode.INR, createdAtEpochMs = now, updatedAtEpochMs = now)
        val txns = listOf(
            txn("inc", "2026-12-01", 5_000_000L, TransactionType.INCOME, TransactionDirection.CREDIT, categoryId = "cat_income_salary"),
            // Mostly uncategorized expenses -> incomplete category conclusions
            txn("u1", "2026-12-02", 2_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = null),
            txn("u2", "2026-12-03", 1_500_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = null),
            txn("c1", "2026-12-04", 100_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining"),
        )

        val snapshot = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(bank),
            categories = listOf(cat("cat_food_dining", "Food & Dining")),
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.of(2026, 12, 7),
        )

        val kinds = snapshot.insights.map { it.kind }
        assertThat(kinds).contains(InsightKind.INCOMPLETE_DATA)
        assertThat(kinds).doesNotContain(InsightKind.TOP_CATEGORY)
        assertThat(kinds).doesNotContain(InsightKind.SAVINGS_OPPORTUNITY)
        assertThat(kinds).doesNotContain(InsightKind.MERCHANT_TOP)
    }

    @Test
    fun computesPaceProjectionAccountSpendCreditUtilizationFixedSplitAndLargestExpenses() {
        val savings = Account(
            id = "acc_sav",
            name = "HDFC Savings",
            accountType = AccountType.SAVINGS,
            openingBalanceMinor = 10_000_000L,
            currency = CurrencyCode.INR,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val card = Account(
            id = "acc_cc",
            name = "ICICI Coral",
            accountType = AccountType.CREDIT_CARD,
            openingBalanceMinor = 0L,
            creditLimitMinor = 10_000_000L, // ₹1,00,000 limit
            trackCardPurchasesIndividually = true,
            currency = CurrencyCode.INR,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val categories = listOf(
            cat("cat_food_dining", "Food & Dining"),
            cat("cat_bills_utilities", "Bills & Utilities"),
        )
        // Dec 5 (Sat) & Dec 6 (Sun) 2026 are weekend!
        val txns = listOf(
            txn("w1", "2026-12-05", 2_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = "acc_cc", categoryId = "cat_food_dining")
                .copy(rawMerchantText = "Weekend Bistro"),
            txn("w2", "2026-12-06", 1_000_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = "acc_sav", categoryId = "cat_food_dining")
                .copy(rawMerchantText = "Sunday Brunch"),
            txn("wk", "2026-12-07", 500_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, accountId = "acc_sav", categoryId = "cat_bills_utilities")
                .copy(rawMerchantText = "Airtel Fiber"),
            // Transfer must be excluded from account spending and largest expenses
            txn("tr", "2026-12-07", 9_000_000L, TransactionType.INTERNAL_TRANSFER, TransactionDirection.DEBIT, accountId = "acc_sav", excluded = true),
        )

        val snapshot = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = listOf(savings, card),
            categories = categories,
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.of(2026, 12, 10), // 10 elapsed days out of 31
        )

        val pace = snapshot.cashflowPace!!
        assertThat(pace.elapsedDays).isEqualTo(10)
        assertThat(pace.totalDays).isEqualTo(31)
        assertThat(pace.averageDailySpend.amountMinor).isEqualTo(350_000L) // 3,500,000 / 10
        assertThat(pace.projectedPeriodSpend?.amountMinor).isEqualTo(10_850_000L) // 3,500,000 * 31 / 10
        assertThat(pace.peakSpendDay?.localDate).isEqualTo("2026-12-05")
        assertThat(pace.weekendSpend.amountMinor).isEqualTo(3_000_000L)
        assertThat(pace.weekdaySpend.amountMinor).isEqualTo(500_000L)

        val split = snapshot.fixedVsDiscretionary!!
        assertThat(split.discretionary.amountMinor).isEqualTo(3_000_000L)
        assertThat(split.essentialsAndFixed.amountMinor).isEqualTo(500_000L)

        assertThat(snapshot.accountSpending).hasSize(2)
        val ccSpend = snapshot.accountSpending.first { it.accountId == "acc_cc" }
        assertThat(ccSpend.spent.amountMinor).isEqualTo(2_000_000L)
        assertThat(ccSpend.creditUtilizationPercent).isEqualTo(BigDecimal("20.00"))

        assertThat(snapshot.largestExpenses.first().transactionId).isEqualTo("w1")
        assertThat(snapshot.largestExpenses.map { it.transactionId }).doesNotContain("tr")
        assertThat(snapshot.insights.map { it.kind }).containsAtLeast(
            InsightKind.FIXED_VS_DISCRETIONARY,
            InsightKind.WEEKEND_SPEND_SPIKE,
        )
    }
    @Test
    fun formatInsightPercent_capsExtremeValues() {
        assertThat(FinancialInsightsEngine.formatInsightPercent(java.math.BigDecimal("12.50"))).isEqualTo("12.5")
        assertThat(FinancialInsightsEngine.formatInsightPercent(java.math.BigDecimal("2500"))).isEqualTo(">999")
        assertThat(FinancialInsightsEngine.formatInsightPercent(java.math.BigDecimal("-1800"))).isEqualTo(">999")
    }

}
