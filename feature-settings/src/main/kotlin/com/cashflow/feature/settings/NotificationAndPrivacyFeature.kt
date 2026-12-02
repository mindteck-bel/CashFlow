package com.cashflow.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cashflow.core.backup.BackupSnapshotStore
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.repository.SmsDataPurgeResult
import com.cashflow.core.repository.SmsDataPurgeStore
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.settings.NotificationPreferencesState
import com.cashflow.core.settings.SmartAssistantMode
import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationSourceCategory
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.WallClock
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.permissions.NotificationAccessRestrictedSettingsCard
import com.cashflow.core.ui.permissions.NotificationAccessStatusRow
import com.cashflow.core.ui.permissions.rememberNotificationAccessController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

// --- Screen 22: Notification Preferences ---

@HiltViewModel
class NotificationPreferencesViewModel @Inject constructor(
    private val appPreferencesStore: AppPreferencesStore,
) : ViewModel() {

    val state: StateFlow<NotificationPreferencesState> = appPreferencesStore.notifications
    val capturePreferences: StateFlow<NotificationCapturePreferences> = appPreferencesStore.notificationCapture

    fun setCaptureCategoryEnabled(category: NotificationSourceCategory, enabled: Boolean) {
        appPreferencesStore.setNotificationCategoryEnabled(category, enabled)
    }

    fun selectSmartAssistantMode(mode: SmartAssistantMode) {
        appPreferencesStore.setSmartAssistantMode(mode)
    }

    fun setNewTransactionAlerts(enabled: Boolean) {
        appPreferencesStore.updateNotifications { it.copy(newTransactionAlerts = enabled) }
    }

    fun setPendingClarificationAlerts(enabled: Boolean) {
        appPreferencesStore.updateNotifications { it.copy(pendingClarificationAlerts = enabled) }
    }

    fun setUpcomingSubscriptionAlerts(enabled: Boolean) {
        appPreferencesStore.updateNotifications { it.copy(upcomingSubscriptionAlerts = enabled) }
    }

    fun setEmiReminderAlerts(enabled: Boolean) {
        appPreferencesStore.updateNotifications { it.copy(emiReminderAlerts = enabled) }
    }

    fun setBudgetWarningAlerts(enabled: Boolean) {
        appPreferencesStore.updateNotifications { it.copy(budgetWarningAlerts = enabled) }
    }

    fun setMonthlySummaryAlerts(enabled: Boolean) {
        appPreferencesStore.updateNotifications { it.copy(monthlySummaryAlerts = enabled) }
    }
}

