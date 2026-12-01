package com.cashflow.core.sms

import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.money.CurrencyCode

sealed interface PreFilterDecision {
    data class ProceedToParse(
        val messageCategory: FinancialMessageCategory = FinancialMessageCategory.TRANSACTION_ALERT,
    ) : PreFilterDecision

    data class BalanceOnly(
        val reportedBalanceMinor: Long,
        val currency: CurrencyCode = CurrencyCode.INR,
        val isCreditLimitAlert: Boolean = false,
    ) : PreFilterDecision

    data class Reject(
        val outcome: SmsClassificationOutcome,
        val reason: String,
        val messageCategory: FinancialMessageCategory = FinancialMessageCategory.NON_FINANCIAL_INFO,
    ) : PreFilterDecision
}

/**
 * Thin compatibility adapter over [FinancialMessageClassifier].
 *
 * All rejection rules, DLT `-P` checks, OTP/3DS/HSP guards, loan advertisement filters,
 * RBI 24-hour pre-debit notices, bill reminders, and balance-only routing live solely in
 * [FinancialMessageClassifier] so live notification capture and historical SMS import share
 * one single source of truth with zero duplicated logic.
 */
object SmsPreFilter {

    fun isLikelyFinancialCandidate(rawSender: String, body: String): Boolean =
        FinancialMessageClassifier.isAcceptedFinancialEvent(rawSender, body)

    fun evaluate(normalizedBody: String, senderInfo: CanonicalSenderInfo): PreFilterDecision {
        val classification = FinancialMessageClassifier.classifyNormalized(normalizedBody, senderInfo)
        return when {
            classification.shouldCreateTransaction -> PreFilterDecision.ProceedToParse(
                messageCategory = classification.category,
            )
            classification.shouldUpdateBalance && classification.balanceAlertMinor != null ->
                PreFilterDecision.BalanceOnly(
                    reportedBalanceMinor = classification.balanceAlertMinor,
                    currency = classification.balanceAlertCurrency,
                    isCreditLimitAlert = classification.isCreditLimitAlert,
                )
            else -> PreFilterDecision.Reject(
                outcome = classification.smsOutcome,
                reason = classification.reason,
                messageCategory = classification.category,
            )
        }
    }
}
