package com.cashflow.core.security

import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.security.hardening.ClipboardSecurityGuard
import com.cashflow.core.security.hardening.EnvironmentIntegrityChecker
import com.cashflow.core.security.hardening.EnvironmentProbe
import com.cashflow.core.security.hardening.IntegrityIndicator
import com.cashflow.core.security.hardening.IntentSecurityValidator
import com.cashflow.core.security.hardening.NotificationPrivacyHelper
import com.cashflow.core.security.hardening.ValidatedAppIntent
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HardeningMasvsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `EnvironmentIntegrityChecker detects root indicators and reports clean devices accurately`() {
        val cleanChecker = EnvironmentIntegrityChecker(
            probe = object : EnvironmentProbe {
                override fun fileExists(path: String): Boolean = false
                override fun isPathWritable(path: String): Boolean = false
                override fun buildTags(): String = "release-keys"
                override fun isDebuggerConnected(): Boolean = false
            },
            ignoreDebuggerInDebugBuild = false,
        )
        val clean = cleanChecker.evaluate()
        assertThat(clean.isCompromised).isFalse()
        assertThat(clean.indicators).isEmpty()

        val rootedChecker = EnvironmentIntegrityChecker(
            probe = object : EnvironmentProbe {
                override fun fileExists(path: String): Boolean = path == "/system/xbin/su" || path == "/data/adb/magisk"
                override fun isPathWritable(path: String): Boolean = false
                override fun buildTags(): String = "test-keys"
                override fun isDebuggerConnected(): Boolean = true
            },
            ignoreDebuggerInDebugBuild = false,
        )
        val rooted = rootedChecker.evaluate()
        assertThat(rooted.isCompromised).isTrue()
        assertThat(rooted.indicators).containsAtLeast(
            IntegrityIndicator.SU_BINARY_PRESENT,
            IntegrityIndicator.MAGISK_ARTIFACT,
            IntegrityIndicator.TEST_KEYS_BUILD,
            IntegrityIndicator.DEBUGGER_ATTACHED,
        )
        assertThat(rooted.advisoryMessage).isNotNull()
    }

    @Test
    fun `ClipboardSecurityGuard marks recovery key EXTRA_IS_SENSITIVE and auto-clears`() {
        val guard = ClipboardSecurityGuard(context)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        assertThat(guard.copySensitiveRecoveryKey("ABCDEFG-1234567", autoClearDelayMs = 5_000L)).isTrue()
        val clip = clipboard.primaryClip
        assertThat(clip).isNotNull()
        assertThat(clip!!.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE")).isTrue()

        // Advance Robolectric main looper past auto-clear timeout
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(6, TimeUnit.SECONDS)
        val afterClear = clipboard.primaryClip
        assertThat(afterClear == null || afterClear.itemCount == 0).isTrue()
    }

    @Test
    fun `NotificationPrivacyHelper enforces VISIBILITY_PRIVATE redacted public version and FLAG_IMMUTABLE`() {
        val builder = NotificationCompat.Builder(context, "cashflow_alerts")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("HDFC Debit Rs. 2,500")
            .setContentText("Paid to Swiggy")

        NotificationPrivacyHelper.applyLockScreenPrivacy(
            builder = builder,
            context = context,
            channelId = "cashflow_alerts",
            smallIconRes = android.R.drawable.ic_lock_lock,
            hideCompletelyOnLockScreen = false,
        )
        val notification = builder.build()
        assertThat(notification.visibility).isEqualTo(NotificationCompat.VISIBILITY_PRIVATE)
        assertThat(notification.publicVersion).isNotNull()
        val publicText = notification.publicVersion.extras.getCharSequence("android.text").toString()
        assertThat(publicText).doesNotContain("2,500")
        assertThat(publicText).doesNotContain("Swiggy")

        val secretBuilder = NotificationCompat.Builder(context, "cashflow_security")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
        NotificationPrivacyHelper.applyLockScreenPrivacy(
            builder = secretBuilder,
            context = context,
            channelId = "cashflow_security",
            smallIconRes = android.R.drawable.ic_lock_lock,
            hideCompletelyOnLockScreen = true,
        )
        assertThat(secretBuilder.build().visibility).isEqualTo(NotificationCompat.VISIBILITY_SECRET)

        val pending = NotificationPrivacyHelper.immutableActivityPendingIntent(
            context = context,
            requestCode = 101,
            intent = Intent(Intent.ACTION_MAIN),
        )
        val flags = Shadows.shadowOf(pending).flags
        assertThat(flags and PendingIntent.FLAG_IMMUTABLE).isNotEqualTo(0)
    }

    @Test
    fun `IntentSecurityValidator accepts allowlisted cashflow URIs and rejects forged intents`() {
        assertThat(IntentSecurityValidator.validateIncomingIntent(Intent(Intent.ACTION_MAIN)))
            .isEqualTo(ValidatedAppIntent.LauncherHome)

        val valid = Intent(Intent.ACTION_VIEW, Uri.parse("cashflow://clarification/txn_901"))
        assertThat(IntentSecurityValidator.validateIncomingIntent(valid))
            .isEqualTo(ValidatedAppIntent.SafeInternalRoute(host = "clarification", itemId = "txn_901"))

        val externalScheme = Intent(Intent.ACTION_VIEW, Uri.parse("https://evil.example/steal"))
        assertThat(IntentSecurityValidator.validateIncomingIntent(externalScheme))
            .isInstanceOf(ValidatedAppIntent.Rejected::class.java)

        val unknownHost = Intent(Intent.ACTION_VIEW, Uri.parse("cashflow://admin/bypass"))
        assertThat(IntentSecurityValidator.validateIncomingIntent(unknownHost))
            .isInstanceOf(ValidatedAppIntent.Rejected::class.java)

        val pathTraversal = Intent(Intent.ACTION_VIEW, Uri.parse("cashflow://transactions/../../etc"))
        assertThat(IntentSecurityValidator.validateIncomingIntent(pathTraversal))
            .isInstanceOf(ValidatedAppIntent.Rejected::class.java)

        val sqlInjectionId = Intent(Intent.ACTION_VIEW, Uri.parse("cashflow://transactions/1;DROP%20TABLE"))
        assertThat(IntentSecurityValidator.validateIncomingIntent(sqlInjectionId))
            .isInstanceOf(ValidatedAppIntent.Rejected::class.java)
    }
}