@Composable
fun NotificationPreferencesScreen(
    onBack: () -> Unit,
    viewModel: NotificationPreferencesViewModel = hiltViewModel(),
) {
    val prefs by viewModel.state.collectAsStateWithLifecycle()
    val capturePrefs by viewModel.capturePreferences.collectAsStateWithLifecycle()
    val notificationAccessController = rememberNotificationAccessController()
    val accessState = notificationAccessController.state
    val context = LocalContext.current
    val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    FeatureShellScreen(
        title = "Notifications",
        onBack = onBack,
    ) {
        item(key = "permission_status") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Android Notification Permission",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = if (notificationsGranted) "Granted" else "Denied",
                            containerColor = if (notificationsGranted) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            contentColor = if (notificationsGranted) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                        )
                    }
                    Text(
                        text = if (notificationsGranted) {
                            "CashFlow can deliver local, battery-friendly notifications on this device."
                        } else {
                            "POST_NOTIFICATIONS is currently denied. CashFlow will silently queue updates in-app without crashing."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "lockscreen_redaction") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Text(
                        text = "Lock-Screen Privacy Redaction",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Every CashFlow notification uses VISIBILITY_SECRET with a redacted public placeholder. " +
                            "Amounts, merchants, and account details are never shown while your device or vault is locked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "capture_access_header") {
            CashFlowSectionHeader(title = "Financial Notification Capture")
        }

        item(key = "capture_access_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    NotificationAccessStatusRow(
                        label = "Financial Notification Access",
                        enabled = accessState.isEnabled,
                    )
                    Text(
                        text = "CashFlow listens only to allowlisted bank, UPI, wallet, and SMS app notifications locally on-device. Personal chat apps are never inspected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = notificationAccessController.openNotificationAccessSettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (accessState.isEnabled) {
                                "Manage Notification Access"
                            } else {
                                "Open Notification Access Settings"
                            },
                        )
                    }
                    NotificationSourceCategory.entries.forEach { category ->
                        NotificationToggleRow(
                            title = category.title,
                            subtitle = category.description,
                            checked = category in capturePrefs.enabledCategories,
                            onCheckedChange = { enabled ->
                                viewModel.setCaptureCategoryEnabled(category, enabled)
                            },
                        )
                    }
                }
            }
        }

        if (accessState.showRestrictedSettingsCard) {
            item(key = "capture_restricted_settings_card") {
                NotificationAccessRestrictedSettingsCard(
                    state = accessState,
                    onOpenAppInfo = notificationAccessController.openAppInfoSettings,
                    onOpenNotificationSettings = notificationAccessController.openNotificationAccessSettings,
                )
            }
        }

        item(key = "assistant_mode_header") {
            CashFlowSectionHeader(title = "Review alert mode")
        }

        item(key = "assistant_mode_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    SmartAssistantMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                        ) {
                            RadioButton(
                                selected = prefs.smartAssistantMode == mode,
                                onClick = { viewModel.selectSmartAssistantMode(mode) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "categories_header") {
            CashFlowSectionHeader(title = "Notification Categories")
        }

        item(key = "category_toggles") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md)) {
                    NotificationToggleRow(
                        title = "New Transactions",
                        subtitle = "Alert when a financial transaction notification is parsed and recorded locally",
                        checked = prefs.newTransactionAlerts,
                        onCheckedChange = viewModel::setNewTransactionAlerts,
                    )
                    NotificationToggleRow(
                        title = "Pending Clarifications",
                        subtitle = "Prompt when a transaction needs category or transfer confirmation",
                        checked = prefs.pendingClarificationAlerts,
                        onCheckedChange = viewModel::setPendingClarificationAlerts,
                    )
                    NotificationToggleRow(
                        title = "Upcoming Subscriptions",
                        subtitle = "Advance reminders before active recurring charges renew",
                        checked = prefs.upcomingSubscriptionAlerts,
                        onCheckedChange = viewModel::setUpcomingSubscriptionAlerts,
                    )
                    NotificationToggleRow(
                        title = "EMI & Mandate Reminders",
                        subtitle = "Advance alerts for upcoming loan EMIs and auto-debits",
                        checked = prefs.emiReminderAlerts,
                        onCheckedChange = viewModel::setEmiReminderAlerts,
                    )
                    NotificationToggleRow(
                        title = "Budget Threshold Warnings",
                        subtitle = "Notify once when a monthly budget hits 80% or 100%",
                        checked = prefs.budgetWarningAlerts,
                        onCheckedChange = viewModel::setBudgetWarningAlerts,
                    )
                    NotificationToggleRow(
                        title = "Monthly Financial Summaries",
                        subtitle = "Local-only month-end cash flow recap notification",
                        checked = prefs.monthlySummaryAlerts,
                        onCheckedChange = viewModel::setMonthlySummaryAlerts,
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xxs),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// --- Screen 25: Privacy & Data Management ---

data class PrivacyDataUiState(
    val isLoading: Boolean = false,
    val isReauthFresh: Boolean = false,
    val recordCounts: Map<String, Int> = emptyMap(),
    val smsPurgePreview: SmsDataPurgeResult? = null,
    val isSmsPurgePreviewLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class PrivacyAndDataViewModel @Inject constructor(
    private val backupSnapshotStore: BackupSnapshotStore,
    private val smsAuditRepository: SmsAuditRepository,
    private val smsDataPurgeStore: SmsDataPurgeStore,
    private val vaultSessionManager: VaultSessionManager,
    private val securityEventLogger: SecurityEventLogger,
    private val dispatchers: DispatcherProvider,
    private val appPreferencesStore: AppPreferencesStore,
    private val wallClock: WallClock,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PrivacyDataUiState())
    val uiState: StateFlow<PrivacyDataUiState> = _uiState.asStateFlow()
    val contactMatchingEnabled: StateFlow<Boolean> = appPreferencesStore.contactMatchingEnabled
    val allowScreenCapture: StateFlow<Boolean> = appPreferencesStore.allowScreenCapture

    init {
        refresh()
    }

    fun setContactMatchingEnabled(enabled: Boolean) {
        appPreferencesStore.setContactMatchingEnabled(enabled)
        _uiState.update {
            it.copy(
                statusMessage = if (enabled) {
                    "Local contact matching turned on for incoming UPI payments."
                } else {
                    "Local contact matching turned off."
                },
                errorMessage = null,
            )
        }
    }

    fun setAllowScreenCapture(enabled: Boolean) {
        appPreferencesStore.setAllowScreenCapture(enabled)
        _uiState.update {
            it.copy(
                statusMessage = if (enabled) {
                    "Screen capture allowed. Screenshots and Recents previews can include vault contents."
                } else {
                    "Screen capture blocked again (default). Screenshots and Recents previews stay protected."
                },
                errorMessage = null,
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isReauthFresh = vaultSessionManager.isReauthFresh()) }
            val counts = withContext(dispatchers.io) {
                runCatching {
                    backupSnapshotStore.captureSnapshot(includeSmsHistory = true).recordCounts()
                }.getOrDefault(emptyMap())
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isReauthFresh = vaultSessionManager.isReauthFresh(),
                    recordCounts = counts,
                )
            }
        }
    }

    fun requestReauthForWipe() {
        vaultSessionManager.requestReauth("Confirm your identity before wiping local financial data")
    }

    fun requestReauthForSmsPurge() {
        vaultSessionManager.requestReauth("Confirm your identity before clearing imported SMS data")
    }

    fun loadSmsPurgePreview() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSmsPurgePreviewLoading = true, smsPurgePreview = null) }
            val preview = withContext(dispatchers.io) {
                runCatching { smsDataPurgeStore.previewSmsImportedDataPurge() }.getOrNull()
            }
            _uiState.update {
                it.copy(
                    isSmsPurgePreviewLoading = false,
                    smsPurgePreview = preview,
                    errorMessage = if (preview == null) {
                        "Could not preview imported SMS data counts."
                    } else {
                        it.errorMessage
                    },
                )
            }
        }
    }

    fun clearSmsPurgePreview() {
        _uiState.update { it.copy(smsPurgePreview = null, isSmsPurgePreviewLoading = false) }
    }

    fun purgeRedactedSmsSnippets() {
        viewModelScope.launch {
            val cleared = withContext(dispatchers.io) {
                smsAuditRepository.purgeRedactedSnippets()
            }
            _uiState.update {
                it.copy(
                    statusMessage = "Cleared redacted SMS snippets from $cleared audit record(s).",
                    errorMessage = null,
                )
            }
            refresh()
        }
    }

    fun purgeSmsImportedData() {
        if (!vaultSessionManager.isReauthFresh()) {
            vaultSessionManager.requestReauth("Confirm your identity before clearing imported SMS data.")
            _uiState.update {
                it.copy(errorMessage = "Verify your identity first before clearing imported SMS data.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val result = withContext(dispatchers.io) {
                runCatching {
                    val summary = smsDataPurgeStore.purgeSmsImportedDataAtomic(wallClock.nowEpochMs())
                    securityEventLogger.log(
                        eventType = SecurityEventType.DATA_WIPED,
                        severity = SecurityEventSeverity.WARNING,
                        detailCode = "USER_CONFIRMED_SMS_DATA_PURGE",
                    )
                    summary
                }
            }
            if (result.isSuccess) {
                val summary = result.getOrThrow()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Cleared ${summary.deletedTransactionCount} imported transaction(s) and " +
                            "${summary.deletedSmsMessageCount} alert record(s). " +
                            "Your manual entries, accounts, budgets, goals, and rules were kept.",
                        errorMessage = null,
                    )
                }
                refresh()
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message ?: "Could not clear imported SMS data.",
                    )
                }
            }
        }
    }

    fun wipeAllLocalData(confirmationPhrase: String) {
        if (!vaultSessionManager.isReauthFresh()) {
            vaultSessionManager.requestReauth("Confirm your identity before wiping local financial data.")
            _uiState.update {
                it.copy(errorMessage = "Verify your identity first before wiping local financial data.")
            }
            return
        }
        if (confirmationPhrase.trim() != WIPE_CONFIRMATION_PHRASE) {
            _uiState.update {
                it.copy(errorMessage = "Type \"$WIPE_CONFIRMATION_PHRASE\" exactly to confirm irreversible wipe.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val result = withContext(dispatchers.io) {
                runCatching {
                    backupSnapshotStore.wipeAllFinancialDataAtomically()
                    securityEventLogger.log(
                        eventType = SecurityEventType.DATA_WIPED,
                        severity = SecurityEventSeverity.CRITICAL,
                        detailCode = "USER_CONFIRMED_LOCAL_WIPE",
                    )
                }
            }
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "All local financial records have been securely wiped.",
                        errorMessage = null,
                    )
                }
                refresh()
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message ?: "Vault wipe failed.",
                    )
                }
            }
        }
    }

    companion object {
        const val WIPE_CONFIRMATION_PHRASE = "DELETE ALL"
    }
}

