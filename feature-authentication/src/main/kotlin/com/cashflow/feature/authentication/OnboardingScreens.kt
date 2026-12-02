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
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.core.designsystem.components.CashFlowBrandLogo
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowHeroCard
import com.cashflow.core.designsystem.components.CashFlowLoadingIndicator
import com.cashflow.core.designsystem.components.CashFlowOtpPinField
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.PinPolicy
import com.cashflow.core.security.biometric.BiometricAvailability
import com.cashflow.core.security.hardening.EnvironmentIntegrityReport
import com.cashflow.core.ui.permissions.NotificationAccessRestrictedSettingsCard
import com.cashflow.core.ui.permissions.NotificationAccessStatusRow
import com.cashflow.core.ui.permissions.rememberNotificationAccessController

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
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CashFlowBrandLogo(size = 84.dp)
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                }
                CashFlowHeroCard {
                    Text(
                        text = "CashFlow",
                        style = MaterialTheme.typography.headlineLarge,
                        color = CashFlowTheme.semanticColors.heroContent,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                    Text(
                        text = "Your money. Your control.",
                        style = MaterialTheme.typography.titleMedium,
                        color = CashFlowTheme.semanticColors.heroContentMuted,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = "Welcome",
                        style = MaterialTheme.typography.headlineSmall,
                        color = CashFlowTheme.semanticColors.heroContent,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = "Track expenses, budgets, and goals privately in an offline personal vault.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = CashFlowTheme.semanticColors.heroContentMuted,
                    )
                }
            }
            item {
                SecurityPillarCard(
                    title = "100% Offline Guarantee",
                    body = "No internet permission, no cloud sync, no ads, and no tracking.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "Private Local Vault",
                    body = "All your transactions, accounts, and balances stay locked securely on your phone.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "You Hold the Keys",
                    body = "Protected by your 6-digit mPIN, optional fingerprint/face unlock, and a backup Recovery Key.",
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CashFlowBrandLogo(size = 64.dp)
                }
            }
            item {
                Text(
                    text = "Three layers protect your money:",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                SecurityPillarCard(
                    title = "1. Your 6-Digit mPIN",
                    body = "A private 6-digit PIN separate from your phone lock, secured by your device's built-in security hardware.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "2. Optional Fingerprint or Face Unlock",
                    body = "Quick biometric unlock. Using your phone's general screen lock stays off unless you turn it on.",
                )
            }
            item {
                SecurityPillarCard(
                    title = "3. Personal Recovery Key",
                    body = "Lets you regain access if you ever forget your mPIN. There is no cloud account or backdoor.",
                )
            }
            item {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                CashFlowPrimaryButton(
                    text = "Set 6-Digit mPIN",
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
    var inputText by remember(state.pinStep) { mutableStateOf("") }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.pinStep == PinCreationStep.ENTER_NEW) "Set 6-Digit mPIN" else "Confirm 6-Digit mPIN",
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CashFlowBrandLogo(size = 72.dp, animated = state.isCreatingVault)
                }
            }
            item {
                Text(
                    text = if (state.pinStep == PinCreationStep.ENTER_NEW) {
                        "Choose a 6-digit mPIN to lock CashFlow. Avoid simple sequences like 123456."
                    } else {
                        "Re-enter your 6-digit mPIN to confirm and create your private vault."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                CashFlowOtpPinField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    length = PinPolicy.MPIN_LENGTH,
                    label = if (state.pinStep == PinCreationStep.ENTER_NEW) {
                        "Enter 6-digit mPIN"
                    } else {
                        "Confirm 6-digit mPIN"
                    },
                    helperText = "${inputText.length} / ${PinPolicy.MPIN_LENGTH} digits",
                    errorMessage = state.pinValidationError ?: state.errorMessage,
                    enabled = !state.isCreatingVault,
                    onDone = {
                        if (inputText.length == PinPolicy.MPIN_LENGTH) {
                            val chars = inputText.toCharArray()
                            inputText = ""
                            if (state.pinStep == PinCreationStep.ENTER_NEW) {
                                viewModel.submitFirstPin(chars)
                            } else {
                                viewModel.confirmPinAndCreateVault(chars, onSuccess = onVaultCreated)
                            }
                        }
                    },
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
                        Text("Securing your private vault...", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    CashFlowPrimaryButton(
                        text = if (state.pinStep == PinCreationStep.ENTER_NEW) "Continue" else "Create Vault",
                        enabled = inputText.length == PinPolicy.MPIN_LENGTH,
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
                        Text("Fingerprint or Face Unlock (Recommended)", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = when (state.biometricAvailability) {
                            BiometricAvailability.AVAILABLE ->
                                "Use your device's built-in fingerprint or face unlock for fast access. Adding new fingerprints on your phone turns this off until you confirm your mPIN."
                            BiometricAvailability.NONE_ENROLLED ->
                                "No fingerprint or face unlock is set up in Android Settings yet. You can set it up later and enable it inside CashFlow Settings."
                            BiometricAvailability.UNAVAILABLE ->
                                "Biometric unlock isn't available on this device. Your 6-digit mPIN protects your vault."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.biometricEnrolled) {
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                        CashFlowStatusBadge(
                            label = "Biometric Unlock Enabled",
                            containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                            contentColor = CashFlowTheme.semanticColors.securityVerified,
                            icon = Icons.Rounded.CheckCircle,
                        )
                    } else if (state.biometricAvailability == BiometricAvailability.AVAILABLE && activity != null) {
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                        CashFlowTonalButton(
                            text = "Enable Fingerprint / Face Unlock",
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
                        text = "Write down your Recovery Key offline",
                        style = MaterialTheme.typography.titleSmall,
                        color = CashFlowTheme.semanticColors.warning,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                    Text(
                        text = "CashFlow works completely offline with no cloud account. If you forget your mPIN and lose this Recovery Key, your saved financial data cannot be recovered.",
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
fun NotificationAccessSetupScreen(
    onFinished: () -> Unit,
) {
    val controller = rememberNotificationAccessController()
    val state = controller.state

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Notification Access Setup") },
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
            item(key = "notification_setup_badge") {
                CashFlowStatusBadge(
                    label = "Optional • Offline only",
                    containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                    contentColor = CashFlowTheme.semanticColors.securityVerified,
                    icon = Icons.Rounded.Shield,
                )
            }

            item(key = "notification_setup_intro") {
                CashFlowCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                        Text(
                            text = "Track new bank & UPI alerts",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                    Text(
                        text = "Turn on Notification Access to log new bank, card, UPI, and SMS alerts offline. Chat apps, OTPs, and promos are ignored.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                    NotificationAccessStatusRow(
                        label = "Notification access",
                        enabled = state.isEnabled,
                    )
                }
            }

            if (state.isEnabled) {
                item(key = "notification_setup_enabled") {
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
                                text = "Notification Access Enabled",
                                style = MaterialTheme.typography.titleSmall,
                                color = CashFlowTheme.semanticColors.securityVerified,
                            )
                        }
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                        Text(
                            text = "Allowlisted bank, UPI, and SMS alerts will be parsed locally inside your vault. Customize sources anytime in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (state.showRestrictedSettingsCard) {
                item(key = "notification_setup_restricted") {
                    NotificationAccessRestrictedSettingsCard(
                        state = state,
                        onOpenAppInfo = controller.openAppInfoSettings,
                        onOpenNotificationSettings = controller.openNotificationAccessSettings,
                    )
                }
            }

            item(key = "notification_setup_actions") {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                if (state.isEnabled) {
                    CashFlowPrimaryButton(
                        text = "Enter CashFlow",
                        onClick = onFinished,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                        if (!state.showRestrictedSettingsCard) {
                            CashFlowPrimaryButton(
                                text = "Open Notification Access Settings",
                                icon = Icons.Rounded.NotificationsActive,
                                onClick = controller.openNotificationAccessSettings,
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
