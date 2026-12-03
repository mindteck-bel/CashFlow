package com.cashflow.core.intelligence

import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.sms.FinancialNotificationSourceCatalog
import com.cashflow.core.sms.NotificationSourceCategory
import com.cashflow.core.sms.SmsSenderCategory
import com.cashflow.core.sms.SmsSenderClassifier

/**
 * Maps UPI/wallet sender codes onto ledger attribution and human-readable app labels
 * (PhonePe / Google Pay / Paytm / …) without stuffing free-text description fields.
 */
object UpiAppAttribution {

    fun resolveSourceAppCode(
        senderCategory: SmsSenderCategory,
        normalizedSenderCode: String,
        sourceChannel: SmsSourceChannel? = null,
    ): String? {
        val code = normalizedSenderCode.trim().uppercase().takeIf { it.isNotEmpty() } ?: return null
        catalogSource(code)?.let { return it.canonicalSenderCode.uppercase() }

        val isUpiOrWallet =
            senderCategory == SmsSenderCategory.UPI_APP ||
                senderCategory == SmsSenderCategory.WALLET ||
                sourceChannel == SmsSourceChannel.NOTIFICATION_UPI
        if (!isUpiOrWallet) return null

        return code
    }

    fun displayNameForSourceAppCode(code: String?): String? {
        val normalized = code?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        catalogSource(normalized)?.displayName?.let { return it }
        val classified = SmsSenderClassifier.classify(normalized, "")
        return when (classified.category) {
            SmsSenderCategory.UPI_APP,
            SmsSenderCategory.WALLET,
            -> classified.bankName?.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    fun formatAccountWithApp(accountName: String, sourceAppCode: String?): String {
        val app = displayNameForSourceAppCode(sourceAppCode) ?: return accountName
        return "$accountName via $app"
    }

    private fun catalogSource(code: String) =
        FinancialNotificationSourceCatalog.defaultSources.firstOrNull {
            it.canonicalSenderCode.equals(code, ignoreCase = true) &&
                it.category == NotificationSourceCategory.UPI_AND_WALLETS
        }
}
