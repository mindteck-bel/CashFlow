package com.cashflow.feature.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

data class SmsPermissionStatus(
    val receiveSmsGranted: Boolean,
    val readSmsGranted: Boolean,
) {
    val fullyEnabled: Boolean get() = receiveSmsGranted && readSmsGranted
    val manualOnlyMode: Boolean get() = !receiveSmsGranted && !readSmsGranted
}

object SmsPermissionHelper {
    fun checkStatus(context: Context): SmsPermissionStatus = SmsPermissionStatus(
        receiveSmsGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED,
        readSmsGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED,
    )
}
