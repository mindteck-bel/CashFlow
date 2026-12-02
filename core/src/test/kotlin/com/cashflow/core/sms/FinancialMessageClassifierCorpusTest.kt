package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Comprehensive Indian banking, credit card, loan/EMI, and UPI classification & extraction
 * test corpus for the centralized [FinancialMessageClassifier] + [FinancialMessageExtractor] pipeline.
 */
class FinancialMessageClassifierCorpusTest {

    private val engine = SmsParsingEngine()
    private val now = 1_764_556_800_000L
    private val selfPkg = "com.cashflow.app"

    // -------------------------------------------------------------------------
    // 1. STRICT REJECTION: OTPs, 3DS, HSP, Secret Codes (with monetary amounts!)
    // -------------------------------------------------------------------------

    @Test
    fun `rejects all OTP, 3DS, HSP, approval code, and secret code alerts even when transaction amounts appear`() {
        val otpSamples = listOf(
            "VM-HDFCBK-T" to "482910 is your OTP for transaction of Rs. 15,000.00 on HDFC Bank Card XX1234 at FLIPKART. Do not share with anyone.",
            "AD-ICICIB-S" to "Use 938471 to approve payment of INR 4,999.00 on ICICI Credit Card XX8899 at AMAZON. Valid for 3 mins.",
            "JX-AXISBK-T" to "Your 3DS verification code is 617283 for USD 49.00 charged at OPENAI. Don't share this code with anyone.",
            "VM-SBICRD-T" to "Your HSP is 748291 for Rs. 9,500.00 spent at CROMA on SBI Card XX4321. Never disclose this secret code.",
            "CP-KOTAKB-T" to "774120 is your SafeKey one-time passcode for Rs. 12,450.00 at MAKEMYTRIP. Expires in 5 minutes.",
            "VM-AMEXIN-T" to "Security code 551908 to authorize Rs. 28,000.00 on your Amex Card ending 1004. Keep it confidential.",
            "AD-IDFCFB-T" to "Dynamic access code 309812 for debit of Rs. 3,200.00 from A/c XX9901. Enter this code to confirm.",
            "VM-HDFCBK-S" to "MPIN reset login code 884422 requested for your HDFC Bank account. Never share with anyone.",
        )

        for ((sender, body) in otpSamples) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.OTP_AUTH)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.shouldUpdateBalance).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.OTP_IGNORED)

            val parsed = engine.parse(RawSmsInput(sender, body, now))
            assertThat(parsed).isInstanceOf(SmsParseOutcome.RejectedNonTransaction::class.java)
            assertThat((parsed as SmsParseOutcome.RejectedNonTransaction).classificationOutcome)
                .isEqualTo(SmsClassificationOutcome.OTP_IGNORED)
        }
    }

    // -------------------------------------------------------------------------
    // 2. STRICT REJECTION: Failed, Declined, Bounced, Insufficient Balance
    // -------------------------------------------------------------------------

    @Test
    fun `rejects failed, declined, insufficient balance, and future-reversal disclaimer alerts`() {
        val failedSamples = listOf(
            "VM-AXISBK-T" to "Your transaction of Rs. 2,400.00 on Axis Bank Card XX6655 at SWIGGY was declined due to insufficient balance.",
            "VM-HDFCBK-T" to "Payment failed! Rs. 1,500.00 could not be debited from HDFC Bank A/c XX4821. If debited, it will be reversed within 3-5 working days.",
            "AD-ICICIB-S" to "UPI txn of Rs. 850.00 to Zomato failed due to invalid MPIN. Your A/c XX1122 was not debited.",
            "JX-SBIINB-T" to "Dear Customer, NACH EMI debit of INR 14,500.00 from SBI A/c XX4321 bounced due to insufficient funds.",
            "VM-SBICRD-T" to "Transaction of Rs. 45,000.00 on SBI Card XX7788 at APPLE STORE declined: credit limit exceeded.",
            "CP-KOTAKB-T" to "IMPS transfer of Rs. 10,000.00 from A/c XX2211 was unsuccessful and could not be processed.",
            "VM-HDFCBK-S" to "Transaction cancelled for Rs. 3,100.00 on Card XX1234 at MYNTRA.",
        )

        for ((sender, body) in failedSamples) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.FAILED_DECLINED_PAYMENT)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.FAILED_TXN)
        }
    }

    // -------------------------------------------------------------------------
    // 3. STRICT REJECTION: Loan Ads (DLT -P, "credited in 2 mins", "EMI of Rs X")
    // -------------------------------------------------------------------------

    @Test
    fun `rejects deceptive loan advertisements even when they contain credited or EMI phrases`() {
        val loanAdSamples = listOf(
            "AD-HDFCBK-P" to "Congrats! Pre-approved Personal Loan of Rs. 5,00,000 credited in 2 mins! EMI of Rs. 9,999/mo. Apply now!",
            "JM-BAJAJF-P" to "Get Instant Loan up to Rs. 8,00,000 with zero paperwork. Amount disbursed in 5 mins to your bank A/c!",
            "AD-ICICIB-S" to "Pre-approved Business Loan of Rs. 10,00,000 waiting for you. Check your eligibility today!",
            "VK-NAVIFN-P" to "Unlock instant personal loan of Rs. 2,50,000 at lowest interest rate. EMI starting at Rs. 4,599/month.",
            "AD-AXISBK-S" to "Convert your recent spend of Rs. 24,000 into Easy EMI of Rs. 2,150/mo with SmartEMI. Click here!",
            "DM-KREDTB-S" to "Your Credit Line up to Rs. 1,50,000 is approved! Instant disbursal in 3 mins. T&C apply.",
            "AD-TATACP-P" to "Dear Customer, Personal Loan offer of Rs. 3,00,000 credited in 10 mins. Minimal documentation.",
            "AD-SBIINB-P" to "Avail Home Loan top-up of Rs. 15,00,000 at 8.5% p.a. No collateral needed.",
        )

        for ((sender, body) in loanAdSamples) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.LOAN_ADVERTISEMENT)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.LOAN_AD_IGNORED)
        }
    }

    // -------------------------------------------------------------------------
    // 4. STRICT REJECTION: Promotional, Marketing, Cashback Offers, DLT -P
    // -------------------------------------------------------------------------

    @Test
    fun `rejects promotional alerts, DLT -P senders, cashback offers, and card upgrade ads`() {
        val promoSamples = listOf(
            "AD-HDFCBK-P" to "Get flat 15% cashback up to Rs. 1,000 credited to wallet on your next Swiggy order! T&C apply.",
            "JM-ICICIB-P" to "Upgrade your credit limit to Rs. 5,00,000 free! Tap here to activate now.",
            "AD-SBICRD-P" to "You have 4,250 reward points expiring soon! Redeem your points for vouchers worth Rs. 1,000.",
            "GPAY" to "You won a scratch card! Refer and earn Rs. 201 cashback on your next UPI payment.",
            "AD-AXISBK-P" to "Congratulations! You are eligible for a Lifetime Free Credit Card with free lounge access.",
            "AD-PAYTMB-P" to "Rs. 500 paid? Win up to Rs. 5,000 cashback! Spin and win now.",
        )

        for ((sender, body) in promoSamples) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.PROMOTIONAL_MARKETING)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.PROMO_IGNORED)
        }
    }

    // -------------------------------------------------------------------------
    // 5. STRICT REJECTION: Bill Reminders, Statements & RBI 24h Pre-Debit Notices
    // -------------------------------------------------------------------------

    @Test
    fun `rejects RBI 24-hour e-Mandate pre-debit notices, bill reminders, statements, and collect requests`() {
        val preDebitAndReminders = listOf(
            "VM-HDFCBK-S" to "RBI Pre-Debit Notification: Your HDFC Bank A/c XX4821 will be auto-debited for Rs. 649.00 on 03-Dec-26 towards Netflix e-Mandate. Please maintain sufficient balance.",
            "AD-ICICIB-S" to "Your ICICI Bank A/c XX1234 is scheduled to be debited for Rs. 18,500.00 on 05-Dec-26 towards Home Loan EMI. Ensure sufficient funds.",
            "JX-AXISBK-S" to "Upcoming Auto-Debit: Rs. 1,499.00 to be debited from Axis Bank Card XX8899 for Amazon Prime on 04-Dec-26. To modify or cancel mandate visit link.",
            "VM-HDFCBK-S" to "Reminder: Your HDFC Credit Card XX8899 bill of Rs. 24,500.00 is due on 15-Dec-26. Min Due Rs. 1,225.00. Pay now to avoid late fees.",
            "PHONPE" to "Rohan Sharma has requested Rs. 1,200.00 from you via UPI collect request. Approve the collect request before expiry.",
            "VM-IDFCFB-S" to "Friendly reminder: Your EMI of Rs. 12,400.00 is due on 07-Dec-26. Pay before due date to avoid late charges.",
        )

        for ((sender, body) in preDebitAndReminders) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.BILL_REMINDER)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.BILL_REMINDER_IGNORED)
        }

        val statementSamples = listOf(
            "VM-SBICRD-S" to "Your SBI Card XX7766 statement for Nov 2026 is generated. Total Amount Due: Rs. 18,450.00, Min Due: Rs. 922.50. Due Date: 12-Dec-26.",
            "AD-HDFCBK-S" to "E-Statement for your HDFC Bank Credit Card XX4321 is ready. Total Due Rs. 32,100.00.",
        )

        for ((sender, body) in statementSamples) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.BILL_REMINDER)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.STATEMENT_IGNORED)
        }
    }

    // -------------------------------------------------------------------------
    // 6. STRICT REJECTION: Mandate Lifecycle, Spend Summary, KYC & Non-Financial Amounts
    // -------------------------------------------------------------------------

    @Test
    fun `rejects mandate creation, spend digests, credit limit revisions, and non-financial messages with amounts`() {
        val mandateAndInfoSamples = listOf(
            "VM-HDFCBK-S" to "Your UPI AutoPay mandate for Rs. 499.00 with Spotify has been created successfully.",
            "AD-ICICIB-S" to "Your e-Mandate for Rs. 5,000.00 with Zerodha has been paused.",
            "VM-AXISBK-S" to "Monthly Spend Summary: You spent a total of Rs. 42,500.00 on your Axis Credit Card XX8899 in Nov 2026.",
            "VM-HDFCBK-S" to "Your HDFC Bank Credit Card XX8899 credit limit has been increased to Rs. 4,00,000.00.",
            "VM-SBIINB-S" to "Your ATM card ending 4321 has been dispatched via Speed Post.",
        )

        for ((sender, body) in mandateAndInfoSamples) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.category).isEqualTo(FinancialMessageCategory.MANDATE_OR_INFO_NOTICE)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.MANDATE_NOTICE_IGNORED)
        }

        // Messages that happen to contain an amount MUST NEVER create a transaction without a settled financial event
        val nonFinancialWithAmounts = listOf(
            "AMZNIN" to "Your Amazon order #402-123456 worth Rs. 1,999.00 has been shipped and will arrive tomorrow.",
            "ZOMATO" to "Your Zomato order of Rs. 450.00 is out for delivery! Rider is 5 mins away.",
            "VM-HDFCBK-S" to "Thank you for contacting HDFC Bank support regarding Rs. 2,500.00. Ticket #SR998811 is open.",
            "IRCTCI" to "PNR 4521890123 confirmed. Ticket fare Rs. 1,850.00. Coach B2 Seat 14.",
            "FRIEND" to "Hey, can we split the Rs. 1,200 dinner bill tomorrow?",
        )

        for ((sender, body) in nonFinancialWithAmounts) {
            val classification = FinancialMessageClassifier.classify(sender, body)
            assertThat(classification.shouldCreateTransaction).isFalse()
            assertThat(classification.smsOutcome).isEqualTo(SmsClassificationOutcome.UNPARSED)
        }
    }

    // -------------------------------------------------------------------------
    // 7. BALANCE-ONLY & CREDIT-LIMIT-ONLY ALERTS (Never create fake transactions)
    // -------------------------------------------------------------------------

    @Test
    fun `routes bank balance alerts and credit card available limit alerts without creating transactions`() {
        val bankBal = engine.parse(
            RawSmsInput(
                senderAddress = "VM-SBIINB-S",
                body = "Dear Customer, Available Balance in your SBI A/c XX4321 as of 01-12-2026 is INR 84,320.50.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.BalanceAlertOnly
        assertThat(bankBal.messageCategory).isEqualTo(FinancialMessageCategory.BALANCE_ALERT)
        assertThat(bankBal.isCreditLimitAlert).isFalse()
        assertThat(bankBal.reportedBalanceMinor).isEqualTo(8_432_050L)
        assertThat(bankBal.maskedAccountSuffix).isEqualTo("4321")

        val ccLimit = engine.parse(
            RawSmsInput(
                senderAddress = "VM-AXISBK-S",
                body = "Dear Cardmember, Available Credit Limit on your Axis Bank Credit Card XX8899 is INR 1,48,750.00.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.BalanceAlertOnly
        assertThat(ccLimit.messageCategory).isEqualTo(FinancialMessageCategory.BALANCE_ALERT)
        assertThat(ccLimit.isCreditLimitAlert).isTrue()
        assertThat(ccLimit.reportedBalanceMinor).isEqualTo(14_875_000L)
        assertThat(ccLimit.accountTypeHint).isEqualTo(AccountType.CREDIT_CARD)
    }

    // -------------------------------------------------------------------------
    // 8. MULTI-AMOUNT DISAMBIGUATION (Primary vs Balance vs Avl Lmt vs Fees vs Principal/Interest)
    // -------------------------------------------------------------------------

    @Test
    fun `disambiguates primary transaction amount from Avl Bal, Avl Lmt, Total Due, fees, cashback, and principal-interest`() {
        // Case A: Credit Card purchase with Avl Lmt and Total Outstanding
        val ccSpend = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCCC-T",
                body = "INR 1,250.00 spent on HDFC Bank Credit Card XX4321 at AMAZON INDIA on 01-Dec-26. Avl Lmt: INR 1,48,750.00. Total Outst: INR 12,500.00.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val cA = ccSpend.candidates.first()
        assertThat(cA.messageCategory).isEqualTo(FinancialMessageCategory.CREDIT_CARD_PURCHASE)
        assertThat(cA.amountMinor).isEqualTo(125_000L)
        assertThat(cA.availableBalanceMinor).isNull() // Avl Lmt must NEVER pollute bank availableBalanceMinor
        assertThat(cA.availableCreditLimitMinor).isEqualTo(14_875_000L)
        assertThat(cA.accountTypeHint).isEqualTo(AccountType.CREDIT_CARD)
        assertThat(cA.transactionType).isEqualTo(TransactionType.EXPENSE)

        // Case B: Balance appears BEFORE transaction debit amount
        val balFirst = engine.parse(
            RawSmsInput(
                senderAddress = "VM-ICICIB-T",
                body = "Avl Bal Rs. 50,000.00 after debit of Rs. 1,200.00 from ICICI Bank A/c XX4821 at UBER on 01-Dec-26.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val cB = balFirst.candidates.first()
        assertThat(cB.amountMinor).isEqualTo(120_000L)
        assertThat(cB.availableBalanceMinor).isEqualTo(5_000_000L)

        // Case C: Convenience fee + GST + Avl Bal alongside primary debit
        val withFee = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 500.00 debited from HDFC Bank A/c XX1234 via UPI to Swiggy. Convenience fee Rs. 5.00 + GST Rs. 0.90. Avl Bal Rs. 45,000.00.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val cC = withFee.candidates.first()
        assertThat(cC.amountMinor).isEqualTo(50_000L)
        assertThat(cC.availableBalanceMinor).isEqualTo(4_500_000L)

        // Case D: Future cashback mention alongside primary spend
        val withCashback = engine.parse(
            RawSmsInput(
                senderAddress = "JM-AMZPAY-T",
                body = "Paid Rs. 799.00 from Amazon Pay balance at Zomato on 01-Dec-26. Cashback of Rs. 40.00 will be credited later.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(withCashback.candidates.first().amountMinor).isEqualTo(79_900L)

        // Case E: Loan EMI with Principal + Interest breakdown + Avl Bal
        val emiBreakdown = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 43,500.00 debited from HDFC Bank A/c XX4821 towards Home Loan EMI (Principal Rs. 18,500.00, Interest Rs. 25,000.00) on 05-Dec-26. Avl Bal Rs. 1,20,000.00.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val cE = emiBreakdown.candidates.first()
        assertThat(cE.messageCategory).isEqualTo(FinancialMessageCategory.LOAN_REPAYMENT_EMI)
        assertThat(cE.transactionType).isEqualTo(TransactionType.EMI)
        assertThat(cE.amountMinor).isEqualTo(4_350_000L)
        assertThat(cE.principalMinor).isEqualTo(1_850_000L)
        assertThat(cE.interestMinor).isEqualTo(2_500_000L)
        assertThat(cE.availableBalanceMinor).isEqualTo(12_000_000L)
    }

    // -------------------------------------------------------------------------
    // 9. SUBJECT VS BENEFICIARY ACCOUNT MASK SEPARATION
    // -------------------------------------------------------------------------

    @Test
    fun `separates owner subject account mask from beneficiary account mask regardless of order`() {
        // Subject first, beneficiary second
        val impsStandard = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 5,000.00 debited from HDFC Bank A/c XX4821 and credited to beneficiary A/c XX9988 (IMPS Ref 432198765432). Avl Bal Rs. 42,000.00",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c1 = impsStandard.candidates.first()
        assertThat(c1.maskedAccountSuffix).isEqualTo("4821")
        assertThat(c1.beneficiaryAccountMask).isEqualTo("9988")
        assertThat(c1.direction).isEqualTo(TransactionDirection.DEBIT)

        // Beneficiary first, owner subject account second!
        val beneficiaryFirst = engine.parse(
            RawSmsInput(
                senderAddress = "AD-ICICIB-T",
                body = "Transferred Rs. 12,000.00 to A/c XX7766 from your ICICI Bank A/c XX3344 via IMPS Ref 998877665544.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c2 = beneficiaryFirst.candidates.first()
        assertThat(c2.maskedAccountSuffix).isEqualTo("3344")
        assertThat(c2.beneficiaryAccountMask).isEqualTo("7766")

        // Credit into owner's account from external sender account
        val creditFromOther = engine.parse(
            RawSmsInput(
                senderAddress = "JX-SBIINB-T",
                body = "NEFT of Rs. 25,000.00 credited to your SBI A/c XX4321 from A/c XX9900 on 01-Dec-26. Ref SBIN261201001122.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c3 = creditFromOther.candidates.first()
        assertThat(c3.direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(c3.maskedAccountSuffix).isEqualTo("4321")
        assertThat(c3.beneficiaryAccountMask).isEqualTo("9900")

        // Beneficiary-only mention MUST NOT become the owner's subject account mask
        val beneficiaryOnly = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 2,000.00 debited via IMPS to beneficiary A/c XX5511 on 01-Dec-26. Ref 112233445566.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(beneficiaryOnly.candidates.first().maskedAccountSuffix).isNull()
        assertThat(beneficiaryOnly.candidates.first().beneficiaryAccountMask).isEqualTo("5511")
    }

    // -------------------------------------------------------------------------
    // 10. CREDIT CARD PURCHASE VS REPAYMENT (BOTH BANK-DEBIT AND CARD-CREDIT LEGS)
    // -------------------------------------------------------------------------

    @Test
    fun `distinguishes credit card purchase from both legs of credit card repayment`() {
        // Leg 1: Bank A/c debit paying CC bill
        val bankLeg = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 24,500.00 debited from HDFC Bank A/c XX1234 towards Credit Card Bill Payment via CRED on 04-Dec-26. Ref 778899001122.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val b1 = bankLeg.candidates.first()
        assertThat(b1.messageCategory).isEqualTo(FinancialMessageCategory.CREDIT_CARD_REPAYMENT)
        assertThat(b1.transactionType).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        assertThat(b1.direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(b1.accountTypeHint).isEqualTo(AccountType.SAVINGS)

        // Leg 2: Credit Card payment receipt confirmation (even when it mentions "Total Due is now Rs. 0.00")
        val cardLeg = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCCC-T",
                body = "Thank you! Payment of Rs. 24,500.00 received towards your HDFC Bank Credit Card XX8899 on 04-Dec-26. Total Due is now Rs. 0.00.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c1 = cardLeg.candidates.first()
        assertThat(c1.messageCategory).isEqualTo(FinancialMessageCategory.CREDIT_CARD_REPAYMENT)
        assertThat(c1.transactionType).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT) // NEVER INCOME!
        assertThat(c1.direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(c1.accountTypeHint).isEqualTo(AccountType.CREDIT_CARD)
        assertThat(c1.maskedAccountSuffix).isEqualTo("8899")
        assertThat(c1.amountMinor).isEqualTo(2_450_000L)
    }

    // -------------------------------------------------------------------------
    // 11. LOAN DISBURSEMENT, LOAN REPAYMENT, REFUNDS & REVERSALS
    // -------------------------------------------------------------------------

    @Test
    fun `classifies legitimate loan disbursement, loan repayment, full refunds, and failed-txn auto-reversals accurately`() {
        // Legitimate settled loan disbursement (must NOT be rejected as loan ad!)
        val disbursement = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Dear Customer, Your Personal Loan of Rs. 2,00,000.00 has been disbursed and credited to your HDFC Bank A/c XX4821 on 01-Dec-26. Ref LN99887766.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val d1 = disbursement.candidates.first()
        assertThat(d1.messageCategory).isEqualTo(FinancialMessageCategory.LOAN_DISBURSEMENT)
        assertThat(d1.transactionType).isEqualTo(TransactionType.LOAN_DISBURSEMENT)
        assertThat(d1.direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(d1.amountMinor).isEqualTo(20_000_000L)
        assertThat(d1.maskedAccountSuffix).isEqualTo("4821")

        // Explicit loan principal prepayment
        val prepayment = engine.parse(
            RawSmsInput(
                senderAddress = "AD-ICICIB-T",
                body = "Rs. 50,000.00 debited from ICICI Bank A/c XX5678 towards Home Loan prepayment on 02-Dec-26. Ref LN55443322.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val p1 = prepayment.candidates.first()
        assertThat(p1.messageCategory).isEqualTo(FinancialMessageCategory.LOAN_REPAYMENT_EMI)
        assertThat(p1.transactionType).isEqualTo(TransactionType.LOAN_REPAYMENT)
        assertThat(p1.direction).isEqualTo(TransactionDirection.DEBIT)

        // Settled auto-reversal referencing an earlier failed UPI txn (must NOT be rejected as FAILED_TXN!)
        val reversal = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 450.00 auto-reversed to HDFC Bank A/c XX1234 for failed UPI txn Ref 112233445566.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val r1 = reversal.candidates.first()
        assertThat(r1.messageCategory).isEqualTo(FinancialMessageCategory.REFUND_REVERSAL)
        assertThat(r1.transactionType).isEqualTo(TransactionType.REVERSAL)
        assertThat(r1.direction).isEqualTo(TransactionDirection.CREDIT)

        // Settled cashback credit (must NOT be rejected as promo!)
        val cashbackCredit = engine.parse(
            RawSmsInput(
                senderAddress = "JM-AMZPAY-T",
                body = "Cashback of Rs. 50.00 credited to your Amazon Pay balance on 01-Dec-26. Bal: Rs. 750.00.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val cb1 = cashbackCredit.candidates.first()
        assertThat(cb1.messageCategory).isEqualTo(FinancialMessageCategory.REFUND_REVERSAL)
        assertThat(cb1.transactionType).isEqualTo(TransactionType.REFUND)
        assertThat(cb1.direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(cb1.amountMinor).isEqualTo(5_000L)
    }

    // -------------------------------------------------------------------------
    // 12. UPI NARRATION / REMARKS EXTRACTION & MISSING-INFO EDGE CASES
    // -------------------------------------------------------------------------

    @Test
    fun `extracts UPI remarks and handles missing account mask or merchant gracefully`() {
        // Explicit "Remarks:" clause
        val withRemarks = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 1,500.00 debited from HDFC Bank A/c XX4821 to VPA rahul.k@okicici (RAHUL KUMAR) on 01-Dec-26. Remarks: Dinner split at Indiranagar. Ref 433512349999.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val w1 = withRemarks.candidates.first()
        assertThat(w1.upiNarration).isEqualTo("Dinner split at Indiranagar")
        assertThat(w1.upiVpa).isEqualTo("rahul.k@okicici")
        assertThat(w1.rawMerchantText).isEqualTo("RAHUL KUMAR")

        // Quoted note from UPI push notification
        val quotedNote = engine.parse(
            RawSmsInput(
                senderAddress = "GPAY",
                body = """Paid ₹800 to Priya - "Electricity bill share"""",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val q1 = quotedNote.candidates.first()
        assertThat(q1.upiNarration).isEqualTo("Electricity bill share")
        assertThat(q1.rawMerchantText).isEqualTo("Priya")
        assertThat(q1.maskedAccountSuffix).isNull() // Missing mask handled cleanly

        // NPCI slash trailing remark
        val npciSlash = engine.parse(
            RawSmsInput(
                senderAddress = "AD-ICICIB-T",
                body = "ICICI Bank Acct XX5678 debited for Rs. 2,500.00 on 02-Dec-26; Info: UPI/DR/987654321012/LANDLORD/HDFC/November Rent. Avl Bal INR 85,000.00",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val n1 = npciSlash.candidates.first()
        assertThat(n1.rawMerchantText).isEqualTo("LANDLORD")
        assertThat(n1.upiNarration).isEqualTo("November Rent")

        // Missing amount / empty body edge cases
        assertThat(engine.parse(RawSmsInput("VM-HDFCBK-T", "", now)))
            .isInstanceOf(SmsParseOutcome.RejectedNonTransaction::class.java)
        assertThat(engine.parse(RawSmsInput("VM-HDFCBK-T", "Your HDFC Bank A/c XX4821 was debited today.", now)))
            .isInstanceOf(SmsParseOutcome.RejectedNonTransaction::class.java)
    }

    // -------------------------------------------------------------------------
    // 13. SHARED PIPELINE PARITY: LIVE NOTIFICATION CAPTURE == HISTORICAL SMS IMPORT
    // -------------------------------------------------------------------------

    @Test
    fun `live notification normalizer and historical SMS parsing engine make identical accept-reject decisions`() {
        val parityCases = listOf(
            // Accepted cases
            Triple("VM-HDFCBK-T", "Rs. 450.00 debited from HDFC Bank A/c XX4821 at SWIGGY on 01-Dec-26. Ref 633512345678", true),
            Triple("VM-SBIINB-S", "Dear Customer, Available Balance in your SBI A/c XX4321 as of 01-12-2026 is INR 84,320.50.", true),
            // Rejected cases (OTP, loan ad, RBI pre-debit, failed, promo, non-financial amount)
            Triple("VM-HDFCBK-T", "482910 is your OTP for Rs. 15,000.00 at FLIPKART. Do not share.", false),
            Triple("AD-HDFCBK-P", "Pre-approved Personal Loan of Rs. 5,00,000 credited in 2 mins! EMI of Rs. 9,999/mo.", false),
            Triple("VM-HDFCBK-S", "Your HDFC Bank A/c XX4821 will be auto-debited for Rs. 649.00 on 03-Dec-26 towards Netflix e-Mandate.", false),
            Triple("VM-AXISBK-T", "Transaction of Rs. 2,400.00 on Axis Card XX6655 was declined due to insufficient balance.", false),
            Triple("AMZNIN", "Your order worth Rs. 1,999.00 has been shipped.", false),
        )

        for ((sender, body, expectedAccepted) in parityCases) {
            val notifDecision = NotificationAlertNormalizer.evaluate(
                event = IncomingNotificationEvent(
                    packageName = "com.google.android.apps.messaging",
                    postTimeEpochMs = now,
                    title = sender,
                    text = body,
                ),
                selfPackageName = selfPkg,
            )
            val smsOutcome = engine.parse(
                RawSmsInput(
                    senderAddress = sender,
                    body = body,
                    receivedAtEpochMs = now,
                    sourceChannel = SmsSourceChannel.SMS_INBOX,
                ),
            )

            val notifAccepted = notifDecision is NotificationFilterDecision.Accepted
            val smsAccepted = smsOutcome !is SmsParseOutcome.RejectedNonTransaction

            assertThat(notifAccepted).isEqualTo(expectedAccepted)
            assertThat(smsAccepted).isEqualTo(expectedAccepted)
            if (notifDecision is NotificationFilterDecision.Accepted) {
                assertThat(notifDecision.rawInput.sourceChannel).isEqualTo(SmsSourceChannel.NOTIFICATION_SMS)
            }
        }

        // Verify distinct source channels for UPI and Bank push notifications
        val gpayDecision = NotificationAlertNormalizer.evaluate(
            event = IncomingNotificationEvent(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postTimeEpochMs = now,
                title = "Google Pay",
                text = "Paid ₹450 to Swiggy",
            ),
            selfPackageName = selfPkg,
        ) as NotificationFilterDecision.Accepted
        assertThat(gpayDecision.rawInput.sourceChannel).isEqualTo(SmsSourceChannel.NOTIFICATION_UPI)

        val hdfcPush = NotificationAlertNormalizer.evaluate(
            event = IncomingNotificationEvent(
                packageName = "com.snapwork.hdfc",
                postTimeEpochMs = now,
                title = "HDFC Bank",
                bigText = "Rs. 1,200.00 debited from A/c XX4821 at Amazon on 01-Dec-26.",
            ),
            selfPackageName = selfPkg,
        ) as NotificationFilterDecision.Accepted
        assertThat(hdfcPush.rawInput.sourceChannel).isEqualTo(SmsSourceChannel.NOTIFICATION_BANK)
    }

    @Test
    fun `parses generic food meal and prepaid card loads as EMPLOYER_BENEFIT and spends as EXPENSE`() {
        val hdfcPrepaidLoad = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-T",
                body = "Rs. 2,200.00 loaded to your HDFC Bank Prepaid Card ending 9012 on 01-Dec-26. Avl bal Rs. 3,450.00",
                receivedAtEpochMs = now,
                sourceChannel = SmsSourceChannel.NOTIFICATION_SMS,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val loadCandidate = hdfcPrepaidLoad.candidates.single()
        assertThat(loadCandidate.accountTypeHint).isEqualTo(AccountType.MEAL_BENEFIT)
        assertThat(loadCandidate.transactionType).isEqualTo(TransactionType.EMPLOYER_BENEFIT)
        assertThat(loadCandidate.direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(loadCandidate.maskedAccountSuffix).isEqualTo("9012")
        assertThat(loadCandidate.availableBalanceMinor).isEqualTo(345_000L)

        val iciciMealSpend = engine.parse(
            RawSmsInput(
                senderAddress = "VM-ICICIB-T",
                body = "Rs. 320.00 spent on your ICICI Bank Meal Card XX4411 at Zomato on 02-Dec-26. Avl bal Rs. 1,880.00",
                receivedAtEpochMs = now,
                sourceChannel = SmsSourceChannel.NOTIFICATION_SMS,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val spendCandidate = iciciMealSpend.candidates.single()
        assertThat(spendCandidate.accountTypeHint).isEqualTo(AccountType.MEAL_BENEFIT)
        assertThat(spendCandidate.transactionType).isEqualTo(TransactionType.EXPENSE)
        assertThat(spendCandidate.direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(spendCandidate.maskedAccountSuffix).isEqualTo("4411")

        val zetaLoad = engine.parse(
            RawSmsInput(
                senderAddress = "AX-ZETAPY-T",
                body = "INR 3,000.00 credited to your Zeta Meal Wallet XX7788 on 01-Dec-26.",
                receivedAtEpochMs = now,
                sourceChannel = SmsSourceChannel.NOTIFICATION_SMS,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(zetaLoad.candidates.single().accountTypeHint).isEqualTo(AccountType.MEAL_BENEFIT)
        assertThat(zetaLoad.candidates.single().transactionType).isEqualTo(TransactionType.EMPLOYER_BENEFIT)
    }
}
