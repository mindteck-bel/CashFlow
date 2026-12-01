package com.cashflow.feature.insights

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class InsightsViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.insightsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.FinancialInsights> {
        FeatureShellScreen(
            title = "Financial Insights",
            subtitle = "Deterministic local analytics across income vs expenses, categories, savings trends, and month-over-month deltas.",
            badgeLabel = "Screen 20 • Insights",
            onLockVault = onLockVault,
        ) {
            item {
                CashFlowTonalButton(
                    text = "Open Budgets & Goals",
                    onClick = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    composable<CashFlowRoute.BudgetsAndGoals> {
        FeatureShellScreen(
            title = "Budgets & Goals",
            subtitle = "Monthly category limits, approaching-limit warnings, and savings goals calculated with exact decimal math.",
            badgeLabel = "Screen 21 • Budgets & Goals",
            onBack = onBack,
        )
    }
}
