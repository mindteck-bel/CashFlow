package com.cashflow.core.ui.permissions

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.NotificationsActive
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
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.sms.NotificationAccessStateReducer
import com.cashflow.core.sms.NotificationAccessUiState

object NotificationAccessAndroidHelper {

    fun isNotificationAccessEnabled(context: Context): Boolean = runCatching {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }.getOrDefault(false)

    fun buildNotificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun openNotificationListenerSettings(context: Context): Boolean = runCatching {
        val intent = buildNotificationListenerSettingsIntent().apply {
            if (context.findActivity() == null) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    fun buildAppDetailsSettingsIntent(packageName: String): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    )

    fun openAppDetailsSettings(context: Context): Boolean = runCatching {
        val intent = buildAppDetailsSettingsIntent(context.packageName).apply {
            if (context.findActivity() == null) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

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
class NotificationAccessController(
    val state: NotificationAccessUiState,
    val openNotificationAccessSettings: () -> Unit,
    val openAppInfoSettings: () -> Unit,
    val refresh: () -> Unit,
)

@Composable
fun rememberNotificationAccessController(
    sdkInt: Int = Build.VERSION.SDK_INT,
): NotificationAccessController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var uiState by remember {
        mutableStateOf(
            NotificationAccessStateReducer.initial(
                NotificationAccessAndroidHelper.isNotificationAccessEnabled(context),
            ),
        )
    }

    val refresh: () -> Unit = {
        val enabled = NotificationAccessAndroidHelper.isNotificationAccessEnabled(context)
        uiState = NotificationAccessStateReducer.onLifecycleResume(
            state = uiState,
            isEnabled = enabled,
            sdkInt = sdkInt,
        )
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val enabled = NotificationAccessAndroidHelper.isNotificationAccessEnabled(context)
                uiState = NotificationAccessStateReducer.onLifecycleResume(
                    state = uiState,
                    isEnabled = enabled,
                    sdkInt = sdkInt,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val openNotificationSettings: () -> Unit = {
        uiState = NotificationAccessStateReducer.onOpenedNotificationSettings(uiState)
        NotificationAccessAndroidHelper.openNotificationListenerSettings(context)
    }

    val openAppInfo: () -> Unit = {
        uiState = NotificationAccessStateReducer.onOpenedAppInfoSettings(uiState)
        NotificationAccessAndroidHelper.openAppDetailsSettings(context)
    }

    return NotificationAccessController(
        state = uiState,
        openNotificationAccessSettings = openNotificationSettings,
        openAppInfoSettings = openAppInfo,
        refresh = refresh,
    )
}

@Composable
fun NotificationAccessStatusRow(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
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
            label = if (enabled) "Enabled" else "Off",
            containerColor = if (enabled) {
                CashFlowTheme.semanticColors.securityVerifiedContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (enabled) {
                CashFlowTheme.semanticColors.securityVerified
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
fun NotificationAccessRestrictedSettingsCard(
    state: NotificationAccessUiState,
    onOpenAppInfo: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.showRestrictedSettingsCard) return

    val title = if (state.returnedFromAppInfoStillDisabled) {
        "Ready to Enable Notification Access"
    } else {
        "Allow Restricted Settings (Android 13+)"
    }

    val subtitle = if (state.returnedFromAppInfoStillDisabled) {
        "If you allowed restricted settings in App Info, open Notification Access below and toggle CashFlow on."
    } else {
        "On Android 13+, sideloaded installs require allowing restricted settings in App Info before Android lets you toggle Notification Access on:"
    }

    val steps = listOf(
        "Tap \"Open App Info\" below to open CashFlow's system info page.",
        "Tap the three-dot menu (⋮) in the top-right corner.",
        "Tap \"Allow restricted settings\" and authenticate with your device lock or biometric.",
        "Return to Notification Access and enable CashFlow.",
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

        if (state.returnedFromAppInfoStillDisabled) {
            CashFlowPrimaryButton(
                text = "Open Notification Access",
                icon = Icons.Rounded.NotificationsActive,
                onClick = onOpenNotificationSettings,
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
                text = "Open Notification Access",
                icon = Icons.Rounded.NotificationsActive,
                onClick = onOpenNotificationSettings,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
