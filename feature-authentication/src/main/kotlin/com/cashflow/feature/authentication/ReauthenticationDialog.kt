package com.cashflow.feature.authentication

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.take(PinPolicy.MAX_LENGTH) },
                    label = { Text("Enter CashFlow PIN") },
                    singleLine = true,
                    enabled = !isVerifying,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                    ),
                    isError = errorMessage != null,
                    supportingText = {
                        if (errorMessage != null) {
                            Text(errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            CashFlowPrimaryButton(
                text = if (isVerifying) "Verifying..." else "Verify",
                enabled = !isVerifying && pinInput.length >= PinPolicy.MIN_LENGTH,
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
