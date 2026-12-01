package com.cashflow.core.security.hardening

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Clipboard hygiene guard:
 * - PINs and passphrases are NEVER placed on the clipboard.
 * - Explicit user copy of the Recovery Key marks `ClipDescription.EXTRA_IS_SENSITIVE = true`
 *   (hiding clipboard previews on Android 13+) and automatically clears the clipboard after
 *   [autoClearDelayMs] (default 60 seconds).
 */
@Singleton
class ClipboardSecurityGuard @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingClearRunnable: Runnable? = null

    fun copySensitiveRecoveryKey(
        recoveryKeyText: String,
        autoClearDelayMs: Long = DEFAULT_AUTO_CLEAR_MS,
    ): Boolean {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false

        val clip = ClipData.newPlainText(SENSITIVE_CLIP_LABEL, recoveryKeyText).apply {
            description.extras = PersistableBundle().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                } else {
                    putBoolean(EXTRA_IS_SENSITIVE_COMPAT, true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)

        pendingClearRunnable?.let { mainHandler.removeCallbacks(it) }
        val clearTask = Runnable { clearIfStillSensitive(clipboard) }
        pendingClearRunnable = clearTask
        mainHandler.postDelayed(clearTask, autoClearDelayMs)
        return true
    }

    fun clearSensitiveClipboardNow() {
        pendingClearRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingClearRunnable = null
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        clearIfStillSensitive(clipboard)
    }

    private fun clearIfStillSensitive(clipboard: ClipboardManager) {
        val currentLabel = clipboard.primaryClipDescription?.label?.toString()
        if (currentLabel == SENSITIVE_CLIP_LABEL) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    companion object {
        const val SENSITIVE_CLIP_LABEL = "cashflow_sensitive_recovery_key"
        const val DEFAULT_AUTO_CLEAR_MS = 60_000L
        private const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"
    }
}
