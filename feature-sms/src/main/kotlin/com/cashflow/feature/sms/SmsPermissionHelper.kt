package com.cashflow.feature.sms

import android.content.Context
import com.cashflow.core.sms.SmsPermissionSnapshot
import com.cashflow.core.ui.permissions.SmsPermissionAndroidHelper

data class SmsPermissionStatus(
    val receiveSmsGranted: Boolean,
    val readSmsGranted: Boolean,
) {
    val fullyEnabled: Boolean get() = receiveSmsGranted && readSmsGranted
    val manualOnlyMode: Boolean get() = !receiveSmsGranted && !readSmsGranted

    fun toSnapshot(): SmsPermissionSnapshot = SmsPermissionSnapshot(
        receiveSmsGranted = receiveSmsGranted,
        readSmsGranted = readSmsGranted,
    )

    companion object {
        fun fromSnapshot(snapshot: SmsPermissionSnapshot): SmsPermissionStatus = SmsPermissionStatus(
            receiveSmsGranted = snapshot.receiveSmsGranted,
            readSmsGranted = snapshot.readSmsGranted,
        )
    }
}

object SmsPermissionHelper {
    fun checkStatus(context: Context): SmsPermissionStatus =
        SmsPermissionStatus.fromSnapshot(SmsPermissionAndroidHelper.checkSnapshot(context))
}
