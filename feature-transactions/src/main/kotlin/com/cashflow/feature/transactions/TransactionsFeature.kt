package com.cashflow.feature.transactions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class TransactionsViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.transactionsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.TransactionList> {
        FeatureShellScreen(
            title = "Transactions",
            subtitle = "Automatic SMS and manual ledger with status indicators, filters, and duplicate guards.",
            badgeLabel = "Screen 7 • Transactions",
            onLockVault = onLockVault,
        ) {
            item {
                CashFlowEmptyView(
                    title = "No transactions yet",
                    subtitle = "Transactions parsed from SMS or entered manually will appear here.",
                    actionLabel = "Add Transaction",
                    onAction = { onNavigate(CashFlowRoute.AddTransaction()) },
                )
            }
        }
    }
    composable<CashFlowRoute.TransactionDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.TransactionDetail>()
        FeatureShellScreen(
            title = "Transaction Details",
            subtitle = "Full audit record for transaction ${args.transactionId}.",
            badgeLabel = "Screen 8 • Details",
            onBack = onBack,
        ) {
            item {
                CashFlowPrimaryButton(
                    text = "Edit Transaction",
                    onClick = { onNavigate(CashFlowRoute.EditTransaction(args.transactionId)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    composable<CashFlowRoute.AddTransaction> {
        FeatureShellScreen(
            title = "Add Transaction",
            subtitle = "Decimal-safe manual transaction entry with account, category, and merchant selection.",
            badgeLabel = "Screen 9 • Add",
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.EditTransaction> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.EditTransaction>()
        FeatureShellScreen(
            title = "Edit Transaction",
            subtitle = "Modify transaction ${args.transactionId} and optionally save a local merchant rule.",
            badgeLabel = "Screen 10 • Edit",
            onBack = onBack,
        )
    }
}
