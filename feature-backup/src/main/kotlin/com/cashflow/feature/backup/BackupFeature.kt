package com.cashflow.feature.backup

import androidx.lifecycle.ViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor() : ViewModel()

fun NavGraphBuilder.backupNavGraph(
    onBack: () -> Unit,
) {
    composable<CashFlowRoute.BackupAndRestore> {
        FeatureShellScreen(
            title = "Backup & Restore",
            subtitle = "Password-protected and recovery-key encrypted local backups (.cfbk), CSV exports, and monthly reports via Storage Access Framework. Step-up re-authentication required.",
            badgeLabel = "Screen 24 • Encrypted Backup",
            onBack = onBack,
        )
    }
}
