package com.cashflow.feature.authentication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.core.designsystem.components.CashFlowBrandLogo
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowLoadingIndicator
import com.cashflow.core.designsystem.components.CashFlowOtpPinField
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.PinPolicy

@Composable
fun VaultLockScreen(
    modifier: Modifier = Modifier,
    viewModel: VaultLockViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? FragmentActivity

    var pinInput by remember { mutableStateOf("") }

    var recoveryInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }

    // Re-read vault lockout counters whenever this screen is shown so a prior successful
    // unlock cannot leave stale "Incorrect PIN (attempt N)" text in a retained ViewModel.
    LaunchedEffect(Unit) {
        viewModel.refreshStatus()
    }

    val lockActivity = activity
    val canOfferBiometric = state.biometricEnabled &&
        state.biometricAvailable &&
        lockActivity != null &&
        !state.showRecoveryReset &&
        state.lockoutRemainingSeconds == 0L &&
        !state.isBusy

    // Auto-offer biometric once per lock-screen appearance. Cancel keeps mPIN; do not re-open.
    LaunchedEffect(
        canOfferBiometric,
        state.biometricAutoOfferConsumed,
    ) {
        if (canOfferBiometric && !state.biometricAutoOfferConsumed && lockActivity != null) {
            viewModel.launchStrongBiometricUnlock(lockActivity, fromAutoOffer = true)
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                horizontal = CashFlowTheme.spacing.xl,
                vertical = CashFlowTheme.spacing.xl,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            item {
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
                CashFlowStatusBadge(
                    label = "Offline Vault • Private & Locked",
                    containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                    contentColor = CashFlowTheme.semanticColors.securityVerified,
                    icon = Icons.Rounded.Shield,
                )
            }
            item {
                EnvironmentWarningBanner(report = state.environmentReport)
            }
            item {
                CashFlowBrandLogo(
                    size = 84.dp,
                    animated = state.isBusy,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                Text(
                    text = "CashFlow",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xxs))
                Text(
                    text = "Your money. Your control.",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                Text(
                    text = "Welcome Back",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
            }

            if (state.keyInvalidatedBanner != null) {
                item {
                    CashFlowCard(containerColor = CashFlowTheme.semanticColors.warningContainer) {
                        Text(
                            text = state.keyInvalidatedBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.keystoreCorruptedBanner != null) {
                item {
                    CashFlowCard(containerColor = CashFlowTheme.semanticColors.warningContainer) {
                        Text(
                            text = state.keystoreCorruptedBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.lockoutRemainingSeconds > 0L) {
                item {
                    CashFlowCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                        Text(
                            text = "Vault Temporarily Locked",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                        Text(
                            text = "Retry available in ${state.lockoutRemainingSeconds} seconds.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (!state.showRecoveryReset) {
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        CashFlowOtpPinField(
                            value = pinInput,
                            onValueChange = { pinInput = it },
                            length = PinPolicy.MPIN_LENGTH,
                            label = "Enter 6-digit mPIN",
                            errorMessage = state.errorMessage,
                            enabled = !state.isBusy && state.lockoutRemainingSeconds == 0L,
                            onDone = {
                                if (pinInput.length == PinPolicy.MPIN_LENGTH && !state.isBusy && state.lockoutRemainingSeconds == 0L) {
                                    val chars = pinInput.toCharArray()
                                    pinInput = ""
                                    viewModel.unlockWithPin(chars)
                                }
                            },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = { viewModel.toggleRecoveryReset(true) }) {
                                Text("Forgot mPIN?")
                            }
                        }
                    }
                }
                item {
                    if (state.isBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CashFlowLoadingIndicator(modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                            Text("Unlocking CashFlow...", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        CashFlowPrimaryButton(
                            text = "Unlock",
                            enabled = pinInput.length == PinPolicy.MPIN_LENGTH && state.lockoutRemainingSeconds == 0L,
                            onClick = {
                                val chars = pinInput.toCharArray()
                                pinInput = ""
                                viewModel.unlockWithPin(chars)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (state.biometricEnabled && state.biometricAvailable && activity != null) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f))
                            Text(
                                text = "OR",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f))
                        }
                    }
                    item {
                        CashFlowTonalButton(
                            text = "Unlock with Fingerprint / Face",
                            icon = Icons.Rounded.Fingerprint,
                            enabled = !state.isBusy && state.lockoutRemainingSeconds == 0L,
                            onClick = { viewModel.launchStrongBiometricUnlock(activity, fromAutoOffer = false) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                        )
                    }
                }
            } else {
                item {
                    CashFlowCard {
                        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                            Text("Reset mPIN with Recovery Key", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Enter your Recovery Key and choose a new 6-digit mPIN. All your saved financial data stays intact.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = recoveryInput,
                                onValueChange = { recoveryInput = it },
                                label = { Text("Recovery Key") },
                                singleLine = false,
                                maxLines = 3,
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            CashFlowOtpPinField(
                                value = newPinInput,
                                onValueChange = { newPinInput = it },
                                length = PinPolicy.MPIN_LENGTH,
                                label = "New 6-digit mPIN",
                                enabled = !state.isBusy,
                            )
                            CashFlowOtpPinField(
                                value = confirmPinInput,
                                onValueChange = { confirmPinInput = it },
                                length = PinPolicy.MPIN_LENGTH,
                                label = "Confirm new 6-digit mPIN",
                                errorMessage = state.recoveryResetError,
                                enabled = !state.isBusy,
                            )
                            CashFlowPrimaryButton(
                                text = "Reset mPIN & Unlock",
                                enabled = !state.isBusy && recoveryInput.isNotBlank() &&
                                    newPinInput.length == PinPolicy.MPIN_LENGTH &&
                                    confirmPinInput.length == PinPolicy.MPIN_LENGTH,
                                onClick = {
                                    val rec = recoveryInput
                                    val p1 = newPinInput.toCharArray()
                                    val p2 = confirmPinInput.toCharArray()
                                    newPinInput = ""
                                    confirmPinInput = ""
                                    viewModel.resetPinWithRecoveryKey(rec, p1, p2)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(
                                onClick = { viewModel.toggleRecoveryReset(false) },
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(CashFlowTheme.spacing.xs))
                                Text("Back to mPIN Unlock")
                            }
                        }
                    }
                }
            }
        }
    }
}
