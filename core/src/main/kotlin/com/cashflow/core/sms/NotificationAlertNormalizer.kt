package com.cashflow.core.sms

import com.cashflow.core.model.SmsSourceChannel

data class IncomingNotificationEvent(
    val packageName: String,
    val postTimeEpochMs: Long,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val subText: String? = null,
    val isOngoing: Boolean = false,
    val isForegroundService: Boolean = false,
    val isGroupSummary: Boolean = false,
) {
    override fun toString(): String =
        "IncomingNotificationEvent(packageName=$packageName, postTimeEpochMs=$postTimeEpochMs, content=[REDACTED])"
}

sealed interface NotificationFilterDecision {
    data class Ignored(val reason: String) : NotificationFilterDecision
    data class Accepted(
        val rawInput: RawSmsInput,
        val source: FinancialNotificationSource,
    ) : NotificationFilterDecision
}

/**
 * Pure-Kotlin privacy-first notification gate and alert normalizer.
 *
 * Routes every candidate through the exact same centralized [FinancialMessageClassifier]
 * used by historical `READ_SMS` import — guaranteeing zero divergence between live notifications
 * and inbox scans.
 *
 * Guarantees:
 * - Self notifications, ongoing/foreground-service notifications, and group summaries are dropped immediately.
 * - Only explicitly allowlisted financial & SMS apps enabled by the user are inspected.
 * - Non-financial alerts, OTPs, loan ads, promos, bill reminders, pre-debit notices, and failed
 *   attempts are discarded in memory without ever being persisted or logged.
 */
object NotificationAlertNormalizer {

    private val APP_BRAND_TITLES = setOf(
        "transaction alert",
        "transaction successful",
        "upi transaction",
        "bank alert",
        "alert",
        "notification",
        "google pay",
        "gpay",
        "phonepe",
        "paytm",
        "bhim",
        "bhim upi",
        "cred",
        "amazon pay",
        "hdfc bank",
        "icici bank",
        "sbi yono",
        "axis bank",
        "kotak bank",
        "idfc first bank",
        "indusind bank",
    )

    private val ACTION_SUMMARY_TITLES = setOf(
        "payment successful",
        "payment complete",
        "payment completed",
        "transfer successful",
        "money received",
        "payment received",
    )

    fun evaluate(
        event: IncomingNotificationEvent,
        selfPackageName: String,
        preferences: NotificationCapturePreferences = NotificationCapturePreferences(),
        defaultSmsPackageName: String? = null,
    ): NotificationFilterDecision {
        val pkg = event.packageName.trim()
        if (pkg.isEmpty() || pkg == selfPackageName) {
            return NotificationFilterDecision.Ignored("SELF_OR_EMPTY_PACKAGE")
        }
        if (event.isOngoing || event.isForegroundService || event.isGroupSummary) {
            return NotificationFilterDecision.Ignored("ONGOING_OR_GROUP_SUMMARY")
        }
        val catalogSource = FinancialNotificationSourceCatalog.findByPackageName(pkg)
        val source = when {
            catalogSource != null -> {
                if (!preferences.isPackageAllowed(pkg)) {
                    return NotificationFilterDecision.Ignored("SOURCE_DISABLED_BY_USER")
                }
                catalogSource
            }
            !defaultSmsPackageName.isNullOrBlank() && pkg == defaultSmsPackageName.trim() -> {
                if (!preferences.isCategoryEnabled(NotificationSourceCategory.SMS_APPS) ||
                    pkg in preferences.disabledPackages
                ) {
                    return NotificationFilterDecision.Ignored("SOURCE_DISABLED_BY_USER")
                }
                FinancialNotificationSource(
                    packageName = pkg,
                    displayName = "Default SMS App",
                    category = NotificationSourceCategory.SMS_APPS,
                    canonicalSenderCode = "SMS",
                    isSmsApp = true,
                )
            }
            else -> return NotificationFilterDecision.Ignored("PACKAGE_NOT_IN_ALLOWLIST")
        }

        val cleanTitle = event.title?.let(SmsAmountAndDateExtractor::normalizeWhitespace).orEmpty()
        val cleanText = event.text?.let(SmsAmountAndDateExtractor::normalizeWhitespace).orEmpty()
        val cleanBigText = event.bigText?.let(SmsAmountAndDateExtractor::normalizeWhitespace).orEmpty()
        val cleanSubText = event.subText?.let(SmsAmountAndDateExtractor::normalizeWhitespace).orEmpty()

        val bodyText = combineBodySegments(
            text = cleanText,
            bigText = cleanBigText,
            subText = cleanSubText,
        )
        if (cleanTitle.isEmpty() && bodyText.isEmpty()) {
            return NotificationFilterDecision.Ignored("EMPTY_NOTIFICATION")
        }

        val (senderAddress, combinedBody) = if (source.isSmsApp) {
            buildSmsAppPayload(cleanTitle, bodyText)
        } else {
            buildFinancialAppPayload(source, cleanTitle, bodyText)
        }

        val normalizedBody = SmsAmountAndDateExtractor.normalizeWhitespace(combinedBody)
        if (normalizedBody.isEmpty()) {
            return NotificationFilterDecision.Ignored("EMPTY_BODY")
        }

        val senderInfo = SmsSenderClassifier.classify(senderAddress, normalizedBody)
        val classification = FinancialMessageClassifier.classifyNormalized(normalizedBody, senderInfo)
        if (!classification.shouldCreateTransaction && !classification.shouldUpdateBalance) {
            return NotificationFilterDecision.Ignored("CLASSIFIER_REJECTED_${classification.category.name}")
        }

        val sourceChannel = when (source.category) {
            NotificationSourceCategory.SMS_APPS -> SmsSourceChannel.NOTIFICATION_SMS
            NotificationSourceCategory.UPI_AND_WALLETS -> SmsSourceChannel.NOTIFICATION_UPI
            NotificationSourceCategory.BANKS_AND_CARDS -> SmsSourceChannel.NOTIFICATION_BANK
        }

        return NotificationFilterDecision.Accepted(
            rawInput = RawSmsInput(
                senderAddress = senderAddress,
                body = normalizedBody,
                receivedAtEpochMs = event.postTimeEpochMs,
                androidSmsId = null,
                sourceChannel = sourceChannel,
            ),
            source = source,
        )
    }

