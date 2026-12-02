package com.cashflow.core.sms

import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.money.CurrencyCode

data class FinancialMessageClassification(
    val category: FinancialMessageCategory,
    val shouldCreateTransaction: Boolean,
    val shouldUpdateBalance: Boolean,
    val smsOutcome: SmsClassificationOutcome,
    val reason: String,
    val dltCategory: DltCategory = DltCategory.UNKNOWN,
    val balanceAlertMinor: Long? = null,
    val balanceAlertCurrency: CurrencyCode = CurrencyCode.INR,
    val isCreditLimitAlert: Boolean = false,
)

/**
 * Single centralized deterministic financial message classifier shared by BOTH:
 * - Live `NotificationListenerService` capture (`NotificationAlertNormalizer`)
 * - Historical `READ_SMS` inbox import (`HistoricalSmsInboxScanner` -> `SmsParsingEngine`)
 *
 * Strict rejection precedence guarantees zero false-positive transactions from OTPs,
 * failed/declined attempts, loan advertisements, promotional/marketing alerts, bill reminders,
 * credit card statements, RBI 24-hour e-Mandate pre-debit notices, mandate lifecycle/info alerts,
 * or non-financial messages that merely happen to contain a monetary amount.
 *
 * Zero network dependencies, zero cloud/LLM, 100% deterministic and safe for in-RAM execution.
 */
object FinancialMessageClassifier {

    // 1. OTP / Authentication / 3DS / HSP / Secret Code (HIGHEST PRIORITY — ALWAYS REJECT)
    private val OTP_AUTH_REGEX = Regex(
        """(?i)(?:\b(?:otp|one[- ]?time\s+(?:password|passcode|pin|code)|verification\s+code|security\s+code|auth(?:entication|orisation|orization)?\s+code|secret\s+code|approval\s+code|login\s+code|confirmation\s+code|dynamic\s+access\s+code|(?<!invalid\s)(?<!wrong\s)(?<!incorrect\s)(?:mpin|tpin|cvv)|passcode|3d[- ]?secure|3ds|hsp|safekey|verified\s+by\s+visa|mastercard\s+id\s+check)\b|\b(?:do\s+not\s+share|don['’]?t\s+share|never\s+(?:share|disclose)|keep\s+(?:it|this)\s+confidential)\b|\b(?:valid\s+(?:for|till|until)|expires?\s+in)\s+\d+\s*(?:min|mins|minute|minutes|sec|secs|second|seconds)\b|\buse\s+\d{4,8}\s+to\s+(?:verify|authori[sz]e|approve|confirm|complete|authenticate|login|log\s+in)\b|\b\d{4,8}\s+is\s+(?:your|the)\s+(?:otp|code|pin|secret|verification|passcode|hsp|3ds|one[- ]?time)\b|\benter\s+(?:this\s+)?(?:code|otp|pin)\b|\bapprove\s+(?:this|the)\s+(?:transaction|txn|payment)\s+(?:of|for)\b)""",
    )

    // Guard for legitimate settled reversals/refunds mentioning an earlier failed attempt
    private val SETTLED_REVERSAL_OR_REFUND_REGEX = Regex(
        """(?i)(?:\b(?:auto[- ]?reversed|has\s+been\s+reversed|was\s+reversed|is\s+reversed|reversed\s+(?:to|in|into|back)|refunded\s+(?:to|in|into|back)|has\s+been\s+refunded|refund\s+of\s+(?:rs\.?|inr|₹|\$|€)\s*[\d,.]+\s+(?:has\s+been\s+|is\s+)?(?:credited|processed|initiated\s+and\s+credited)|credited\s+back\s+to)\b)""",
    )

    // Future-tense reversal disclaimer inside failed payment alerts ("if debited, it will be reversed")
    private val FUTURE_REVERSAL_DISCLAIMER_REGEX = Regex(
        """(?i)\b(?:will\s+be\s+(?:auto[- ]?)?(?:reversed|refunded)|if\s+(?:any\s+amount\s+(?:was|is)\s+)?debited)\b""",
    )

