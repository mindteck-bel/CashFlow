package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmsParsingEngineTest {

    private val engine = SmsParsingEngine()
    private val now = 1_764_556_800_000L // 2025-12-01 / test timestamp

    @Test
    fun `parses HDFC, ICICI, SBI, Axis, Kotak, IDFC and UPI transaction formats accurately`() {
        // 1. HDFC UPI Debit
        val hdfcUpi = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK-S",
                body = "Sent Rs.350.50 From HDFC Bank A/C *1234 To SWIGGY On 01/12/26 Ref 433512345678 Avl Bal Rs.45,120.75",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(hdfcUpi.senderInfo.bankName).isEqualTo("HDFC Bank")
        assertThat(hdfcUpi.candidates).hasSize(1)
        val c1 = hdfcUpi.candidates.first()
        assertThat(c1.amountMinor).isEqualTo(35_050L)
        assertThat(c1.currency).isEqualTo(CurrencyCode.INR)
        assertThat(c1.direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(c1.transactionType).isEqualTo(TransactionType.EXPENSE)
        assertThat(c1.maskedAccountSuffix).isEqualTo("1234")
        assertThat(c1.rawMerchantText).isEqualTo("SWIGGY")
        assertThat(c1.referenceNumber).isEqualTo("433512345678")
        assertThat(c1.availableBalanceMinor).isEqualTo(4_512_075L)
        assertThat(c1.localDate).isEqualTo("2026-12-01")

        // 2. ICICI Bank UPI/P2M Debit with Indian lakh balance
        val icici = engine.parse(
            RawSmsInput(
                senderAddress = "AD-ICICIB",
                body = "ICICI Bank Acct XX5678 debited for Rs 1,249.00 on 02-Dec-26; Info: UPI/P2M/987654321012/ZOMATO. Avl Bal INR 1,25,450.25",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c2 = icici.candidates.first()
        assertThat(c2.bankName).isEqualTo("ICICI Bank")
        assertThat(c2.amountMinor).isEqualTo(124_900L)
        assertThat(c2.maskedAccountSuffix).isEqualTo("5678")
        assertThat(c2.rawMerchantText).isEqualTo("ZOMATO")
        assertThat(c2.referenceNumber).isEqualTo("987654321012")
        assertThat(c2.availableBalanceMinor).isEqualTo(12_545_025L)
        assertThat(c2.localDate).isEqualTo("2026-12-02")

        // 3. SBI Salary Credit
        val sbiSalary = engine.parse(
            RawSmsInput(
                senderAddress = "JX-SBIINB-T",
                body = "Dear Customer, Your A/c XXXXXX4321 is credited with INR 1,45,000.00 on 01Dec26 towards Monthly Salary from ACME TECH PVT LTD. UTR: SBIN002633501234. Clear Bal INR 2,10,000.00",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c3 = sbiSalary.candidates.first()
        assertThat(c3.bankName).isEqualTo("State Bank of India")
        assertThat(c3.amountMinor).isEqualTo(14_500_000L)
        assertThat(c3.direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(c3.transactionType).isEqualTo(TransactionType.INCOME)
        assertThat(c3.signalFlags).contains(SmsSignalFlag.SALARY_HINT)
        assertThat(c3.maskedAccountSuffix).isEqualTo("4321")
        assertThat(c3.referenceNumber).isEqualTo("SBIN002633501234")

        // 4. Axis Credit Card Spend in USD
        val axisCard = engine.parse(
            RawSmsInput(
                senderAddress = "CP-AXISBK",
                body = "USD 19.99 spent on Axis Bank Credit Card ending 8899 at OPENAI CHATGPT on 2026-12-01. Avl Lmt USD 4,500.00",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c4 = axisCard.candidates.first()
        assertThat(c4.amountMinor).isEqualTo(1_999L)
        assertThat(c4.currency).isEqualTo(CurrencyCode.USD)
        assertThat(c4.accountTypeHint).isEqualTo(AccountType.CREDIT_CARD)
        assertThat(c4.maskedAccountSuffix).isEqualTo("8899")
        assertThat(c4.rawMerchantText).isEqualTo("OPENAI CHATGPT")

        // 5. Kotak UPI with VPA
        val kotak = engine.parse(
            RawSmsInput(
                senderAddress = "AX-KOTAKB",
                body = "Debited Rs.649.00 from Kotak Bank A/c XX2211 to VPA netflix@icici (NETFLIX) via UPI Ref 556677889900 on Dec 01, 2026.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        val c5 = kotak.candidates.first()
        assertThat(c5.bankName).isEqualTo("Kotak Mahindra Bank")
        assertThat(c5.upiVpa).isEqualTo("netflix@icici")
        assertThat(c5.rawMerchantText).isEqualTo("NETFLIX")
        assertThat(c5.signalFlags).contains(SmsSignalFlag.SUBSCRIPTION_HINT)
        assertThat(c5.localDate).isEqualTo("2026-12-01")
    }

    @Test
    fun `parses refunds, reversals, EMIs, credit card settlements, wallets, EUR and generic fallbacks`() {
        // Refund
        val refund = engine.parse(
            RawSmsInput(
                senderAddress = "VM-ICICIB",
                body = "Rs.1,299.00 refunded to ICICI Bank Credit Card XX7788 from AMAZON INDIA on 03-12-2026. Ref REF99887766",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(refund.candidates.first().transactionType).isEqualTo(TransactionType.REFUND)
        assertThat(refund.candidates.first().direction).isEqualTo(TransactionDirection.CREDIT)

        // Reversal
        val reversal = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Rs.450.00 auto-reversed to HDFC Bank A/c XX1234 for failed UPI txn Ref 112233445566",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(reversal.candidates.first().transactionType).isEqualTo(TransactionType.REVERSAL)
        assertThat(reversal.candidates.first().direction).isEqualTo(TransactionDirection.CREDIT)

        // EMI / NACH
        val emi = engine.parse(
            RawSmsInput(
                senderAddress = "AD-IDFCFB",
                body = "INR 18,500.00 debited from IDFC FIRST Bank A/c XX3344 towards Loan EMI NACH debit on 05-12-2026.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(emi.candidates.first().transactionType).isEqualTo(TransactionType.EMI)
        assertThat(emi.candidates.first().amountMinor).isEqualTo(1_850_000L)

        // Credit Card Bill Payment via CRED
        val ccBill = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Rs.24,500.00 debited from HDFC Bank A/c XX1234 towards Credit Card Bill Payment via CRED on 04-Dec-26. Ref 778899001122",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(ccBill.candidates.first().transactionType).isEqualTo(TransactionType.CREDIT_CARD_PAYMENT)
        assertThat(ccBill.candidates.first().accountTypeHint).isEqualTo(AccountType.SAVINGS)

        // Amazon Pay Wallet
        val wallet = engine.parse(
            RawSmsInput(
                senderAddress = "JM-AMZPAY",
                body = "Rs.299 paid from Amazon Pay balance at UBER INDIA on 01-12-2026. Bal: Rs.701.00",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(wallet.candidates.first().accountTypeHint).isEqualTo(AccountType.WALLET)
        assertThat(wallet.candidates.first().amountMinor).isEqualTo(29_900L)

        // Generic unfamiliar bank in EUR
        val generic = engine.parse(
            RawSmsInput(
                senderAddress = "XY-NEWBNK",
                body = "EUR 42.50 debited from A/c XX9090 at BOOKSHOP on 01/12/2026",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions
        assertThat(generic.candidates.first().isGenericFallback).isTrue()
        assertThat(generic.candidates.first().currency).isEqualTo(CurrencyCode.EUR)
        assertThat(generic.candidates.first().amountMinor).isEqualTo(4_250L)
    }

    @Test
    fun `strictly rejects OTPs, promos, failed transactions, and routes balance-only alerts cleanly`() {
        // OTP mentioning transaction amount — MUST BE REJECTED
        val otp = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "482910 is your OTP for transaction of Rs. 15,000.00 on HDFC Bank Card XX1234 at FLIPKART. Do not share with anyone.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.RejectedNonTransaction
        assertThat(otp.classificationOutcome).isEqualTo(SmsClassificationOutcome.OTP_IGNORED)
        assertThat(SmsPreFilter.isLikelyFinancialCandidate("VM-HDFCBK", "482910 is your OTP for Rs. 15,000")).isFalse()

        // Loan advertisement offer — MUST BE REJECTED as LOAN_AD_IGNORED
        val loanAd = engine.parse(
            RawSmsInput(
                senderAddress = "AD-ICICIB-P",
                body = "Congratulations! You are eligible for a pre-approved Personal Loan offer up to Rs. 10,00,000. Apply now! T&C apply.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.RejectedNonTransaction
        assertThat(loanAd.classificationOutcome).isEqualTo(SmsClassificationOutcome.LOAN_AD_IGNORED)

        // General promotional offer — MUST BE REJECTED as PROMO_IGNORED
        val promo = engine.parse(
            RawSmsInput(
                senderAddress = "AD-HDFCBK-P",
                body = "Exclusive festive offer! Get flat 10% cashback up to Rs. 1,500 on dining this weekend. T&C apply.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.RejectedNonTransaction
        assertThat(promo.classificationOutcome).isEqualTo(SmsClassificationOutcome.PROMO_IGNORED)

        // Failed / Declined transaction — MUST BE REJECTED as FAILED_TXN
        val failed = engine.parse(
            RawSmsInput(
                senderAddress = "VM-AXISBK",
                body = "Your transaction of Rs. 2,400.00 on Axis Bank Card XX6655 at SWIGGY was declined due to insufficient balance.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.RejectedNonTransaction
        assertThat(failed.classificationOutcome).isEqualTo(SmsClassificationOutcome.FAILED_TXN)

        // Balance-only alert — updates balance snapshot without creating a fake transaction
        val balanceOnly = engine.parse(
            RawSmsInput(
                senderAddress = "VM-SBIINB",
                body = "Dear Customer, Available Balance in your SBI A/c XX4321 as of 01-12-2026 is INR 84,320.50.",
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.BalanceAlertOnly
        assertThat(balanceOnly.reportedBalanceMinor).isEqualTo(8_432_050L)
        assertThat(balanceOnly.maskedAccountSuffix).isEqualTo("4321")
        assertThat(balanceOnly.senderInfo.bankName).isEqualTo("State Bank of India")
    }

    @Test
    fun `splits multi-transaction alerts and builds bounded redacted snippets`() {
        val multiSms = engine.parse(
            RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = """
                    1) Rs.250.00 debited from A/c XX1234 at SWIGGY Ref 111122223333
                    2) Rs.1,500.00 credited to A/c XX1234 from RAHUL Ref 444455556666
                """.trimIndent(),
                receivedAtEpochMs = now,
            ),
        ) as SmsParseOutcome.ParsedTransactions

        assertThat(multiSms.candidates).hasSize(2)
        assertThat(multiSms.candidates[0].amountMinor).isEqualTo(25_000L)
        assertThat(multiSms.candidates[0].direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(multiSms.candidates[0].rawMerchantText).isEqualTo("SWIGGY")
        assertThat(multiSms.candidates[1].amountMinor).isEqualTo(150_000L)
        assertThat(multiSms.candidates[1].direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(multiSms.candidates[1].rawMerchantText).isEqualTo("RAHUL")

        // Redacted snippet stays <= 160 chars and masks long digit strings
        val snippet = SmsAmountAndDateExtractor.buildRedactedSnippet(
            "A/c 123456789012 debited Rs 500.00 OTP: 987654 " + "extra detail ".repeat(20),
        )
        assertThat(snippet.length).isAtMost(160)
        assertThat(snippet).doesNotContain("123456789012")
        assertThat(snippet).doesNotContain("987654")
    }
}
