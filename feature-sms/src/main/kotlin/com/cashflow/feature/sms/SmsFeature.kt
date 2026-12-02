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
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.sms.FinancialNotificationSourceCatalog
import com.cashflow.core.sms.HistoricalImportRange
import com.cashflow.core.sms.HistoricalImportRangeResolution
import com.cashflow.core.sms.HistoricalImportRangeResolver
import com.cashflow.core.sms.NotificationAccessStateReducer
import com.cashflow.core.sms.NotificationAccessUiState
import com.cashflow.core.sms.NotificationCapturePreferences
import com.cashflow.core.sms.NotificationSourceCategory
import com.cashflow.core.time.WallClock
import com.cashflow.core.ui.components.CashFlowDatePickerField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.core.ui.permissions.NotificationAccessAndroidHelper
import com.cashflow.core.ui.permissions.NotificationAccessRestrictedSettingsCard
import com.cashflow.core.ui.permissions.NotificationAccessStatusRow
import com.cashflow.core.ui.permissions.ReadSmsRestrictedSettingsCard
import com.cashflow.core.ui.permissions.rememberReadSmsPermissionController
import com.cashflow.feature.sms.worker.HistoricalImportProgress
import com.cashflow.feature.sms.worker.HistoricalSmsImportWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
    val selectedImportRange: HistoricalImportRange = HistoricalImportRange.LAST_90_DAYS,
    val customFromIso: String = "",
    val customToIso: String = "",
    val rangeErrorMessage: String? = null,
    val importProgress: HistoricalImportProgress = HistoricalImportProgress(),
    val recentMessages: List<SmsMessageRecord> = emptyList(),
    val processingHistory: List<SmsProcessingHistoryRecord> = emptyList(),
    val purgedNotice: String? = null,
)

private data class ImportSelectionState(
    val range: HistoricalImportRange = HistoricalImportRange.LAST_90_DAYS,
    val customFromIso: String = "",
    val customToIso: String = "",
    val rangeErrorMessage: String? = null,
)