    // 2. Failed / Declined / Unsuccessful / Bounced payment alerts
    private val FAILED_DECLINED_REGEX = Regex(
        """(?i)\b(?:has\s+failed|txn\s+failed|transaction\s+failed|payment\s+failed|transfer\s+failed|debit\s+failed|upi\s+(?:txn|transaction|payment)\s+failed|failed\s+(?:due\s+to|at|for|on)|is\s+declined|was\s+declined|has\s+been\s+declined|card\s+declined|declined\s+(?:due\s+to|at|for|on)|unsuccessful|could\s+not\s+be\s+(?:completed|processed|debited|paid)|unable\s+to\s+process|insufficient\s+(?:funds|balance)|exceeded\s+(?:daily|credit|transaction|spending)\s+limit|limit\s+exceeded|invalid\s+(?:pin|mpin|cvv|expiry)|blocked\s+for\s+security|bounced|dishonour(?:ed)?|dishonor(?:ed)?|transaction\s+cancelled|payment\s+cancelled|rejected\s+(?:due\s+to|by))\b""",
    )

    // 3. Loan Advertisements & Credit Line Solicitations (MUST run BEFORE settled verbs!)
    private val LOAN_AD_PHRASE_REGEX = Regex(
        """(?i)(?:\bpre[- ]?approved\s+(?:personal\s+|home\s+|car\s+|business\s+|instant\s+|top[- ]?up\s+|gold\s+|consumer\s+|two[- ]?wheeler\s+)?loan\b|\binstant\s+(?:personal\s+|cash\s+|business\s+|top[- ]?up\s+)?loan\b|\b(?:personal|home|car|business|gold|top[- ]?up|two[- ]?wheeler|education)\s+loan\s+(?:offer|up\s+to|upto|starting|at\s+\d|available|approved\s+for\s+you|waiting)\b|\b(?:get|avail|unlock|grab|claim)\s+(?:an?\s+)?(?:instant\s+|pre[- ]?approved\s+|personal\s+|business\s+|top[- ]?up\s+)?loan\b|\b(?:loan|cash|funds)\s+(?:up\s+to|upto)\s+(?:rs\.?|inr|₹)|\b(?:credited|disburs(?:ed|al))\s+(?:in|within)\s+\d+\s*(?:min|mins|minute|minutes|hr|hrs|hour|hours|sec|secs)\b|\binstant\s+disbursal\b|\bzero\s+paperwork\b|\bminimal\s+documentation\b|\bno\s+collateral\b|\blow(?:est)?\s+interest\s+rate\b|\bemi\s+(?:starting\s+(?:at|from)|as\s+low\s+as|of\s+(?:just\s+)?(?:rs\.?|inr|₹)\s*[\d,]+(?:\.\d{1,2})?\s*(?:/\s*mo(?:nth)?|per\s+month|p\.?m\.?))|\bconvert\s+(?:to|into)\s+(?:easy\s+)?emi\b|\bsmart\s*emi\b|\beasy\s+emi\s+option\b|\bsplit\s+into\s+emi\b|\bcredit\s+line\s+(?:up\s+to|upto|offer|approved|waiting|activate)\b|\bcheck\s+(?:your\s+)?(?:loan\s+)?eligibility\b)""",
    )

    private val LOAN_KEYWORD_REGEX = Regex(
        """(?i)\b(?:loan|emi|credit\s+line|borrow|disbursal|lending|bajaj\s+finserv|personal\s+finance)\b""",
    )

    // 4. Promotional / Marketing / Cashback-Offer / Credit-Limit-Offer Alerts
    private val PROMO_MARKETING_REGEX = Regex(
        """(?i)(?:\bpre[- ]?approved\b|\bapply\s+now\b|\bcashback\s+(?:up\s+to|upto|worth|of\s+up\s+to)\b|\bavail\s+(?:up\s+to|upto|now|instant|this|your)\b|\b(?:exclusive|special|festive|limited\s+(?:period|time))\s+offer\b|\bflat\s+\d+%\s+off\b|\bwin\s+(?:up\s+to|upto)\b|\breward\s+points?\s+(?:expir|redeem|worth|available)\b|\bredeem\s+(?:your\s+)?(?:reward\s+)?points?\b|\bupgrade\s+your\s+card\b|\b(?:increase|enhance|upgrade)\s+(?:your\s+)?credit\s+limit\b|\bcredit\s+limit\s+(?:increase|enhancement|upgrade)\s+offer\b|\b(?:click|tap)\s+here\b|\bt&c\s+apply\b|\bget\s+(?:up\s+to|upto)\s+\d+%|\bvoucher\s+worth\b|\bcongratulations!?\s+you\s+(?:have\s+won|are\s+eligible|unlocked)\b|\brefer\s+(?:and|&)\s+earn\b|\binvite\s+friends\b|\bearn\s+(?:up\s+to|upto|flat)\s+(?:rs\.?|inr|₹)|\bscratch\s+card\b|\bspin\s+and\s+win\b|\bactivate\s+now\b|\bunlock\s+your\s+offer\b|\bzero\s+joining\s+fee\b|\blifetime\s+free\s+credit\s+card\b|\bfree\s+lounge\s+access\b)""",
    )

