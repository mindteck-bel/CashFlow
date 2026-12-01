package com.cashflow.feature.sms

import android.content.Context
import com.cashflow.core.ui.permissions.NotificationAccessAndroidHelper

data class NotificationAccessStatus(
    val notificationAccessEnabled: Boolean,
) {
    val manualOnlyMode: Boolean get() = !notificationAccessEnabled
}

object NotificationAccessHelper {
    fun checkStatus(context: Context): NotificationAccessStatus =
        NotificationAccessStatus(
            notificationAccessEnabled = NotificationAccessAndroidHelper.isNotificationAccessEnabled(context),
        )
}
