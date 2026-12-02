package com.cashflow.feature.backup

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.error.AppResult
import com.cashflow.core.model.BackupMetadataRecord
import com.cashflow.core.model.BackupVerificationStatus
import com.cashflow.core.repository.BackupMetadataRepository
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Arrays
import javax.inject.Inject

data class BackupScreenUiState(
    val isReauthFresh: Boolean = false,
    val history: List<BackupMetadataRecord> = emptyList(),
    val verifiedPreview: VerifiedBackupPreview? = null,
    val pendingRestoreBytes: ByteArray? = null,
    val pendingRestoreFileName: String? = null,
    val statusMessage: String? = null,
    val isErrorStatus: Boolean = false,
    val isBusy: Boolean = false,
)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val useCase: BackupAndExportUseCase,
    backupMetadataRepository: BackupMetadataRepository,
    vaultSessionManager: VaultSessionManager,
) : ViewModel() {

    private val localState = MutableStateFlow(BackupScreenUiState())

    val uiState: StateFlow<BackupScreenUiState> = combine(
        vaultSessionManager.sessionState,
        backupMetadataRepository.observeHistory(limit = 30),
        localState,
    ) { _, history, local ->
        local.copy(
            isReauthFresh = useCase.isReauthFresh(),
            history = history,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BackupScreenUiState(isReauthFresh = useCase.isReauthFresh()),
    )

    fun requestReauth() {
        useCase.requestStepUpReauth("Re-authenticate to access encrypted backup and export operations.")
    }

    fun exportEncryptedBackupToUri(
        context: Context,
        uri: Uri,
        password: String,
        optionalRecoveryKey: String,
        includeSmsHistory: Boolean,
    ) {
        val pwChars = password.toCharArray()
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, statusMessage = null)
            try {
                val result = withContext(Dispatchers.IO) {
                    useCase.createEncryptedBackup(
                        backupPassword = pwChars,
                        optionalRecoveryKeyFormatted = optionalRecoveryKey.ifBlank { null },
                        includeSmsHistory = includeSmsHistory,
                        fileDisplayName = uri.lastPathSegment ?: BackupAndExportUseCase.defaultBackupFileName(),
                    )
                }
                when (result) {
                    is AppResult.Success -> {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(result.value.bytes)
                                out.flush()
                            } ?: error("Unable to open chosen local file for writing.")
                        }
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = false,
                            statusMessage = "Encrypted .cfbk backup written locally (SHA-256: ${result.value.fileSha256Hex.take(16)}...).",
                        )
                    }
                    is AppResult.Failure -> {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = true,
                            statusMessage = result.error.message,
                        )
                    }
                }
            } catch (t: Throwable) {
                localState.value = localState.value.copy(
                    isBusy = false,
                    isErrorStatus = true,
                    statusMessage = "Failed to save local backup file: ${t.message}",
                )
            } finally {
                Arrays.fill(pwChars, '\u0000')
            }
        }
    }

    fun loadBackupFileFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, statusMessage = null, verifiedPreview = null)
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Unable to read chosen backup file.")
                }
                localState.value = localState.value.copy(
                    isBusy = false,
                    pendingRestoreBytes = bytes,
                    pendingRestoreFileName = uri.lastPathSegment ?: "selected.cfbk",
                    isErrorStatus = false,
                    statusMessage = "Loaded ${bytes.size} bytes. Enter your password or Recovery Key to verify safely before restoring.",
                )
            } catch (t: Throwable) {
                localState.value = localState.value.copy(
                    isBusy = false,
                    isErrorStatus = true,
                    statusMessage = "Failed to read backup file: ${t.message}",
                )
            }
        }
    }

    fun verifyLoadedBackup(secretInput: String, useRecoveryKey: Boolean) {
        val bytes = localState.value.pendingRestoreBytes
        if (bytes == null) {
            localState.value = localState.value.copy(isErrorStatus = true, statusMessage = "Select a .cfbk file first.")
            return
        }
        val credential = if (useRecoveryKey) {
            BackupCredential.RecoveryKey(secretInput)
        } else {
            BackupCredential.Password(secretInput.toCharArray())
        }
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            try {
                val res = withContext(Dispatchers.IO) {
                    useCase.verifyBackupWithoutModifyingLiveData(bytes, credential)
                }
                when (res) {
                    is AppResult.Success -> {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            verifiedPreview = res.value,
                            isErrorStatus = false,
                            statusMessage = "Backup verified cleanly (live data untouched). Ready for atomic restore.",
                        )
                    }
                    is AppResult.Failure -> {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            verifiedPreview = null,
                            isErrorStatus = true,
                            statusMessage = res.error.message,
                        )
                    }
                }
            } finally {
                if (credential is BackupCredential.Password) credential.wipe()
            }
        }
    }

    fun restoreLoadedBackup(secretInput: String, useRecoveryKey: Boolean) {
        val bytes = localState.value.pendingRestoreBytes
        val fileName = localState.value.pendingRestoreFileName ?: "restored.cfbk"
        if (bytes == null) {
            localState.value = localState.value.copy(isErrorStatus = true, statusMessage = "Select a .cfbk file first.")
            return
        }
        val credential = if (useRecoveryKey) {
            BackupCredential.RecoveryKey(secretInput)
        } else {
            BackupCredential.Password(secretInput.toCharArray())
        }
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            try {
                val res = withContext(Dispatchers.IO) {
                    useCase.restoreEncryptedBackupAtomically(bytes, credential, fileName)
                }
                when (res) {
                    is AppResult.Success -> {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            pendingRestoreBytes = null,
                            verifiedPreview = null,
                            isErrorStatus = false,
                            statusMessage = "Atomic restore completed (${res.value.snapshot.transactions.size} transactions, ${res.value.snapshot.accounts.size} accounts).",
                        )
                    }
                    is AppResult.Failure -> {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = true,
                            statusMessage = "${res.error.message} Existing live data was NOT modified.",
                        )
                    }
                }
            } finally {
                if (credential is BackupCredential.Password) credential.wipe()
            }
        }
    }

    fun exportCsvToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            val res = withContext(Dispatchers.IO) {
                useCase.exportTransactionsCsv(uri.lastPathSegment ?: "cashflow_transactions.csv")
            }
            when (res) {
                is AppResult.Success -> {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(res.value.content.toByteArray(StandardCharsets.UTF_8))
                                out.flush()
                            } ?: error("Unable to open chosen CSV file.")
                        }
                    }.onSuccess {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = false,
                            statusMessage = "Exported ${res.value.recordCount} transactions to RFC 4180 formula-safe CSV.",
                        )
                    }.onFailure { err ->
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = true,
                            statusMessage = "Failed to write CSV: ${err.message}",
                        )
                    }
                }
                is AppResult.Failure -> {
                    localState.value = localState.value.copy(isBusy = false, isErrorStatus = true, statusMessage = res.error.message)
                }
            }
        }
    }

    fun exportMonthlyReportToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            val ym = YearMonth.now()
            val res = withContext(Dispatchers.IO) {
                useCase.exportMonthlyReport(ym, fileDisplayName = uri.lastPathSegment ?: "cashflow_report_$ym.md")
            }
            when (res) {
                is AppResult.Success -> {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(res.value.content.toByteArray(StandardCharsets.UTF_8))
                                out.flush()
                            } ?: error("Unable to open chosen report file.")
                        }
                    }.onSuccess {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = false,
                            statusMessage = "Exported $ym monthly financial report locally.",
                        )
                    }.onFailure { err ->
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = true,
                            statusMessage = "Failed to write monthly report: ${err.message}",
                        )
                    }
                }
                is AppResult.Failure -> {
                    localState.value = localState.value.copy(isBusy = false, isErrorStatus = true, statusMessage = res.error.message)
                }
            }
        }
    }

    fun exportPdfToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            val res = withContext(Dispatchers.IO) {
                useCase.exportFinancialReportPdf(
                    fileDisplayName = uri.lastPathSegment ?: "cashflow_report_${LocalDate.now()}.pdf",
                )
            }
            when (res) {
                is AppResult.Success -> {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(res.value.bytes)
                                out.flush()
                            } ?: error("Unable to open chosen PDF file.")
                        }
                    }.onSuccess {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = false,
                            statusMessage = "Exported PDF report (${res.value.recordCount} transactions).",
                        )
                    }.onFailure { err ->
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = true,
                            statusMessage = "Failed to write PDF: ${err.message}",
                        )
                    }
                }
                is AppResult.Failure -> {
                    localState.value = localState.value.copy(
                        isBusy = false,
                        isErrorStatus = true,
                        statusMessage = res.error.message,
                    )
                }
            }
        }
    }

    fun exportXlsxToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            val res = withContext(Dispatchers.IO) {
                useCase.exportFinancialWorkbookXlsx(
                    fileDisplayName = uri.lastPathSegment ?: "cashflow_export_${LocalDate.now()}.xlsx",
                )
            }
            when (res) {
                is AppResult.Success -> {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(res.value.bytes)
                                out.flush()
                            } ?: error("Unable to open chosen Excel file.")
                        }
                    }.onSuccess {
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = false,
                            statusMessage = "Exported Excel workbook (${res.value.recordCount} transactions).",
                        )
                    }.onFailure { err ->
                        localState.value = localState.value.copy(
                            isBusy = false,
                            isErrorStatus = true,
                            statusMessage = "Failed to write Excel file: ${err.message}",
                        )
                    }
                }
                is AppResult.Failure -> {
                    localState.value = localState.value.copy(
                        isBusy = false,
                        isErrorStatus = true,
                        statusMessage = res.error.message,
                    )
                }
            }
        }
    }

    fun wipeAllData(confirmationPhrase: String) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true)
            val res = withContext(Dispatchers.IO) {
                useCase.wipeAllFinancialDataConfirmed(confirmationPhrase)
            }
            when (res) {
                is AppResult.Success -> {
                    localState.value = localState.value.copy(
                        isBusy = false,
                        isErrorStatus = false,
                        statusMessage = "All local financial records have been permanently deleted.",
                    )
                }
                is AppResult.Failure -> {
                    localState.value = localState.value.copy(
                        isBusy = false,
                        isErrorStatus = true,
                        statusMessage = res.error.message,
                    )
                }
            }
        }
    }
}