    // 5. Bill Reminders, Credit Card Statements, Collect Requests, and RBI 24-hour e-Mandate Pre-Debit Notices
    private val PRE_DEBIT_NOTICE_REGEX = Regex(
        """(?i)(?:\b(?:will|shall|is\s+scheduled\s+to|scheduled\s+to|set\s+to|about\s+to|going\s+to)\s+(?:be\s+)?(?:auto[- ]?)?debit(?:ed)?\b|\bto\s+be\s+(?:auto[- ]?)?debit(?:ed)?\b|\bpre[- ]?debit\s+(?:notification|alert|notice|intimation)\b|\bupcoming\s+(?:auto[- ]?debit|emi|sip|mandate|bill|payment|charge|renewal)\b|\b(?:emi|sip|mandate|auto[- ]?pay|autopay|standing\s+instruction)\s+(?:of\s+(?:rs\.?|inr|₹)\s*[\d,.]+\s+)?(?:is\s+)?(?:due\s+on|scheduled\s+(?:on|for)|will\s+be\s+processed)\b|\b(?:please\s+(?:keep|maintain)|ensure)\s+sufficient\s+(?:balance|funds)\b|\bto\s+modify\s+or\s+cancel\s+(?:this\s+)?(?:e-?mandate|mandate|autopay|si)\b)""",
    )

    private val STATEMENT_REGEX = Regex(
        """(?i)(?:\bstatement(?:\s+for\s+[^.\n]{1,35})?\s+(?:is\s+|has\s+been\s+)?(?:generated|ready|sent|available)\b|\b(?:e-?)?statement\s+for\s+(?:your\s+)?(?:[^.\n]{0,30})?(?:credit\s+card|card|a/c|account)\b|\bmonthly\s+statement\b)""",
    )

    private val BILL_DUE_OR_COLLECT_REGEX = Regex(
        """(?i)(?:\bbill\s+(?:of\s+(?:rs\.?|inr|₹|\$|€)\s*[\d,.]+\s+)?(?:is\s+)?due(?:\s+on|\s+by|\s+for|\b)|\bpayment\s+(?:is\s+)?due(?:\s+on|\s+by|\b)|\btotal\s+(?:amount\s+)?due\b|\bmin(?:imum)?\s+(?:amount\s+)?due\b|\b(?:mad|tad)\s*[:=]?\s*(?:rs\.?|inr|₹)|\bdue\s+date\s*[:\-is]|\bpay\s+(?:now|before|by|on\s+or\s+before|to\s+avoid\s+late)\b|\b(?:payment|bill|friendly|gentle)\s+reminder\b|\boverdue\b|\bavoid\s+late\s+(?:fee|charges?)\b|\bhas\s+requested(?:\s+money|\s+payment|\s+(?:rs\.?|inr|₹|\$|€))?\b|\brequested\s+(?:you\s+)?(?:rs\.?|inr|₹|\$|€)|\bpayment\s+request\s+(?:of|for|from)\b|\bcollect\s+request\b|\bapprove\s+(?:the\s+)?(?:collect|payment)\s+request\b|\btap\s+to\s+pay\s+before\b)""",
    )

