package com.cashflow.feature.sms

import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SmsHistoryViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.smsNavGraph(
    onBack: () -> Unit,
) {
    composable<CashFlowRoute.SmsProcessingHistory> {
        FeatureShellScreen(
            title = "SMS Processing History",
            subtitle = "Event-driven BroadcastReceiver + WorkManager audit trail with minimal redacted retention. Zero persistent background services.",
            badgeLabel = "Screen 13 • Local SMS Engine",
            onBack = onBack,
        ) {
            item {
                CashFlowEmptyView(
                    title = "No SMS messages processed yet",
                    subtitle = "Incoming financial SMS and explicit historical imports will be audited here locally.",
                )
            }
        }
    }
}
