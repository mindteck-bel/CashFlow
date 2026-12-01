package com.cashflow.core.security.hardening

import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * Ensures notifications never leak financial amounts, merchant names, SMS snippets, or
 * security details onto the lock screen, and that all PendingIntents enforce FLAG_IMMUTABLE.
 */
object NotificationPrivacyHelper {

    fun isDeviceKeyguardLocked(context: Context): Boolean {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return keyguard?.isKeyguardLocked == true || keyguard?.isDeviceLocked == true
    }

    fun createRedactedPublicNotification(
        context: Context,
        channelId: String,
        smallIconRes: Int,
        publicTitle: String = "CashFlow",
        publicText: String = "New protected activity",
    ): Notification {
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIconRes)
            .setContentTitle(publicTitle)
            .setContentText(publicText)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    /**
     * Applies lock-screen redaction to a private notification builder:
     * - `VISIBILITY_PRIVATE` + generic `publicVersion` when showing transaction/clarification alerts.
     * - `VISIBILITY_SECRET` for security-sensitive alerts (hidden entirely on lock screen).
     */
    fun applyLockScreenPrivacy(
        builder: NotificationCompat.Builder,
        context: Context,
        channelId: String,
        smallIconRes: Int,
        hideCompletelyOnLockScreen: Boolean = false,
    ): NotificationCompat.Builder {
        return if (hideCompletelyOnLockScreen) {
            builder.setVisibility(NotificationCompat.VISIBILITY_SECRET)
        } else {
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    createRedactedPublicNotification(
                        context = context,
                        channelId = channelId,
                        smallIconRes = smallIconRes,
                    ),
                )
        }
    }

    fun immutableActivityPendingIntent(
        context: Context,
        requestCode: Int,
        intent: Intent,
    ): PendingIntent {
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun immutableBroadcastPendingIntent(
        context: Context,
        requestCode: Int,
        intent: Intent,
    ): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