    // Guard so settled credit card payment confirmations ("Payment of Rs 24,500 received towards Card XX8899. Total due is now Rs 0")
    // are NOT misclassified as bill reminders
    private val SETTLED_PAYMENT_CONFIRMATION_REGEX = Regex(
        """(?i)(?:\bpayment\s+(?:of\s+(?:rs\.?|inr|₹|\$|€)\s*[\d,.]+\s+)?(?:is\s+|has\s+been\s+)?received\b|\bthank\s+you\s+for\s+(?:your\s+)?(?:credit\s+card\s+|card\s+)?payment\b|\bwe\s+have\s+received\s+(?:your\s+)?(?:payment|rs\.?|inr|₹))""",
    )

    // 6. Mandate Lifecycle, Spend Summary, KYC, Card Dispatch / Limit Revision / Info Notices
    private val MANDATE_OR_INFO_NOTICE_REGEX = Regex(
        """(?i)(?:\b(?:upi\s+|e-?)?(?:mandate|autopay|auto[- ]?pay|standing\s+instruction|nach)\s+(?:for\s+[^\n]{0,60}?\s+)?(?:has\s+been\s+|is\s+)?(?:created|registered|set\s*up|activated|modified|updated|paused|revoked|cancelled|canceled|deleted|expired)\b|\b(?:created|registered|activated|revoked|cancelled|canceled)\s+(?:a\s+|an\s+|your\s+)?(?:upi\s+|e-?)?(?:mandate|autopay|auto[- ]?pay|nach)\b|\b(?:monthly|weekly|daily|annual)\s+(?:spend|spending|expense|transaction)\s+(?:summary|digest|report|recap)\b|\byou\s+spent\s+(?:a\s+total\s+of\s+)?(?:rs\.?|inr|₹)[^\n]{1,45}?\s+(?:this|last|in)\s+(?:month|week|year|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\b|\b(?:kyc|re-?kyc)\s+(?:update|pending|completed|verified|expir)|\b(?:card|cheque\s+book)(?:\s+(?:ending(?:\s+(?:with|in))?\s+[xX*\d]{3,6}|[xX*\d]{4,6}))?\s+(?:has\s+been\s+|is\s+)?(?:dispatched|shipped|delivered|blocked|unblocked|activated|hotlisted)\b|\b(?:login|logged\s+in)\s+(?:detected|alert|to\s+your)\b|\bpin\s+(?:has\s+been\s+)?(?:changed|reset|generated|set)\b|\bcredit\s+limit\s+(?:has\s+been\s+)?(?:revised|updated|increased|enhanced|reduced)\s+to\b)""",
    )

    // 7. Strict Settled Transaction Verbs (NO bare "emi of" without settled execution verb!)
    private val SETTLED_TXN_VERB_REGEX = Regex(
        """(?i)\b(?:debited|credited|loaded|reloaded|topped\s+up|spent|paid|withdrawn|deducted|received|deposited|transferred|charged|purchased|sent|refunded|reversed|auto[- ]?debited|auto[- ]?paid|disbursed|money\s+received|payment\s+(?:successful|completed|complete)|transfer\s+(?:successful|completed)|upi/dr|upi/cr|(?:upi|imps|neft|rtgs)\s+(?:debit|credit)|(?:payment|debit|credit)\s+of\s+(?:rs\.?|inr|₹|\$|€)|payment\s+received|bill\s+payment\s+of)\b""",
    )

    private val BALANCE_ONLY_HEADER_REGEX = Regex(
        """(?i)\b(?:avl\.?\s*bal(?:ance)?|available\s+bal(?:ance)?|clear\s+bal(?:ance)?|closing\s+bal(?:ance)?|account\s+bal(?:ance)?|a/c\s+bal(?:ance)?|wallet\s+bal(?:ance)?|bal(?:ance)?\s+(?:as\s+of|in\s+your|on))\b""",
    )

    private val CREDIT_LIMIT_ONLY_HEADER_REGEX = Regex(
        """(?i)\b(?:avl\.?\s*(?:credit\s+)?(?:lmt|limit)|available\s+(?:credit\s+)?(?:lmt|limit)|credit\s+(?:lmt|limit)\s+(?:as\s+of|on|is|available))\b""",
    )

    // 8. Settled Financial Category Sub-Classifiers
    private val REFUND_OR_REVERSAL_CATEGORY_REGEX = Regex(
        """(?i)\b(?:refund(?:ed)?|revers(?:al|ed)|auto[- ]?revers(?:al|ed)|chargeback|cashback\s+(?:of\s+(?:rs\.?|inr|₹)\s*[\d,.]+\s+)?(?:has\s+been\s+|is\s+)?credited)\b""",
    )

