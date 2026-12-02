package com.cashflow.feature.authentication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.core.designsystem.components.CashFlowOtpPinField
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.security.PinPolicy

/**
 * Reusable step-up re-authentication dialog for sensitive actions (PIN change,
 * key rotation, encrypted backup export/restore, CSV export, data wipe).
 */
@Composable
fun ReauthenticationDialog(
    actionTitle: String,
    actionDescription: String,
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit,
    viewModel: ReauthViewModel = hiltViewModel(),
) {
    val isVerifying by viewModel.isVerifying.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    var pinInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = {
            if (!isVerifying) {
                viewModel.clearError()
                onDismiss()
            }
        },
        title = { Text(actionTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                Text(
                    text = actionDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CashFlowOtpPinField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    length = PinPolicy.MPIN_LENGTH,
                    label = "Enter 6-digit mPIN",
                    errorMessage = errorMessage,
                    enabled = !isVerifying,
                    onDone = {
                        if (!isVerifying && pinInput.length == PinPolicy.MPIN_LENGTH) {
                            val chars = pinInput.toCharArray()
                            pinInput = ""
                            viewModel.verifyPin(chars, onAuthenticated = onAuthenticated)
                        }
                    },
                )
            }
        },
        confirmButton = {
            CashFlowPrimaryButton(
                text = if (isVerifying) "Verifying..." else "Verify",
                enabled = !isVerifying && pinInput.length == PinPolicy.MPIN_LENGTH,
                onClick = {
                    val chars = pinInput.toCharArray()
                    pinInput = ""
                    viewModel.verifyPin(chars, onAuthenticated = onAuthenticated)
                },
            )
        },
        dismissButton = {
            TextButton(
                enabled = !isVerifying,
                onClick = {
                    viewModel.clearError()
                    onDismiss()
                },
            ) {
                Text("Cancel")
            }
        },
    )
}
