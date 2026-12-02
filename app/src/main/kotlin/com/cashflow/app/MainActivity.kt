package com.cashflow.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.app.navigation.CashFlowRootApp
import com.cashflow.app.navigation.PrivacyCurtainOverlay
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.ActivitySecurityHardening
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.hardening.IntentSecurityValidator
import com.cashflow.core.security.hardening.ValidatedAppIntent
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.settings.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var vaultSessionManager: VaultSessionManager

    @Inject
    lateinit var appPreferencesStore: AppPreferencesStore

    @Inject
    lateinit var safeLogger: SafeLogger

    private var showPrivacyCurtain by mutableStateOf(false)
    private var pendingDeepLinkRoute by mutableStateOf<ValidatedAppIntent.SafeInternalRoute?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Hardened by default until preferences are injected and observed.
        ActivitySecurityHardening.applyWindowSecurity(this, allowScreenCapture = false)
        super.onCreate(savedInstanceState)
        sanitizeIncomingIntent(intent)
        enableEdgeToEdge()
        setContent {
            val sessionState by vaultSessionManager.sessionState.collectAsStateWithLifecycle()
            val appearance by appPreferencesStore.appearance.collectAsStateWithLifecycle()
            val allowScreenCapture by appPreferencesStore.allowScreenCapture.collectAsStateWithLifecycle()
            LaunchedEffect(allowScreenCapture) {
                ActivitySecurityHardening.applyWindowSecurity(this@MainActivity, allowScreenCapture)
            }
            val darkTheme = when (appearance.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            CashFlowTheme(
                darkTheme = darkTheme,
                dynamicColor = appearance.dynamicColorEnabled,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    CashFlowRootApp(
                        sessionState = sessionState,
                        pendingDeepLink = pendingDeepLinkRoute,
                        onConsumeDeepLink = { pendingDeepLinkRoute = null },
                        onLockVault = {
                            pendingDeepLinkRoute = null
                            vaultSessionManager.lock("MANUAL")
                        },
                        onCancelReauth = {
                            pendingDeepLinkRoute = null
                            vaultSessionManager.lock("REAUTH_CANCELLED")
                        },
                    )
                    if (showPrivacyCurtain && sessionState is VaultSessionState.Unlocked) {
                        PrivacyCurtainOverlay()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sanitizeIncomingIntent(intent)
    }

    override fun onPause() {
        showPrivacyCurtain = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        showPrivacyCurtain = false
        if (::appPreferencesStore.isInitialized) {
            ActivitySecurityHardening.applyWindowSecurity(
                this,
                allowScreenCapture = appPreferencesStore.allowScreenCapture.value,
            )
        }
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        showPrivacyCurtain = !isTopResumedActivity
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::vaultSessionManager.isInitialized) {
            vaultSessionManager.recordUserActivity()
        }
    }

    private fun sanitizeIncomingIntent(incoming: Intent?) {
        when (val validated = IntentSecurityValidator.validateIncomingIntent(incoming)) {
            is ValidatedAppIntent.Rejected -> {
                if (::safeLogger.isInitialized) {
                    safeLogger.warn("MainActivity", "Rejected untrusted intent: ${validated.reason}")
                }
                setIntent(Intent(Intent.ACTION_MAIN))
            }
            ValidatedAppIntent.LauncherHome -> Unit
            is ValidatedAppIntent.SafeInternalRoute -> {
                pendingDeepLinkRoute = validated
            }
        }
    }
}
