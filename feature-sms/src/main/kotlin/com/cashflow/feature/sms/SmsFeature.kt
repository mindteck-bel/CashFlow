package com.cashflow.feature.sms

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.sms.SmsPermissionGuidanceState
import com.cashflow.core.sms.SmsPermissionStateReducer
import com.cashflow.core.sms.SmsPermissionUiState
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.core.ui.permissions.SmsPermissionAndroidHelper
import com.cashflow.core.ui.permissions.SmsPermissionStatusRow
import com.cashflow.core.ui.permissions.SmsRestrictedSettingsCard
import com.cashflow.feature.sms.worker.HistoricalImportProgress
import com.cashflow.feature.sms.worker.HistoricalImportRange
import com.cashflow.feature.sms.worker.HistoricalSmsImportWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val permissionStatus: SmsPermissionStatus = SmsPermissionStatus(false, false),
    val permissionUiState: SmsPermissionUiState = SmsPermissionStateReducer.initial(
        permissionStatus.toSnapshot(),
    ),
    val selectedRange: HistoricalImportRange = HistoricalImportRange.LAST_90_DAYS,
    val importProgress: HistoricalImportProgress = HistoricalImportProgress(),
    val recentMessages: List<SmsMessageRecord> = emptyList(),
    val processingHistory: List<SmsProcessingHistoryRecord> = emptyList(),
    val purgedNotice: String? = null,
)

