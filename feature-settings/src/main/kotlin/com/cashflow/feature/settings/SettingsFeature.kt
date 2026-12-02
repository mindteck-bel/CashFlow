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
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodPreferences
import com.cashflow.core.finance.FinancialPeriodResolver
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.settings.AppearancePreferences
import com.cashflow.core.settings.ThemeMode
import com.cashflow.core.ui.components.CashFlowSegmentedControl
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
    val financialPeriod: StateFlow<FinancialPeriodPreferences> = appPreferencesStore.financialPeriod

    fun setThemeMode(mode: ThemeMode) {
        appPreferencesStore.setThemeMode(mode)
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        appPreferencesStore.setDynamicColorEnabled(enabled)
    }

    fun setFinancialPeriodKind(kind: FinancialPeriodKind) {
        appPreferencesStore.updateFinancialPeriod { it.copy(kind = kind) }
    }

    fun setSalaryCycleStartDay(day: Int) {
        appPreferencesStore.updateFinancialPeriod {
            it.copy(salaryCycleStartDay = day.coerceIn(1, 28))
        }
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
    SettingsLink("Accounts", "Bank, card, cash, investments, and retirement", CashFlowRoute.AccountManagement),
    SettingsLink("Custom account types", "Your own account types, icons, and colours", CashFlowRoute.CustomAccountTypes),
    SettingsLink("Categories", "Income and expense categories", CashFlowRoute.CategoryManagement),
    SettingsLink("Saved payees", "Merchants and auto-categories", CashFlowRoute.MerchantManagement),
    SettingsLink("Budgets & Goals", "Spending limits and savings targets", CashFlowRoute.BudgetsAndGoals),
    SettingsLink("Live alerts & audit", "Notification access, allowed apps, and alert log", CashFlowRoute.SmsProcessingHistory),
    SettingsLink("Needs review", "Transactions waiting for a category", CashFlowRoute.PendingClarifications),
)

private val securityAndPrivacyLinks = listOf(
    SettingsLink("Notifications", "Allowed apps, alerts, and reminders", CashFlowRoute.NotificationPreferences),
    SettingsLink("App lock & Security", "PIN, fingerprint, auto-lock, and recovery key", CashFlowRoute.SecuritySettings),
    SettingsLink("Backup & Export", "Encrypted backups, CSV, and reports", CashFlowRoute.BackupAndRestore),
    SettingsLink("Privacy & Data", "Permissions, alert data, and reset", CashFlowRoute.PrivacyAndData),
)

fun formatAppVersionLabel(versionName: String, versionCode: Int): String {
    val cleanName = versionName.trim().removePrefix("v").removePrefix("V")
    return "v$cleanName ($versionCode)"
}

fun NavGraphBuilder.settingsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    appVersionName: String,
    appVersionCode: Int,
) {
    composable<CashFlowRoute.SettingsHub> {
        SettingsHomeScreen(
            onNavigate = onNavigate,
            onLockVault = onLockVault,
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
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
    appVersionName: String,
    appVersionCode: Int,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val financialPeriod by viewModel.financialPeriod.collectAsStateWithLifecycle()

    FeatureShellScreen(
        title = "Settings",
        onLockVault = onLockVault,
    ) {
        item(key = "vault_quick_lock") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "App lock",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Lock CashFlow right away.",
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
                        Text(text = "  Lock app")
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
                                text = "Dynamic color",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Use wallpaper colors on Android 12+.",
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

        item(key = "financial_period_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Financial period",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Default window for the Home dashboard summary.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CashFlowSegmentedControl(
                        options = FinancialPeriodKind.entries,
                        selected = financialPeriod.kind,
                        onSelected = viewModel::setFinancialPeriodKind,
                        label = { FinancialPeriodResolver.kindLabel(it) },
                    )
                    if (financialPeriod.kind == FinancialPeriodKind.SALARY_CYCLE) {
                        Text(
                            text = "Salary cycle starts on day ${financialPeriod.salaryCycleStartDay}",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                        ) {
                            listOf(1, 5, 15, 25, 28).forEach { day ->
                                FilterChip(
                                    selected = financialPeriod.salaryCycleStartDay == day,
                                    onClick = { viewModel.setSalaryCycleStartDay(day) },
                                    label = { Text(day.toString()) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "section_workspace") {
            CashFlowSectionHeader(title = "Finances")
        }

        items(financialWorkspaceLinks.size, key = { "fin_${financialWorkspaceLinks[it].title}" }, contentType = { "settings_link_row" }) { index ->
            val item = financialWorkspaceLinks[index]
            SettingsRowCard(item = item, onClick = { onNavigate(item.route) })
        }

        item(key = "section_security_privacy") {
            CashFlowSectionHeader(title = "Security & privacy")
        }

        items(securityAndPrivacyLinks.size, key = { "sec_${securityAndPrivacyLinks[it].title}" }, contentType = { "settings_link_row" }) { index ->
            val item = securityAndPrivacyLinks[index]
            SettingsRowCard(item = item, onClick = { onNavigate(item.route) })
        }

        item(key = "section_about") {
            CashFlowSectionHeader(title = "About")
        }

        item(key = "about_version_card") {
            CashFlowCard {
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
                            text = "CashFlow",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Offline personal finance vault",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CashFlowStatusBadge(
                        label = formatAppVersionLabel(appVersionName, appVersionCode),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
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
