package com.cashflow.core.ui.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.sms.SmsPermissionSnapshot
import com.cashflow.core.sms.SmsPermissionStateReducer
import com.cashflow.core.sms.SmsPermissionUiState

object SmsPermissionAndroidHelper {
    val REQUIRED_PERMISSIONS: Array<String> = arrayOf(
        Manifest.permission.RECEIVE_SMS,
        Manifest.permission.READ_SMS,
    )

    fun checkSnapshot(context: Context): SmsPermissionSnapshot = SmsPermissionSnapshot(
        receiveSmsGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED,
        readSmsGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED,
    )

    fun shouldShowRationale(context: Context): Boolean {
        val activity = context.findActivity() ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.RECEIVE_SMS,
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.READ_SMS,
        )
    }

    fun buildAppDetailsSettingsIntent(packageName: String): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    )

    fun openAppDetailsSettings(context: Context): Boolean {
        val intent = buildAppDetailsSettingsIntent(context.packageName).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            context.startActivity(intent)
        }.isSuccess
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

@Stable
class SmsPermissionController(
    val state: SmsPermissionUiState,
    val requestPermissions: () -> Unit,
    val openAppInfo: () -> Unit,
    val refresh: () -> Unit,
)

@Composable
fun rememberSmsPermissionController(
    onSnapshotChanged: (SmsPermissionSnapshot) -> Unit = {},
): SmsPermissionController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var uiState by remember(context) {
        mutableStateOf(
            SmsPermissionStateReducer.initial(
                SmsPermissionAndroidHelper.checkSnapshot(context),
            ),
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val latest = SmsPermissionAndroidHelper.checkSnapshot(context)
        val rationaleAfter = SmsPermissionAndroidHelper.shouldShowRationale(context)
        uiState = SmsPermissionStateReducer.onRequestResult(
            state = uiState,
            snapshot = latest,
            shouldShowRationaleAfter = rationaleAfter,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            sdkInt = Build.VERSION.SDK_INT,
        )
        onSnapshotChanged(latest)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val latest = SmsPermissionAndroidHelper.checkSnapshot(context)
                uiState = SmsPermissionStateReducer.onLifecycleResume(uiState, latest)
                onSnapshotChanged(latest)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return SmsPermissionController(
        state = uiState,
        requestPermissions = {
            val rationaleBefore = SmsPermissionAndroidHelper.shouldShowRationale(context)
            uiState = SmsPermissionStateReducer.onRequestLaunched(
                state = uiState,
                nowElapsedMs = SystemClock.elapsedRealtime(),
                shouldShowRationaleBefore = rationaleBefore,
            )
            launcher.launch(SmsPermissionAndroidHelper.REQUIRED_PERMISSIONS)
        },
        openAppInfo = {
            uiState = SmsPermissionStateReducer.onOpenedAppSettings(uiState)
            SmsPermissionAndroidHelper.openAppDetailsSettings(context)
        },
        refresh = {
            val latest = SmsPermissionAndroidHelper.checkSnapshot(context)
            uiState = SmsPermissionStateReducer.onLifecycleResume(uiState, latest)
            onSnapshotChanged(latest)
        },
    )
}

@Composable
fun SmsPermissionStatusRow(
    label: String,
    granted: Boolean,
    modifier: Modifier = Modifier,
) {
    val semantics = CashFlowTheme.semanticColors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
        CashFlowStatusBadge(
            label = if (granted) "Granted" else "Not Granted",
            containerColor = if (granted) {
                semantics.securityVerifiedContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (granted) {
                semantics.securityVerified
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
fun SmsRestrictedSettingsCard(
    state: SmsPermissionUiState,
    onOpenAppInfo: () -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.showAppInfoRecoveryCard) return
    val semantics = CashFlowTheme.semanticColors

    CashFlowCard(
        modifier = modifier,
        containerColor = semantics.warningContainer,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = "Restricted settings notice",
                tint = semantics.warning,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
            Text(
                text = when {
                    state.returnedFromSettingsStillDenied -> "Ready to Grant SMS Permissions"
                    state.showRestrictedSettingsCard -> "Allow Restricted Settings Required"
                    else -> "Enable SMS Permissions in App Info"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = semantics.warning,
            )
        }

        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))

        if (state.showRestrictedSettingsCard) {
            Text(
                text = if (state.returnedFromSettingsStillDenied) {
                    "If you allowed restricted settings in App Info, tap Grant SMS Permissions below. Otherwise follow these steps:"
                } else {
                    "Android 13+ blocks SMS permissions for sideloaded builds until Restricted Settings are enabled:"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "1. Tap Open App Info below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "2. Tap the three-dot menu (⋮) in the top-right corner.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "3. Tap \"Allow restricted settings\" and authenticate.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "4. Return to CashFlow and grant SMS permissions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            Text(
                text = "Android is no longer showing the permission prompt. Enable SMS permissions in App Info:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "1. Tap Open App Info below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "2. Open Permissions -> SMS and choose Allow.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "3. Return to CashFlow — status updates automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))

        if (state.returnedFromSettingsStillDenied) {
            CashFlowPrimaryButton(
                text = "Grant SMS Permissions",
                icon = Icons.Rounded.Sms,
                onClick = onRequestPermissions,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
            CashFlowTonalButton(
                text = "Open App Info",
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                onClick = onOpenAppInfo,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            CashFlowPrimaryButton(
                text = "Open App Info",
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                onClick = onOpenAppInfo,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
