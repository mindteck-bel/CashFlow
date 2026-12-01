package com.cashflow.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.settings.AppearancePreferences
import com.cashflow.core.settings.ThemeMode
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appPreferencesStore: AppPreferencesStore,
    private val vaultSessionManager: VaultSessionManager,
) : ViewModel() {

    val appearance: StateFlow<AppearancePreferences> = appPreferencesStore.appearance

    fun setThemeMode(mode: ThemeMode) {
        appPreferencesStore.setThemeMode(mode)
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        appPreferencesStore.setDynamicColorEnabled(enabled)
    }

    fun lockVaultNow() {
        vaultSessionManager.lock("SETTINGS_MANUAL_LOCK")
    }
}

private data class SettingsLink(
    val title: String,
    val description: String,
    val route: CashFlowRoute,
)

private val financialWorkspaceLinks = listOf(
    SettingsLink("Accounts", "Manage bank, card, cash, and UPI accounts", CashFlowRoute.AccountManagement),
    SettingsLink("Categories", "Organize income and expense categories", CashFlowRoute.CategoryManagement),
    SettingsLink("Merchants & Rules", "Review learned aliases and deterministic rules", CashFlowRoute.MerchantManagement),
    SettingsLink("Budgets & Goals", "Track monthly spending caps and savings milestones", CashFlowRoute.BudgetsAndGoals),
    SettingsLink("Alert Capture & Audit", "Notification Access, allowed bank/UPI/SMS apps, and capture log", CashFlowRoute.SmsProcessingHistory),
    SettingsLink("Pending Clarifications", "Review transactions awaiting your input", CashFlowRoute.PendingClarifications),
)

private val securityAndPrivacyLinks = listOf(
    SettingsLink("Notification Preferences", "Allowed capture sources, Smart Assistant mode, lock-screen redaction", CashFlowRoute.NotificationPreferences),
    SettingsLink("Security Settings", "PIN, Strong Biometrics, inactivity timeout, key rotation, audit log", CashFlowRoute.SecuritySettings),
    SettingsLink("Backup & Restore", "Encrypted local .cfbk backups, CSV export, monthly report", CashFlowRoute.BackupAndRestore),
    SettingsLink("Privacy & Data Management", "Offline guarantees, Notification Access, local wipe controls", CashFlowRoute.PrivacyAndData),
)

fun NavGraphBuilder.settingsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.SettingsHub> {
        SettingsHomeScreen(
            onNavigate = onNavigate,
            onLockVault = onLockVault,
        )
    }
    composable<CashFlowRoute.NotificationPreferences> {
        NotificationPreferencesScreen(onBack = onBack)
    }
    composable<CashFlowRoute.SecuritySettings> {
        SecuritySettingsScreen(onBack = onBack)
    }
    composable<CashFlowRoute.PrivacyAndData> {
        PrivacyAndDataManagementScreen(onBack = onBack)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsHomeScreen(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()

    FeatureShellScreen(
        title = "Settings",
        subtitle = "Zero network permissions, local encrypted storage, and full user control.",
        badgeLabel = "Offline Vault Settings",
        onLockVault = onLockVault,
    ) {
        item(key = "vault_quick_lock") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Vault Session Control",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Locking immediately zeroes active encryption keys from memory and hides financial screens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            viewModel.lockVaultNow()
                            onLockVault()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                        )
                        Text(text = "  Lock Vault Now")
                    }
                }
            }
        }

        item(key = "appearance_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Appearance",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Choose how CashFlow adapts to light and dark environments.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val label = when (mode) {
                                ThemeMode.SYSTEM -> "System"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.DARK -> "Dark"
                            }
                            FilterChip(
                                selected = appearance.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xxs),
                        ) {
                            Text(
                                text = "Dynamic Color (Material You)",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Match system wallpaper palette on Android 12+ instead of default Emerald & Graphite.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = appearance.dynamicColorEnabled,
                            onCheckedChange = viewModel::setDynamicColorEnabled,
                        )
                    }
                }
            }
        }

        item(key = "section_workspace") {
            CashFlowSectionHeader(title = "Financial Workspace")
        }

        items(financialWorkspaceLinks.size, key = { "fin_${financialWorkspaceLinks[it].title}" }, contentType = { "settings_link_row" }) { index ->
            val item = financialWorkspaceLinks[index]
            SettingsRowCard(item = item, onClick = { onNavigate(item.route) })
        }

        item(key = "section_security_privacy") {
            CashFlowSectionHeader(title = "Security, Notifications & Privacy")
        }

        items(securityAndPrivacyLinks.size, key = { "sec_${securityAndPrivacyLinks[it].title}" }, contentType = { "settings_link_row" }) { index ->
            val item = securityAndPrivacyLinks[index]
            SettingsRowCard(item = item, onClick = { onNavigate(item.route) })
        }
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