    private val LOAN_DISBURSEMENT_REGEX = Regex(
        """(?i)(?:\bloan\s+(?:amount\s+)?(?:of\s+(?:rs\.?|inr|₹)\s*[\d,.]+\s+)?(?:has\s+been\s+|is\s+)?(?:disbursed|credited)\b|\b(?:personal|home|car|business|education|gold|top[- ]?up|two[- ]?wheeler|consumer)\s+loan\b[^.\n]{0,60}\b(?:disbursed|credited)\b|\bdisbursed\b[^.\n]{0,40}\b(?:loan|a/c|acct|account)\b|\bloan\s+disburs(?:al|ed|ement)\b)""",
    )

    private val LOAN_REPAYMENT_EMI_REGEX = Regex(
        """(?i)(?:\bloan\s+(?:emi|repayment|installment|instalment|prepayment|foreclosure)\b|\bemi\s+(?:of|for|towards|payment|debit|deducted|debited|paid|received|nach)\b|\b(?:home|car|personal|education|business|gold|two[- ]?wheeler|consumer)\s+loan\s+emi\b|\bnach\s+(?:debit|emi|loan)\b|\becs\s+debit\b|\bauto[- ]?debit\s+for\s+loan\b|\btowards\s+[^.\n]{0,30}\bemi\b)""",
    )

    private val CREDIT_CARD_REPAYMENT_REGEX = Regex(
        """(?i)(?:\bcredit\s+card\s+(?:bill\s+)?payment\b|\bcard\s+bill\s+payment\b|\bcc\s+bill(?:\s+payment)?\b|\btowards\s+[^.\n]{0,35}credit\s+card\b|\bpayment\s+(?:of\s+(?:rs\.?|inr|₹|\$|€)\s*[\d,.]+\s+)?(?:is\s+|has\s+been\s+)?received\s+(?:on|towards|for)\s+(?:your\s+)?(?:[^.\n]{0,30})?(?:credit\s+)?card\b|\bthank\s+you\s+for\s+(?:your\s+)?(?:credit\s+)?card\s+payment\b|\bcred\s+club\b)""",
    )

    private val MEAL_BENEFIT_INDICATOR_REGEX = Regex(
        """(?i)\b(?:meal\s+card|food\s+card|foodplus|food\s+plus|meal\s+wallet|meal\s+voucher|meal\s+pass|benefit\s+card|prepaid\s+(?:meal\s+|food\s+)?card|sodexo|pluxee|zeta|edenred|happay|qwikcilver|pine\s+perks)\b""",
    )

    private val CREDIT_CARD_INDICATOR_REGEX = Regex(
        """(?i)\b(?:credit\s+card|cc\s+xx|card\s+ending|amex|sbi\s+card|hdfc\s+bank\s+card|icici\s+bank\s+card|axis\s+bank\s+card|onecard)\b""",
    )

    private val DEBIT_CARD_INDICATOR_REGEX = Regex(
        """(?i)\b(?:debit\s+card|dc\s+xx)\b""",
    )

    private val OWN_ACCOUNT_TRANSFER_REGEX = Regex(
        """(?i)\b(?:self\s+transfer|own\s+a/c|own\s+account|linked\s+a/c|linked\s+account|to\s+self|between\s+own\s+accounts)\b""",
    )

    private val FINANCIAL_KEYWORD_HINT_REGEX = Regex(
        """(?i)(?:rs\.?|inr|₹|usd|\$|eur|€|upi|debited|credited|loaded|reloaded|spent|paid|withdrawn|refund|reversal|emi|nach|balance|a/c|acct|card|prepaid|meal|foodplus|sodexo|pluxee|zeta|utr|rrn|loan|disbursed)""",
    )

    /**
     * Evaluates a raw sender + body directly through the single canonical classifier.
     */
    fun classify(rawSender: String, body: String): FinancialMessageClassification {
        val normalizedBody = SmsAmountAndDateExtractor.normalizeWhitespace(body)
        val senderInfo = SmsSenderClassifier.classify(rawSender, normalizedBody)
        return classifyNormalized(normalizedBody, senderInfo)
    }