fun NavGraphBuilder.backupNavGraph(
    onBack: () -> Unit,
) {
    composable<CashFlowRoute.BackupAndRestore> {
        BackupAndRestoreScreen(onBack = onBack)
    }
}

@Composable
fun BackupAndRestoreScreen(
    onBack: () -> Unit,
    viewModel: BackupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var backupPassword by remember { mutableStateOf("") }
    var backupRecoveryKey by remember { mutableStateOf("") }
    var includeSmsHistory by remember { mutableStateOf(false) }

    var restoreSecret by remember { mutableStateOf("") }
    var restoreWithRecoveryKey by remember { mutableStateOf(false) }

    var wipeConfirmation by remember { mutableStateOf("") }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportEncryptedBackupToUri(
                context = context,
                uri = uri,
                password = backupPassword,
                optionalRecoveryKey = backupRecoveryKey,
                includeSmsHistory = includeSmsHistory,
            )
            backupPassword = ""
            backupRecoveryKey = ""
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.loadBackupFileFromUri(context, uri)
    }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) viewModel.exportCsvToUri(context, uri)
    }

    val createReportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) viewModel.exportMonthlyReportToUri(context, uri)
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) viewModel.exportPdfToUri(context, uri)
    }

    val createXlsxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        ),
    ) { uri ->
        if (uri != null) viewModel.exportXlsxToUri(context, uri)
    }

    FeatureShellScreen(
        title = "Backup & Export",
        onBack = onBack,
    ) {
        item(key = "permanent_loss_notice") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Keep your password safe",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        "Backups are encrypted offline. If you lose both your backup password and Recovery Key, the file cannot be recovered.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        if (!state.isReauthFresh) {
            item(key = "reauth_banner") {
                CashFlowCard {
                    Text("Fresh Re-Authentication Required", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Verify your vault identity before exporting, restoring, or wiping financial data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CashFlowPrimaryButton(
                        text = "Verify Identity Now",
                        onClick = viewModel::requestReauth,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        state.statusMessage?.let { msg ->
            item(key = "status_banner") {
                CashFlowCard {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.isErrorStatus) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        item(key = "create_backup_card") {
            CashFlowCard {
                Text("Create Encrypted Backup (.cfbk)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "AES-256-GCM with domain-separated per-backup key, Argon2id KDF, header AAD, and SHA-256 tamper manifest.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = backupPassword,
                    onValueChange = { backupPassword = it },
                    label = { Text("Backup password (min 8 characters)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = backupRecoveryKey,
                    onValueChange = { backupRecoveryKey = it },
                    label = { Text("Optional Recovery Key slot (XXXXXXX-...)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Include redacted SMS audit records", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = includeSmsHistory, onCheckedChange = { includeSmsHistory = it })
                }
                CashFlowPrimaryButton(
                    text = "Save Encrypted .cfbk Locally",
                    enabled = !state.isBusy && backupPassword.length >= 8,
                    onClick = { createBackupLauncher.launch(BackupAndExportUseCase.defaultBackupFileName()) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "verify_restore_card") {
            CashFlowCard {
                Text("Verify & Restore Encrypted Backup", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Validates cryptographic integrity completely in memory before atomically replacing live data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { openBackupLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(state.pendingRestoreFileName?.let { "Selected: $it (Change)" } ?: "Choose Local .cfbk File")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !restoreWithRecoveryKey,
                        onClick = { restoreWithRecoveryKey = false },
                        label = { Text("Password") },
                    )
                    FilterChip(
                        selected = restoreWithRecoveryKey,
                        onClick = { restoreWithRecoveryKey = true },
                        label = { Text("Recovery Key") },
                    )
                }
                OutlinedTextField(
                    value = restoreSecret,
                    onValueChange = { restoreSecret = it },
                    label = { Text(if (restoreWithRecoveryKey) "Recovery Key" else "Backup password") },
                    visualTransformation = if (restoreWithRecoveryKey) {
                        androidx.compose.ui.text.input.VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CashFlowTonalButton(
                        text = "Verify Safely",
                        enabled = !state.isBusy && state.pendingRestoreBytes != null && restoreSecret.isNotBlank(),
                        onClick = { viewModel.verifyLoadedBackup(restoreSecret, restoreWithRecoveryKey) },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowPrimaryButton(
                        text = "Restore Now",
                        enabled = !state.isBusy && state.pendingRestoreBytes != null && restoreSecret.isNotBlank(),
                        onClick = {
                            viewModel.restoreLoadedBackup(restoreSecret, restoreWithRecoveryKey)
                            restoreSecret = ""
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                state.verifiedPreview?.let { preview ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Verified v${preview.formatVersion} • Txns: ${preview.recordCounts["transactions"] ?: 0} • Accounts: ${preview.recordCounts["accounts"] ?: 0} • Budgets: ${preview.recordCounts["budgets"] ?: 0}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = CashFlowTheme.semanticColors.income,
                    )
                }
            }
        }

        item(key = "local_exports_card") {
            CashFlowCard {
                Text("Local Exports (Unencrypted User-Chosen Files)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Totals match in-app FinancialSummaryCalculator. Fresh re-auth is required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CashFlowTonalButton(
                        text = "Export CSV",
                        enabled = !state.isBusy,
                        onClick = { createCsvLauncher.launch("cashflow_transactions_${LocalDate.now()}.csv") },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "Monthly Report",
                        enabled = !state.isBusy,
                        onClick = { createReportLauncher.launch("cashflow_report_${YearMonth.now()}.md") },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CashFlowTonalButton(
                        text = "Export PDF",
                        enabled = !state.isBusy,
                        onClick = { createPdfLauncher.launch("cashflow_report_${LocalDate.now()}.pdf") },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "Export Excel",
                        enabled = !state.isBusy,
                        onClick = { createXlsxLauncher.launch("cashflow_export_${LocalDate.now()}.xlsx") },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item(key = "secure_wipe_card") {
            CashFlowCard {
                Text("Secure Local Data Wipe", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                Text(
                    "Permanently deletes all local accounts, transactions, subscriptions, budgets, and goals. Type \"${BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE}\" to confirm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = wipeConfirmation,
                    onValueChange = { wipeConfirmation = it },
                    label = { Text("Confirmation phrase") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedButton(
                    enabled = !state.isBusy && wipeConfirmation.trim() == BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE,
                    onClick = {
                        viewModel.wipeAllData(wipeConfirmation)
                        wipeConfirmation = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Wipe All Financial Data", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (state.history.isNotEmpty()) {
            item(key = "history_header") {
                CashFlowSectionHeader(title = "Backup & Export History")
            }
            items(state.history, key = { it.id }, contentType = { "backup_history_row" }) { item ->
                CashFlowCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.operationType.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${item.fileDisplayName} • ${formatEpochUtc(item.createdAtEpochMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        CashFlowStatusBadge(
                            label = item.verificationStatus.name,
                            containerColor = if (item.verificationStatus == BackupVerificationStatus.VERIFIED) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            contentColor = if (item.verificationStatus == BackupVerificationStatus.VERIFIED) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun formatEpochUtc(epochMs: Long): String =
    DateTimeFormatter.ofPattern("dd/MM/yyyy, hh:mm a")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMs))
