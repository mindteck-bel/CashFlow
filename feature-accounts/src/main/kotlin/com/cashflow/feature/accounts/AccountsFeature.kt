package com.cashflow.feature.accounts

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
class AccountsViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.accountsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
) {
    composable<CashFlowRoute.AccountManagement> {
        FeatureShellScreen(
            title = "Accounts",
            subtitle = "Savings, Salary, Credit Cards, Cash, and UPI-linked accounts with distinct calculated vs bank-reported balances.",
            badgeLabel = "Screen 16 • Accounts",
            onBack = onBack,
        ) {
            item {
                CashFlowEmptyView(
                    title = "No accounts added yet",
                    subtitle = "Accounts detected from financial SMS or added manually will appear here.",
                    actionLabel = "Preview Account Details",
                    onAction = { onNavigate(CashFlowRoute.AccountDetail("preview")) },
                )
            }
        }
    }
    composable<CashFlowRoute.AccountDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.AccountDetail>()
        FeatureShellScreen(
            title = "Account Details",
            subtitle = "Ledger and reported balance snapshot history for account ${args.accountId}.",
            badgeLabel = "Screen 17 • Account Details",
            onBack = onBack,
        )
    }
}
