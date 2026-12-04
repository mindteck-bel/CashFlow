package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.SmsSignalFlag
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Test

class TransactionIntelligenceTest {

    private val now = 1_764_556_800_000L
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = now
    }

    private val swiggy = Merchant(
        id = "merch_swiggy",
        canonicalName = "Swiggy",
        defaultCategoryId = TransactionClassificationEngine.CAT_FOOD_DINING,
        isSeeded = true,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )
    private val razorpay = Merchant(
        id = "merch_razorpay",
        canonicalName = "Razorpay",
        defaultCategoryId = null,
        isSeeded = true,
        isAggregator = true,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )
    private val merchantsById = mapOf(swiggy.id to swiggy, razorpay.id to razorpay)
    private val aliasesByKey = mapOf(
        "swiggy" to MerchantAlias(
            id = "a1",
            merchantId = swiggy.id,
            rawAlias = "SWIGGY",
            normalizedAlias = "swiggy",
            matchType = MerchantAliasMatchType.CONTAINS,
            source = MerchantAliasSource.SEEDED,
            createdAtEpochMs = now,
        ),
        "razorpay" to MerchantAlias(
            id = "a2",
            merchantId = razorpay.id,
            rawAlias = "RAZORPAY",
            normalizedAlias = "razorpay",
            matchType = MerchantAliasMatchType.CONTAINS,
            source = MerchantAliasSource.SEEDED,
            createdAtEpochMs = now,
        ),
    )

    @Test
    fun `merchant normalizer strips gateway prefixes, detects aggregators, and classifies P2P VPAs`() {
        assertThat(MerchantNormalizer.normalizeDescriptor("UPI/SWIGGY BANGALORE 0421")).isEqualTo("swiggy")
        assertThat(MerchantNormalizer.extractSubMerchantFromGateway("RAZORPAY*BLUE TOKAI COFFEE")).isEqualTo("blue tokai coffee")
        assertThat(MerchantNormalizer.extractSubMerchantFromGateway("RAZORPAY")).isNull()
        assertThat(MerchantNormalizer.isAggregatorOnlyDescriptor("RAZORPAY")).isTrue()
        assertThat(MerchantNormalizer.isAggregatorOnlyDescriptor("BillDesk")).isTrue()
        assertThat(MerchantNormalizer.looksLikePersonalP2pVpa("rahul.sharma@okicici")).isTrue()
        assertThat(MerchantNormalizer.looksLikePersonalP2pVpa("9876543210@ybl")).isTrue()
        assertThat(MerchantNormalizer.looksLikePersonalP2pVpa("swiggy@axisbank")).isFalse()
    }

    @Test
    fun `classification engine computes HIGH, MEDIUM, and LOW confidence accurately and respects user rules`() {
        // 1. Known merchant (Swiggy) with specific bank rule -> HIGH confidence AUTO_CATEGORIZED
        val swiggyCandidate = sampleCandidate(rawMerchant = "SWIGGY", maskedSuffix = "1234")
        val swiggyDecision = TransactionClassificationEngine.classify(
            candidate = swiggyCandidate,
            senderCode = "HDFCBK",
            enabledRulesOrdered = emptyList(),
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
        )
        assertThat(swiggyDecision.confidenceLevel).isEqualTo(ConfidenceLevel.HIGH)
        assertThat(swiggyDecision.confidenceScore).isAtLeast(80)
        assertThat(swiggyDecision.categoryId).isEqualTo(TransactionClassificationEngine.CAT_FOOD_DINING)
        assertThat(swiggyDecision.verificationStatus).isEqualTo(VerificationStatus.AUTO_CATEGORIZED)
        assertThat(swiggyDecision.needsClarification).isFalse()

        // 2. Aggregator-only Razorpay -> penalized, NOT auto-categorized, requires clarification
        val rzpCandidate = sampleCandidate(rawMerchant = "RAZORPAY", maskedSuffix = "1234")
        val rzpDecision = TransactionClassificationEngine.classify(
            candidate = rzpCandidate,
            senderCode = "HDFCBK",
            enabledRulesOrdered = emptyList(),
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
        )
        assertThat(rzpDecision.isAggregatorOnly).isTrue()
        assertThat(rzpDecision.confidenceScore).isLessThan(50)
        assertThat(rzpDecision.confidenceLevel).isEqualTo(ConfidenceLevel.LOW)
        assertThat(rzpDecision.needsClarification).isTrue()
        assertThat(rzpDecision.categoryId).isNull()
        assertThat(rzpDecision.verificationStatus).isEqualTo(VerificationStatus.PENDING_CLARIFICATION)

        // 3. Unknown merchant on specific bank rule -> MEDIUM confidence (70) -> PENDING_CLARIFICATION
        val localCafeCandidate = sampleCandidate(rawMerchant = "LOCAL BAKERY", maskedSuffix = "1234")
        val localCafeDecision = TransactionClassificationEngine.classify(
            candidate = localCafeCandidate,
            senderCode = "HDFCBK",
            enabledRulesOrdered = emptyList(),
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
        )
        assertThat(localCafeDecision.confidenceLevel).isEqualTo(ConfidenceLevel.MEDIUM)
        assertThat(localCafeDecision.confidenceScore).isEqualTo(70)
        assertThat(localCafeDecision.needsClarification).isTrue()
        assertThat(localCafeDecision.clarificationReason).isEqualTo(ClarificationPromptReason.UNKNOWN_MERCHANT)

        // 4. Generic fallback with no merchant -> LOW confidence (< 50)
        val fallbackCandidate = sampleCandidate(rawMerchant = null, maskedSuffix = null, isGenericFallback = true)
        val fallbackDecision = TransactionClassificationEngine.classify(
            candidate = fallbackCandidate,
            senderCode = "UNKNOWN",
            enabledRulesOrdered = emptyList(),
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
        )
        assertThat(fallbackDecision.confidenceLevel).isEqualTo(ConfidenceLevel.LOW)
        assertThat(fallbackDecision.needsClarification).isTrue()

        // 5. User rule overrides seeded Swiggy category (e.g. user moves Swiggy to Groceries)
        val overrideRule = MerchantRule(
            id = "rule_override_swiggy",
            ruleName = "Swiggy -> Groceries",
            matchField = MerchantRuleMatchField.MERCHANT_NORMALIZED,
            matchOperator = MerchantRuleMatchOperator.EQUALS,
            matchPattern = "swiggy",
            targetMerchantId = swiggy.id,
            targetCategoryId = TransactionClassificationEngine.CAT_GROCERIES,
            priority = 200,
            isEnabled = true,
            isUserCreated = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val overridden = TransactionClassificationEngine.classify(
            candidate = swiggyCandidate,
            senderCode = "HDFCBK",
            enabledRulesOrdered = listOf(overrideRule),
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
        )
        assertThat(overridden.matchedRuleId).isEqualTo(overrideRule.id)
        assertThat(overridden.categoryId).isEqualTo(TransactionClassificationEngine.CAT_GROCERIES)
        assertThat(overridden.confidenceLevel).isEqualTo(ConfidenceLevel.HIGH)
    }

    @Test
    fun `deduplication engine handles L2 UTR enrichment merge and L3 fuzzy suppression vs conflict`() {
        val existing = FinancialTransaction(
            id = "txn_1",
            amountMinor = 45_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = "2026-12-01",
            accountId = "acc_hdfc",
            rawMerchantText = "RAZORPAY",
            referenceNumber = "433512345678",
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.LOW,
            confidenceScore = 45,
            verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
            dedupFingerprint = "fp_1",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        // L2: same UTR + amount + direction within 24h -> MergeByReference replacing aggregator with Swiggy + VPA
        val upiSecondAlert = sampleCandidate(
            amountMinor = 45_000L,
            rawMerchant = "SWIGGY",
            upiVpa = "swiggy@axisbank",
            referenceNumber = "433512345678",
            occurredAtEpochMs = now + 30_000L,
        )
        val l2Verdict = DeduplicationEngine.evaluate(
            candidate = upiSecondAlert,
            resolvedAccountId = "acc_hdfc",
            existingByReference = listOf(existing),
            recentWindowTransactions = listOf(existing),
            nowEpochMs = now + 30_000L,
        )
        assertThat(l2Verdict).isInstanceOf(DeduplicationVerdict.MergeByReference::class.java)
        val merged = (l2Verdict as DeduplicationVerdict.MergeByReference).merged
        assertThat(merged.rawMerchantText).isEqualTo("SWIGGY")
        assertThat(merged.recipientUpiVpa).isEqualTo("swiggy@axisbank")

        // L2 with UPI app attribution fills sourceAppCode on merge
        val l2WithApp = DeduplicationEngine.evaluate(
            candidate = upiSecondAlert,
            resolvedAccountId = "acc_hdfc",
            existingByReference = listOf(existing),
            recentWindowTransactions = listOf(existing),
            nowEpochMs = now + 30_000L,
            candidateSourceAppCode = "GPAY",
        )
        assertThat((l2WithApp as DeduplicationVerdict.MergeByReference).merged.sourceAppCode)
            .isEqualTo("GPAY")

        // L3a: same account + amount + direction within 120s, compatible merchant -> enrich missing fields
        val compatibleFuzzy = sampleCandidate(
            amountMinor = 45_000L,
            rawMerchant = "RAZORPAY",
            referenceNumber = null,
            occurredAtEpochMs = now + 45_000L,
        )
        val l3Compatible = DeduplicationEngine.evaluate(
            candidate = compatibleFuzzy,
            resolvedAccountId = "acc_hdfc",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(existing),
            nowEpochMs = now + 45_000L,
            candidateSourceAppCode = "PHONPE",
        )
        assertThat(l3Compatible).isInstanceOf(DeduplicationVerdict.MergeSameAccount::class.java)
        val sameAccountMerged = (l3Compatible as DeduplicationVerdict.MergeSameAccount).merged
        assertThat(sameAccountMerged.sourceAppCode).isEqualTo("PHONPE")

        // Exact twin with nothing left to enrich -> SuppressFuzzyDuplicate
        val l3Suppress = DeduplicationEngine.evaluate(
            candidate = compatibleFuzzy,
            resolvedAccountId = "acc_hdfc",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(sameAccountMerged),
            nowEpochMs = now + 45_000L,
            candidateSourceAppCode = "PHONPE",
        )
        assertThat(l3Suppress).isInstanceOf(DeduplicationVerdict.SuppressFuzzyDuplicate::class.java)

        // L3b: same account + amount + direction within 120s, divergent merchant -> PossibleDuplicateNeedsReview
        val divergentFuzzy = sampleCandidate(
            amountMinor = 45_000L,
            rawMerchant = "UBER INDIA",
            referenceNumber = null,
            occurredAtEpochMs = now + 45_000L,
        )
        val l3Conflict = DeduplicationEngine.evaluate(
            candidate = divergentFuzzy,
            resolvedAccountId = "acc_hdfc",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(existing),
            nowEpochMs = now + 45_000L,
        )
        assertThat(l3Conflict).isInstanceOf(DeduplicationVerdict.PossibleDuplicateNeedsReview::class.java)
    }

    @Test
    fun `cross-channel merge prefers bank account over unassigned staging and keeps UPI app`() {
        val stagingId = AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID
        val upiFirst = FinancialTransaction(
            id = "txn_upi_first",
            amountMinor = 25_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = "2026-12-01",
            accountId = stagingId,
            rawMerchantText = "SWIGGY",
            sourceAppCode = "PHONPE",
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.MEDIUM,
            confidenceScore = 70,
            verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
            dedupFingerprint = "fp_upi",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val bankSms = sampleCandidate(
            amountMinor = 25_000L,
            rawMerchant = "SWIGGY",
            referenceNumber = "998877665544",
            occurredAtEpochMs = now + 20_000L,
        )
        val verdict = DeduplicationEngine.evaluate(
            candidate = bankSms,
            resolvedAccountId = "acc_hdfc_4821",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(upiFirst),
            nowEpochMs = now + 20_000L,
        )
        assertThat(verdict).isInstanceOf(DeduplicationVerdict.MergeCrossChannel::class.java)
        val merged = (verdict as DeduplicationVerdict.MergeCrossChannel).merged
        assertThat(merged.accountId).isEqualTo("acc_hdfc_4821")
        assertThat(merged.sourceAppCode).isEqualTo("PHONPE")
        assertThat(merged.referenceNumber).isEqualTo("998877665544")
    }

    @Test
    fun `cross-channel merge prefers confirmed bank over confirmed wallet`() {
        val bank = Account(
            id = "acc_bank",
            name = "HDFC Savings",
            accountType = AccountType.SAVINGS,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val wallet = Account(
            id = "acc_phonepe",
            name = "PhonePe Wallet",
            accountType = AccountType.WALLET,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val accountsById = mapOf(bank.id to bank, wallet.id to wallet)

        // Existing wallet push, candidate bank SMS → prefer bank
        assertThat(
            DeduplicationEngine.preferConfirmedAccountId(
                existingAccountId = wallet.id,
                candidateResolvedAccountId = bank.id,
                accountsById = accountsById,
            ),
        ).isEqualTo(bank.id)

        // Existing bank SMS, candidate wallet push → keep bank
        assertThat(
            DeduplicationEngine.preferConfirmedAccountId(
                existingAccountId = bank.id,
                candidateResolvedAccountId = wallet.id,
                accountsById = accountsById,
            ),
        ).isEqualTo(bank.id)

        val walletFirst = FinancialTransaction(
            id = "txn_wallet_first",
            amountMinor = 10_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = "2026-12-01",
            accountId = wallet.id,
            rawMerchantText = "SWIGGY",
            sourceAppCode = "PHONPE",
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.MEDIUM,
            confidenceScore = 70,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_wallet",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val bankSms = sampleCandidate(
            amountMinor = 10_000L,
            rawMerchant = "SWIGGY",
            referenceNumber = "112233445566",
            occurredAtEpochMs = now + 15_000L,
        )
        val verdict = DeduplicationEngine.evaluate(
            candidate = bankSms,
            resolvedAccountId = bank.id,
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(walletFirst),
            nowEpochMs = now + 15_000L,
            accountsById = accountsById,
        )
        assertThat(verdict).isInstanceOf(DeduplicationVerdict.MergeCrossChannel::class.java)
        assertThat((verdict as DeduplicationVerdict.MergeCrossChannel).merged.accountId).isEqualTo(bank.id)
    }

    @Test
    fun `transfer and settlement matcher pairs internal transfers, prevents CC double counting, and links refunds`() {
        val hdfcSavings = Account(
            id = "acc_hdfc",
            name = "HDFC ••••1234",
            accountType = AccountType.SAVINGS,
            institutionName = "HDFC Bank",
            maskedNumber = "1234",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val sbiSavings = Account(
            id = "acc_sbi",
            name = "SBI ••••9876",
            accountType = AccountType.SAVINGS,
            institutionName = "State Bank of India",
            maskedNumber = "9876",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val hdfcCardTracked = Account(
            id = "acc_hdfc_cc",
            name = "HDFC CC ••••7788",
            accountType = AccountType.CREDIT_CARD,
            institutionName = "HDFC Bank",
            maskedNumber = "7788",
            trackCardPurchasesIndividually = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val allAccounts = mapOf(
            hdfcSavings.id to hdfcSavings,
            sbiSavings.id to sbiSavings,
            hdfcCardTracked.id to hdfcCardTracked,
        )

        // 1. Internal transfer pair (HDFC DEBIT 25,000 + SBI CREDIT 25,000 within 2 minutes)
        val hdfcDebit = FinancialTransaction(
            id = "txn_transfer_out",
            amountMinor = 2_500_000L,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = "2026-12-01",
            accountId = hdfcSavings.id,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.MEDIUM,
            confidenceScore = 70,
            verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
            dedupFingerprint = "fp_t1",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val sbiCreditCandidate = sampleCandidate(
            amountMinor = 2_500_000L,
            direction = TransactionDirection.CREDIT,
            type = TransactionType.INCOME,
            occurredAtEpochMs = now + 90_000L,
        )
        val transferMatch = TransferAndSettlementMatcher.match(
            candidate = sbiCreditCandidate,
            resolvedAccount = sbiSavings,
            allAccountsById = allAccounts,
            recentTransactions = listOf(hdfcDebit),
        )
        assertThat(transferMatch).isInstanceOf(TransferSettlementMatch.InternalTransferPaired::class.java)
        assertThat((transferMatch as TransferSettlementMatch.InternalTransferPaired).counterpartyAccountId)
            .isEqualTo(hdfcSavings.id)

        // 2. Credit card settlement anti-double-count
        val ccBillCandidate = sampleCandidate(
            amountMinor = 1_450_000L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.CREDIT_CARD_PAYMENT,
            rawMerchant = "HDFC Bank Credit Card",
            signalFlags = setOf(SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT),
        )
        val ccMatch = TransferAndSettlementMatcher.match(
            candidate = ccBillCandidate,
            resolvedAccount = hdfcSavings,
            allAccountsById = allAccounts,
            recentTransactions = emptyList(),
        )
        assertThat(ccMatch).isInstanceOf(TransferSettlementMatch.CreditCardSettlement::class.java)
        assertThat((ccMatch as TransferSettlementMatch.CreditCardSettlement).excludeFromTotals).isTrue()

        // 3. Refund linked to prior debit inherits category
        val amazonDebit = hdfcDebit.copy(
            id = "txn_amazon_buy",
            amountMinor = 129_900L,
            rawMerchantText = "AMAZON",
            categoryId = TransactionClassificationEngine.CAT_SHOPPING,
        )
        val refundCandidate = sampleCandidate(
            amountMinor = 129_900L,
            direction = TransactionDirection.CREDIT,
            type = TransactionType.REFUND,
            rawMerchant = "AMAZON",
            occurredAtEpochMs = now + 3 * 86_400_000L,
            signalFlags = setOf(SmsSignalFlag.REFUND_REVERSAL),
        )
        val refundMatch = TransferAndSettlementMatcher.match(
            candidate = refundCandidate,
            resolvedAccount = hdfcSavings,
            allAccountsById = allAccounts,
            recentTransactions = listOf(amazonDebit),
        )
        assertThat(refundMatch).isInstanceOf(TransferSettlementMatch.RefundOrReversalLinked::class.java)
        val decision = TransactionClassificationEngine.classify(
            candidate = refundCandidate,
            senderCode = "HDFCBK",
            enabledRulesOrdered = emptyList(),
            aliasesByNormalizedKey = aliasesByKey,
            merchantsById = merchantsById,
            transferMatch = refundMatch,
        )
        assertThat(decision.categoryId).isEqualTo(TransactionClassificationEngine.CAT_SHOPPING)
    }

    @Test
    fun `merchant learning engine blocks broad aggregator rules, requires opt-in for P2P, and supports full rule CRUD`() = runTest {
        val repo = InMemoryMerchantRepository(listOf(swiggy, razorpay))
        val engine = MerchantLearningEngine(repo, clock)

        // 1. Aggregator-only (Razorpay) is strictly blocked from auto-creating broad rules
        val rzpResult = engine.learnFromUserCorrection(
            canonicalMerchantName = "Razorpay",
            rawMerchantText = "RAZORPAY",
            upiVpa = null,
            selectedCategoryId = TransactionClassificationEngine.CAT_SHOPPING,
            rememberForFuture = true,
        )
        assertThat(rzpResult.createdRule).isNull()
        assertThat(rzpResult.blockedReason).isNotNull()
        assertThat(repo.getAllRules()).isEmpty()

        // 2. Sub-merchant behind gateway ("RAZORPAY*BLUE TOKAI") IS eligible & creates scoped rule!
        val subResult = engine.learnFromUserCorrection(
            canonicalMerchantName = "Blue Tokai",
            rawMerchantText = "RAZORPAY*BLUE TOKAI",
            upiVpa = null,
            selectedCategoryId = TransactionClassificationEngine.CAT_FOOD_DINING,
            rememberForFuture = true,
        )
        assertThat(subResult.createdRule).isNotNull()
        assertThat(subResult.createdRule!!.matchPattern).isEqualTo("blue tokai")
        assertThat(subResult.createdAlias?.normalizedAlias).isEqualTo("blue tokai")

        // 3. Personal P2P VPA defaults to unchecked opt-in, and only creates rule when explicitly opted in
        val p2pEligibility = engine.evaluateEligibility(
            rawMerchantText = "Rahul Sharma",
            upiVpa = "rahul.sharma@okicici",
        )
        assertThat(p2pEligibility).isInstanceOf(LearningEligibility.OptInScopedOnly::class.java)
        assertThat((p2pEligibility as LearningEligibility.OptInScopedOnly).defaultRememberChecked).isFalse()

        val p2pWithoutRule = engine.learnFromUserCorrection(
            canonicalMerchantName = "Rahul Sharma",
            rawMerchantText = "Rahul Sharma",
            upiVpa = "rahul.sharma@okicici",
            selectedCategoryId = TransactionClassificationEngine.CAT_PERSONAL_TRANSFER,
            rememberForFuture = false,
        )
        assertThat(p2pWithoutRule.merchant?.isPersonalContact).isTrue()
        assertThat(p2pWithoutRule.createdRule).isNull()

        // 4. Rule update, disable, re-enable, delete CRUD
        val createdRule = subResult.createdRule!!
        val disabled = engine.setRuleEnabled(createdRule, enabled = false)
        assertThat(disabled.isEnabled).isFalse()
        assertThat(engine.getActiveRulesOrdered()).isEmpty()

        val edited = engine.updateRule(disabled.copy(isEnabled = true, targetCategoryId = TransactionClassificationEngine.CAT_ENTERTAINMENT))
        assertThat(engine.getActiveRulesOrdered().single().targetCategoryId)
            .isEqualTo(TransactionClassificationEngine.CAT_ENTERTAINMENT)

        engine.deleteRule(edited.id)
        assertThat(repo.getAllRules()).isEmpty()
    }

    private fun sampleCandidate(
        amountMinor: Long = 35_000L,
        direction: TransactionDirection = TransactionDirection.DEBIT,
        type: TransactionType = TransactionType.EXPENSE,
        rawMerchant: String? = "SWIGGY",
        upiVpa: String? = null,
        maskedSuffix: String? = "1234",
        referenceNumber: String? = "433512345678",
        occurredAtEpochMs: Long = now,
        isGenericFallback: Boolean = false,
        signalFlags: Set<SmsSignalFlag> = emptySet(),
    ) = ParsedTransactionCandidate(
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        direction = direction,
        transactionType = type,
        occurredAtEpochMs = occurredAtEpochMs,
        localDate = "2026-12-01",
        bankName = "HDFC Bank",
        maskedAccountSuffix = maskedSuffix,
        accountTypeHint = AccountType.SAVINGS,
        rawMerchantText = rawMerchant,
        upiVpa = upiVpa,
        description = null,
        referenceNumber = referenceNumber,
        availableBalanceMinor = null,
        parserRuleId = if (isGenericFallback) "GENERIC_FALLBACK_V1" else "IN_UPI_V1",
        isGenericFallback = isGenericFallback,
        signalFlags = signalFlags,
    )

    private class InMemoryMerchantRepository(initialMerchants: List<Merchant>) : MerchantRepository {
        private val merchants = MutableStateFlow(initialMerchants.associateBy { it.id })
        private val aliases = MutableStateFlow<Map<String, MerchantAlias>>(emptyMap())
        private val rules = MutableStateFlow<Map<String, MerchantRule>>(emptyMap())

        override fun observeAllMerchants(): Flow<List<Merchant>> = merchants.map { it.values.toList() }
        override suspend fun getAllMerchants(): List<Merchant> = merchants.value.values.toList()
        override suspend fun getMerchantById(merchantId: String): Merchant? = merchants.value[merchantId]
        override suspend fun findByCanonicalName(canonicalName: String): Merchant? =
            merchants.value.values.firstOrNull { it.canonicalName.equals(canonicalName, ignoreCase = true) }
        override suspend fun upsertMerchant(merchant: Merchant) {
            merchants.value = merchants.value + (merchant.id to merchant)
        }

        override suspend fun getAllAliases(): List<MerchantAlias> = aliases.value.values.toList()
        override suspend fun getAliasesForMerchant(merchantId: String): List<MerchantAlias> =
            aliases.value.values.filter { it.merchantId == merchantId }
        override suspend fun findAliasByNormalized(normalizedAlias: String): MerchantAlias? =
            aliases.value.values.firstOrNull { it.normalizedAlias == normalizedAlias }
        override suspend fun upsertAlias(alias: MerchantAlias) {
            aliases.value = aliases.value + (alias.id to alias)
        }

        override fun observeAllRules(): Flow<List<MerchantRule>> =
            rules.map { it.values.sortedByDescending { r -> r.priority } }
        override fun observeEnabledRules(): Flow<List<MerchantRule>> =
            rules.map { it.values.filter { r -> r.isEnabled }.sortedByDescending { r -> r.priority } }
        override suspend fun getAllRules(): List<MerchantRule> =
            rules.value.values.sortedByDescending { it.priority }
        override suspend fun getEnabledRulesOrderedByPriority(): List<MerchantRule> =
            rules.value.values.filter { it.isEnabled }.sortedByDescending { it.priority }
        override suspend fun upsertRule(rule: MerchantRule) {
            rules.value = rules.value + (rule.id to rule)
        }
        override suspend fun incrementRuleHitCount(ruleId: String, updatedAtEpochMs: Long) {
            val r = rules.value[ruleId] ?: return
            rules.value = rules.value + (ruleId to r.copy(hitCount = r.hitCount + 1, updatedAtEpochMs = updatedAtEpochMs))
        }
        override suspend fun deleteRule(ruleId: String) {
            rules.value = rules.value - ruleId
        }
    }
}
