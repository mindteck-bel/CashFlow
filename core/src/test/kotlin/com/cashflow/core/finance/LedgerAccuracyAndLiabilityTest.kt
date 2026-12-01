package com.cashflow.core.finance

import com.cashflow.core.intelligence.DeduplicationEngine
import com.cashflow.core.intelligence.DeduplicationVerdict
import com.cashflow.core.intelligence.TransferAndSettlementMatcher
import com.cashflow.core.intelligence.TransferSettlementMatch
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.SmsSignalFlag
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Phase 3 comprehensive verification suite covering strict P&L ledger rules,
 * liability-aware credit card & loan reconciliation, NEFT/IMPS & beneficiary-mask
 * transfer matching, unpaired CC repayment handling on both legs, safe refund netting,
 * verified/pending/uncategorized breakdowns, and cross-channel SMS + UPI push dedup.
 */
class LedgerAccuracyAndLiabilityTest {

    private val now = 1_780_000_000_000L

    private val hdfcBank = Account(
        id = "acc_hdfc",
        name = "HDFC Bank ••••4821",
        accountType = AccountType.BANK,
        institutionName = "HDFC Bank",
        canonicalInstitutionKey = "hdfc_bank",
        maskedNumber = "4821",
        openingBalanceMinor = 20_000_000L, // ₹2,00,000
        calculatedBalanceMinor = 20_000_000L,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private val sbiSavings = Account(
        id = "acc_sbi",
        name = "SBI Savings ••••9012",
        accountType = AccountType.SAVINGS,
        institutionName = "State Bank of India",
        canonicalInstitutionKey = "sbi",
        maskedNumber = "9012",
        openingBalanceMinor = 5_000_000L, // ₹50,000
        calculatedBalanceMinor = 5_000_000L,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private val hdfcCard = Account(
        id = "acc_cc_hdfc",
        name = "HDFC Regalia ••••7788",
        accountType = AccountType.CREDIT_CARD,
        institutionName = "HDFC Bank",
        canonicalInstitutionKey = "hdfc_bank",
        maskedNumber = "7788",
        openingBalanceMinor = 0L,
        creditLimitMinor = 30_000_000L, // ₹3,00,000 credit limit
        trackCardPurchasesIndividually = true,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private val homeLoan = Account(
        id = "acc_loan_hdfc",
        name = "HDFC Home Loan ••••3344",
        accountType = AccountType.LOAN,
        institutionName = "HDFC Bank",
        canonicalInstitutionKey = "hdfc_bank",
        maskedNumber = "3344",
        openingBalanceMinor = 0L,
        loanOriginalPrincipalMinor = 500_000_000L, // ₹50,00,000
        loanInterestRateBps = 875, // 8.75%
        loanEmiAmountMinor = 4_500_000L, // ₹45,000
        loanEmiDay = 5,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    @Test
    fun `loan disbursement is never income and loan EMI counts only interest as expense while reducing principal accurately`() {
        val accounts = listOf(hdfcBank, homeLoan)
        val accountsById = accounts.associateBy { it.id }

        // 1) ₹50,00,000 loan disbursed into HDFC Bank + recorded on Home Loan liability ledger
        val disbBank = txn(
            id = "t_disb_bank",
            accountId = hdfcBank.id,
            amountMinor = 500_000_000L,
            type = TransactionType.LOAN_DISBURSEMENT,
            direction = TransactionDirection.CREDIT,
            counterpartyAccountId = homeLoan.id,
            linkedTransactionId = "t_disb_loan",
            excluded = true,
        )
        val disbLoan = txn(
            id = "t_disb_loan",
            accountId = homeLoan.id,
            amountMinor = 500_000_000L,
            type = TransactionType.LOAN_DISBURSEMENT,
            direction = TransactionDirection.DEBIT,
            counterpartyAccountId = hdfcBank.id,
            linkedTransactionId = "t_disb_bank",
            excluded = true,
        )

        // 2) Month 1 EMI of ₹45,000: ₹15,000 principal + ₹30,000 interest
        val emiBank = txn(
            id = "t_emi_bank",
            accountId = hdfcBank.id,
            amountMinor = 4_500_000L,
            type = TransactionType.LOAN_REPAYMENT,
            direction = TransactionDirection.DEBIT,
            categoryId = "cat_loan_interest",
            counterpartyAccountId = homeLoan.id,
            linkedTransactionId = "t_emi_loan",
            principalMinor = 1_500_000L,
            interestMinor = 3_000_000L,
        )
        val emiLoan = txn(
            id = "t_emi_loan",
            accountId = homeLoan.id,
            amountMinor = 4_500_000L,
            type = TransactionType.LOAN_REPAYMENT,
            direction = TransactionDirection.CREDIT,
            categoryId = "cat_transfer_loan_principal",
            counterpartyAccountId = hdfcBank.id,
            linkedTransactionId = "t_emi_bank",
            excluded = true,
            principalMinor = 1_500_000L,
            interestMinor = 3_000_000L,
        )

        // 3) Unsplit ₹50,000 loan principal prepayment (no interest split)
        val prepayBank = txn(
            id = "t_prepay_bank",
            accountId = hdfcBank.id,
            amountMinor = 5_000_000L,
            type = TransactionType.LOAN_REPAYMENT,
            direction = TransactionDirection.DEBIT,
            counterpartyAccountId = homeLoan.id,
            linkedTransactionId = "t_prepay_loan",
        )
        val prepayLoan = txn(
            id = "t_prepay_loan",
            accountId = homeLoan.id,
            amountMinor = 5_000_000L,
            type = TransactionType.LOAN_REPAYMENT,
            direction = TransactionDirection.CREDIT,
            counterpartyAccountId = hdfcBank.id,
            linkedTransactionId = "t_prepay_bank",
            excluded = true,
        )

        val allTxns = listOf(disbBank, disbLoan, emiBank, emiLoan, prepayBank, prepayLoan)
        val summary = FinancialSummaryCalculator.summarize(allTxns, CurrencyCode.INR, accountsById)

        // Loan disbursement MUST NEVER inflate income
        assertThat(summary.grossIncome.amountMinor).isEqualTo(0L)
        assertThat(summary.loanDisbursementInflow.amountMinor).isEqualTo(500_000_000L)
        // ONLY ₹30,000 interest counts as P&L expense — ₹15,000 EMI principal & ₹50,000 prepayment are debt reduction!
        assertThat(summary.grossExpenses.amountMinor).isEqualTo(3_000_000L)
        assertThat(summary.netExpenses.amountMinor).isEqualTo(3_000_000L)
        assertThat(summary.loanPrincipalRepaymentOutflow.amountMinor).isEqualTo(6_500_000L) // ₹15k + ₹50k
        assertThat(summary.emiOutflow.amountMinor).isEqualTo(9_500_000L) // ₹45k + ₹50k total debt cash outflow

        // Reconcile both Bank & Loan ledgers: Net worth delta MUST equal exact P&L net cash flow (-₹30,000)!
        val recs = AccountBalanceReconciler.reconcileAll(accounts, allTxns).associateBy { it.accountId }
        val bankRec = recs[hdfcBank.id]!!
        val loanRec = recs[homeLoan.id]!!

        // Bank: ₹2,00,000 + ₹50,00,000 - ₹45,000 - ₹50,000 = ₹51,05,000
        assertThat(bankRec.calculatedBalance.amountMinor).isEqualTo(510_500_000L)
        // Loan outstanding: ₹50,00,000 - ₹15,000 (principal only!) - ₹50,000 = ₹49,35,000
        assertThat(loanRec.isLiabilityAccount).isTrue()
        assertThat(loanRec.outstandingLiability?.amountMinor).isEqualTo(493_500_000L)
        assertThat(loanRec.calculatedBalance.amountMinor).isEqualTo(-493_500_000L)
        assertThat(loanRec.totalPrincipalRepaid.amountMinor).isEqualTo(6_500_000L)
        assertThat(loanRec.totalInterestPaid.amountMinor).isEqualTo(3_000_000L)

        // Net Worth: ₹51,05,000 - ₹49,35,000 = ₹1,70,000 (started at ₹2,00,000 -> delta = -₹30,000 == interest expense!)
        val netWorth = bankRec.calculatedBalance.amountMinor + loanRec.calculatedBalance.amountMinor
        assertThat(netWorth).isEqualTo(17_000_000L)
        assertThat(netWorth - hdfcBank.openingBalanceMinor).isEqualTo(summary.netCashFlow.amountMinor)
    }

    @Test
    fun `credit card purchases count as expenses while both linked and unlinked CC repayments never inflate income or expenses`() {
        val accounts = listOf(hdfcBank, hdfcCard)
        val accountsById = accounts.associateBy { it.id }

        val txns = listOf(
            // ₹12,000 purchase on CC -> counts as expense, increases CC liability to ₹12,000
            txn("cc_buy", hdfcCard.id, 1_200_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping"),
            // Unlinked bank debit paying CC bill ₹8,000 (counterpartyAccountId=null, isExcludedFromTotals=false) -> MUST STILL be excluded!
            txn("cc_pay_bank_unlinked", hdfcBank.id, 800_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.DEBIT, excluded = false),
            // Unlinked card-side credit acknowledging payment ₹8,000 -> MUST NEVER count as income or negative expense!
            txn("cc_pay_card_unlinked", hdfcCard.id, 800_000L, TransactionType.CREDIT_CARD_PAYMENT, TransactionDirection.CREDIT, excluded = false),
            // Investment redemption credit ₹25,000 -> tracked in investmentInflow, NEVER inflates operating income
            txn("inv_redeem", hdfcBank.id, 2_500_000L, TransactionType.INVESTMENT, TransactionDirection.CREDIT),
        )

        val summary = FinancialSummaryCalculator.summarize(txns, CurrencyCode.INR, accountsById)
        assertThat(summary.grossIncome.amountMinor).isEqualTo(0L)
        assertThat(summary.grossExpenses.amountMinor).isEqualTo(1_200_000L)
        assertThat(summary.netExpenses.amountMinor).isEqualTo(1_200_000L)
        assertThat(summary.investmentInflow.amountMinor).isEqualTo(2_500_000L)
        assertThat(summary.excludedCardSettlementVolume.amountMinor).isEqualTo(1_600_000L)

        // CC Reconciliation: outstanding = ₹12,000 - ₹8,000 = ₹4,000; available limit = ₹3,00,000 - ₹4,000 = ₹2,96,000
        val ccRec = AccountBalanceReconciler.reconcile(hdfcCard, txns)
        assertThat(ccRec.isLiabilityAccount).isTrue()
        assertThat(ccRec.outstandingLiability?.amountMinor).isEqualTo(400_000L)
        assertThat(ccRec.calculatedBalance.amountMinor).isEqualTo(-400_000L)
        assertThat(ccRec.availableCreditLimit?.amountMinor).isEqualTo(29_600_000L)
    }

    @Test
    fun `refund exceeding period expenses clamps netExpenses to zero and exposes excessRefundCredit plus pending and uncategorized breakdowns`() {
        val txns = listOf(
            // Verified expense ₹1,000
            txn("e1", hdfcBank.id, 100_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = "cat_shopping", status = VerificationStatus.USER_VERIFIED),
            // Pending clarification + uncategorized expense ₹500
            txn("e2", hdfcBank.id, 50_000L, TransactionType.EXPENSE, TransactionDirection.DEBIT, categoryId = null, status = VerificationStatus.PENDING_CLARIFICATION),
            // Large refund ₹4,000 from prior month's flight cancellation
            txn("r1", hdfcBank.id, 400_000L, TransactionType.REFUND, TransactionDirection.CREDIT, categoryId = "cat_travel", status = VerificationStatus.AUTO_CATEGORIZED),
        )

        val summary = FinancialSummaryCalculator.summarize(txns, CurrencyCode.INR)
        assertThat(summary.grossIncome.amountMinor).isEqualTo(0L)
        assertThat(summary.grossExpenses.amountMinor).isEqualTo(150_000L)
        assertThat(summary.totalRefundsAndReversals.amountMinor).isEqualTo(400_000L)
        // Net expenses clamped safely at ₹0 (never negative!)
        assertThat(summary.netExpenses.amountMinor).isEqualTo(0L)
        // Excess refund tracked cleanly: ₹4,000 - ₹1,500 = ₹2,500
        assertThat(summary.excessRefundCredit.amountMinor).isEqualTo(250_000L)
        assertThat(summary.netCashFlow.amountMinor).isEqualTo(250_000L)
        // Verified / pending / uncategorized breakdowns
        assertThat(summary.verifiedTransactionCount).isEqualTo(2)
        assertThat(summary.pendingClarificationCount).isEqualTo(1)
        assertThat(summary.pendingClarificationExpenseTotal.amountMinor).isEqualTo(50_000L)
        assertThat(summary.uncategorizedTransactionCount).isEqualTo(1)
        assertThat(summary.uncategorizedExpenseTotal.amountMinor).isEqualTo(50_000L)
    }

    @Test
    fun `TransferAndSettlementMatcher handles NEFT 24h transfers, beneficiary own-account masks, and unpaired CC card-side credits`() {
        val allAccounts = listOf(hdfcBank, sbiSavings, hdfcCard, homeLoan).associateBy { it.id }

        // 1. NEFT transfer delayed by 6 hours paired by exact UTR
        val hdfcDebitNeft = txn(
            id = "t_neft_out",
            accountId = hdfcBank.id,
            amountMinor = 5_000_000L,
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            ref = "NEFT260501998877",
            occurredAt = now,
        )
        val sbiCreditNeft = candidate(
            amountMinor = 5_000_000L,
            direction = TransactionDirection.CREDIT,
            type = TransactionType.INCOME,
            referenceNumber = "NEFT260501998877",
            occurredAt = now + 6L * 60L * 60L * 1000L,
            description = "NEFT CR from HDFC",
        )
        val neftMatch = TransferAndSettlementMatcher.match(
            candidate = sbiCreditNeft,
            resolvedAccount = sbiSavings,
            allAccountsById = allAccounts,
            recentTransactions = listOf(hdfcDebitNeft),
        )
        assertThat(neftMatch).isInstanceOf(TransferSettlementMatch.InternalTransferPaired::class.java)
        assertThat((neftMatch as TransferSettlementMatch.InternalTransferPaired).counterpartyAccountId)
            .isEqualTo(hdfcBank.id)

        // 2. Beneficiary mask matches user's own SBI account (9012) even before SBI SMS arrives -> InternalTransferSingleLeg
        val ownDestDebit = candidate(
            amountMinor = 2_000_000L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.EXPENSE,
            beneficiarySuffix = "9012",
        )
        val ownDestMatch = TransferAndSettlementMatcher.match(
            candidate = ownDestDebit,
            resolvedAccount = hdfcBank,
            allAccountsById = allAccounts,
            recentTransactions = emptyList(),
        )
        assertThat(ownDestMatch).isInstanceOf(TransferSettlementMatch.InternalTransferSingleLeg::class.java)
        assertThat((ownDestMatch as TransferSettlementMatch.InternalTransferSingleLeg).counterpartyAccountId)
            .isEqualTo(sbiSavings.id)

        // 3. Unpaired CC card-side credit acknowledging bill payment -> CreditCardSettlement (excluded, never INCOME!)
        val unpairedCardCredit = candidate(
            amountMinor = 1_850_000L,
            direction = TransactionDirection.CREDIT,
            type = TransactionType.CREDIT_CARD_PAYMENT,
            accountTypeHint = AccountType.CREDIT_CARD,
            signalFlags = setOf(SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT),
        )
        val cardCreditMatch = TransferAndSettlementMatcher.match(
            candidate = unpairedCardCredit,
            resolvedAccount = hdfcCard,
            allAccountsById = allAccounts,
            recentTransactions = emptyList(),
        )
        assertThat(cardCreditMatch).isInstanceOf(TransferSettlementMatch.CreditCardSettlement::class.java)
        assertThat((cardCreditMatch as TransferSettlementMatch.CreditCardSettlement).excludeFromTotals).isTrue()
        assertThat(cardCreditMatch.creditCardAccountId).isEqualTo(hdfcCard.id)

        // 4. Loan disbursement matches own LOAN account
        val loanDisbCandidate = candidate(
            amountMinor = 500_000_000L,
            direction = TransactionDirection.CREDIT,
            type = TransactionType.LOAN_DISBURSEMENT,
            beneficiarySuffix = "3344",
            signalFlags = setOf(SmsSignalFlag.LOAN_DISBURSEMENT_HINT),
        )
        val loanMatch = TransferAndSettlementMatcher.match(
            candidate = loanDisbCandidate,
            resolvedAccount = hdfcBank,
            allAccountsById = allAccounts,
            recentTransactions = emptyList(),
        )
        assertThat(loanMatch).isInstanceOf(TransferSettlementMatch.LoanSettlement::class.java)
        assertThat((loanMatch as TransferSettlementMatch.LoanSettlement).loanAccountId).isEqualTo(homeLoan.id)
        assertThat(loanMatch.isDisbursement).isTrue()
    }

    @Test
    fun `DeduplicationEngine merges cross-channel SMS and UPI push within 5 min by VPA or aggregator overlap while never collapsing distinct UTRs`() {
        // 1. Bank SMS arrives with VPA "rahul.sharma@okicici" & UTR; 4 min later GPay push arrives with "Rahul Sharma" & no UTR
        val bankSmsTxn = txn(
            id = "txn_bank_sms",
            accountId = hdfcBank.id,
            amountMinor = 150_000L,
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            rawMerchant = "UPI/RAHUL",
            upiVpa = "rahul.sharma@okicici",
            ref = "412345678901",
            occurredAt = now,
        )
        val gpayPushCandidate = candidate(
            amountMinor = 150_000L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.EXPENSE,
            rawMerchant = "Rahul Sharma",
            upiVpa = null,
            referenceNumber = null,
            upiNarration = "Dinner split",
            occurredAt = now + 240_000L, // +4 minutes
        )
        val crossChannelVerdict = DeduplicationEngine.evaluate(
            candidate = gpayPushCandidate,
            resolvedAccountId = "acc_gpay_upi",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(bankSmsTxn),
            nowEpochMs = now + 240_000L,
        )
        assertThat(crossChannelVerdict).isInstanceOf(DeduplicationVerdict.MergeCrossChannel::class.java)
        val merged = (crossChannelVerdict as DeduplicationVerdict.MergeCrossChannel).merged
        assertThat(merged.referenceNumber).isEqualTo("412345678901")
        assertThat(merged.upiNarration).isEqualTo("Dinner split")

        // 2. Aggregator Bank SMS ("RAZORPAY") + GPay push ("Swiggy") within 60s -> MergeCrossChannel enriching merchant!
        val rzpBankTxn = txn(
            id = "txn_rzp",
            accountId = hdfcBank.id,
            amountMinor = 42_500L,
            type = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            rawMerchant = "RAZORPAY",
            ref = "412399998888",
            occurredAt = now,
        )
        val swiggyPush = candidate(
            amountMinor = 42_500L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.EXPENSE,
            rawMerchant = "Swiggy",
            referenceNumber = null,
            occurredAt = now + 45_000L,
        )
        val aggMerge = DeduplicationEngine.evaluate(
            candidate = swiggyPush,
            resolvedAccountId = "acc_gpay_upi",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(rzpBankTxn),
            nowEpochMs = now + 45_000L,
        )
        assertThat(aggMerge).isInstanceOf(DeduplicationVerdict.MergeCrossChannel::class.java)
        assertThat((aggMerge as DeduplicationVerdict.MergeCrossChannel).merged.rawMerchantText).isEqualTo("Swiggy")

        // 3. Two distinct transactions with DIFFERENT UTRs for the same amount/merchant 30s apart -> MUST remain Unique!
        val secondOrderDistinctUtr = candidate(
            amountMinor = 150_000L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.EXPENSE,
            rawMerchant = "Rahul Sharma",
            referenceNumber = "412345679999", // different UTR!
            occurredAt = now + 30_000L,
        )
        val distinctVerdict = DeduplicationEngine.evaluate(
            candidate = secondOrderDistinctUtr,
            resolvedAccountId = hdfcBank.id,
            existingByReference = listOf(bankSmsTxn),
            recentWindowTransactions = listOf(bankSmsTxn),
            nowEpochMs = now + 30_000L,
        )
        assertThat(distinctVerdict).isEqualTo(DeduplicationVerdict.Unique)

        // 4. Hidden UNASSIGNED_SYSTEM staging account is never auto-paired as an own transfer destination
        val stagingAcc = Account(
            id = "acc_unassigned_inbox",
            name = "Unassigned",
            accountType = AccountType.BANK,
            maskedNumber = "5555",
            ownershipStatus = AccountOwnershipStatus.UNASSIGNED_SYSTEM,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val stagingDest = candidate(
            amountMinor = 100_000L,
            direction = TransactionDirection.DEBIT,
            type = TransactionType.EXPENSE,
            beneficiarySuffix = "5555",
        )
        assertThat(
            TransferAndSettlementMatcher.match(
                candidate = stagingDest,
                resolvedAccount = hdfcBank,
                allAccountsById = mapOf(hdfcBank.id to hdfcBank, stagingAcc.id to stagingAcc),
                recentTransactions = emptyList(),
            ),
        ).isEqualTo(TransferSettlementMatch.None)
    }

    private fun txn(
        id: String,
        accountId: String,
        amountMinor: Long,
        type: TransactionType,
        direction: TransactionDirection,
        categoryId: String? = "cat_shopping",
        counterpartyAccountId: String? = null,
        linkedTransactionId: String? = null,
        excluded: Boolean = false,
        status: VerificationStatus = VerificationStatus.AUTO_CATEGORIZED,
        rawMerchant: String? = null,
        upiVpa: String? = null,
        ref: String? = null,
        principalMinor: Long? = null,
        interestMinor: Long? = null,
        occurredAt: Long = now,
    ) = FinancialTransaction(
        id = id,
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        transactionType = type,
        direction = direction,
        occurredAtEpochMs = occurredAt,
        localDate = "2026-12-01",
        accountId = accountId,
        counterpartyAccountId = counterpartyAccountId,
        rawMerchantText = rawMerchant,
        recipientName = rawMerchant,
        recipientUpiVpa = upiVpa,
        categoryId = categoryId,
        referenceNumber = ref,
        sourceType = TransactionSourceType.SMS_AUTO,
        confidenceLevel = ConfidenceLevel.HIGH,
        confidenceScore = 95,
        verificationStatus = status,
        linkedTransactionId = linkedTransactionId,
        dedupFingerprint = "fp_$id",
        isExcludedFromTotals = excluded,
        principalMinor = principalMinor,
        interestMinor = interestMinor,
        createdAtEpochMs = now,
        updatedAtEpochMs = now,
    )

    private fun candidate(
        amountMinor: Long,
        direction: TransactionDirection,
        type: TransactionType,
        accountTypeHint: AccountType = AccountType.BANK,
        rawMerchant: String? = null,
        upiVpa: String? = null,
        referenceNumber: String? = null,
        beneficiarySuffix: String? = null,
        upiNarration: String? = null,
        description: String? = null,
        occurredAt: Long = now,
        signalFlags: Set<SmsSignalFlag> = emptySet(),
    ) = ParsedTransactionCandidate(
        amountMinor = amountMinor,
        currency = CurrencyCode.INR,
        direction = direction,
        transactionType = type,
        occurredAtEpochMs = occurredAt,
        localDate = "2026-12-01",
        bankName = "HDFC Bank",
        maskedAccountSuffix = "4821",
        beneficiaryAccountMask = beneficiarySuffix,
        accountTypeHint = accountTypeHint,
        rawMerchantText = rawMerchant,
        upiVpa = upiVpa,
        description = description,
        referenceNumber = referenceNumber,
        availableBalanceMinor = null,
        parserRuleId = "TEST",
        signalFlags = signalFlags,
        upiNarration = upiNarration,
    )
}
