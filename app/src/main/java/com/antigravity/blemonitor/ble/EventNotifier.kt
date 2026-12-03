package com.antigravity.blemonitor.ble

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.antigravity.blemonitor.MainActivity
import com.antigravity.blemonitor.R
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.WatchedDevice

/**
 * Posts brief (5-second auto-dismissing) system notifications when a watched BLE
 * device triggers an event and the user has enabled notifications for that device.
 */
object EventNotifier {

    const val CHANNEL_ID = "ble_event_alerts"
    const val EXTRA_EVENT_ID = "com.antigravity.blemonitor.extra.EVENT_ID"
    const val AUTO_DISMISS_MS = 5_000L

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun formatTitle(actionLabel: String, deviceDisplayName: String): String {
        return "$actionLabel on $deviceDisplayName"
    }

    fun shouldNotify(rule: WatchedDevice, detectedEvent: String, isNewEvent: Boolean): Boolean {
        if (!isNewEvent || !rule.notifyOnEvent) return false
        if (rule.notifyIgnoreBeacons && detectedEvent.startsWith("Beacon", ignoreCase = true)) {
            return false
        }
        return true
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "BLE Device Events",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Brief 5-second alerts when a watched BLE device action is detected."
            enableVibration(true)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun showEventNotification(
        context: Context,
        rule: WatchedDevice,
        event: BleRecordedEvent
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val displayName = rule.displayName.ifBlank { event.deviceName }
        val title = formatTitle(event.detectedEvent, displayName)
        val body = buildString {
            if (!event.actionSummary.isNullOrBlank()) {
                append(event.actionSummary)
            } else if (!event.detectedEventDetail.isNullOrBlank()) {
                append(event.detectedEventDetail)
                if (event.rssi != 0) {
                    append(" • ")
                    append("${event.rssi} dBm")
                }
            } else if (event.rssi != 0) {
                append("${event.rssi} dBm")
            } else {
                append(event.source)
            }
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_EVENT_ID, event.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            rule.id.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_ble)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(AUTO_DISMISS_MS)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(rule.id.hashCode(), notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showTestNotification(context: Context, deviceDisplayName: String) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val title = formatTitle("Single Press", deviceDisplayName.ifBlank { "Watched Device" })
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_ble)
            .setContentTitle(title)
            .setContentText("Test alert — disappears automatically after 5 seconds")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(AUTO_DISMISS_MS)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(909_090, notification)
        }
    }
}
