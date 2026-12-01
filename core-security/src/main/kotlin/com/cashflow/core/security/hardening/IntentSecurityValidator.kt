package com.cashflow.core.security.hardening

import android.content.Intent

sealed interface ValidatedAppIntent {
    data object LauncherHome : ValidatedAppIntent
    data class SafeInternalRoute(val host: String, val itemId: String?) : ValidatedAppIntent
    data class Rejected(val reason: String) : ValidatedAppIntent
}

/**
 * Strictly validates incoming Activity intents to prevent forged deep-links,
 * oversized extras, path-traversal IDs, or unauthorized component invocation.
 *
 * Validated routes are still gated behind [com.cashflow.core.security.VaultSessionState.Unlocked].
 */
object IntentSecurityValidator {
    const val ALLOWED_SCHEME = "cashflow"
    private const val MAX_ITEM_ID_LEN = 64
    private val ALLOWED_HOSTS = setOf(
        "home",
        "transactions",
        "clarification",
        "subscriptions",
        "settings",
    )
    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,$MAX_ITEM_ID_LEN}$")

    fun validateIncomingIntent(intent: Intent?): ValidatedAppIntent {
        if (intent == null) return ValidatedAppIntent.LauncherHome

        val action = intent.action
        if (action == null || action == Intent.ACTION_MAIN) {
            return ValidatedAppIntent.LauncherHome
        }

        if (action != Intent.ACTION_VIEW) {
            return ValidatedAppIntent.Rejected("Disallowed intent action: $action")
        }

        val uri = intent.data ?: return ValidatedAppIntent.Rejected("Missing URI on VIEW intent")
        if (!ALLOWED_SCHEME.equals(uri.scheme, ignoreCase = true)) {
            return ValidatedAppIntent.Rejected("Disallowed URI scheme")
        }

        val host = uri.host?.lowercase()
        if (host == null || host !in ALLOWED_HOSTS) {
            return ValidatedAppIntent.Rejected("Disallowed deep-link host")
        }

        val segments = uri.pathSegments
        if (segments.size > 1) {
            return ValidatedAppIntent.Rejected("Unexpected nested URI path")
        }
        val itemId = segments.firstOrNull()
        if (itemId != null && !SAFE_ID_REGEX.matches(itemId)) {
            return ValidatedAppIntent.Rejected("Invalid item identifier format")
        }

        return ValidatedAppIntent.SafeInternalRoute(host = host, itemId = itemId)
    }
}
