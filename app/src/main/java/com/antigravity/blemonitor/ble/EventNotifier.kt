package com.antigravity.blemonitor.ble

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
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
import com.antigravity.blemonitor.util.AppLogger

/**
 * Posts brief (5-second auto-dismissing) system notifications when a watched BLE
 * device triggers an event and the user has enabled notifications for that device.
 */
object EventNotifier {
    const val CHANNEL_ID = "ble_event_alerts"
    const val EXTRA_EVENT_ID = "com.antigravity.blemonitor.extra.EVENT_ID"
    const val AUTO_DISMISS_MS = 5_000L

    private const val TAG = "EventNotifier"
    private const val TEST_NOTIFICATION_ID = 909_090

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

    fun formatTitle(
        actionLabel: String,
        deviceDisplayName: String
    ): String = "$actionLabel on $deviceDisplayName"

    fun shouldNotify(
        rule: WatchedDevice,
        detectedEvent: String,
        isNewEvent: Boolean
    ): Boolean {
        if (!isNewEvent || !rule.notifyOnEvent) return false
        val isBeacon = detectedEvent.startsWith("Beacon", ignoreCase = true)
        return !(rule.notifyIgnoreBeacons && isBeacon)
    }

    fun formatBody(event: BleRecordedEvent): String {
        event.actionSummary?.takeIf { it.isNotBlank() }?.let { return it }
        val parts =
            listOfNotNull(
                event.detectedEventDetail?.takeIf { it.isNotBlank() },
                if (event.rssi != 0) "${event.rssi} dBm" else null
            )
        return if (parts.isNotEmpty()) parts.joinToString(" • ") else event.source
    }

    fun ensureChannel(context: Context) {
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel =
            NotificationChannel(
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
        val pendingIntent = buildTapPendingIntent(context, rule.id.hashCode(), event.id)
        val notification =
            baseBuilder(context, formatTitle(event.detectedEvent, displayName))
                .setContentText(formatBody(event))
                .setContentIntent(pendingIntent)
                .build()
        notifySafely(context, rule.id.hashCode(), notification)
    }

    @SuppressLint("MissingPermission")
    fun showTestNotification(
        context: Context,
        deviceDisplayName: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val title = formatTitle("Single Press", deviceDisplayName.ifBlank { "Watched Device" })
        val notification =
            baseBuilder(context, title)
                .setContentText("Test alert — disappears automatically after 5 seconds")
                .build()
        notifySafely(context, TEST_NOTIFICATION_ID, notification)
    }

    private fun buildTapPendingIntent(
        context: Context,
        requestCode: Int,
        eventId: String
    ): PendingIntent {
        val tapIntent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_EVENT_ID, eventId)
            }
        return PendingIntent.getActivity(
            context,
            requestCode,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun baseBuilder(
        context: Context,
        title: String
    ): NotificationCompat.Builder =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_ble)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(AUTO_DISMISS_MS)

    @SuppressLint("MissingPermission")
    private fun notifySafely(
        context: Context,
        notificationId: Int,
        notification: Notification
    ) {
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (error: SecurityException) {
            AppLogger.w(TAG, "Notification permission denied when posting alert", error)
        }
    }
}