    /**
     * Core deterministic classifier operating on normalized body + classified sender info.
     * Used identically by both live notification capture and historical SMS inbox import.
     */
    fun classifyNormalized(
        normalizedBody: String,
        senderInfo: CanonicalSenderInfo,
    ): FinancialMessageClassification {
        val dlt = senderInfo.dltCategory

        if (normalizedBody.isBlank()) {
            return reject(
                category = FinancialMessageCategory.NON_FINANCIAL_INFO,
                outcome = SmsClassificationOutcome.UNPARSED,
                reason = "Empty message body",
                dlt = dlt,
            )
        }

        // PRECEDENCE 1: OTP / 3DS / HSP / Verification / Secret Code — ALWAYS REJECT
        if (OTP_AUTH_REGEX.containsMatchIn(normalizedBody)) {
            return reject(
                category = FinancialMessageCategory.OTP_AUTH,
                outcome = SmsClassificationOutcome.OTP_IGNORED,
                reason = "OTP or authentication code detected",
                dlt = dlt,
            )
        }

        // PRECEDENCE 2: Failed / Declined / Unsuccessful payments
        // Guard: Allow settled auto-reversal/refund alerts that reference an earlier failed attempt
        val isSettledReversalOrRefund = SETTLED_REVERSAL_OR_REFUND_REGEX.containsMatchIn(normalizedBody) &&
            !FUTURE_REVERSAL_DISCLAIMER_REGEX.containsMatchIn(normalizedBody)
        if (FAILED_DECLINED_REGEX.containsMatchIn(normalizedBody) && !isSettledReversalOrRefund) {
            return reject(
                category = FinancialMessageCategory.FAILED_DECLINED_PAYMENT,
                outcome = SmsClassificationOutcome.FAILED_TXN,
                reason = "Failed or declined transaction alert",
                dlt = dlt,
            )
        }

        // PRECEDENCE 3: Loan Advertisements & Credit Line Solicitations (BEFORE settled verbs!)
        if (LOAN_AD_PHRASE_REGEX.containsMatchIn(normalizedBody) ||
            (dlt == DltCategory.PROMOTIONAL && LOAN_KEYWORD_REGEX.containsMatchIn(normalizedBody))
        ) {
            return reject(
                category = FinancialMessageCategory.LOAN_ADVERTISEMENT,
                outcome = SmsClassificationOutcome.LOAN_AD_IGNORED,
                reason = "Loan advertisement or credit-line solicitation",
                dlt = dlt,
            )
        }

        // PRECEDENCE 4: Promotional / Marketing Offers & TRAI DLT `-P` Promotional Senders
        if (dlt == DltCategory.PROMOTIONAL || PROMO_MARKETING_REGEX.containsMatchIn(normalizedBody)) {
            return reject(
                category = FinancialMessageCategory.PROMOTIONAL_MARKETING,
                outcome = SmsClassificationOutcome.PROMO_IGNORED,
                reason = if (dlt == DltCategory.PROMOTIONAL) {
                    "TRAI DLT promotional (-P) sender"
                } else {
                    "Promotional or marketing alert"
                },
                dlt = dlt,
            )
        }

        // PRECEDENCE 5: RBI 24-hour e-Mandate Pre-Debit Notices, Statements, Bill Reminders & Collect Requests
        if (PRE_DEBIT_NOTICE_REGEX.containsMatchIn(normalizedBody)) {
            return reject(
                category = FinancialMessageCategory.BILL_REMINDER,
                outcome = SmsClassificationOutcome.BILL_REMINDER_IGNORED,
                reason = "Pre-debit or upcoming auto-debit notification",
                dlt = dlt,
            )
        }

        val isSettledPaymentConfirmation = SETTLED_PAYMENT_CONFIRMATION_REGEX.containsMatchIn(normalizedBody)
        if (STATEMENT_REGEX.containsMatchIn(normalizedBody) && !isSettledPaymentConfirmation) {
            return reject(
                category = FinancialMessageCategory.BILL_REMINDER,
                outcome = SmsClassificationOutcome.STATEMENT_IGNORED,
                reason = "Account or credit card statement alert",
                dlt = dlt,
            )
        }

        if (BILL_DUE_OR_COLLECT_REGEX.containsMatchIn(normalizedBody) && !isSettledPaymentConfirmation) {
            return reject(
                category = FinancialMessageCategory.BILL_REMINDER,
                outcome = SmsClassificationOutcome.BILL_REMINDER_IGNORED,
                reason = "Bill due reminder or payment collect request",
                dlt = dlt,
            )
        }

        // PRECEDENCE 6: Mandate lifecycle / Spend summary / KYC / Card dispatch / Limit revision notices
        val hasSettledDebitOrCredit = Regex("""(?i)\b(?:auto[- ]?debited|debited\s+(?:from|for|by|towards)|deducted\s+(?:from|for)|credited\s+(?:to|with|by)|disbursed)\b""")
            .containsMatchIn(normalizedBody)
        if (MANDATE_OR_INFO_NOTICE_REGEX.containsMatchIn(normalizedBody) && !hasSettledDebitOrCredit) {
            return reject(
                category = FinancialMessageCategory.MANDATE_OR_INFO_NOTICE,
                outcome = SmsClassificationOutcome.MANDATE_NOTICE_IGNORED,
                reason = "Mandate lifecycle or informational service notice",
                dlt = dlt,
            )
        }

        // PRECEDENCE 7: Must contain a positive monetary amount
        val amounts = SmsAmountAndDateExtractor.extractStructuredAmounts(normalizedBody)
        if (amounts.allAmounts.isEmpty()) {
            return reject(
                category = FinancialMessageCategory.NON_FINANCIAL_INFO,
                outcome = SmsClassificationOutcome.UNPARSED,
                reason = "No monetary amount detected",
                dlt = dlt,
            )
        }

        val hasSettledVerb = SETTLED_TXN_VERB_REGEX.containsMatchIn(normalizedBody)

        // PRECEDENCE 8: Balance-only or Credit-Limit-only alert (NO settled transaction verb)
        if (!hasSettledVerb) {
            val availBal = amounts.availableBalance
            if (availBal != null && BALANCE_ONLY_HEADER_REGEX.containsMatchIn(normalizedBody)) {
                return FinancialMessageClassification(
                    category = FinancialMessageCategory.BALANCE_ALERT,
                    shouldCreateTransaction = false,
                    shouldUpdateBalance = true,
                    smsOutcome = SmsClassificationOutcome.BALANCE_ONLY,
                    reason = "Available balance alert",
                    dltCategory = dlt,
                    balanceAlertMinor = availBal.first,
                    balanceAlertCurrency = availBal.second,
                    isCreditLimitAlert = false,
                )
            }
            val availLimit = amounts.availableCreditLimit
            if (availLimit != null && CREDIT_LIMIT_ONLY_HEADER_REGEX.containsMatchIn(normalizedBody)) {
                return FinancialMessageClassification(
                    category = FinancialMessageCategory.BALANCE_ALERT,
                    shouldCreateTransaction = false,
                    shouldUpdateBalance = true,
                    smsOutcome = SmsClassificationOutcome.BALANCE_ONLY,
                    reason = "Available credit limit alert",
                    dltCategory = dlt,
                    balanceAlertMinor = availLimit.first,
                    balanceAlertCurrency = availLimit.second,
                    isCreditLimitAlert = true,
                )
            }
            return reject(
                category = FinancialMessageCategory.NON_FINANCIAL_INFO,
                outcome = SmsClassificationOutcome.UNPARSED,
                reason = if (senderInfo.category == SmsSenderCategory.UNKNOWN) {
                    "No settled transaction verb or financial sender"
                } else {
                    "Informational message without settled transaction event"
                },
                dlt = dlt,
            )
        }

        // Must have a primary transaction amount (not just a balance/limit/due clause)
        if (amounts.primaryTransactionAmount == null) {
            val availBal = amounts.availableBalance
            if (availBal != null) {
                return FinancialMessageClassification(
                    category = FinancialMessageCategory.BALANCE_ALERT,
                    shouldCreateTransaction = false,
                    shouldUpdateBalance = true,
                    smsOutcome = SmsClassificationOutcome.BALANCE_ONLY,
                    reason = "Only balance amount present",
                    dltCategory = dlt,
                    balanceAlertMinor = availBal.first,
                    balanceAlertCurrency = availBal.second,
                    isCreditLimitAlert = false,
                )
            }
            return reject(
                category = FinancialMessageCategory.NON_FINANCIAL_INFO,
                outcome = SmsClassificationOutcome.UNPARSED,
                reason = "No primary transaction amount outside balance/limit clauses",
                dlt = dlt,
            )
        }

        // PRECEDENCE 9: Classify settled financial event category
        val settledCategory = classifySettledCategory(normalizedBody, senderInfo)
        return FinancialMessageClassification(
            category = settledCategory,
            shouldCreateTransaction = true,
            shouldUpdateBalance = amounts.availableBalance != null,
            smsOutcome = SmsClassificationOutcome.TRANSACTION,
            reason = "Settled ${settledCategory.name.lowercase().replace('_', ' ')}",
            dltCategory = dlt,
        )
    }

