package com.cashflow.feature.clarification

import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ClarificationViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.clarificationNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
) {
    composable<CashFlowRoute.PendingClarifications> {
        FeatureShellScreen(
            title = "Pending Clarifications",
            subtitle = "Unidentified or medium-confidence transactions awaiting quick categorization via actionable heads-up notifications or this in-app sheet.",
            badgeLabel = "Screen 11 • Smart Assistant",
            onBack = onBack,
        ) {
            item {
                CashFlowEmptyView(
                    title = "All caught up",
                    subtitle = "No transactions currently need clarification.",
                    actionLabel = "Preview Clarification Sheet",
                    onAction = { onNavigate(CashFlowRoute.SmartClarificationSheet("preview")) },
                )
            }
        }
    }
    composable<CashFlowRoute.SmartClarificationSheet> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.SmartClarificationSheet>()
        FeatureShellScreen(
            title = "Clarify Transaction",
            subtitle = "In-app clarification sheet for item ${args.clarificationId}. Uses actionable notifications without SYSTEM_ALERT_WINDOW.",
            badgeLabel = "Screen 12 • Clarification Sheet",
            onBack = onBack,
        )
    }
}
