package com.cashflow.feature.sms

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.sms.FinancialNotificationSourceCatalog
import com.cashflow.core.sms.NotificationAccessStateReducer
import com.cashflow.core.sms.NotificationAccessUiState
import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationSourceCategory
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.core.ui.permissions.NotificationAccessAndroidHelper
import com.cashflow.core.ui.permissions.NotificationAccessRestrictedSettingsCard
import com.cashflow.core.ui.permissions.NotificationAccessStatusRow
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class SmsHistoryUiState(
    val accessStatus: NotificationAccessStatus = NotificationAccessStatus(false),
    val accessUiState: NotificationAccessUiState = NotificationAccessStateReducer.initial(false),
    val capturePreferences: NotificationCapturePreferences = NotificationCapturePreferences(),
    val recentMessages: List<SmsMessageRecord> = emptyList(),
    val processingHistory: List<SmsProcessingHistoryRecord> = emptyList(),
    val purgedNotice: String? = null,
)

@HiltViewModel
class SmsHistoryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val smsAuditRepository: SmsAuditRepository,
    private val appPreferencesStore: AppPreferencesStore,
) : ViewModel() {

    private val _accessUiState = MutableStateFlow(
        NotificationAccessStateReducer.initial(
            NotificationAccessAndroidHelper.isNotificationAccessEnabled(appContext),
        ),
    )
    private val _purgedNotice = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SmsHistoryUiState> = combine(
        _accessUiState,
        appPreferencesStore.notificationCapture,
        smsAuditRepository.observeRecentMessages(limit = 100),
        smsAuditRepository.observeProcessingHistory(limit = 100),
        _purgedNotice,
    ) { accessState, capturePrefs, messages, history, notice ->
        SmsHistoryUiState(
            accessStatus = NotificationAccessStatus(accessState.isEnabled),
            accessUiState = accessState,
            capturePreferences = capturePrefs,
            recentMessages = messages,
            processingHistory = history,
            purgedNotice = notice,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val initialAccess = NotificationAccessStateReducer.initial(
                NotificationAccessAndroidHelper.isNotificationAccessEnabled(appContext),
            )
            SmsHistoryUiState(
                accessStatus = NotificationAccessStatus(initialAccess.isEnabled),
                accessUiState = initialAccess,
                capturePreferences = appPreferencesStore.notificationCapture.value,
            )
        },
    )

    fun refreshAccessStatus(sdkInt: Int = Build.VERSION.SDK_INT) {
        val enabled = NotificationAccessAndroidHelper.isNotificationAccessEnabled(appContext)
        _accessUiState.update { current ->
            NotificationAccessStateReducer.onLifecycleResume(
                state = current,
                isEnabled = enabled,
                sdkInt = sdkInt,
            )
        }
    }

    fun onOpenedNotificationSettings() {
        _accessUiState.update { current ->
            NotificationAccessStateReducer.onOpenedNotificationSettings(current)
        }
    }

    fun onOpenedAppInfoSettings() {
        _accessUiState.update { current ->
            NotificationAccessStateReducer.onOpenedAppInfoSettings(current)
        }
    }

    fun onLifecycleResume(sdkInt: Int = Build.VERSION.SDK_INT) {
        refreshAccessStatus(sdkInt)
    }

    fun setCategoryEnabled(category: NotificationSourceCategory, enabled: Boolean) {
        appPreferencesStore.setNotificationCategoryEnabled(category, enabled)
    }

    fun setPackageEnabled(packageName: String, enabled: Boolean) {
        appPreferencesStore.setNotificationPackageEnabled(packageName, enabled)
    }

    fun resetSourceDefaults() {
        appPreferencesStore.resetNotificationCaptureDefaults()
    }

    fun purgeRedactedSnippets() {
        viewModelScope.launch {
            val count = smsAuditRepository.purgeRedactedSnippets()
            _purgedNotice.value = "Purged $count redacted alert snippet(s); audit hashes retained."
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmsProcessingHistoryScreen(
    onBack: () -> Unit,
    viewModel: SmsHistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var expandedCategory by remember { mutableStateOf<NotificationSourceCategory?>(null) }

    val openNotificationSettings: () -> Unit = {
        viewModel.onOpenedNotificationSettings()
        NotificationAccessAndroidHelper.openNotificationListenerSettings(context)
    }

    val openAppInfoSettings: () -> Unit = {
        viewModel.onOpenedAppInfoSettings()
        NotificationAccessAndroidHelper.openAppDetailsSettings(context)
    }

    LaunchedEffect(context) {
        viewModel.refreshAccessStatus()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onLifecycleResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val historyBySmsId = state.processingHistory.associateBy { it.smsMessageId }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.navigationBars,
        topBar = {
            TopAppBar(
                title = { Text("Alert Capture & Audit") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::purgeRedactedSnippets) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear snippets")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item(key = "notification_access_banner", contentType = "notification_access_banner") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (state.accessStatus.notificationAccessEnabled) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CashFlowTheme.spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                            Text(
                                text = if (state.accessStatus.notificationAccessEnabled) {
                                    "Notification Access Active"
                                } else {
                                    "Automatic Transaction Capture is Off"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "CashFlow listens only to allowlisted bank, UPI, wallet, and SMS app transaction notifications completely offline on your device. Personal chat apps are never inspected, and the app uses zero SMS or internet permissions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        NotificationAccessStatusRow(
                            label = "Financial Notification Access",
                            enabled = state.accessStatus.notificationAccessEnabled,
                        )
                        Button(onClick = openNotificationSettings) {
                            Text(
                                if (state.accessStatus.notificationAccessEnabled) {
                                    "Manage Notification Access"
                                } else {
                                    "Open Notification Access"
                                },
                            )
                        }
                    }
                }
            }

            if (state.accessUiState.showRestrictedSettingsCard) {
                item(key = "notification_restricted_settings_card", contentType = "notification_restricted_settings_card") {
                    NotificationAccessRestrictedSettingsCard(
                        state = state.accessUiState,
                        onOpenAppInfo = openAppInfoSettings,
                        onOpenNotificationSettings = openNotificationSettings,
                    )
                }
            }

            item(key = "allowed_sources_card", contentType = "allowed_sources_card") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CashFlowTheme.spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Tune, contentDescription = null)
                                Text(
                                    text = "Allowed Notification Sources",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            TextButton(onClick = viewModel::resetSourceDefaults) {
                                Text("Reset")
                            }
                        }
                        Text(
                            text = "Choose which financial & SMS app categories CashFlow may parse. Personal chat and social apps (WhatsApp, Telegram, Signal, Instagram) are permanently excluded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        NotificationSourceCategory.entries.forEachIndexed { index, category ->
                            if (index > 0) HorizontalDivider()
                            val categoryEnabled = category in state.capturePreferences.enabledCategories
                            val sourcesInCategory = remember(category) {
                                FinancialNotificationSourceCatalog.sourcesByCategory(category)
                            }
                            val enabledCount = sourcesInCategory.count { src ->
                                state.capturePreferences.isPackageAllowed(src.packageName)
                            }
                            val isExpanded = expandedCategory == category

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = category.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${category.description} ($enabledCount/${sourcesInCategory.size} apps)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            expandedCategory = if (isExpanded) null else category
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (isExpanded) {
                                                Icons.Rounded.ExpandLess
                                            } else {
                                                Icons.Rounded.ExpandMore
                                            },
                                            contentDescription = if (isExpanded) "Collapse apps" else "Expand apps",
                                        )
                                    }
                                    Switch(
                                        checked = categoryEnabled,
                                        onCheckedChange = { checked ->
                                            viewModel.setCategoryEnabled(category, checked)
                                        },
                                    )
                                }

                                if (isExpanded) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        sourcesInCategory.forEach { source ->
                                            val pkgEnabled = source.packageName !in state.capturePreferences.disabledPackages
                                            FilterChip(
                                                selected = categoryEnabled && pkgEnabled,
                                                enabled = categoryEnabled,
                                                onClick = {
                                                    viewModel.setPackageEnabled(source.packageName, !pkgEnabled)
                                                },
                                                label = { Text(source.displayName) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "capture_modes_info_card", contentType = "capture_modes_info_card") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CashFlowTheme.spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null)
                            Text(
                                text = "Real-Time Capture, Manual Entry & Backups",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "To protect your privacy and avoid invasive SMS inbox permissions, CashFlow does not read past SMS threads. New bank and UPI alerts are captured in real time via Notification Access, older entries can be logged manually anytime, and existing CashFlow data can be restored from an encrypted .cfbk backup in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            state.purgedNotice?.let { notice ->
                item {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            item {
                Text(
                    text = "Local Audit Log (${state.recentMessages.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.recentMessages.isEmpty()) {
                item {
                    CashFlowEmptyView(
                        title = "No financial alerts audited yet",
                        subtitle = "Allowlisted bank, UPI, and SMS transaction alerts processed on-device appear here with minimal redacted metadata.",
                    )
                }
            } else {
                items(
                    items = state.recentMessages,
                    key = { it.id },
                    contentType = { "sms_audit_row" },
                ) { msg ->
                    val hist = historyBySmsId[msg.id]
                    SmsAuditRow(message = msg, history = hist)
                }
            }

            item { Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xxl)) }
        }
    }
}

@Composable
private fun SmsAuditRow(
    message: SmsMessageRecord,
    history: SmsProcessingHistoryRecord?,
) {
    val formattedTime = Instant.ofEpochMilli(message.receivedAtEpochMs)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd MMM, HH:mm", Locale.ENGLISH))

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null)
                    Text(
                        text = buildString {
                            append(message.senderAddress)
                            message.maskedAccountSuffix?.let { append(" ••••$it") }
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = message.classificationOutcome.name.replace('_', ' '),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = message.redactedSnippet ?: "Snippet purged (SHA-256 hash retained for deduplication)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = history?.parserRuleId ?: history?.status?.name.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

fun NavGraphBuilder.smsNavGraph(
    onBack: () -> Unit,
) {
    composable<CashFlowRoute.SmsProcessingHistory> {
        SmsProcessingHistoryScreen(onBack = onBack)
    }
}
