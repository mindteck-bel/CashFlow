package com.cashflow.feature.subscriptions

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
class SubscriptionsViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.subscriptionsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.SubscriptionDashboard> {
        FeatureShellScreen(
            title = "Subscriptions",
            subtitle = "Recurring payment detection with mandatory user approval before tracking.",
            badgeLabel = "Screen 14 • Subscriptions",
            onLockVault = onLockVault,
        ) {
            item {
                CashFlowEmptyView(
                    title = "No active subscriptions",
                    subtitle = "Detected recurring patterns and manual subscriptions will appear here.",
                    actionLabel = "Preview Subscription Details",
                    onAction = { onNavigate(CashFlowRoute.SubscriptionDetail("preview")) },
                )
            }
        }
    }
    composable<CashFlowRoute.SubscriptionDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.SubscriptionDetail>()
        FeatureShellScreen(
            title = "Subscription Details",
            subtitle = "Schedule, payment history, and reminder configuration for ${args.subscriptionId}.",
            badgeLabel = "Screen 15 • Details",
            onBack = onBack,
        )
    }
}
