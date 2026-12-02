package com.cashflow.feature.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cashflow.core.designsystem.components.CashFlowOtpPinField
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.error.AppResult
import com.cashflow.core.security.ChainedSecurityEvent
import com.cashflow.core.security.DatabaseRekeyHook
import com.cashflow.core.security.PinPolicy
import com.cashflow.core.security.SecurityAuditHashChain
import com.cashflow.core.security.SecurityAuditReader
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.biometric.BiometricAuthHelper
import com.cashflow.core.security.biometric.BiometricPromptResult
import com.cashflow.core.security.hardening.EnvironmentIntegrityChecker
import com.cashflow.core.security.hardening.EnvironmentIntegrityReport
import com.cashflow.core.security.vault.BiometricCipherPrepResult
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.security.vault.VaultStatus
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.ui.components.FeatureShellScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Arrays
import javax.inject.Inject

data class SecuritySettingsUiState(
    val isLoading: Boolean = false,
    val isReauthFresh: Boolean = false,
    val vaultStatus: VaultStatus = VaultStatus(
        isInitialized = false,
        biometricEnabled = false,
        deviceCredentialEnabled = false,
        keyVersion = 0,
        failedAttempts = 0,
        lockoutRemainingSeconds = 0L,
        tamperDetected = false,
        inactivityTimeoutSeconds = 60L,
    ),
    val integrityReport: EnvironmentIntegrityReport = EnvironmentIntegrityReport(
        isCompromised = false,
        indicators = emptyList(),
        advisoryMessage = null,
    ),
    val auditVerification: SecurityAuditHashChain.VerificationResult =
        SecurityAuditHashChain.VerificationResult.Valid(0),
    val recentAuditEvents: List<ChainedSecurityEvent> = emptyList(),
    val newlyGeneratedRecoveryKey: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class SecuritySettingsViewModel @Inject constructor(
    private val vaultManager: VaultManager,
    private val vaultSessionManager: VaultSessionManager,
    private val databaseRekeyHook: DatabaseRekeyHook,
    private val integrityChecker: EnvironmentIntegrityChecker,
    private val securityAuditReader: SecurityAuditReader,
    private val biometricAuthHelper: BiometricAuthHelper,
    private val dispatchers: DispatcherProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SecuritySettingsUiState())
    val uiState: StateFlow<SecuritySettingsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val loaded = withContext(dispatchers.io) {
                val status = vaultManager.getVaultStatus()
                val integrity = integrityChecker.evaluate()
                val verification = securityAuditReader.verifyAuditChain()
                val events = securityAuditReader.getRecentEvents(limit = 40)
                Quadruple(status, integrity, verification, events)
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isReauthFresh = vaultSessionManager.isReauthFresh(),
                    vaultStatus = loaded.first,
                    integrityReport = loaded.second,
                    auditVerification = loaded.third,
                    recentAuditEvents = loaded.fourth,
                )
            }
        }
    }

    fun requestReauth() {
        vaultSessionManager.requestReauth("Confirm your identity to manage sensitive vault security settings")
    }

    fun updateInactivityTimeout(seconds: Long) {
        viewModelScope.launch {
            val res = withContext(dispatchers.io) {
                vaultManager.updateInactivityTimeout(seconds)
            }
            when (res) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            statusMessage = "Auto-lock inactivity timeout set to ${formatTimeoutLabel(seconds)}.",
                            errorMessage = null,
                        )
                    }
                    refresh()
                }
                is AppResult.Failure -> _uiState.update { it.copy(errorMessage = res.error.message) }
            }
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmNewPin: String) {
        if (!vaultSessionManager.isReauthFresh()) {
            _uiState.update { it.copy(errorMessage = "Verify your identity first before changing your PIN.") }
            return
        }
        if (newPin != confirmNewPin) {
            _uiState.update { it.copy(errorMessage = "New PIN and confirmation do not match.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val currentChars = currentPin.toCharArray()
            val newChars = newPin.toCharArray()
            val res = try {
                withContext(dispatchers.io) {
                    vaultManager.changePin(currentChars, newChars)
                }
            } finally {
                Arrays.fill(currentChars, '\u0000')
                Arrays.fill(newChars, '\u0000')
            }
            when (res) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Vault PIN updated successfully.",
                            errorMessage = null,
                        )
                    }
                    refresh()
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.error.message)
                }
            }
        }
    }

    fun setBiometricEnabled(enabled: Boolean, activity: FragmentActivity?) {
        if (!vaultSessionManager.isReauthFresh()) {
            _uiState.update {
                it.copy(errorMessage = "Verify your identity first before changing biometric unlock settings.")
            }
            return
        }
        if (!enabled) {
            viewModelScope.launch {
                val res = withContext(dispatchers.io) { vaultManager.disableBiometric() }
                when (res) {
                    is AppResult.Success -> {
                        _uiState.update {
                            it.copy(statusMessage = "Strong biometric unlock disabled.", errorMessage = null)
                        }
                        refresh()
                    }
                    is AppResult.Failure -> _uiState.update { it.copy(errorMessage = res.error.message) }
                }
            }
            return
        }
        if (activity == null) {
            _uiState.update { it.copy(errorMessage = "Biometric prompt unavailable in current context.") }
            return
        }
        when (val prep = vaultManager.prepareBiometricEnrollmentCipher()) {
            is BiometricCipherPrepResult.Ready -> {
                biometricAuthHelper.authenticateStrongBiometric(
                    activity = activity,
                    cipher = prep.cipher,
                    title = "Enable Biometric Unlock",
                    subtitle = "Quick unlock for CashFlow",
                    negativeButtonText = "Cancel",
                ) { outcome ->
                    when (outcome) {
                        is BiometricPromptResult.Authenticated -> {
                            viewModelScope.launch {
                                val res = withContext(dispatchers.io) {
                                    vaultManager.completeBiometricEnrollment(outcome.cipher)
                                }
                                when (res) {
                                    is AppResult.Success -> {
                                        _uiState.update {
                                            it.copy(
                                                statusMessage = "Fingerprint or face unlock enabled.",
                                                errorMessage = null,
                                            )
                                        }
                                        refresh()
                                    }
                                    is AppResult.Failure -> _uiState.update {
                                        it.copy(errorMessage = res.error.message)
                                    }
                                }
                            }
                        }
                        BiometricPromptResult.Cancelled -> Unit
                        BiometricPromptResult.Lockout -> _uiState.update {
                            it.copy(errorMessage = "Biometrics temporarily locked by Android.")
                        }
                        is BiometricPromptResult.Error -> _uiState.update {
                            it.copy(errorMessage = outcome.message)
                        }
                    }
                }
            }
            is BiometricCipherPrepResult.Error -> _uiState.update { it.copy(errorMessage = prep.message) }
            BiometricCipherPrepResult.KeyInvalidated,
            BiometricCipherPrepResult.NotEnrolled,
            -> _uiState.update { it.copy(errorMessage = "Biometric unlock isn't available on this device.") }
        }
    }

    fun setDeviceCredentialEnabled(enabled: Boolean, activity: FragmentActivity?) {
        if (!vaultSessionManager.isReauthFresh()) {
            _uiState.update {
                it.copy(errorMessage = "Verify your identity first before changing device credential settings.")
            }
            return
        }
        if (!enabled) {
            viewModelScope.launch {
                val res = withContext(dispatchers.io) { vaultManager.disableDeviceCredential() }
                when (res) {
                    is AppResult.Success -> {
                        _uiState.update {
                            it.copy(statusMessage = "Device credential fallback disabled.", errorMessage = null)
                        }
                        refresh()
                    }
                    is AppResult.Failure -> _uiState.update { it.copy(errorMessage = res.error.message) }
                }
            }
            return
        }
        if (activity == null) {
            _uiState.update { it.copy(errorMessage = "Device credential prompt unavailable in current context.") }
            return
        }
        when (val prep = vaultManager.prepareDeviceCredentialEnrollmentCipher()) {
            is BiometricCipherPrepResult.Ready -> {
                biometricAuthHelper.authenticateDeviceCredential(
                    activity = activity,
                    cipher = prep.cipher,
                    title = "Enable Device Credential Fallback",
                    subtitle = "Opt-in fallback using your Android screen lock",
                ) { outcome ->
                    when (outcome) {
                        is BiometricPromptResult.Authenticated -> {
                            viewModelScope.launch {
                                val res = withContext(dispatchers.io) {
                                    vaultManager.completeDeviceCredentialEnrollment(outcome.cipher)
                                }
                                when (res) {
                                    is AppResult.Success -> {
                                        _uiState.update {
                                            it.copy(
                                                statusMessage = "Opt-in device credential fallback enabled.",
                                                errorMessage = null,
                                            )
                                        }
                                        refresh()
                                    }
                                    is AppResult.Failure -> _uiState.update {
                                        it.copy(errorMessage = res.error.message)
                                    }
                                }
                            }
                        }
                        BiometricPromptResult.Cancelled -> Unit
                        BiometricPromptResult.Lockout -> _uiState.update {
                            it.copy(errorMessage = "Device credential verification locked out.")
                        }
                        is BiometricPromptResult.Error -> _uiState.update {
                            it.copy(errorMessage = outcome.message)
                        }
                    }
                }
            }
            is BiometricCipherPrepResult.Error -> _uiState.update { it.copy(errorMessage = prep.message) }
            BiometricCipherPrepResult.KeyInvalidated,
            BiometricCipherPrepResult.NotEnrolled,
            -> _uiState.update { it.copy(errorMessage = "Set an Android screen lock before enabling fallback.") }
        }
    }

    fun rotateDatabaseKey(currentPin: String, formattedRecoveryKey: String) {
        if (!vaultSessionManager.isReauthFresh()) {
            _uiState.update { it.copy(errorMessage = "Verify your mPIN first before refreshing your security key.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val pinChars = currentPin.toCharArray()
            val res = try {
                withContext(dispatchers.io) {
                    vaultManager.rotateDatabaseKey(
                        currentPin = pinChars,
                        formattedRecoveryKey = formattedRecoveryKey.trim(),
                        rekeyHook = databaseRekeyHook,
                    )
                }
            } finally {
                Arrays.fill(pinChars, '\u0000')
            }
            when (res) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Security key refreshed (key v${res.value}). Turn biometric unlock back on if desired.",
                            errorMessage = null,
                        )
                    }
                    refresh()
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.error.message)
                }
            }
        }
    }

    fun regenerateRecoveryKey() {
        if (!vaultSessionManager.isReauthFresh()) {
            _uiState.update { it.copy(errorMessage = "Verify your mPIN first before creating a new Recovery Key.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val res = withContext(dispatchers.io) {
                vaultManager.regenerateRecoveryKey()
            }
            when (res) {
                is AppResult.Success -> {
                    val generated = res.value
                    try {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                newlyGeneratedRecoveryKey = generated.formattedCode,
                                statusMessage = "New Recovery Key generated. Save it offline now — your previous Recovery Key will no longer work.",
                                errorMessage = null,
                            )
                        }
                    } finally {
                        Arrays.fill(generated.rawKeyBytes, 0.toByte())
                    }
                    refresh()
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(isLoading = false, errorMessage = res.error.message)
                }
            }
        }
    }

    fun dismissGeneratedRecoveryKey() {
        _uiState.update { it.copy(newlyGeneratedRecoveryKey = null) }
    }

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecuritySettingsScreen(
    onBack: () -> Unit,
    viewModel: SecuritySettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalContext.current.findFragmentActivity()

    var currentPin by rememberSaveable { mutableStateOf("") }
    var newPin by rememberSaveable { mutableStateOf("") }
    var confirmPin by rememberSaveable { mutableStateOf("") }

    var rekeyPin by rememberSaveable { mutableStateOf("") }
    var rekeyRecoveryKey by rememberSaveable { mutableStateOf("") }
    var confirmRecoveryRegen by rememberSaveable { mutableStateOf(false) }
    var showAdvancedSecurity by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    FeatureShellScreen(
        title = "Security",
        onBack = onBack,
    ) {
        if (state.statusMessage != null) {
            item(key = "sec_status_banner") {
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
            item(key = "sec_error_banner") {
                CashFlowCard {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // Re-auth freshness banner
        item(key = "reauth_status_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Sensitive Action Verification",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = if (state.isReauthFresh) "Verified" else "Re-auth Needed",
                            containerColor = if (state.isReauthFresh) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (state.isReauthFresh) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Text(
                        text = "Changing your mPIN, refreshing your security key, or creating a new Recovery Key requires a quick check within the last 5 minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.isReauthFresh) {
                        Button(
                            onClick = viewModel::requestReauth,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Verify mPIN Now")
                        }
                    }
                }
            }
        }

        // Biometrics & Opt-in Device Credential
        item(key = "unlock_methods_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md)) {
                    Text(
                        text = "Unlock Methods",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Fingerprint & face unlock",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Automatically resets if phone fingerprints or face data change.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.vaultStatus.biometricEnabled,
                            onCheckedChange = { viewModel.setBiometricEnabled(it, activity) },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Phone Screen Lock Fallback",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Off by default. Turning this on lets your phone's screen PIN or pattern unlock CashFlow.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.vaultStatus.deviceCredentialEnabled,
                            onCheckedChange = { viewModel.setDeviceCredentialEnabled(it, activity) },
                        )
                    }
                }
            }
        }

        // Inactivity Auto-Lock Timeout
        item(key = "inactivity_timeout_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Auto-lock timeout",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Lock the vault after idle time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                    ) {
                        INACTIVITY_OPTIONS_SECONDS.forEach { seconds ->
                            FilterChip(
                                selected = state.vaultStatus.inactivityTimeoutSeconds == seconds,
                                onClick = { viewModel.updateInactivityTimeout(seconds) },
                                label = { Text(formatTimeoutLabel(seconds)) },
                            )
                        }
                    }
                }
            }
        }

        // Change mPIN
        item(key = "change_pin_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Change mPIN",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    CashFlowOtpPinField(
                        value = currentPin,
                        onValueChange = { currentPin = it },
                        length = PinPolicy.MPIN_LENGTH,
                        label = "Current 6-digit mPIN",
                    )
                    CashFlowOtpPinField(
                        value = newPin,
                        onValueChange = { newPin = it },
                        length = PinPolicy.MPIN_LENGTH,
                        label = "New 6-digit mPIN",
                        helperText = "Avoid repeating digits or simple sequences like 123456.",
                    )
                    CashFlowOtpPinField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it },
                        length = PinPolicy.MPIN_LENGTH,
                        label = "Confirm new mPIN",
                    )
                    Button(
                        onClick = {
                            viewModel.changePin(currentPin, newPin, confirmPin)
                            currentPin = ""
                            newPin = ""
                            confirmPin = ""
                        },
                        enabled = state.isReauthFresh && !state.isLoading &&
                            currentPin.length == PinPolicy.MPIN_LENGTH &&
                            newPin.length == PinPolicy.MPIN_LENGTH &&
                            confirmPin.length == PinPolicy.MPIN_LENGTH,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Update mPIN")
                    }
                }
            }
        }

        // Refresh Security Key
        item(key = "rotate_dek_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Refresh Security Key",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = "Key v${state.vaultStatus.keyVersion}",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Text(
                        text = "Re-locks all local data with a fresh security key while keeping your transactions and accounts intact.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CashFlowOtpPinField(
                        value = rekeyPin,
                        onValueChange = { rekeyPin = it },
                        length = PinPolicy.MPIN_LENGTH,
                        label = "Current 6-digit mPIN",
                    )
                    OutlinedTextField(
                        value = rekeyRecoveryKey,
                        onValueChange = { rekeyRecoveryKey = it },
                        label = { Text("Current Recovery Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = {
                            viewModel.rotateDatabaseKey(rekeyPin, rekeyRecoveryKey)
                            rekeyPin = ""
                            rekeyRecoveryKey = ""
                        },
                        enabled = state.isReauthFresh && !state.isLoading &&
                            rekeyPin.length == PinPolicy.MPIN_LENGTH && rekeyRecoveryKey.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Refresh Security Key")
                    }
                }
            }
        }

        // Regenerate Recovery Key
        item(key = "regenerate_recovery_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "New Recovery Key",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Creates a brand-new Recovery Key and immediately disables the old one. Save the new key somewhere safe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.newlyGeneratedRecoveryKey != null) {
                        Text(
                            text = state.newlyGeneratedRecoveryKey.orEmpty(),
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = viewModel::dismissGeneratedRecoveryKey,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("I Have Recorded My New Recovery Key")
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                        ) {
                            Checkbox(
                                checked = confirmRecoveryRegen,
                                onCheckedChange = { confirmRecoveryRegen = it },
                            )
                            Text(
                                text = "I understand my previous Recovery Key will stop working.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.regenerateRecoveryKey()
                                confirmRecoveryRegen = false
                            },
                            enabled = state.isReauthFresh && confirmRecoveryRegen && !state.isLoading,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Generate New Recovery Key")
                        }
                    }
                }
            }
        }

        // Surface device security warning prominently only if an issue is detected
        if (state.integrityReport.isCompromised) {
            item(key = "environment_integrity_warning") {
                CashFlowCard {
                    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Device Security Notice",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            CashFlowStatusBadge(
                                label = "Attention",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        Text(
                            text = state.integrityReport.advisoryMessage
                                ?: "This device may have modified system settings. Keep your mPIN and backups safe.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Advanced Security (Device Check & Recent Activity) — collapsed by default
        item(key = "advanced_security_toggle") {
            CashFlowCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Advanced Security & Activity",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Device check and recent unlock history",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { showAdvancedSecurity = !showAdvancedSecurity }) {
                        Text(if (showAdvancedSecurity) "Hide" else "View")
                    }
                }
            }
        }

        if (showAdvancedSecurity) {
            if (!state.integrityReport.isCompromised) {
                item(key = "environment_integrity_card") {
                    CashFlowCard {
                        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Device Security Check",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                CashFlowStatusBadge(
                                    label = "Normal",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            Text(
                                text = "This phone looks normal with no signs of tampering.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item(key = "audit_chain_status") {
                val verification = state.auditVerification
                val isIntact = verification is SecurityAuditHashChain.VerificationResult.Valid
                val statusText = when (verification) {
                    is SecurityAuditHashChain.VerificationResult.Valid ->
                        "All ${verification.checkedCount} recent security events are intact."
                    is SecurityAuditHashChain.VerificationResult.Tampered ->
                        "Security history check flagged an issue at entry #${verification.brokenSeqId}."
                }
                CashFlowCard {
                    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Security History",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            CashFlowStatusBadge(
                                label = if (isIntact) "Verified" else "Check",
                                containerColor = if (isIntact) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                                contentColor = if (isIntact) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                            )
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (state.recentAuditEvents.isEmpty()) {
                item(key = "audit_empty") {
                    CashFlowCard {
                        Text(
                            text = "No recent security events yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(state.recentAuditEvents.size, key = { "audit_${state.recentAuditEvents[it].seqId}" }, contentType = { "security_audit_row" }) { idx ->
                    val event = state.recentAuditEvents[idx]
                    AuditEventRowCard(event = event)
                }
            }
        }
    }
}

@Composable
private fun AuditEventRowCard(event: ChainedSecurityEvent) {
    CashFlowCard {
        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xxs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = event.eventType.toFriendlyLabel(),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (event.severity != SecurityEventSeverity.INFO) {
                    CashFlowStatusBadge(
                        label = when (event.severity) {
                            SecurityEventSeverity.CRITICAL -> "Alert"
                            SecurityEventSeverity.WARNING -> "Notice"
                            SecurityEventSeverity.INFO -> "Info"
                        },
                        containerColor = when (event.severity) {
                            SecurityEventSeverity.CRITICAL -> MaterialTheme.colorScheme.errorContainer
                            SecurityEventSeverity.WARNING -> MaterialTheme.colorScheme.tertiaryContainer
                            SecurityEventSeverity.INFO -> MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = when (event.severity) {
                            SecurityEventSeverity.CRITICAL -> MaterialTheme.colorScheme.onErrorContainer
                            SecurityEventSeverity.WARNING -> MaterialTheme.colorScheme.onTertiaryContainer
                            SecurityEventSeverity.INFO -> MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    )
                }
            }
            val timestamp = AUDIT_TIME_FORMATTER.format(
                Instant.ofEpochMilli(event.occurredAtEpochMs).atZone(ZoneId.systemDefault()),
            )
            Text(
                text = timestamp,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun SecurityEventType.toFriendlyLabel(): String = when (this) {
    SecurityEventType.AUTH_SUCCESS_PIN -> "Unlocked with mPIN"
    SecurityEventType.AUTH_SUCCESS_BIOMETRIC -> "Unlocked with biometrics"
    SecurityEventType.AUTH_SUCCESS_DEVICE_CREDENTIAL -> "Unlocked with phone screen lock"
    SecurityEventType.AUTH_FAILURE_PIN -> "Incorrect mPIN attempt"
    SecurityEventType.AUTH_LOCKOUT -> "Temporary lock after failed attempts"
    SecurityEventType.REAUTH_SUCCESS -> "Identity verified"
    SecurityEventType.REAUTH_FAILURE -> "Identity verification failed"
    SecurityEventType.MANUAL_LOCK -> "Vault locked"
    SecurityEventType.TIMEOUT_LOCK -> "Auto-locked after inactivity"
    SecurityEventType.PIN_CHANGED -> "mPIN changed"
    SecurityEventType.BIOMETRIC_TOGGLED -> "Biometric unlock setting updated"
    SecurityEventType.DEVICE_CREDENTIAL_TOGGLED -> "Phone lock fallback updated"
    SecurityEventType.RECOVERY_KEY_CREATED -> "Recovery Key created"
    SecurityEventType.RECOVERY_KEY_USED -> "Unlocked using Recovery Key"
    SecurityEventType.KEY_ROTATED -> "Security key refreshed"
    SecurityEventType.KEY_INVALIDATED -> "Biometric key reset by system"
    SecurityEventType.LOCKOUT_TAMPER_DETECTED -> "Lockout check warning"
    SecurityEventType.BACKUP_EXPORTED -> "Encrypted backup created"
    SecurityEventType.BACKUP_RESTORED -> "Backup restored"
    SecurityEventType.CSV_EXPORTED -> "CSV exported"
    SecurityEventType.PDF_EXPORTED -> "PDF exported"
    SecurityEventType.XLSX_EXPORTED -> "Excel file exported"
    SecurityEventType.ROOT_WARNING -> "Device security notice"
    SecurityEventType.SIGNATURE_WARNING -> "App integrity notice"
    SecurityEventType.DATA_WIPED -> "Vault data erased"
    SecurityEventType.SMS_IMPORTED_DATA_DELETED -> "Imported alert data cleared"
}

private val INACTIVITY_OPTIONS_SECONDS = listOf(60L, 120L, 300L, 600L, 900L)

private val AUDIT_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy, hh:mm a")

private fun formatTimeoutLabel(seconds: Long): String = when {
    seconds < 60L -> "${seconds}s"
    seconds == 60L -> "1 min"
    else -> "${seconds / 60L} min"
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
