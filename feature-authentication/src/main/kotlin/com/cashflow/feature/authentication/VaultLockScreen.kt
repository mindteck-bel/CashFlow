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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowLoadingIndicator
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
    var revealPin by remember { mutableStateOf(false) }

    var recoveryInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }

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
                    label = "Offline Vault • AES-256 Encrypted",
                    containerColor = CashFlowTheme.semanticColors.securityVerifiedContainer,
                    contentColor = CashFlowTheme.semanticColors.securityVerified,
                    icon = Icons.Rounded.Shield,
                )
            }
            item {
                EnvironmentWarningBanner(report = state.environmentReport)
            }
            item {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "CashFlow vault",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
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
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.take(PinPolicy.MAX_LENGTH) },
                        label = { Text("CashFlow PIN or Passphrase") },
                        singleLine = true,
                        enabled = !state.isBusy && state.lockoutRemainingSeconds == 0L,
                        visualTransformation = if (revealPin) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                        trailingIcon = {
                            IconButton(onClick = { revealPin = !revealPin }) {
                                Icon(
                                    imageVector = if (revealPin) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (revealPin) "Hide PIN" else "Show PIN",
                                )
                            }
                        },
                        isError = state.errorMessage != null,
                        supportingText = {
                            if (state.errorMessage != null) {
                                Text(state.errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    if (state.isBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CashFlowLoadingIndicator(modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
                            Text("Verifying vault credentials...", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        CashFlowPrimaryButton(
                            text = "Unlock with PIN",
                            enabled = pinInput.length >= PinPolicy.MIN_LENGTH && state.lockoutRemainingSeconds == 0L,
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
                        CashFlowTonalButton(
                            text = "Unlock with Strong Biometrics",
                            icon = Icons.Rounded.Fingerprint,
                            enabled = !state.isBusy,
                            onClick = { viewModel.launchStrongBiometricUnlock(activity) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (state.deviceCredentialEnabled && activity != null) {
                    item {
                        CashFlowTonalButton(
                            text = "Unlock with Android Device Lock",
                            icon = Icons.Rounded.PhonelinkLock,
                            enabled = !state.isBusy,
                            onClick = { viewModel.launchDeviceCredentialUnlock(activity) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item {
                    TextButton(onClick = { viewModel.toggleRecoveryReset(true) }) {
                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.xs))
                        Text("Forgot PIN? Reset with Recovery Key")
                    }
                }
            } else {
                item {
                    CashFlowCard {
                        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                            Text("Reset PIN with Recovery Key", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Enter your 8-group 256-bit Recovery Key and choose a new PIN. Your encrypted financial data stays intact.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = recoveryInput,
                                onValueChange = { recoveryInput = it },
                                label = { Text("256-bit Recovery Key") },
                                singleLine = false,
                                maxLines = 3,
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = newPinInput,
                                onValueChange = { newPinInput = it.take(PinPolicy.MAX_LENGTH) },
                                label = { Text("New PIN or Passphrase (8+ chars)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = confirmPinInput,
                                onValueChange = { confirmPinInput = it.take(PinPolicy.MAX_LENGTH) },
                                label = { Text("Confirm New PIN") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    autoCorrectEnabled = false,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (state.recoveryResetError != null) {
                                Text(
                                    text = state.recoveryResetError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            CashFlowPrimaryButton(
                                text = "Reset PIN & Unlock Vault",
                                enabled = !state.isBusy && recoveryInput.isNotBlank() && newPinInput.length >= PinPolicy.MIN_LENGTH,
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
                                Text("Back to PIN Unlock")
                            }
                        }
                    }
                }
            }
        }
    }
}
