package com.cashflow.core.finance

import com.cashflow.core.intelligence.DeduplicationEngine
import com.cashflow.core.intelligence.DeduplicationVerdict
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.intelligence.TransferAndSettlementMatcher
import com.cashflow.core.intelligence.TransferSettlementMatch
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
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.SmsAmountAndDateExtractor
import com.cashflow.core.sms.SmsSignalFlag
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class Phase18FinancialAccuracyTest {

    private val anchorDate = LocalDate.of(2026, 5, 20)
    private val now = 1_779_278_400_000L

    private fun account(
        id: String,
        type: AccountType,
        openingMinor: Long,
        trackIndividually: Boolean = true,
    ) = Account(
        id = id,
        name = id,
        accountType = type,
        institutionName = "Test Bank",
        maskedNumber = id.takeLast(4),
        currency = CurrencyCode.INR,
        openingBalanceMinor = openingMinor,
        calculatedBalanceMinor = openingMinor,
        trackCardPurchasesIndividually = trackIndividually,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private fun txn(
        id: String,
        accountId: String,
        amountMinor: Long,
        type: TransactionType,
        direction: TransactionDirection,
        date: String = "2026-05-10",
        categoryId: String? = "cat_shopping",
        counterpartyAccountId: String? = null,
        linkedTransactionId: String? = null,
        excluded: Boolean = false,
        status: VerificationStatus = VerificationStatus.AUTO_CATEGORIZED,
        currency: CurrencyCode = CurrencyCode.INR,
        rawMerchant: String? = "Amazon",
        ref: String? = null,
        occurredAt: Long = now,
    ) = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = currency,
        transactionType = type,
        direction = direction,
        occurredAtEpochMs = occurredAt,
        localDate = date,
        accountId = accountId,
        counterpartyAccountId = counterpartyAccountId,
        rawMerchantText = rawMerchant,
        recipientName = rawMerchant,
        categoryId = categoryId,
        referenceNumber = ref,
        sourceType = TransactionSourceType.SMS_AUTO,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 95,
        verificationStatus = status,
        linkedTransactionId = linkedTransactionId,
        dedupFingerprint = "fp_$id",
        isExcludedFromTotals = excluded,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    @Test
    fun `credit, debit, partial refund, reversal, EMI, investment, transfer, and CC settlement math stay consistent across all engines`() {
        val savings = account("acc_sav_1111", AccountType.SAVINGS, openingMinor = 10_000_000L, trackIndividually = true)
        val wallet = account("acc_wal_2222", AccountType.WALLET, openingMinor = 1_000_000L, trackIndividually = true)
        val cardTracked = account("acc_cc_3333", AccountType.CREDIT_CARD, openingMinor = 0L, trackIndividually = true)
        val cardAggregate = account("acc_cc_4444", AccountType.CREDIT_CARD, openingMinor = 0L, trackIndividually = false)
        val accounts = listOf(savings, wallet, cardTracked, cardAggregate)
        val accountsById = accounts.associateBy { it.id }

        val txns = listOf(
            // Income: ₹1,00,000
            txn("t_salary", savings.id, 10_000_000L, TransactionType.INCOME, TransactionDirection.CREDIT, categoryId = "cat_income_salary"),
            // Shopping expense on tracked CC: ₹4,000
            txn("t_shop", cardTracked.id, 400_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping"),
            // Partial refund on tracked CC: ₹1,000 -> reduces Shopping net expense to ₹3,000, NEVER inflates income
            txn("t_refund", cardTracked.id, 100_000L, TransactionType.REFUND, TransactionDirection.CREDIT, categoryId = "cat_shopping"),
            // Reversal credit on savings: ₹500 -> offsets expense, NEVER inflates income
            txn("t_rev_cr", savings.id, 50_000L, TransactionType.REVERSAL, TransactionDirection.CREDIT, categoryId = "cat_food_dining"),
            // Food debit on savings: ₹2,500 -> net Food = ₹2,000
            txn("t_food", savings.id, 250_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_food_dining"),
            // EMI debit: ₹15,000 -> counted in both grossExpenses and emiOutflow
            txn("t_emi", savings.id, 1_500_000L, TransactionType.EMI, TransactionDirection.DEBIT, categoryId = "cat_emi_loans"),
            // Investment SIP debit: ₹10,000 -> tracked in investmentOutflow, NOT expense
            txn("t_sip", savings.id, 1_000_000L, TransactionType.INVESTMENT, TransactionDirection.DEBIT, categoryId = "cat_investments"),
            // Internal transfer savings -> wallet: ₹5,000 (paired legs) -> excluded from summary, neutral to net worth
            txn("t_tr_out", savings.id, 500_000L, TransactionType.INTERNAL_TRANSFER, TransactionDirection.DEBIT, counterpartyAccountId = wallet.id, linkedTransactionId = "t_tr_in", excluded = true),
            txn("t_tr_in", wallet.id, 500_000L, TransactionType.INTERNAL_TRANSFER, TransactionDirection.CREDIT, counterpartyAccountId = savings.id, linkedTransactionId = "t_tr_out", excluded = true),
            // Tracked CC bill settlement: ₹3,000 -> MUST be excluded from totals (purchases already counted!)
            txn("t_cc1_out", savings.id, 300_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.DEBIT, counterpartyAccountId = cardTracked.id, linkedTransactionId = "t_cc1_in", excluded = true),
            txn("t_cc1_in", cardTracked.id, 300_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.CREDIT, counterpartyAccountId = savings.id, linkedTransactionId = "t_cc1_out", excluded = true),
            // Aggregate-bill CC payment (trackCardPurchasesIndividually = false): ₹2,000 -> MUST be INCLUDED in both summary AND insights totalDebits!
            txn("t_cc2_bill", savings.id, 200_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.DEBIT, counterpartyAccountId = cardAggregate.id, categoryId = "cat_transfer_cc_settlement", excluded = false),
        )

        val summary = FinancialSummaryCalculator.summarize(txns, CurrencyCode.INR, accountsById)
        assertThat(summary.grossIncome.amountMinor).isEqualTo(10_000_000L) // ₹1,00,000 exact (refunds did NOT inflate income)
        assertThat(summary.grossExpenses.amountMinor).isEqualTo(2_350_000L) // 4k + 2.5k + 15k + 2k aggregate CC bill = ₹23,500
        assertThat(summary.totalRefundsAndReversals.amountMinor).isEqualTo(150_000L) // 1k refund + 500 reversal = ₹1,500
        assertThat(summary.netExpenses.amountMinor).isEqualTo(2_200_000L) // ₹22,000 exact
        assertThat(summary.netCashFlow.amountMinor).isEqualTo(7_800_000L) // ₹78,000
        assertThat(summary.emiOutflow.amountMinor).isEqualTo(1_500_000L)
        assertThat(summary.investmentOutflow.amountMinor).isEqualTo(1_000_000L)
        assertThat(summary.excludedTransferVolume.amountMinor).isEqualTo(500_000L)
        assertThat(summary.excludedCardSettlementVolume.amountMinor).isEqualTo(300_000L)
        assertThat(summary.categoryExpenseTotals["cat_shopping"]?.amountMinor).isEqualTo(300_000L) // 4k - 1k partial refund
        assertThat(summary.categoryExpenseTotals["cat_food_dining"]?.amountMinor).isEqualTo(200_000L) // 2.5k - 500 reversal

        // Verify FinancialInsightsEngine agrees on aggregate-mode CC bill payment (does NOT drop it because savings has default trackCardPurchasesIndividually=true)
        val insights = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = accounts,
            categories = listOf(
                TransactionCategory(
                    id = "cat_shopping",
                    name = "Shopping",
                    kind = CategoryKind.EXPENSE,
                    iconKey = "shopping",
                    colorToken = "amber",
                    isSystemDefault = true,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
                TransactionCategory(
                    id = "cat_food_dining",
                    name = "Food & Dining",
                    kind = CategoryKind.EXPENSE,
                    iconKey = "food",
                    colorToken = "coral",
                    isSystemDefault = true,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            ),
            period = InsightsPeriod.MONTHLY,
            anchorDate = anchorDate,
            currency = CurrencyCode.INR,
        )
        assertThat(insights.summary.netExpenses.amountMinor).isEqualTo(2_200_000L)
        // Included debits = 4k shop + 2.5k food + 15k emi + 10k sip + 2k aggregate CC bill = ₹33,500
        assertThat(insights.totalDebits.amountMinor).isEqualTo(3_350_000L)
        // Included credits = 100k salary + 1k refund + 500 reversal = ₹1,01,500
        assertThat(insights.totalCredits.amountMinor).isEqualTo(10_150_000L)

        // Verify BudgetAndGoalCalculator reflects net category spend (after partial refund) and excludes transfers/tracked CC settlements
        val shoppingBudget = Budget(
            id = "b_shop",
            name = "Shopping",
            categoryId = "cat_shopping",
            periodType = BudgetPeriodType.MONTHLY,
            limitAmountMinor = 350_000L, // ₹3,500 limit -> ₹3,000 net is 85.71% (APPROACHING_LIMIT, NOT EXCEEDED!)
            currency = CurrencyCode.INR,
            warningThresholdPct = 80,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val budgetEval = BudgetAndGoalCalculator.evaluate(
            budgets = listOf(shoppingBudget),
            goals = emptyList(),
            transactions = txns,
            accounts = accounts,
            anchorDate = anchorDate,
            currency = CurrencyCode.INR,
        )
        val shopSnap = budgetEval.categoryBudgets.single()
        assertThat(shopSnap.actualSpent.amountMinor).isEqualTo(300_000L)
        assertThat(shopSnap.status).isEqualTo(BudgetHealthStatus.APPROACHING_LIMIT)

        // Verify AccountBalanceReconciler keeps net worth across all accounts invariant under internal transfers & CC settlements
        val reconciliations = AccountBalanceReconciler.reconcileAll(accounts, txns).associateBy { it.accountId }
        // Savings: 100k + 100k(sal) + 500(rev) - 2.5k(food) - 15k(emi) - 10k(sip) - 5k(tr) - 3k(cc1) - 2k(cc2) = ₹1,63,000
        assertThat(reconciliations[savings.id]!!.calculatedBalance.amountMinor).isEqualTo(16_300_000L)
        // Wallet: 10k + 5k(tr) = ₹15,000
        assertThat(reconciliations[wallet.id]!!.calculatedBalance.amountMinor).isEqualTo(1_500_000L)
        // Tracked CC: 0 - 4k(shop) + 1k(refund) + 3k(settlement) = ₹0
        assertThat(reconciliations[cardTracked.id]!!.calculatedBalance.amountMinor).isEqualTo(0L)
    }

    @Test
    fun `TransferAndSettlementMatcher links partial refunds and ignores IGNORED transactions`() {
        val savings = account("acc_sav_1111", AccountType.SAVINGS, openingMinor = 1_000_000L)
        val otherSavings = account("acc_sav_2222", AccountType.SAVINGS, openingMinor = 1_000_000L)
        val accountsById = mapOf(savings.id to savings, otherSavings.id to otherSavings)

        val originalDebit = txn(
            id = "t_orig_amazon",
            accountId = savings.id,
            amountMinor = 200_000L, // ₹2,000
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            categoryId = "cat_shopping",
            rawMerchant = "AMAZON INDIA",
            occurredAt = now - 86_400_000L,
        )
        val ignoredSameAmount = txn(
            id = "t_ignored_debit",
            accountId = savings.id,
            amountMinor = 50_000L,
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            status = VerificationStatus.IGNORED,
            rawMerchant = "AMAZON INDIA",
            occurredAt = now - 3_600_000L,
        )
        val ignoredTransferLeg = txn(
            id = "t_ignored_leg",
            accountId = otherSavings.id,
            amountMinor = 75_000L,
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.CREDIT,
            status = VerificationStatus.IGNORED,
            occurredAt = now - 60_000L,
        )

        // Partial refund of ₹500 from Amazon must link to original ₹2,000 debit, NOT the IGNORED ₹500 debit
        val partialRefundCandidate = ParsedTransactionCandidate(
            amountMinor = 50_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.REFUND,
            direction = TransactionDirection.CREDIT,
            occurredAtEpochMs = now,
            localDate = "2026-05-20",
            bankName = "Test Bank",
            accountTypeHint = AccountType.SAVINGS,
            maskedAccountSuffix = "1111",
            rawMerchantText = "Amazon India",
            upiVpa = null,
            referenceNumber = null,
            availableBalanceMinor = null,
            description = null,
            parserRuleId = "TEST",
            signalFlags = setOf(SmsSignalFlag.REFUND_REVERSAL),
        )
        val refundMatch = TransferAndSettlementMatcher.match(
            candidate = partialRefundCandidate,
            resolvedAccount = savings,
            allAccountsById = accountsById,
            recentTransactions = listOf(originalDebit, ignoredSameAmount),
        )
        assertThat(refundMatch).isInstanceOf(TransferSettlementMatch.RefundOrReversalLinked::class.java)
        assertThat((refundMatch as TransferSettlementMatch.RefundOrReversalLinked).originalDebit.id)
            .isEqualTo("t_orig_amazon")

        // Real debit of ₹750 must NOT pair as an internal transfer with an IGNORED credit on another account
        val normalDebit = ParsedTransactionCandidate(
            amountMinor = 75_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = "2026-05-20",
            bankName = "Test Bank",
            accountTypeHint = AccountType.SAVINGS,
            maskedAccountSuffix = "1111",
            rawMerchantText = "Local Store",
            upiVpa = null,
            referenceNumber = null,
            availableBalanceMinor = null,
            description = null,
            parserRuleId = "TEST",
        )
        val transferMatch = TransferAndSettlementMatcher.match(
            candidate = normalDebit,
            resolvedAccount = savings,
            allAccountsById = accountsById,
            recentTransactions = listOf(ignoredTransferLeg),
        )
        assertThat(transferMatch).isEqualTo(TransferSettlementMatch.None)
    }

    @Test
    fun `DeduplicationEngine enforces currency isolation and SubscriptionDetectionEngine excludes paused and cancelled plans`() {
        val usdExisting = txn(
            id = "t_usd",
            accountId = "acc_1",
            amountMinor = 100_00L,
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            currency = CurrencyCode.USD,
            ref = "UTR99887766",
            occurredAt = now,
        )
        val inrCandidate = ParsedTransactionCandidate(
            amountMinor = 100_00L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now + 10_000L,
            localDate = "2026-05-20",
            bankName = "Test Bank",
            accountTypeHint = AccountType.SAVINGS,
            maskedAccountSuffix = "1111",
            rawMerchantText = null,
            upiVpa = null,
            referenceNumber = "UTR99887766",
            availableBalanceMinor = null,
            description = null,
            parserRuleId = "TEST",
        )
        val verdict = DeduplicationEngine.evaluate(
            candidate = inrCandidate,
            resolvedAccountId = "acc_1",
            existingByReference = listOf(usdExisting),
            recentWindowTransactions = listOf(usdExisting),
            nowEpochMs = now + 10_000L,
        )
        assertThat(verdict).isEqualTo(DeduplicationVerdict.Unique)

        val subs = listOf(
            Subscription(
                id = "s1",
                name = "Netflix",
                merchantId = null,
                categoryId = "cat_subscriptions",
                accountId = "acc_1",
                amountMinor = 64_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-03-01",
                nextDueDateLocal = "2026-06-01",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
            Subscription(
                id = "s2",
                name = "Prime",
                merchantId = null,
                categoryId = "cat_subscriptions",
                accountId = "acc_1",
                amountMinor = 149_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.ANNUAL,
                status = SubscriptionStatus.PAUSED,
                startDateLocal = "2025-12-01",
                nextDueDateLocal = "2026-12-01",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
            Subscription(
                id = "s3",
                name = "Spotify",
                merchantId = null,
                categoryId = "cat_subscriptions",
                accountId = "acc_1",
                amountMinor = 11_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.CANCELLED,
                startDateLocal = "2026-01-05",
                nextDueDateLocal = "2026-06-05",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        val portfolio = SubscriptionDetectionEngine.summarizePortfolio(subs, CurrencyCode.INR)
        assertThat(portfolio.activeCount).isEqualTo(1)
        assertThat(portfolio.pausedCount).isEqualTo(1)
        assertThat(portfolio.cancelledCount).isEqualTo(1)
        assertThat(portfolio.monthlyNormalizedTotal.amountMinor).isEqualTo(64_900L)
        assertThat(portfolio.yearlyNormalizedTotal.amountMinor).isEqualTo(778_800L)
        assertThat(BigDecimal.valueOf(portfolio.monthlyNormalizedTotal.amountMinor)).isEqualTo(BigDecimal("64900"))
    }

    @Test
    fun `SmsAmountAndDateExtractor extracts full multi-digit balances both with and without commas`() {
        assertThat(
            SmsAmountAndDateExtractor.extractAvailableBalance("Avl Bal Rs.48000.00")?.first,
        ).isEqualTo(4_800_000L)
        assertThat(
            SmsAmountAndDateExtractor.extractAvailableBalance("Avl Bal INR 122807.78")?.first,
        ).isEqualTo(12_280_778L)
        assertThat(
            SmsAmountAndDateExtractor.extractAvailableBalance("Available Balance is Rs. 1,25,000.50")?.first,
        ).isEqualTo(12_500_050L)
        assertThat(
            SmsAmountAndDateExtractor.extractAllAmounts("Rs.2000.00 debited; INR 122807.78").map { it.amountMinor },
        ).containsExactly(200_000L, 12_280_778L).inOrder()
    }
}