@HiltViewModel
class SmsHistoryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val smsAuditRepository: SmsAuditRepository,
    private val appPreferencesStore: AppPreferencesStore,
    private val wallClock: WallClock,
) : ViewModel() {

    private val _accessUiState = MutableStateFlow(
        NotificationAccessStateReducer.initial(
            NotificationAccessAndroidHelper.isNotificationAccessEnabled(appContext),
        ),
    )
    private val _importSelection = MutableStateFlow(ImportSelectionState())
    private val _purgedNotice = MutableStateFlow<String?>(null)

    private val workProgressFlow: Flow<HistoricalImportProgress> = runCatching {
        WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWorkFlow(HistoricalSmsImportWorker.UNIQUE_WORK_NAME)
            .map { infos -> mapWorkInfoToProgress(infos.firstOrNull()) }
    }.getOrElse { flowOf(HistoricalImportProgress()) }

    private val importCombinedFlow = combine(
        _importSelection,
        workProgressFlow,
    ) { selection, progress -> selection to progress }

    private val auditCombinedFlow = combine(
        smsAuditRepository.observeRecentMessages(limit = 100),
        smsAuditRepository.observeProcessingHistory(limit = 100),
        _purgedNotice,
    ) { messages, history, notice -> Triple(messages, history, notice) }

    val uiState: StateFlow<SmsHistoryUiState> = combine(
        _accessUiState,
        appPreferencesStore.notificationCapture,
        importCombinedFlow,
        auditCombinedFlow,
    ) { accessState, capturePrefs, (selection, progress), (messages, history, notice) ->
        SmsHistoryUiState(
            accessStatus = NotificationAccessStatus(accessState.isEnabled),
            accessUiState = accessState,
            capturePreferences = capturePrefs,
            selectedImportRange = selection.range,
            customFromIso = selection.customFromIso,
            customToIso = selection.customToIso,
            rangeErrorMessage = selection.rangeErrorMessage,
            importProgress = progress,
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

    fun selectImportRange(range: HistoricalImportRange) {
        _importSelection.update { it.copy(range = range, rangeErrorMessage = null) }
    }

    fun setCustomDateRange(fromIso: String, toIso: String) {
        _importSelection.update {
            it.copy(
                range = HistoricalImportRange.CUSTOM,
                customFromIso = fromIso,
                customToIso = toIso,
                rangeErrorMessage = null,
            )
        }
    }

    fun validateImportRange(): Boolean {
        val current = _importSelection.value
        val resolved = HistoricalImportRangeResolver.resolveBounds(
            range = current.range,
            nowEpochMs = wallClock.nowEpochMs(),
            customFromIso = current.customFromIso,
            customToIso = current.customToIso,
        )
        return when (resolved) {
            is HistoricalImportRangeResolution.Valid -> {
                _importSelection.update { it.copy(rangeErrorMessage = null) }
                true
            }
            is HistoricalImportRangeResolution.Invalid -> {
                _importSelection.update { it.copy(rangeErrorMessage = resolved.message) }
                false
            }
        }
    }

    fun startHistoricalImport() {
        if (!validateImportRange()) return
        val current = _importSelection.value
        val request = OneTimeWorkRequestBuilder<HistoricalSmsImportWorker>()
            .setInputData(
                HistoricalSmsImportWorker.inputData(
                    range = current.range,
                    customFromIso = current.customFromIso,
                    customToIso = current.customToIso,
                ),
            )
            .build()
        runCatching {
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                HistoricalSmsImportWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }.onFailure {
            _importSelection.update { state ->
                state.copy(rangeErrorMessage = "Could not start SMS import.")
            }
        }
    }

    fun cancelHistoricalImport() {
        runCatching {
            WorkManager.getInstance(appContext)
                .cancelUniqueWork(HistoricalSmsImportWorker.UNIQUE_WORK_NAME)
        }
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
            _purgedNotice.value = "Cleared $count message preview(s)."
        }
    }

    private fun mapWorkInfoToProgress(workInfo: WorkInfo?): HistoricalImportProgress {
        if (workInfo == null) return HistoricalImportProgress()
        return when (workInfo.state) {
            WorkInfo.State.ENQUEUED,
            WorkInfo.State.RUNNING,
            WorkInfo.State.BLOCKED,
            -> HistoricalSmsImportWorker.parseProgress(
                data = workInfo.progress,
                isRunning = true,
                completed = false,
            )

            WorkInfo.State.SUCCEEDED -> HistoricalSmsImportWorker.parseProgress(
                data = workInfo.outputData,
                isRunning = false,
                completed = true,
            )

            WorkInfo.State.FAILED -> HistoricalSmsImportWorker.parseProgress(
                data = workInfo.outputData,
                isRunning = false,
                completed = false,
            )

            WorkInfo.State.CANCELLED -> HistoricalSmsImportWorker.parseProgress(
                data = workInfo.progress,
                isRunning = false,
                completed = false,
                cancelled = true,
            )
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

    val readSmsController = rememberReadSmsPermissionController(
        onGrantedAfterRequest = viewModel::startHistoricalImport,
    )

    val triggerImport: () -> Unit = {
        if (viewModel.validateImportRange()) {
            if (readSmsController.state.isGranted) {
                viewModel.startHistoricalImport()
            } else {
                readSmsController.requestPermission()
            }
        }
    }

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
        readSmsController.refresh()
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
                title = {
                    Text(
                        text = "Alerts & SMS Import",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::purgeRedactedSnippets) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear previews")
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
            item(key = "import_past_sms_card", contentType = "import_past_sms_card") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Sms, contentDescription = null)
                            Text(
                                text = "Import past SMS",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "Scan your SMS inbox on this phone to add older bank and UPI transactions. Read-only and offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HistoricalImportRange.entries.forEach { range ->
                                FilterChip(
                                    selected = state.selectedImportRange == range,
                                    enabled = !state.importProgress.isRunning,
                                    onClick = { viewModel.selectImportRange(range) },
                                    label = { Text(range.label) },
                                )
                            }
                        }

                        if (state.selectedImportRange == HistoricalImportRange.CUSTOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CashFlowDatePickerField(
                                    isoDate = state.customFromIso,
                                    onIsoDateSelected = { from ->
                                        viewModel.setCustomDateRange(from, state.customToIso)
                                    },
                                    label = "From",
                                    allowClear = true,
                                    allowFutureDates = false,
                                    modifier = Modifier.weight(1f),
                                )
                                CashFlowDatePickerField(
                                    isoDate = state.customToIso,
                                    onIsoDateSelected = { to ->
                                        viewModel.setCustomDateRange(state.customFromIso, to)
                                    },
                                    label = "To",
                                    allowClear = true,
                                    allowFutureDates = false,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        state.rangeErrorMessage?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        val progress = state.importProgress
                        if (progress.isRunning) {
                            if (progress.totalEstimate > 0) {
                                val fraction = (progress.checked.toFloat() / progress.totalEstimate.toFloat())
                                    .coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "Checked ${progress.checked} of ${progress.totalEstimate} messages",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = "Scanning SMS inbox...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = viewModel::cancelHistoricalImport,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Cancel")
                            }
                        } else {
                            Button(
                                onClick = triggerImport,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Import messages")
                            }
                        }

                        progress.errorMessage?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        if (progress.cancelled) {
                            Text(
                                text = "Import cancelled. Checked ${progress.checked} messages, imported ${progress.imported}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (progress.completed) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(CashFlowTheme.spacing.sm),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "Import complete",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Checked: ${progress.checked} • Imported: ${progress.imported} • Needs review: ${progress.needsReview}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        text = "Duplicates skipped: ${progress.duplicatesSkipped} • Ignored: ${progress.ignoredNonFinancial}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (readSmsController.state.showRestrictedSettingsCard) {
                item(key = "read_sms_restricted_settings_card", contentType = "read_sms_restricted_settings_card") {
                    ReadSmsRestrictedSettingsCard(
                        state = readSmsController.state,
                        onOpenAppInfo = readSmsController.openAppInfoSettings,
                        onRetryImport = triggerImport,
                    )
                }
            }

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
                            .padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                            Text(
                                text = if (state.accessStatus.notificationAccessEnabled) {
                                    "Live alert capture is on"
                                } else {
                                    "Live alert capture is off"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "Reads new bank, UPI, card, and SMS notifications offline. Chat apps, OTPs, and promos are ignored.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        NotificationAccessStatusRow(
                            label = "Notification access",
                            enabled = state.accessStatus.notificationAccessEnabled,
                        )
                        Button(onClick = openNotificationSettings) {
                            Text(
                                if (state.accessStatus.notificationAccessEnabled) {
                                    "Manage notification access"
                                } else {
                                    "Turn on notification access"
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
                            .padding(CashFlowTheme.spacing.md),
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
                                    text = "Allowed apps",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            TextButton(onClick = viewModel::resetSourceDefaults) {
                                Text("Reset")
                            }
                        }
                        Text(
                            text = "Choose which bank, UPI, and SMS apps CashFlow can read. Chat apps like WhatsApp and Telegram are always excluded.",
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
                    text = "Recent alerts (${state.recentMessages.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.recentMessages.isEmpty()) {
                item {
                    CashFlowEmptyView(
                        title = "No messages scanned yet",
                        subtitle = "Import past SMS above or turn on notification access to track new alerts.",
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
        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm", Locale.ENGLISH))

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
                text = message.redactedSnippet ?: "Preview cleared",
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