    private fun combineBodySegments(
        text: String,
        bigText: String,
        subText: String,
    ): String {
        val primary = when {
            bigText.isNotEmpty() && (text.isEmpty() || bigText.contains(text, ignoreCase = true) || bigText.length >= text.length) ->
                bigText
            text.isNotEmpty() && bigText.isNotEmpty() && !text.contains(bigText, ignoreCase = true) ->
                "$text. $bigText"
            else -> text.ifEmpty { bigText }
        }
        if (subText.isEmpty() || primary.contains(subText, ignoreCase = true)) {
            return primary
        }
        return if (primary.isEmpty()) subText else "$primary. $subText"
    }

    private fun buildSmsAppPayload(
        title: String,
        body: String,
    ): Pair<String, String> {
        val sender = title.ifEmpty { "SMS" }
        val finalBody = when {
            body.isEmpty() -> title
            title.isNotEmpty() &&
                !body.contains(title, ignoreCase = true) &&
                SmsAmountAndDateExtractor.extractAllAmounts(title).isNotEmpty() -> "$title. $body"
            else -> body
        }
        return sender to finalBody
    }

    private fun buildFinancialAppPayload(
        source: FinancialNotificationSource,
        title: String,
        body: String,
    ): Pair<String, String> {
        val sender = source.canonicalSenderCode
        if (title.isEmpty()) return sender to body
        if (body.isEmpty()) return sender to title
        if (body.contains(title, ignoreCase = true)) return sender to body

        val normalizedTitle = title.lowercase().trim()
        val combined = if (normalizedTitle in APP_BRAND_TITLES) {
            body
        } else if (normalizedTitle in ACTION_SUMMARY_TITLES) {
            // Keep action summary title if body lacks an explicit settled verb (e.g., PhonePe "Payment Successful" / "₹500 to Swiggy")
            if (FinancialMessageClassifier.isAcceptedFinancialEvent(sender, body)) {
                body
            } else {
                "$title: $body"
            }
        } else if (SmsAmountAndDateExtractor.extractAllAmounts(title).isNotEmpty()) {
            "$title. $body"
        } else {
            // Preserve non-generic title (often merchant or payee name like "Swiggy" with text "You paid ₹450")
            "$title: $body"
        }
        return sender to combined
    }
}
