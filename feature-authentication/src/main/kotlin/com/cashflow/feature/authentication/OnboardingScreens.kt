package com.cashflow.feature.authentication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowHeroCard
import com.cashflow.core.designsystem.components.CashFlowLoadingIndicator
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.PinPolicy
import com.cashflow.core.security.biometric.BiometricAvailability
import com.cashflow.core.security.hardening.EnvironmentIntegrityReport
import com.cashflow.core.sms.SmsPermissionGuidanceState
import com.cashflow.core.ui.permissions.SmsPermissionStatusRow
import com.cashflow.core.ui.permissions.SmsRestrictedSettingsCard
import com.cashflow.core.ui.permissions.rememberSmsPermissionController

@Composable
fun EnvironmentWarningBanner(
    report: EnvironmentIntegrityReport,
    modifier: Modifier = Modifier,
) {
    if (!report.isCompromised || report.advisoryMessage == null) return
    CashFlowCard(
        modifier = modifier,
        containerColor = CashFlowTheme.semanticColors.warningContainer,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = "Environment security notice",
                tint = CashFlowTheme.semanticColors.warning,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
            Column {
                Text(
                    text = "Device Environment Advisory",
                    style = MaterialTheme.typography.titleSmall,
                    color = CashFlowTheme.semanticColors.warning,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                Text(
                    text = report.advisoryMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
fun WelcomeOnboardingScreen(
    viewModel: OnboardingViewModel,
    onContinue: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.lg),
        ) {
            item {
                CashFlowStatusBadge(
                    label = "100% Offline • Zero Network Permissions",
                    containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                    contentColor = CashFlowTheme.semanticColors.securityVerified,
                    icon = Icons.Rounded.Shield,
                )
            }
            item {
                EnvironmentWarningBanner(report = state.environmentReport)
            }
            item {
                CashFlowHeroCard {
                    Text(
                        text = "Welcome to CashFlow",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = "Private personal finance intelligence living entirely inside an encrypted vault on your device.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            item {
                SecurityPillarCard(
                    title = "Zero-Network Guarantee",
                    body = "No internet permission, no cloud sync, no analytics, and no remote servers.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "Encrypted SQLCipher Vault",
                    body = "Every transaction, account, and audit log is encrypted at rest using AES-256.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "User-Controlled Keys",
                    body = "Protected by your independent CashFlow PIN, optional Strong Biometrics, and a 256-bit Recovery Key.",
                )
            }
            item {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                CashFlowPrimaryButton(
                    text = "Set Up Your Vault",
                    onClick = onContinue,
                    icon = Icons.Rounded.Lock,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecuritySetupScreen(
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Security Setup") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item {
                Text(
                    text = "Three layers protect your financial vault:",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                SecurityPillarCard(
                    title = "1. Independent CashFlow PIN or Passphrase",
                    body = "Minimum ${PinPolicy.MIN_LENGTH} digits or passphrase. Hardened with Argon2id and Android Keystore hardware wrapping.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "2. Optional Strong Biometrics",
                    body = "Hardware-backed BIOMETRIC_STRONG unlock bound to a cryptographic cipher. Device lock fallback stays OFF by default.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "3. Mandatory 256-bit Recovery Key",
                    body = "Works even if you forget your PIN or reset device biometrics. There is no cloud backup or developer backdoor.",
                )
            }
            item {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                CashFlowPrimaryButton(
                    text = "Create Vault PIN",
                    onClick = onContinue,
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinCreationScreen(
    viewModel: OnboardingViewModel,
    onBack: () -> Unit,
    onVaultCreated: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var inputText by remember(state.pinStep, state.usePassphraseMode) { mutableStateOf("") }
    var revealSecret by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.pinStep == PinCreationStep.ENTER_NEW) "Create Vault PIN" else "Confirm Vault PIN",
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (state.pinStep == PinCreationStep.CONFIRM_NEW) {
                                viewModel.restartPinEntry()
                            } else {
                                onBack()
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    FilterChip(
                        selected = !state.usePassphraseMode,
                        onClick = { viewModel.setPassphraseMode(false) },
                        label = { Text("Numeric PIN (8+ digits)") },
                    )
                    FilterChip(
                        selected = state.usePassphraseMode,
                        onClick = { viewModel.setPassphraseMode(true) },
                        label = { Text("Passphrase") },
                    )
                }
            }
            item {
                Text(
                    text = if (state.pinStep == PinCreationStep.ENTER_NEW) {
                        "Choose an independent CashFlow ${if (state.usePassphraseMode) "passphrase" else "PIN"} (minimum ${PinPolicy.MIN_LENGTH} characters). It is never stored in plaintext."
                    } else {
                        "Re-enter your ${if (state.usePassphraseMode) "passphrase" else "PIN"} to confirm and initialize your encrypted vault."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { next ->
                        inputText = if (state.usePassphraseMode) {
                            next.take(PinPolicy.MAX_LENGTH)
                        } else {
                            next.filter { it.isDigit() }.take(PinPolicy.MAX_LENGTH)
                        }
                    },
                    label = {
                        Text(
                            if (state.pinStep == PinCreationStep.ENTER_NEW) {
                                if (state.usePassphraseMode) "Vault Passphrase" else "Vault PIN (min 8 digits)"
                            } else {
                                "Confirm ${if (state.usePassphraseMode) "Passphrase" else "PIN"}"
                            },
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (revealSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (state.usePassphraseMode) KeyboardType.Password else KeyboardType.NumberPassword,
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        IconButton(onClick = { revealSecret = !revealSecret }) {
                            Icon(
                                imageVector = if (revealSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealSecret) "Hide PIN" else "Show PIN",
                            )
                        }
                    },
                    isError = state.pinValidationError != null || state.errorMessage != null,
                    supportingText = {
                        val msg = state.pinValidationError ?: state.errorMessage
                        if (msg != null) {
                            Text(text = msg, color = MaterialTheme.colorScheme.error)
                        } else {
                            Text("${inputText.length} / ${PinPolicy.MIN_LENGTH}+ characters")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                if (state.isCreatingVault) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CashFlowLoadingIndicator(modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.md))
                        Text("Deriving Argon2id vault keys...", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    CashFlowPrimaryButton(
                        text = if (state.pinStep == PinCreationStep.ENTER_NEW) "Continue" else "Create Encrypted Vault",
                        enabled = inputText.length >= PinPolicy.MIN_LENGTH,
                        onClick = {
                            val chars = inputText.toCharArray()
                            inputText = ""
                            if (state.pinStep == PinCreationStep.ENTER_NEW) {
                                viewModel.submitFirstPin(chars)
                            } else {
                                viewModel.confirmPinAndCreateVault(chars, onSuccess = onVaultCreated)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BiometricConfigScreen(
    viewModel: OnboardingViewModel,
    onContinue: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? FragmentActivity

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Biometric Unlock") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item {
                CashFlowCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                        Text("Strong Biometrics (Recommended)", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = when (state.biometricAvailability) {
                            BiometricAvailability.AVAILABLE ->
                                "Bind a StrongBox/TEE cryptographic key to your device's Class 3 biometric sensor. Adding a new fingerprint automatically invalidates this key for safety."
                            BiometricAvailability.NONE_ENROLLED ->
                                "No strong biometrics enrolled in Android Settings. You can enroll later and enable this inside CashFlow Settings."
                            BiometricAvailability.UNAVAILABLE ->
                                "Strong biometric hardware is unavailable on this device. Your CashFlow PIN protects your vault."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.biometricEnrolled) {
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                        CashFlowStatusBadge(
                            label = "Strong Biometrics Enabled",
                            containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                            contentColor = CashFlowTheme.semanticColors.securityVerified,
                            icon = Icons.Rounded.CheckCircle,
                        )
                    } else if (state.biometricAvailability == BiometricAvailability.AVAILABLE && activity != null) {
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                        CashFlowTonalButton(
                            text = "Enable Strong Biometrics",
                            icon = Icons.Rounded.Fingerprint,
                            onClick = { viewModel.enrollStrongBiometric(activity) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item {
                CashFlowCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhonelinkLock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                            Column {
                                Text("Android Device Lock Fallback", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "OFF by default. Trade-off: allows your phone's screen PIN/pattern to unlock CashFlow in addition to your independent PIN.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                        Switch(
                            checked = state.deviceCredentialOptIn,
                            enabled = state.deviceCredentialAvailable && activity != null,
                            onCheckedChange = { checked ->
                                viewModel.setDeviceCredentialOptIn(checked, activity)
                            },
                        )
                    }
                }
            }
            if (state.errorMessage != null) {
                item {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                CashFlowPrimaryButton(
                    text = "Continue to Mandatory Recovery Key",
                    onClick = onContinue,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecoveryKeySetupScreen(
    viewModel: OnboardingViewModel,
    onCompleted: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Save Recovery Key") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item {
                CashFlowCard(containerColor = CashFlowTheme.semanticColors.warningContainer) {
                    Text(
                        text = "Write this 256-bit Recovery Key down offline",
                        style = MaterialTheme.typography.titleSmall,
                        color = CashFlowTheme.semanticColors.warning,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                    Text(
                        text = "CashFlow has zero cloud servers and zero developer backdoors. If you forget your PIN and lose this Recovery Key, your encrypted financial data cannot be recovered.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item {
                CashFlowCard {
                    Text(
                        text = "Your 8-Group Recovery Key",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    val rows = state.recoveryGroups.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                        rows.forEachIndexed { rowIdx, pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                            ) {
                                pair.forEachIndexed { colIdx, group ->
                                    val groupNum = rowIdx * 2 + colIdx + 1
                                    Text(
                                        text = "$groupNum. $group",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                    CashFlowTonalButton(
                        text = if (state.clipboardCopiedNotice) "Copied (Auto-clears in 60s)" else "Copy Securely (Auto-clears in 60s)",
                        icon = Icons.Rounded.ContentCopy,
                        onClick = { viewModel.copyRecoveryKeyWithGuard() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item {
                CashFlowCard {
                    Text(
                        text = "Confirm You Saved It",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                    Text(
                        text = "Enter the requested groups from your written Recovery Key to verify accuracy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    state.verificationGroupIndices.forEach { groupIndex ->
                        OutlinedTextField(
                            value = state.verificationInputs[groupIndex].orEmpty(),
                            onValueChange = { viewModel.updateVerificationInput(groupIndex, it) },
                            label = { Text("Enter Group #${groupIndex + 1} (7 characters)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = CashFlowTheme.spacing.xs),
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = state.dataLossAcknowledged,
                        onCheckedChange = { viewModel.setDataLossAcknowledged(it) },
                    )
                    Spacer(modifier = Modifier.width(CashFlowTheme.spacing.xs))
                    Text(
                        text = "I have saved my Recovery Key offline and understand that losing both my PIN and Recovery Key causes permanent, irreversible data loss.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (state.errorMessage != null) {
                item {
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item {
                CashFlowPrimaryButton(
                    text = "Verify & Continue",
                    onClick = {
                        if (viewModel.verifyRecoveryKeySetup()) {
                            onCompleted()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsPermissionSetupScreen(
    onFinished: () -> Unit,
) {
    val controller = rememberSmsPermissionController()
    val state = controller.state

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("SMS Tracking Setup") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.screenHorizontal,
                vertical = CashFlowTheme.spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item(key = "sms_setup_badge") {
                CashFlowStatusBadge(
                    label = "Optional • 100% On-Device Read-Only",
                    containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                    contentColor = CashFlowTheme.semanticColors.securityVerified,
                    icon = Icons.Rounded.Shield,
                )
            }

            item(key = "sms_setup_intro") {
                CashFlowCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Sms,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                        Text(
                            text = "Automatic Local SMS Tracking",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = "Grant RECEIVE_SMS and READ_SMS to detect bank, card, and UPI alerts automatically on-device and run optional read-only historical imports. CashFlow has zero network permissions and never stores OTPs or full raw SMS bodies.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                        SmsPermissionStatusRow(
                            label = "Real-time SMS Intake (RECEIVE_SMS)",
                            granted = state.snapshot.receiveSmsGranted,
                        )
                        SmsPermissionStatusRow(
                            label = "Historical SMS Import (READ_SMS)",
                            granted = state.snapshot.readSmsGranted,
                        )
                    }
                }
            }

            if (state.isFullyGranted) {
                item(key = "sms_setup_granted") {
                    CashFlowCard(containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = CashFlowTheme.semanticColors.securityVerified,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                            Text(
                                text = "SMS Permissions Enabled",
                                style = MaterialTheme.typography.titleSmall,
                                color = CashFlowTheme.semanticColors.securityVerified,
                            )
                        }
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                        Text(
                            text = "CashFlow will automatically parse incoming bank and UPI alerts locally inside your encrypted vault.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (state.guidanceState == SmsPermissionGuidanceState.DENIED_CAN_RETRY) {
                item(key = "sms_setup_declined") {
                    CashFlowCard {
                        Text(
                            text = "SMS permissions were not granted",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                        Text(
                            text = "You can try granting them again below, or skip now and enable SMS anytime in Settings -> SMS Processing & Import.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (state.showAppInfoRecoveryCard) {
                item(key = "sms_setup_restricted") {
                    SmsRestrictedSettingsCard(
                        state = state,
                        onOpenAppInfo = controller.openAppInfo,
                        onRequestPermissions = controller.requestPermissions,
                    )
                }
            }

            item(key = "sms_setup_actions") {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                if (state.isFullyGranted) {
                    CashFlowPrimaryButton(
                        text = "Enter CashFlow",
                        onClick = onFinished,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                        if (!state.returnedFromSettingsStillDenied) {
                            CashFlowPrimaryButton(
                                text = "Grant SMS Permissions",
                                icon = Icons.Rounded.Sms,
                                onClick = controller.requestPermissions,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        CashFlowTonalButton(
                            text = "Skip for Now (Manual Mode)",
                            onClick = onFinished,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityPillarCard(
    title: String,
    body: String,
) {
    CashFlowCard {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
