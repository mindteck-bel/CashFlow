package com.cashflow.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.app.navigation.CashFlowRootApp
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.ActivitySecurityHardening
import com.cashflow.core.security.VaultSessionManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var vaultSessionManager: VaultSessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        ActivitySecurityHardening.applyWindowSecurity(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val sessionState by vaultSessionManager.sessionState.collectAsStateWithLifecycle()
            CashFlowTheme {
                CashFlowRootApp(
                    sessionState = sessionState,
                    onLockVault = { vaultSessionManager.lock("MANUAL") },
                )
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::vaultSessionManager.isInitialized) {
            vaultSessionManager.recordUserActivity()
        }
    }
}
