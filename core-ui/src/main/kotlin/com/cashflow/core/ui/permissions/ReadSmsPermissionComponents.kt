package com.cashflow.core.ui.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.sms.ReadSmsPermissionStateReducer
import com.cashflow.core.sms.ReadSmsPermissionUiState

object ReadSmsPermissionHelper {

    fun hasReadSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED

    fun shouldShowRationale(context: Context): Boolean {
        val activity = context.findActivity() ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.READ_SMS,
        )
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}

@Stable
class ReadSmsPermissionController(
    val state: ReadSmsPermissionUiState,
    val requestPermission: () -> Unit,
    val openAppInfoSettings: () -> Unit,
    val refresh: () -> Unit,
)

@Composable
fun rememberReadSmsPermissionController(
    onGrantedAfterRequest: () -> Unit = {},
    sdkInt: Int = Build.VERSION.SDK_INT,
): ReadSmsPermissionController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnGranted by rememberUpdatedState(onGrantedAfterRequest)

    var uiState by remember {
        mutableStateOf(
            ReadSmsPermissionStateReducer.initial(
                ReadSmsPermissionHelper.hasReadSmsPermission(context),
            ),
        )
    }
    var launchTimeMs by remember { mutableLongStateOf(0L) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val elapsedMs = if (launchTimeMs > 0L) {
            (SystemClock.elapsedRealtime() - launchTimeMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val rationale = if (granted) false else ReadSmsPermissionHelper.shouldShowRationale(context)
        uiState = ReadSmsPermissionStateReducer.onPermissionResult(
            state = uiState,
            isGranted = granted,
            shouldShowRationale = rationale,
            sdkInt = sdkInt,
            elapsedSinceLaunchMs = elapsedMs,
        )
        if (granted) {
            latestOnGranted()
        }
    }

    val refresh: () -> Unit = {
        val granted = ReadSmsPermissionHelper.hasReadSmsPermission(context)
        uiState = ReadSmsPermissionStateReducer.onLifecycleResume(
            state = uiState,
            isGranted = granted,
        )
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ReadSmsPermissionHelper.hasReadSmsPermission(context)
                uiState = ReadSmsPermissionStateReducer.onLifecycleResume(
                    state = uiState,
                    isGranted = granted,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val requestPermission: () -> Unit = {
        if (ReadSmsPermissionHelper.hasReadSmsPermission(context)) {
            uiState = ReadSmsPermissionStateReducer.onLifecycleResume(uiState, isGranted = true)
            latestOnGranted()
        } else {
            launchTimeMs = SystemClock.elapsedRealtime()
            launcher.launch(Manifest.permission.READ_SMS)
        }
    }

    val openAppInfo: () -> Unit = {
        uiState = ReadSmsPermissionStateReducer.onOpenedAppInfoSettings(uiState)
        NotificationAccessAndroidHelper.openAppDetailsSettings(context)
    }

    return ReadSmsPermissionController(
        state = uiState,
        requestPermission = requestPermission,
        openAppInfoSettings = openAppInfo,
        refresh = refresh,
    )
}

@Composable
fun ReadSmsRestrictedSettingsCard(
    state: ReadSmsPermissionUiState,
    onOpenAppInfo: () -> Unit,
    onRetryImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.showRestrictedSettingsCard) return

    val title = if (state.returnedFromSettingsStillDenied) {
        "Try importing again"
    } else {
        "Allow restricted settings"
    }

    val subtitle = if (state.returnedFromSettingsStillDenied) {
        "If you allowed restricted settings in App Info, tap Import again below to grant SMS read access."
    } else {
        "Android 13+ blocks SMS access for sideloaded apps until you allow restricted settings:"
    }

    val steps = listOf(
        "Tap \"Open App Info\" below.",
        "Tap the three-dot menu (⋮) in the top-right corner.",
        "Tap \"Allow restricted settings\" and unlock your phone.",
        "Return here and tap \"Import messages\" again.",
    )

    CashFlowCard(
        modifier = modifier,
        containerColor = CashFlowTheme.semanticColors.warningContainer,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = CashFlowTheme.semanticColors.warning,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(CashFlowTheme.spacing.sm))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))

        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
            steps.forEachIndexed { index, step ->
                Text(
                    text = "${index + 1}. $step",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))

        if (state.returnedFromSettingsStillDenied) {
            CashFlowPrimaryButton(
                text = "Import messages",
                icon = Icons.Rounded.Sms,
                onClick = onRetryImport,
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
            Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
            CashFlowTonalButton(
                text = "Import messages",
                icon = Icons.Rounded.Sms,
                onClick = onRetryImport,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
