package com.antigravity.blemonitor.flic

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.antigravity.blemonitor.MainActivity
import com.antigravity.blemonitor.R

/**
 * Lightweight connectedDevice Foreground Service that runs ONLY while at least one
 * paired Flic 2 button is enabled, keeping Android's BLE GATT link alive in the background.
 *
 * Users without paired Flic 2 buttons never run this service.
 */
class Flic2ForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureChannel(this)
    }

    override fun onDestroy() {
        isRunning = false
        lastConnectedCount = -1
        lastEnabledCount = -1
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            isRunning = false
            lastConnectedCount = -1
            lastEnabledCount = -1
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val connectedCount = intent?.getIntExtra(EXTRA_CONNECTED_COUNT, 0) ?: 0
        val enabledCount = intent?.getIntExtra(EXTRA_ENABLED_COUNT, 1) ?: 1

        val notification = buildNotification(this, connectedCount, enabledCount)
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }

        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
            true
        }.getOrDefault(false)

        if (!started) {
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        isRunning = true
        lastConnectedCount = connectedCount
        lastEnabledCount = enabledCount

        // Only re-initialize Flic2Controller on an OS sticky restart (intent == null)
        // and NEVER re-trigger startForegroundService from inside onStartCommand.
        if (intent == null) {
            Flic2Controller.ensureInitializedFromService(applicationContext)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "flic2_connection_service"
        private const val NOTIFICATION_ID = 2002
        private const val ACTION_START_OR_UPDATE = "com.antigravity.blemonitor.flic.START_OR_UPDATE"
        private const val ACTION_STOP = "com.antigravity.blemonitor.flic.STOP"
        private const val EXTRA_CONNECTED_COUNT = "connected_count"
        private const val EXTRA_ENABLED_COUNT = "enabled_count"

        @Volatile
        private var isRunning = false

        @Volatile
        private var lastConnectedCount = -1

        @Volatile
        private var lastEnabledCount = -1

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Flic 2 Background Link",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps paired Flic 2 buttons connected in the background for instant click detection."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        private fun buildNotification(
            context: Context,
            connectedCount: Int,
            enabledCount: Int
        ): Notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_ble)
                .setContentTitle("Flic 2 Background Link")
                .setContentText(
                    when {
                        enabledCount <= 0 -> "Idle"
                        connectedCount >= enabledCount ->
                            "$connectedCount ${if (connectedCount == 1) "button" else "buttons"} connected"
                        connectedCount > 0 ->
                            "$connectedCount of $enabledCount buttons connected"
                        else ->
                            "Listening for $enabledCount Flic 2 ${if (enabledCount == 1) "button" else "buttons"}..."
                    }
                )
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        2002,
                        Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()

        @SuppressLint("MissingPermission")
        fun startOrUpdate(context: Context, connectedCount: Int, enabledCount: Int) {
            val appContext = context.applicationContext
            ensureChannel(appContext)

            if (isRunning) {
                // Already running: skip redundant IPC completely if text hasn't changed,
                // or update the notification in-place without re-invoking startForegroundService.
                if (connectedCount == lastConnectedCount && enabledCount == lastEnabledCount) {
                    return
                }
                lastConnectedCount = connectedCount
                lastEnabledCount = enabledCount
                runCatching {
                    NotificationManagerCompat.from(appContext)
                        .notify(NOTIFICATION_ID, buildNotification(appContext, connectedCount, enabledCount))
                }
                return
            }

            val intent = Intent(appContext, Flic2ForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_CONNECTED_COUNT, connectedCount)
                putExtra(EXTRA_ENABLED_COUNT, enabledCount)
            }
            // Safely handle Android 12+/14+/15 background FGS restrictions without crashing
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            if (!isRunning) return
            isRunning = false
            lastConnectedCount = -1
            lastEnabledCount = -1
            runCatching {
                appContext.stopService(Intent(appContext, Flic2ForegroundService::class.java))
            }
        }
    }
}
