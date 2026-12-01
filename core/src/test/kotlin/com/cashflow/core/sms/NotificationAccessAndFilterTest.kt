package com.cashflow.core.sms

import com.cashflow.core.intelligence.DeduplicationEngine
import com.cashflow.core.intelligence.DeduplicationVerdict
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NotificationAccessAndFilterTest {

    private val selfPackage = "com.cashflow.app"
    private val now = 1_764_556_800_000L
    private val parser = SmsParsingEngine()

    // --- NotificationAccessStateReducer ---

    @Test
    fun `reducer starts enabled when listener access is already active`() {
        val state = NotificationAccessStateReducer.initial(isEnabled = true)
        assertThat(state.isEnabled).isTrue()
        assertThat(state.guidanceState).isEqualTo(NotificationAccessGuidanceState.ENABLED)
        assertThat(state.showRestrictedSettingsCard).isFalse()
    }

    @Test
    fun `reducer shows Android 13+ Restricted Settings guidance after returning from Notification Access still disabled`() {
        val initial = NotificationAccessStateReducer.initial(isEnabled = false)
        assertThat(initial.showRestrictedSettingsCard).isFalse()

        val opened = NotificationAccessStateReducer.onOpenedNotificationSettings(initial)
        val resumed = NotificationAccessStateReducer.onLifecycleResume(
            state = opened,
            isEnabled = false,
            sdkInt = 34,
        )
        assertThat(resumed.guidanceState)
            .isEqualTo(NotificationAccessGuidanceState.RETURNED_STILL_DISABLED_RESTRICTED_SETTINGS)
        assertThat(resumed.showRestrictedSettingsCard).isTrue()
        assertThat(resumed.returnedFromAppInfoStillDisabled).isFalse()
    }

    @Test
    fun `reducer transitions cleanly through App Info return and clears guidance once enabled`() {
        val afterNotifSettings = NotificationAccessStateReducer.onLifecycleResume(
            state = NotificationAccessStateReducer.onOpenedNotificationSettings(
                NotificationAccessStateReducer.initial(false),
            ),
            isEnabled = false,
            sdkInt = 35,
        )
        val afterAppInfoOpen = NotificationAccessStateReducer.onOpenedAppInfoSettings(afterNotifSettings)
        val returnedFromAppInfo = NotificationAccessStateReducer.onLifecycleResume(
            state = afterAppInfoOpen,
            isEnabled = false,
            sdkInt = 35,
        )
        assertThat(returnedFromAppInfo.guidanceState)
            .isEqualTo(NotificationAccessGuidanceState.RETURNED_FROM_APP_INFO_READY_TO_ENABLE)
        assertThat(returnedFromAppInfo.returnedFromAppInfoStillDisabled).isTrue()
        assertThat(returnedFromAppInfo.showRestrictedSettingsCard).isTrue()

        val enabled = NotificationAccessStateReducer.onLifecycleResume(
            state = returnedFromAppInfo,
            isEnabled = true,
            sdkInt = 35,
        )
        assertThat(enabled.guidanceState).isEqualTo(NotificationAccessGuidanceState.ENABLED)
        assertThat(enabled.showRestrictedSettingsCard).isFalse()
    }

    @Test
    fun `reducer does not show Restricted Settings guidance on pre-Android 13 devices`() {
        val opened = NotificationAccessStateReducer.onOpenedNotificationSettings(
            NotificationAccessStateReducer.initial(false),
        )
        val resumed = NotificationAccessStateReducer.onLifecycleResume(
            state = opened,
            isEnabled = false,
            sdkInt = 32,
        )
        assertThat(resumed.guidanceState)
            .isEqualTo(NotificationAccessGuidanceState.RETURNED_STILL_DISABLED_STANDARD)
        assertThat(resumed.showRestrictedSettingsCard).isFalse()
    }

    // --- NotificationAlertNormalizer Privacy Guardrails ---

    @Test
    fun `ignores self notifications, ongoing alerts, foreground services, and group summaries`() {
        val selfDecision = NotificationAlertNormalizer.evaluate(
            event = IncomingNotificationEvent(
                packageName = selfPackage,
                postTimeEpochMs = now,
                title = "CashFlow",
                text = "Paid ₹450 to Swiggy",
            ),
            selfPackageName = selfPackage,
        )
        assertThat(selfDecision).isEqualTo(NotificationFilterDecision.Ignored("SELF_OR_EMPTY_PACKAGE"))

        val ongoingDecision = NotificationAlertNormalizer.evaluate(
            event = IncomingNotificationEvent(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postTimeEpochMs = now,
                title = "Google Pay",
                text = "Paid ₹450 to Swiggy",
                isOngoing = true,
            ),
            selfPackageName = selfPackage,
        )
        assertThat(ongoingDecision).isEqualTo(NotificationFilterDecision.Ignored("ONGOING_OR_GROUP_SUMMARY"))

        val fgDecision = NotificationAlertNormalizer.evaluate(
            event = IncomingNotificationEvent(
                packageName = "com.google.android.apps.messaging",
                postTimeEpochMs = now,
                title = "HDFCBK",
                text = "Rs. 450 debited from A/c XX4821",
                isForegroundService = true,
            ),
            selfPackageName = selfPackage,
        )
        assertThat(fgDecision).isEqualTo(NotificationFilterDecision.Ignored("ONGOING_OR_GROUP_SUMMARY"))

        val summaryDecision = NotificationAlertNormalizer.evaluate(
            event = IncomingNotificationEvent(
                packageName = "com.google.android.apps.messaging",
                postTimeEpochMs = now,
                title = "3 new messages",
                text = "Rs. 450 debited from A/c XX4821",
                isGroupSummary = true,
            ),
            selfPackageName = selfPackage,
        )
        assertThat(summaryDecision).isEqualTo(NotificationFilterDecision.Ignored("ONGOING_OR_GROUP_SUMMARY"))
    }

    @Test
    fun `never inspects personal chat or social apps even if message looks financial`() {
        val chatPackages = listOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms",
            "com.instagram.android",
            "com.snapchat.android",
            "com.facebook.orca",
            "com.discord",
        )
        for (pkg in chatPackages) {
            val decision = NotificationAlertNormalizer.evaluate(
                event = IncomingNotificationEvent(
                    packageName = pkg,
                    postTimeEpochMs = now,
                    title = "Friend",
                    text = "Paid ₹450 to Swiggy via UPI Ref 123456789012",
                ),
                selfPackageName = selfPackage,
            )
            assertThat(decision).isEqualTo(NotificationFilterDecision.Ignored("PACKAGE_NOT_IN_ALLOWLIST"))
        }
    }

    @Test
    fun `respects user local source category and package toggles`() {
        val gpayEvent = IncomingNotificationEvent(
            packageName = "com.google.android.apps.nbu.paisa.user",
            postTimeEpochMs = now,
            title = "Google Pay",
            text = "Paid ₹450 to Swiggy",
        )

        val categoryDisabled = NotificationCapturePreferences(
            enabledCategories = setOf(NotificationSourceCategory.SMS_APPS),
        )
        assertThat(
            NotificationAlertNormalizer.evaluate(gpayEvent, selfPackage, categoryDisabled),
        ).isEqualTo(NotificationFilterDecision.Ignored("SOURCE_DISABLED_BY_USER"))

        val packageDisabled = NotificationCapturePreferences(
            disabledPackages = setOf("com.google.android.apps.nbu.paisa.user"),
        )
        assertThat(
            NotificationAlertNormalizer.evaluate(gpayEvent, selfPackage, packageDisabled),
        ).isEqualTo(NotificationFilterDecision.Ignored("SOURCE_DISABLED_BY_USER"))
    }

    @Test
    fun `discards OTPs, promos, scratch cards, and payment requests immediately in memory`() {
        val nonFinancialCases = listOf(
            "com.google.android.apps.messaging" to ("VM-HDFCBK" to "849201 is your OTP for Rs. 5,000 at Amazon. Do not share."),
            "com.google.android.apps.nbu.paisa.user" to ("Google Pay" to "You won a scratch card! Refer a friend and earn ₹201 cashback."),
            "com.phonepe.app" to ("PhonePe" to "Rohan has requested ₹500 from you. Tap to pay before expiry."),
            "net.one97.paytm" to ("Paytm" to "Pre-approved personal loan offer up to Rs. 5,00,000. Apply now!"),
            "com.google.android.apps.messaging" to ("Mom" to "Please buy vegetables on the way home"),
        )
        for ((pkg, titleAndText) in nonFinancialCases) {
            val decision = NotificationAlertNormalizer.evaluate(
                event = IncomingNotificationEvent(
                    packageName = pkg,
                    postTimeEpochMs = now,
                    title = titleAndText.first,
                    text = titleAndText.second,
                ),
                selfPackageName = selfPackage,
            )
            assertThat(decision).isInstanceOf(NotificationFilterDecision.Ignored::class.java)
        }
    }

    // --- Direct UPI, Bank Push & SMS App Notification Parsing ---

    @Test
    fun `parses GPay, PhonePe, Paytm, bank push, and SMS app notifications accurately`() {
        // 1. GPay push
        val gpay = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postTimeEpochMs = now,
                title = "Google Pay",
                text = "Paid ₹450 to Swiggy",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val gpayParsed = parser.parse(gpay.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(gpayParsed.candidates).hasSize(1)
        assertThat(gpayParsed.candidates.first().amountMinor).isEqualTo(45_000L)
        assertThat(gpayParsed.candidates.first().direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(gpayParsed.candidates.first().rawMerchantText).isEqualTo("Swiggy")

        // 2. PhonePe push
        val phonePe = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.phonepe.app",
                postTimeEpochMs = now,
                title = "Payment Successful",
                bigText = "Payment of ₹1,200 to Zomato successful",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val phonePeParsed = parser.parse(phonePe.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(phonePeParsed.candidates).hasSize(1)
        assertThat(phonePeParsed.candidates.first().amountMinor).isEqualTo(120_000L)
        assertThat(phonePeParsed.candidates.first().direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(phonePeParsed.candidates.first().rawMerchantText).isEqualTo("Zomato")

        // 3. Paytm push
        val paytm = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "net.one97.paytm",
                postTimeEpochMs = now,
                title = "Paytm",
                text = "Paid Rs. 250 at Uber",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val paytmParsed = parser.parse(paytm.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(paytmParsed.candidates).hasSize(1)
        assertThat(paytmParsed.candidates.first().amountMinor).isEqualTo(25_000L)
        assertThat(paytmParsed.candidates.first().rawMerchantText).isEqualTo("Uber")

        // 4. Title-prefixed merchant GPay push ("Swiggy" / "You paid ₹320.50")
        val gpayTitleMerchant = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postTimeEpochMs = now,
                title = "Swiggy",
                text = "You paid ₹320.50",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val gpayTitleParsed = parser.parse(gpayTitleMerchant.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(gpayTitleParsed.candidates).hasSize(1)
        assertThat(gpayTitleParsed.candidates.first().amountMinor).isEqualTo(32_050L)
        assertThat(gpayTitleParsed.candidates.first().rawMerchantText).isEqualTo("Swiggy")

        // 5. Direct Bank App push (HDFC Bank)
        val hdfcPush = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.snapwork.hdfc",
                postTimeEpochMs = now,
                title = "HDFC Bank",
                bigText = "Rs. 1,499.00 debited from A/c XX4821 at Amazon on 01-Dec-26. Ref 633512345678",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val hdfcParsed = parser.parse(hdfcPush.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(hdfcParsed.candidates).hasSize(1)
        assertThat(hdfcParsed.candidates.first().amountMinor).isEqualTo(149_900L)
        assertThat(hdfcParsed.candidates.first().referenceNumber).isEqualTo("633512345678")
        assertThat(hdfcParsed.candidates.first().rawMerchantText).isEqualTo("Amazon")

        // 6. Standard SMS app (Google Messages) forwarding bank SMS
        val smsApp = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.google.android.apps.messaging",
                postTimeEpochMs = now,
                title = "VM-HDFCBK",
                text = "Sent Rs.350.00 From HDFC...",
                bigText = "Sent Rs.350.00 From HDFC Bank A/C *1234 To SWIGGY On 01/12/26 Ref 433512345678 Avl Bal Rs.45,120.00",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val smsParsed = parser.parse(smsApp.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(smsParsed.candidates).hasSize(1)
        assertThat(smsParsed.candidates.first().amountMinor).isEqualTo(35_000L)
        assertThat(smsParsed.candidates.first().referenceNumber).isEqualTo("433512345678")
        assertThat(smsParsed.candidates.first().availableBalanceMinor).isEqualTo(4_512_000L)
    }

    // --- Cross-Channel SMS + UPI Deduplication ---

    @Test
    fun `deduplication merges cross-channel SMS and UPI app notifications for the same transaction while keeping distinct merchants separate`() {
        val smsTxn = FinancialTransaction(
            id = "txn_sms",
            accountId = "acc_hdfc",
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            amountMinor = 45_000L,
            currency = CurrencyCode.INR,
            occurredAtEpochMs = now,
            localDate = "2026-12-01",
            sourceType = TransactionSourceType.SMS_AUTO,
            referenceNumber = "633598765432",
            rawMerchantText = "SWIGGY",
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 95,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_sms_1",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        val gpaySameCandidate = ParsedTransactionCandidate(
            amountMinor = 45_000L,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now + 15_000L,
            localDate = "2026-12-01",
            bankName = "Google Pay",
            accountTypeHint = AccountType.UPI_LINKED,
            maskedAccountSuffix = null,
            rawMerchantText = "Swiggy",
            upiVpa = null,
            referenceNumber = null,
            availableBalanceMinor = null,
            description = "Paid ₹450 to Swiggy",
            parserRuleId = "GPAY_PUSH",
        )

        val verdictSame = DeduplicationEngine.evaluate(
            candidate = gpaySameCandidate,
            resolvedAccountId = "acc_gpay",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(smsTxn),
            nowEpochMs = now + 15_000L,
        )
        assertThat(verdictSame).isInstanceOf(DeduplicationVerdict.MergeCrossChannel::class.java)
        val merged = (verdictSame as DeduplicationVerdict.MergeCrossChannel).merged
        assertThat(merged.id).isEqualTo("txn_sms")
        assertThat(merged.referenceNumber).isEqualTo("633598765432")

        // Distinct merchant at same amount within 120s must NOT merge
        val gpayDifferentMerchant = gpaySameCandidate.copy(
            rawMerchantText = "Uber",
        )
        val verdictDifferent = DeduplicationEngine.evaluate(
            candidate = gpayDifferentMerchant,
            resolvedAccountId = "acc_gpay",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(smsTxn),
            nowEpochMs = now + 15_000L,
        )
        assertThat(verdictDifferent).isEqualTo(DeduplicationVerdict.Unique)

        // Different explicit reference number must NOT merge
        val differentRef = gpaySameCandidate.copy(
            referenceNumber = "633500000001",
        )
        val verdictDiffRef = DeduplicationEngine.evaluate(
            candidate = differentRef,
            resolvedAccountId = "acc_gpay",
            existingByReference = emptyList(),
            recentWindowTransactions = listOf(smsTxn),
            nowEpochMs = now + 15_000L,
        )
        assertThat(verdictDiffRef).isEqualTo(DeduplicationVerdict.Unique)
    }

    @Test
    fun `parses bare-amount SBI UPI credits, incoming P2P paid-you alerts, PhonePe summary notifications, and dynamic default SMS apps`() {
        // 1. SBI UPI SMS with bare amount ("credited by 10.0" without Rs./INR/₹)
        val sbiBare = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.google.android.apps.messaging",
                postTimeEpochMs = now,
                title = "VM-SBIUPI",
                bigText = "Dear UPI user A/C X1234 credited by 10.0 on date 01Dec26 trf to RAVI KUMAR Refno 433512345678",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val sbiParsed = parser.parse(sbiBare.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(sbiParsed.candidates).hasSize(1)
        assertThat(sbiParsed.candidates.first().amountMinor).isEqualTo(1_000L)
        assertThat(sbiParsed.candidates.first().direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(sbiParsed.candidates.first().rawMerchantText).isEqualTo("RAVI KUMAR")

        // 2. GPay incoming P2P ("Ravi Kumar" / "Paid you ₹10") -> CREDIT, not DEBIT
        val gpayIncoming = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postTimeEpochMs = now,
                title = "Ravi Kumar",
                text = "Paid you ₹10",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val gpayIncomingParsed = parser.parse(gpayIncoming.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(gpayIncomingParsed.candidates).hasSize(1)
        assertThat(gpayIncomingParsed.candidates.first().amountMinor).isEqualTo(1_000L)
        assertThat(gpayIncomingParsed.candidates.first().direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(gpayIncomingParsed.candidates.first().rawMerchantText).isEqualTo("Ravi Kumar")

        // 3. GPay incoming P2P ("Google Pay" / "Ananya sent you ₹250") -> CREDIT
        val gpaySentYou = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.google.android.apps.nbu.paisa.user",
                postTimeEpochMs = now,
                title = "Google Pay",
                text = "Ananya sent you ₹250",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val gpaySentYouParsed = parser.parse(gpaySentYou.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(gpaySentYouParsed.candidates).hasSize(1)
        assertThat(gpaySentYouParsed.candidates.first().amountMinor).isEqualTo(25_000L)
        assertThat(gpaySentYouParsed.candidates.first().direction).isEqualTo(TransactionDirection.CREDIT)
        assertThat(gpaySentYouParsed.candidates.first().rawMerchantText).isEqualTo("Ananya")

        // 4. PhonePe action-summary title ("Payment Successful" / "₹500 to Swiggy")
        val phonePeSummary = NotificationAlertNormalizer.evaluate(
            IncomingNotificationEvent(
                packageName = "com.phonepe.app",
                postTimeEpochMs = now,
                title = "Payment Successful",
                text = "₹500 to Swiggy",
            ),
            selfPackageName = selfPackage,
        ) as NotificationFilterDecision.Accepted
        val phonePeSummaryParsed = parser.parse(phonePeSummary.rawInput) as SmsParseOutcome.ParsedTransactions
        assertThat(phonePeSummaryParsed.candidates).hasSize(1)
        assertThat(phonePeSummaryParsed.candidates.first().amountMinor).isEqualTo(50_000L)
        assertThat(phonePeSummaryParsed.candidates.first().direction).isEqualTo(TransactionDirection.DEBIT)
        assertThat(phonePeSummaryParsed.candidates.first().rawMerchantText).isEqualTo("Swiggy")

        // 5. Dynamic device default SMS app not in hardcoded catalog is accepted when SMS_APPS is enabled
        val customSmsEvent = IncomingNotificationEvent(
            packageName = "com.custom.oem.sms",
            postTimeEpochMs = now,
            title = "AX-HDFCBK",
            text = "Rs. 200.00 credited to A/c XX4821 from RAVI on 01-Dec-26",
        )
        val acceptedDefaultSms = NotificationAlertNormalizer.evaluate(
            event = customSmsEvent,
            selfPackageName = selfPackage,
            defaultSmsPackageName = "com.custom.oem.sms",
        )
        assertThat(acceptedDefaultSms).isInstanceOf(NotificationFilterDecision.Accepted::class.java)

        val blockedWhenSmsCategoryOff = NotificationAlertNormalizer.evaluate(
            event = customSmsEvent,
            selfPackageName = selfPackage,
            preferences = NotificationCapturePreferences(
                enabledCategories = setOf(NotificationSourceCategory.UPI_AND_WALLETS),
            ),
            defaultSmsPackageName = "com.custom.oem.sms",
        )
        assertThat(blockedWhenSmsCategoryOff).isEqualTo(NotificationFilterDecision.Ignored("SOURCE_DISABLED_BY_USER"))
    }
}