@Composable
fun PrivacyAndDataManagementScreen(
    onBack: () -> Unit,
    onOpenSmsImport: () -> Unit = {},
    viewModel: PrivacyAndDataViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val contactMatchingEnabled by viewModel.contactMatchingEnabled.collectAsStateWithLifecycle()
    val allowScreenCapture by viewModel.allowScreenCapture.collectAsStateWithLifecycle()
    val notificationAccessController = rememberNotificationAccessController()
    val readSmsController = com.cashflow.core.ui.permissions.rememberReadSmsPermissionController()
    val accessState = notificationAccessController.state
    val context = LocalContext.current
    var hasContactsPermission by rememberSaveable {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasContactsPermission = granted
        viewModel.setContactMatchingEnabled(granted)
    }
    var wipeConfirmation by rememberSaveable { mutableStateOf("") }
    var showSmsPurgeDialog by rememberSaveable { mutableStateOf(false) }
    var showScreenCaptureConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(showSmsPurgeDialog) {
        if (showSmsPurgeDialog) {
            viewModel.loadSmsPurgePreview()
        } else {
            viewModel.clearSmsPurgePreview()
        }
    }

    if (showScreenCaptureConfirm) {
        AlertDialog(
            onDismissRequest = { showScreenCaptureConfirm = false },
            title = { Text("Allow screen capture?") },
            text = {
                Text(
                    "CashFlow blocks screenshots and Recents thumbnails by default so vault balances " +
                        "and transactions stay private. Enabling this lets Android capture the app screen, " +
                        "including while the vault is unlocked. You can turn it off again anytime.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showScreenCaptureConfirm = false
                        viewModel.setAllowScreenCapture(true)
                    },
                ) {
                    Text("Allow screen capture")
                }
            },
            dismissButton = {
                TextButton(onClick = { showScreenCaptureConfirm = false }) {
                    Text("Keep protected")
                }
            },
        )
    }

    if (showSmsPurgeDialog) {
        val preview = state.smsPurgePreview
        AlertDialog(
            onDismissRequest = { showSmsPurgeDialog = false },
            title = { Text("Clear imported SMS & alert data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This deletes all transactions, balance snapshots, and pending reviews created from SMS or notifications, " +
                            "and recomputes your account balances. Your manual transactions, accounts, categories, budgets, goals, subscriptions, and custom rules stay untouched.",
                    )
                    when {
                        state.isSmsPurgePreviewLoading -> {
                            Text("Counting records that will be removed…")
                        }
                        preview != null -> {
                            Text(
                                "Will remove:\n" +
                                    "• ${preview.deletedTransactionCount} imported transaction(s)\n" +
                                    "• ${preview.deletedSmsMessageCount} SMS / alert record(s)\n" +
                                    "• ${preview.deletedProcessingHistoryCount} processing history record(s)\n" +
                                    "• ${preview.deletedSmsBalanceSnapshotCount} SMS balance snapshot(s)\n" +
                                    "• ${preview.deletedClarificationCount} pending clarification(s)\n" +
                                    "Then recompute balances for ${preview.reconciledAccountCount} account(s).",
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSmsPurgeDialog = false
                        viewModel.purgeSmsImportedData()
                    },
                    enabled = !state.isSmsPurgePreviewLoading,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Clear Imported Data")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSmsPurgeDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    LaunchedEffect(Unit) {
        viewModel.refresh()
        notificationAccessController.refresh()
        readSmsController.refresh()
        hasContactsPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    FeatureShellScreen(
        title = "Privacy & Data",
        onBack = onBack,
    ) {
        if (state.statusMessage != null) {
            item(key = "privacy_status") {
                CashFlowCard {
                    Text(
                        text = state.statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (state.errorMessage != null) {
            item(key = "privacy_error") {
                CashFlowCard {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        item(key = "offline_guarantee") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Offline by design",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = "0 Network Perms",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Text(
                        text = "CashFlow has zero internet, analytics, or background SMS permissions. All data stays encrypted on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "notification_access_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Live alert capture",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    NotificationAccessStatusRow(
                        label = "Notification access",
                        enabled = accessState.isEnabled,
                    )
                    Text(
                        text = "Reads new bank, UPI, card, and SMS notifications on this device. Chat apps, OTPs, and promos are ignored.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = notificationAccessController.openNotificationAccessSettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (accessState.isEnabled) {
                                "Manage notification access"
                            } else {
                                "Turn on notification access"
                            },
                        )
                    }
                }
            }
        }

        item(key = "past_sms_import_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Import past SMS",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    NotificationAccessStatusRow(
                        label = "SMS read access (optional)",
                        enabled = readSmsController.state.isGranted,
                    )
                    Text(
                        text = "Only asked if you choose to scan past bank and UPI messages. Read-only and processed on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenSmsImport,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Import past SMS")
                    }
                }
            }
        }

        item(key = "contact_matching_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    NotificationToggleRow(
                        title = "Match contacts for UPI names",
                        subtitle = "Optional and off by default. Uses phone numbers and names from your contacts on this phone to show friendly names for UPI payments. Never uploaded.",
                        checked = contactMatchingEnabled && hasContactsPermission,
                        onCheckedChange = { wantEnabled ->
                            if (!wantEnabled) {
                                viewModel.setContactMatchingEnabled(false)
                            } else if (hasContactsPermission) {
                                viewModel.setContactMatchingEnabled(true)
                            } else {
                                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }
                        },
                    )
                }
            }
        }

        item(key = "screen_capture_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    NotificationToggleRow(
                        title = "Allow Screen Capture",
                        subtitle = "Off by default. Blocks screenshots and Recents previews so vault contents stay private. Only enable if you need to capture the screen.",
                        checked = allowScreenCapture,
                        onCheckedChange = { wantEnabled ->
                            if (!wantEnabled) {
                                viewModel.setAllowScreenCapture(false)
                            } else {
                                showScreenCaptureConfirm = true
                            }
                        },
                    )
                }
            }
        }

        if (accessState.showRestrictedSettingsCard) {
            item(key = "notification_restricted_settings_card") {
                NotificationAccessRestrictedSettingsCard(
                    state = accessState,
                    onOpenAppInfo = notificationAccessController.openAppInfoSettings,
                    onOpenNotificationSettings = notificationAccessController.openNotificationAccessSettings,
                )
            }
        }

        item(key = "local_counts_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Local Encrypted Records",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        OutlinedButton(onClick = viewModel::refresh) {
                            Text("Refresh")
                        }
                    }
                    val summaryEntries = listOf(
                        "Accounts" to (state.recordCounts["accounts"] ?: 0),
                        "Transactions" to (state.recordCounts["transactions"] ?: 0),
                        "Categories" to (state.recordCounts["categories"] ?: 0),
                        "Merchants" to (state.recordCounts["merchants"] ?: 0),
                        "Subscriptions" to (state.recordCounts["subscriptions"] ?: 0),
                        "Budgets" to (state.recordCounts["budgets"] ?: 0),
                        "Financial Goals" to (state.recordCounts["goals"] ?: 0),
                        "SMS Audit Entries" to (state.recordCounts["smsMessages"] ?: 0),
                    )
                    summaryEntries.forEach { (label, count) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = count.toString(),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }
            }
        }

        item(key = "sms_snippet_purge") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "SMS Audit Snippet Retention",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Purge optional redacted preview snippets from SMS audit rows while keeping deduplication hashes and parsed transactions intact.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = viewModel::purgeRedactedSmsSnippets,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear Redacted SMS Snippets")
                    }
                }
            }
        }

        item(key = "sms_imported_data_purge") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Clear Imported SMS & Alert Data",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Removes transactions, balance snapshots, and alert logs imported from SMS or notifications and recalculates account balances. " +
                            "Manual transactions, accounts, budgets, goals, subscriptions, and rules are kept.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.isReauthFresh) {
                        OutlinedButton(
                            onClick = viewModel::requestReauthForSmsPurge,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Verify Identity to Clear Imported Data")
                        }
                    }
                    OutlinedButton(
                        onClick = { showSmsPurgeDialog = true },
                        enabled = state.isReauthFresh && !state.isLoading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear Imported SMS Data")
                    }
                }
            }
        }

        item(key = "secure_wipe_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Secure Local Vault Wipe",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "Permanently deletes all local accounts, transactions, merchants, subscriptions, budgets, goals, and SMS audit logs. " +
                            "Export an encrypted .cfbk backup first if you want a copy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.isReauthFresh) {
                        OutlinedButton(
                            onClick = viewModel::requestReauthForWipe,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Verify Identity to Unlock Wipe")
                        }
                    }
                    OutlinedTextField(
                        value = wipeConfirmation,
                        onValueChange = { wipeConfirmation = it },
                        label = { Text("Type \"${PrivacyAndDataViewModel.WIPE_CONFIRMATION_PHRASE}\" to confirm") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            viewModel.wipeAllLocalData(wipeConfirmation)
                            wipeConfirmation = ""
                        },
                        enabled = state.isReauthFresh && !state.isLoading,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("Wipe All Local Financial Data")
                    }
                }
            }
        }
    }
}

