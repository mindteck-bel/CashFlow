package com.cashflow.feature.authentication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class VaultAuthViewModel @Inject constructor(
    private val vaultSessionManager: VaultSessionManager,
) : ViewModel() {

    /**
     * Phase 1 foundation unlock hook. Phase 2 replaces this with real Argon2id PIN +
     * Android Keystore StrongBox/TEE + BiometricPrompt CryptoObject unwrapping.
     */
    fun unlockFoundationSession() {
        val ephemeralFoundationKey = ByteArray(32) { idx -> (idx + 1).toByte() }
        vaultSessionManager.unlock(ephemeralFoundationKey)
    }

    fun lockVault() {
        vaultSessionManager.lock("MANUAL")
    }
}

@Composable
fun VaultLockScreen(
    onOpenOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VaultAuthViewModel = hiltViewModel(),
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(CashFlowTheme.spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CashFlowStatusBadge(
                label = "Offline Vault • Zero Network",
                containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                contentColor = CashFlowTheme.semanticColors.securityVerified,
                icon = Icons.Rounded.Shield,
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xl))
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Vault Locked",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
            Text(
                text = "CashFlow Vault",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
            Text(
                text = "Your financial records stay encrypted on this device with FLAG_SECURE protection.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xxl))
            CashFlowCard {
                Text(
                    text = "Phase 1 Foundation Gate",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                Text(
                    text = "Argon2id PIN, StrongBox Keystore, BiometricPrompt, and Recovery Key flows wire into this gate in Phase 2.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xl))
            CashFlowPrimaryButton(
                text = "Unlock Vault",
                onClick = { viewModel.unlockFoundationSession() },
                icon = Icons.Rounded.Fingerprint,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
            CashFlowTonalButton(
                text = "Preview Security Onboarding",
                onClick = onOpenOnboarding,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

fun NavGraphBuilder.authenticationNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
) {
    composable<CashFlowRoute.Welcome> {
        FeatureShellScreen(
            title = "Welcome to CashFlow",
            subtitle = "Private, offline-first personal finance intelligence living entirely on your phone.",
            badgeLabel = "Screen 1 • Onboarding",
            onBack = onBack,
        ) {
            item {
                CashFlowPrimaryButton(
                    text = "Continue to Security Setup",
                    onClick = { onNavigate(CashFlowRoute.SecuritySetup) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    composable<CashFlowRoute.SecuritySetup> {
        FeatureShellScreen(
            title = "Security Setup",
            subtitle = "Configure independent CashFlow PIN, Strong Biometrics, and your hardware-independent Recovery Key.",
            badgeLabel = "Screen 2 • Security Setup",
            onBack = onBack,
        ) {
            item {
                CashFlowPrimaryButton(
                    text = "Create PIN",
                    onClick = { onNavigate(CashFlowRoute.PinCreation) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    composable<CashFlowRoute.PinCreation> {
        FeatureShellScreen(
            title = "Create Vault PIN",
            subtitle = "Minimum 8-digit PIN or passphrase hardened with RFC 9106 Argon2id and Android Keystore wrapping.",
            badgeLabel = "Screen 3 • PIN Creation",
            onBack = onBack,
        ) {
            item {
                CashFlowPrimaryButton(
                    text = "Configure Biometrics",
                    onClick = { onNavigate(CashFlowRoute.BiometricConfig) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    composable<CashFlowRoute.BiometricConfig> {
        FeatureShellScreen(
            title = "Biometric Unlock",
            subtitle = "Optional BIOMETRIC_STRONG CryptoObject unlock. Device credential fallback remains OFF by default.",
            badgeLabel = "Screen 4 • Biometrics",
            onBack = onBack,
        ) {
            item {
                CashFlowPrimaryButton(
                    text = "Set Up Recovery Key",
                    onClick = { onNavigate(CashFlowRoute.RecoveryKeySetup) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    composable<CashFlowRoute.RecoveryKeySetup> {
        FeatureShellScreen(
            title = "Recovery Key Setup",
            subtitle = "Mandatory 256-bit user-controlled recovery key. No developer backdoor or cloud recovery exists.",
            badgeLabel = "Screen 5 • Recovery Key",
            onBack = onBack,
        )
    }
}