    /**
     * Ultra-fast in-memory acceptance gate for `NotificationAlertNormalizer`, routed directly
     * through [classifyNormalized] so notification capture and historical SMS import never diverge.
     */
    fun isAcceptedFinancialEvent(rawSender: String, body: String): Boolean {
        if (body.isBlank()) return false
        val normalized = SmsAmountAndDateExtractor.normalizeWhitespace(body)
        if (!FINANCIAL_KEYWORD_HINT_REGEX.containsMatchIn(normalized) &&
            !SmsSenderClassifier.isKnownFinancialSender(rawSender)
        ) {
            return false
        }
        val senderInfo = SmsSenderClassifier.classify(rawSender, normalized)
        val decision = classifyNormalized(normalized, senderInfo)
        return decision.shouldCreateTransaction || decision.shouldUpdateBalance
    }

    private fun classifySettledCategory(
        normalizedBody: String,
        senderInfo: CanonicalSenderInfo,
    ): FinancialMessageCategory {
        if (REFUND_OR_REVERSAL_CATEGORY_REGEX.containsMatchIn(normalizedBody)) {
            return FinancialMessageCategory.REFUND_REVERSAL
        }
        if (LOAN_DISBURSEMENT_REGEX.containsMatchIn(normalizedBody)) {
            return FinancialMessageCategory.LOAN_DISBURSEMENT
        }
        if (LOAN_REPAYMENT_EMI_REGEX.containsMatchIn(normalizedBody)) {
            return FinancialMessageCategory.LOAN_REPAYMENT_EMI
        }
        if (CREDIT_CARD_REPAYMENT_REGEX.containsMatchIn(normalizedBody)) {
            return FinancialMessageCategory.CREDIT_CARD_REPAYMENT
        }
        if (OWN_ACCOUNT_TRANSFER_REGEX.containsMatchIn(normalizedBody)) {
            return FinancialMessageCategory.OWN_ACCOUNT_TRANSFER
        }
        val isMealBenefit = MEAL_BENEFIT_INDICATOR_REGEX.containsMatchIn(normalizedBody)
        val isCreditCardPurchase = !isMealBenefit && (
            (
                CREDIT_CARD_INDICATOR_REGEX.containsMatchIn(normalizedBody) &&
                    !DEBIT_CARD_INDICATOR_REGEX.containsMatchIn(normalizedBody) &&
                    !normalizedBody.contains("a/c", ignoreCase = true)
                ) || (
                senderInfo.category == SmsSenderCategory.CREDIT_CARD &&
                    senderInfo.canonicalInstitutionKey != "cred" &&
                    !normalizedBody.contains("a/c", ignoreCase = true)
                )
            )
        if (isCreditCardPurchase) {
            return FinancialMessageCategory.CREDIT_CARD_PURCHASE
        }
        return FinancialMessageCategory.TRANSACTION_ALERT
    }

    private fun reject(
        category: FinancialMessageCategory,
        outcome: SmsClassificationOutcome,
        reason: String,
        dlt: DltCategory,
    ): FinancialMessageClassification = FinancialMessageClassification(
        category = category,
        shouldCreateTransaction = false,
        shouldUpdateBalance = false,
        smsOutcome = outcome,
        reason = reason,
        dltCategory = dlt,
    )
}
