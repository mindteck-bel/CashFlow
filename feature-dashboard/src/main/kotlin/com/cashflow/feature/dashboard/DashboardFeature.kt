package com.cashflow.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowHeroCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.MoneySentiment
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

data class DashboardSummaryUiState(
    val netSavings: Money = Money.zero(CurrencyCode.INR),
    val totalIncome: Money = Money.zero(CurrencyCode.INR),
    val totalExpenses: Money = Money.zero(CurrencyCode.INR),
    val pendingClarificationCount: Int = 0,
)

@HiltViewModel
class DashboardViewModel @Inject constructor() : ViewModel() {
    private val _uiState = MutableStateFlow(DashboardSummaryUiState())
    val uiState: StateFlow<DashboardSummaryUiState> = _uiState.asStateFlow()
}

fun NavGraphBuilder.dashboardNavGraph(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.HomeDashboard> {
        DashboardScreen(
            onNavigate = onNavigate,
            onLockVault = onLockVault,
        )
    }
}

@Composable
private fun DashboardScreen(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state = viewModel.uiState.value

    FeatureShellScreen(
        title = "CashFlow",
        subtitle = "Offline personal finance vault ready. All calculations use exact integer minor units.",
        badgeLabel = "Vault Active • Offline",
        onLockVault = onLockVault,
    ) {
        item(key = "hero_balance") {
            CashFlowHeroCard {
                CashFlowStatusBadge(
                    label = "Encrypted Local Ledger",
                    containerColor = Color.White.copy(alpha = 0.14f),
                    contentColor = Color.White,
                    icon = Icons.Rounded.Shield,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                Text(
                    text = "Net Savings (This Month)",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.78f),
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                MoneyText(
                    money = state.netSavings,
                    style = MaterialTheme.typography.displayMedium,
                    colorOverride = Color.White,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.lg),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Income",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                        MoneyText(
                            money = state.totalIncome,
                            sentiment = MoneySentiment.INCOME,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Expenses",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                        MoneyText(
                            money = state.totalExpenses,
                            sentiment = MoneySentiment.EXPENSE,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
        item(key = "quick_actions") {
            CashFlowSectionHeader(title = "Quick Access")
        }
        item(key = "shortcuts_card") {
            CashFlowCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                ) {
                    CashFlowTonalButton(
                        text = "Accounts",
                        onClick = { onNavigate(CashFlowRoute.AccountManagement) },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "Clarifications",
                        onClick = { onNavigate(CashFlowRoute.PendingClarifications) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                ) {
                    CashFlowTonalButton(
                        text = "Budgets & Goals",
                        onClick = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "Add Transaction",
                        onClick = { onNavigate(CashFlowRoute.AddTransaction()) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
