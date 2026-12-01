package com.cashflow.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor() : ViewModel()

private data class SettingsLink(
    val title: String,
    val description: String,
    val route: CashFlowRoute,
)

private val settingsLinks = listOf(
    SettingsLink("Accounts", "Manage bank, card, cash, and UPI accounts", CashFlowRoute.AccountManagement),
    SettingsLink("Categories", "Organize income and expense categories", CashFlowRoute.CategoryManagement),
    SettingsLink("Merchants & Rules", "Review learned aliases and deterministic rules", CashFlowRoute.MerchantManagement),
    SettingsLink("SMS Processing History", "Inspect local SMS parsing and historical import", CashFlowRoute.SmsProcessingHistory),
    SettingsLink("Pending Clarifications", "Review transactions awaiting your input", CashFlowRoute.PendingClarifications),
    SettingsLink("Notifications", "Configure heads-up alerts and reminder preferences", CashFlowRoute.NotificationPreferences),
    SettingsLink("Security", "PIN, Strong Biometrics, inactivity timeout, audit log", CashFlowRoute.SecuritySettings),
    SettingsLink("Backup & Restore", "Encrypted local backups, recovery key, CSV export", CashFlowRoute.BackupAndRestore),
    SettingsLink("Privacy & Data Management", "Retention controls and secure local wipe", CashFlowRoute.PrivacyAndData),
)

fun NavGraphBuilder.settingsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.SettingsHub> {
        FeatureShellScreen(
            title = "Settings",
            subtitle = "Zero network permissions, local encrypted storage, and full user control.",
            badgeLabel = "Offline Vault Settings",
            onLockVault = onLockVault,
        ) {
            items(settingsLinks.size, key = { settingsLinks[it].title }) { index ->
                val item = settingsLinks[index]
                SettingsRowCard(item = item, onClick = { onNavigate(item.route) })
            }
        }
    }
    composable<CashFlowRoute.CategoryManagement> {
        FeatureShellScreen(
            title = "Category Management",
            subtitle = "Manage system and custom transaction categories.",
            badgeLabel = "Screen 18 • Categories",
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.MerchantManagement> {
        FeatureShellScreen(
            title = "Merchant Management",
            subtitle = "Inspect, edit, and delete local merchant aliases and rules.",
            badgeLabel = "Screen 19 • Merchants",
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.NotificationPreferences> {
        FeatureShellScreen(
            title = "Notification Preferences",
            subtitle = "Choose Actionable Heads-Up Notifications or Silent Review. Lock-screen redaction is enforced.",
            badgeLabel = "Screen 22 • Notifications",
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.SecuritySettings> {
        FeatureShellScreen(
            title = "Security Settings",
            subtitle = "Manage PIN, BIOMETRIC_STRONG, inactivity timeout, key rotation, and local security audit log.",
            badgeLabel = "Screen 23 • Security",
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.PrivacyAndData> {
        FeatureShellScreen(
            title = "Privacy & Data Management",
            subtitle = "Control minimal SMS audit retention and irreversible local vault wipe.",
            badgeLabel = "Screen 25 • Privacy",
            onBack = onBack,
        )
    }
}

@Composable
private fun SettingsRowCard(
    item: SettingsLink,
    onClick: () -> Unit,
) {
    CashFlowCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xxs),
            ) {
                Text(text = item.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