@HiltViewModel
class SmsHistoryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val smsAuditRepository: SmsAuditRepository,
) : ViewModel() {

    private val _selectedRange = MutableStateFlow(HistoricalImportRange.LAST_90_DAYS)
    private val _permissionUiState = MutableStateFlow(
        SmsPermissionStateReducer.initial(SmsPermissionAndroidHelper.checkSnapshot(appContext)),
    )
    private val _importProgress = MutableStateFlow(HistoricalImportProgress())
    private val _purgedNotice = MutableStateFlow<String?>(null)

    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

    val uiState: StateFlow<SmsHistoryUiState> = combine(
        _permissionUiState,
        _selectedRange,
        _importProgress,
        smsAuditRepository.observeRecentMessages(limit = 100),
        smsAuditRepository.observeProcessingHistory(limit = 100),
    ) { permState, range, progress, messages, history ->
        SmsHistoryUiState(
            permissionStatus = SmsPermissionStatus.fromSnapshot(permState.snapshot),
            permissionUiState = permState,
            selectedRange = range,
            importProgress = progress,
            recentMessages = messages,
            processingHistory = history,
            purgedNotice = _purgedNotice.value,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val initialPerm = SmsPermissionStateReducer.initial(
                SmsPermissionAndroidHelper.checkSnapshot(appContext),
            )
            SmsHistoryUiState(
                permissionStatus = SmsPermissionStatus.fromSnapshot(initialPerm.snapshot),
                permissionUiState = initialPerm,
            )
        },
    )

    init {
        observeHistoricalImportWork()
    }

    fun refreshPermissions() {
        val latest = SmsPermissionAndroidHelper.checkSnapshot(appContext)
        _permissionUiState.update { current ->
            SmsPermissionStateReducer.onLifecycleResume(current, latest)
        }
    }

    fun onPermissionRequestLaunched(
        nowElapsedMs: Long,
        shouldShowRationaleBefore: Boolean,
    ) {
        _permissionUiState.update { current ->
            SmsPermissionStateReducer.onRequestLaunched(
                state = current,
                nowElapsedMs = nowElapsedMs,
                shouldShowRationaleBefore = shouldShowRationaleBefore,
            )
        }
    }

    fun onPermissionRequestResult(
        shouldShowRationaleAfter: Boolean,
        nowElapsedMs: Long,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ) {
        val latest = SmsPermissionAndroidHelper.checkSnapshot(appContext)
        _permissionUiState.update { current ->
            SmsPermissionStateReducer.onRequestResult(
                state = current,
                snapshot = latest,
                shouldShowRationaleAfter = shouldShowRationaleAfter,
                nowElapsedMs = nowElapsedMs,
                sdkInt = sdkInt,
            )
        }
    }

    fun onOpenedAppSettings() {
        _permissionUiState.update { current ->
            SmsPermissionStateReducer.onOpenedAppSettings(current)
        }
    }

    fun onLifecycleResume() {
        refreshPermissions()
    }

    fun selectRange(range: HistoricalImportRange) {
        _selectedRange.value = range
    }

    fun startHistoricalImport() {
        val latest = SmsPermissionAndroidHelper.checkSnapshot(appContext)
        _permissionUiState.update { current ->
            SmsPermissionStateReducer.onLifecycleResume(current, latest)
        }
        val status = SmsPermissionStatus.fromSnapshot(latest)
        if (!status.readSmsGranted) {
            _importProgress.update {
                it.copy(errorMessage = "Grant Read SMS permission to run read-only historical import.")
            }
            return
        }
        val request = OneTimeWorkRequestBuilder<HistoricalSmsImportWorker>()
            .setInputData(HistoricalSmsImportWorker.inputData(_selectedRange.value))
            .build()
        workManager.enqueueUniqueWork(
            HistoricalSmsImportWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelHistoricalImport() {
        workManager.cancelUniqueWork(HistoricalSmsImportWorker.UNIQUE_WORK_NAME)
    }

    fun purgeRedactedSnippets() {
        viewModelScope.launch {
            val count = smsAuditRepository.purgeRedactedSnippets()
            _purgedNotice.value = "Purged $count redacted SMS snippet(s); audit hashes retained."
        }
    }

    private fun observeHistoricalImportWork() {
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(HistoricalSmsImportWorker.UNIQUE_WORK_NAME)
                .collect { infos ->
                    val info = infos.firstOrNull() ?: return@collect
                    when (info.state) {
                        WorkInfo.State.ENQUEUED,
                        WorkInfo.State.RUNNING,
                        -> {
                            _importProgress.value = HistoricalSmsImportWorker.parseProgress(
                                data = info.progress,
                                isRunning = true,
                                completed = false,
                            )
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            _importProgress.value = HistoricalSmsImportWorker.parseProgress(
                                data = info.outputData,
                                isRunning = false,
                                completed = true,
                            )
                        }
                        WorkInfo.State.FAILED -> {
                            _importProgress.value = HistoricalSmsImportWorker.parseProgress(
                                data = info.outputData,
                                isRunning = false,
                                completed = false,
                            )
                        }
                        WorkInfo.State.CANCELLED -> {
                            _importProgress.update {
                                it.copy(isRunning = false, errorMessage = "Historical import cancelled.")
                            }
                        }
                        WorkInfo.State.BLOCKED -> Unit
                    }
                }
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

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionRequestResult(
            shouldShowRationaleAfter = SmsPermissionAndroidHelper.shouldShowRationale(context),
            nowElapsedMs = SystemClock.elapsedRealtime(),
            sdkInt = Build.VERSION.SDK_INT,
        )
    }

    val launchPermissionRequest: () -> Unit = {
        viewModel.onPermissionRequestLaunched(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            shouldShowRationaleBefore = SmsPermissionAndroidHelper.shouldShowRationale(context),
        )
        permissionLauncher.launch(SmsPermissionAndroidHelper.REQUIRED_PERMISSIONS)
    }

    val openAppInfoSettings: () -> Unit = {
        viewModel.onOpenedAppSettings()
        SmsPermissionAndroidHelper.openAppDetailsSettings(context)
    }

    LaunchedEffect(context) {
        viewModel.refreshPermissions()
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
        topBar = {
            TopAppBar(
                title = { Text("SMS Processing & Import") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::purgeRedactedSnippets) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Purge redacted snippets")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            if (!state.permissionStatus.fullyEnabled) {
                item(key = "sms_permission_banner", contentType = "sms_permission_banner") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null)
                                Text(
                                    text = if (state.permissionStatus.manualOnlyMode) {
                                        "Automatic SMS tracking is off"
                                    } else {
                                        "Partial SMS access enabled"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = "Manual entry, accounts, budgets, insights, and encrypted backups continue working normally. Grant RECEIVE_SMS and READ_SMS for local on-device detection.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            SmsPermissionStatusRow(
                                label = "Real-time SMS Intake (RECEIVE_SMS)",
                                granted = state.permissionStatus.receiveSmsGranted,
                            )
                            SmsPermissionStatusRow(
                                label = "Historical SMS Import (READ_SMS)",
                                granted = state.permissionStatus.readSmsGranted,
                            )
                            if (state.permissionUiState.guidanceState == SmsPermissionGuidanceState.DENIED_CAN_RETRY) {
                                Text(
                                    text = "SMS permissions were declined. Tap below to request them again whenever you are ready.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            if (!state.permissionUiState.returnedFromSettingsStillDenied) {
                                Button(onClick = launchPermissionRequest) {
                                    Text("Grant SMS Permissions")
                                }
                            }
                        }
                    }
                }
            }

            if (state.permissionUiState.showAppInfoRecoveryCard) {
                item(key = "sms_restricted_settings_card", contentType = "sms_restricted_settings_card") {
                    SmsRestrictedSettingsCard(
                        state = state.permissionUiState,
                        onOpenAppInfo = openAppInfoSettings,
                        onRequestPermissions = launchPermissionRequest,
                    )
                }
            }

            item {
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                            Text(
                                text = "Read-Only Historical SMS Import",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "Scans existing inbox messages locally without modifying or deleting any SMS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HistoricalImportRange.entries.forEach { range ->
                                FilterChip(
                                    selected = state.selectedRange == range,
                                    onClick = { viewModel.selectRange(range) },
                                    label = { Text(range.label) },
                                )
                            }
                        }
                        val progress = state.importProgress
                        if (progress.isRunning) {
                            val fraction = if (progress.totalEstimate > 0) {
                                progress.scanned.toFloat() / progress.totalEstimate.toFloat()
                            } else {
                                0f
                            }
                            LinearProgressIndicator(
                                progress = { fraction.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "Scanned ${progress.scanned}/${progress.totalEstimate} • Imported ${progress.imported} • Duplicates ${progress.duplicatesSkipped}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(onClick = viewModel::cancelHistoricalImport) {
                                Text("Cancel Import")
                            }
                        } else {
                            Button(
                                onClick = viewModel::startHistoricalImport,
                                enabled = state.permissionStatus.readSmsGranted,
                            ) {
                                Text("Start Historical Import")
                            }
                            if (progress.completed) {
                                Text(
                                    text = "Last run: ${progress.scanned} scanned, ${progress.imported} transactions imported, ${progress.duplicatesSkipped} duplicates skipped, ${progress.ignored} ignored.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            progress.errorMessage?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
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
                    text = "Local Audit Log (${state.recentMessages.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.recentMessages.isEmpty()) {
                item {
                    CashFlowEmptyView(
                        title = "No SMS messages audited yet",
                        subtitle = "Incoming financial SMS and read-only historical imports appear here with minimal redacted metadata.",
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
                    Icon(Icons.Rounded.Sms, contentDescription = null)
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
