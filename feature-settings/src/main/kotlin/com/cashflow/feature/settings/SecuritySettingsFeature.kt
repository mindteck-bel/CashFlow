package com.cashflow.feature.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.error.AppResult
import com.cashflow.core.security.ChainedSecurityEvent
import com.cashflow.core.security.DatabaseRekeyHook
import com.cashflow.core.security.SecurityAuditHashChain
import com.cashflow.core.security.SecurityAuditReader
import com.cashflow.core.security.SecurityEventSeverity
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
                    title = "Enable Strong Biometric Unlock",
                    subtitle = "Hardware-bound key unlock for CashFlow Vault",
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
                                                statusMessage = "Strong biometric unlock enabled.",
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
            -> _uiState.update { it.copy(errorMessage = "Strong biometrics are not available on this device.") }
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
            _uiState.update { it.copy(errorMessage = "Verify your identity first before rotating DB_DEK.") }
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
                            statusMessage = "Database encryption key rotated to key version v${res.value}. Re-enroll biometrics if desired.",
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
            _uiState.update { it.copy(errorMessage = "Verify your identity first before regenerating the Recovery Key.") }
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
                                statusMessage = "New 256-bit Recovery Key generated. Record it offline now — your previous Recovery Key is invalidated.",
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

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    FeatureShellScreen(
        title = "Security Settings",
        subtitle = "Hardware-backed PIN & biometrics, key lifecycle, integrity checks, and tamper-evident audit log.",
        badgeLabel = "Screen 23 • Security",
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
                        text = "PIN changes, DB_DEK rotation, and Recovery Key regeneration require a fresh identity check within 5 minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.isReauthFresh) {
                        Button(
                            onClick = viewModel::requestReauth,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Verify Identity Now")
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
                                text = "Strong Biometrics (BIOMETRIC_STRONG)",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Hardware-bound CryptoObject unlock. Automatically revoked if biometrics change.",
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
                                text = "Device Credential Fallback (Opt-In)",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "Trade-off: OFF by default. Enabling allows your Android screen lock to unlock CashFlow even if it is weaker than your Vault PIN.",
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
                        text = "Auto-Lock Inactivity Timeout",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Automatically lock the vault and wipe keys from memory after idle time.",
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

        // Change PIN
        item(key = "change_pin_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Change Vault PIN",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { currentPin = it },
                        label = { Text("Current PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it },
                        label = { Text("New PIN (8+ digits, non-sequential)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it },
                        label = { Text("Confirm New PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            viewModel.changePin(currentPin, newPin, confirmPin)
                            currentPin = ""
                            newPin = ""
                            confirmPin = ""
                        },
                        enabled = state.isReauthFresh && !state.isLoading &&
                            currentPin.isNotBlank() && newPin.isNotBlank() && confirmPin.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Update Vault PIN")
                    }
                }
            }
        }

        // Rotate Database Encryption Key (DB_DEK)
        item(key = "rotate_dek_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Rotate Database Key (DB_DEK)",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = "Key v${state.vaultStatus.keyVersion}",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Text(
                        text = "Re-encrypts the local SQLCipher database with a fresh 256-bit DB_DEK and updates PIN & Recovery Key slots atomically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = rekeyPin,
                        onValueChange = { rekeyPin = it },
                        label = { Text("Current PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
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
                            rekeyPin.isNotBlank() && rekeyRecoveryKey.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Rotate Database Encryption Key")
                    }
                }
            }
        }

        // Regenerate Recovery Key
        item(key = "regenerate_recovery_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text(
                        text = "Regenerate Recovery Key",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Generates a new 256-bit Recovery Key and immediately invalidates the old one. Store the new key safely offline.",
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

        // Environment Integrity Card
        item(key = "environment_integrity_card") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Environment Integrity",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = if (state.integrityReport.isCompromised) "Advisory Warning" else "Standard",
                            containerColor = if (state.integrityReport.isCompromised) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (state.integrityReport.isCompromised) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        )
                    }
                    Text(
                        text = state.integrityReport.advisoryMessage
                            ?: "No root binaries, writable system partitions, or unexpected runtime tampering indicators detected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.integrityReport.indicators.forEach { indicator ->
                        Text(
                            text = "• ${indicator.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        // Tamper-Evident Security Event Audit Log
        item(key = "audit_log_header") {
            CashFlowSectionHeader(title = "Tamper-Evident Security Audit Log")
        }

        item(key = "audit_chain_status") {
            val verification = state.auditVerification
            val isIntact = verification is SecurityAuditHashChain.VerificationResult.Valid
            val statusText = when (verification) {
                is SecurityAuditHashChain.VerificationResult.Valid ->
                    "SHA-256 hash chain verified across ${verification.checkedCount} event(s)."
                is SecurityAuditHashChain.VerificationResult.Tampered ->
                    "Hash chain mismatch at sequence #${verification.brokenSeqId}: ${verification.reason}"
            }
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Chain Verification",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        CashFlowStatusBadge(
                            label = if (isIntact) "INTACT" else "TAMPERED",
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
                        text = "No security audit events recorded yet.",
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
                    text = "#${event.seqId} • ${event.eventType.name}",
                    style = MaterialTheme.typography.titleSmall,
                )
                CashFlowStatusBadge(
                    label = event.severity.name,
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
            val timestamp = AUDIT_TIME_FORMATTER.format(
                Instant.ofEpochMilli(event.occurredAtEpochMs).atZone(ZoneId.systemDefault()),
            )
            val detail = event.detailCode?.let { " • $it" }.orEmpty()
            Text(
                text = "$timestamp • ${event.actorContext}$detail",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val INACTIVITY_OPTIONS_SECONDS = listOf(60L, 120L, 300L, 600L, 900L)

private val AUDIT_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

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
