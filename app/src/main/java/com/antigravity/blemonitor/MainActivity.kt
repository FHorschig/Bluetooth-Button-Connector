package com.antigravity.blemonitor

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.ui.BleMonitorApp
import com.antigravity.blemonitor.ui.BleMonitorViewModel
import com.antigravity.blemonitor.ui.theme.BLEMonitorTheme
import com.antigravity.blemonitor.util.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val viewModel: BleMonitorViewModel by viewModels()
    private val pendingOpenEventId = MutableStateFlow<String?>(null)

    private val bluetoothStateReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {
                if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    viewModel.refreshEnvironmentState()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
        enableEdgeToEdge()
        setContent {
            BLEMonitorTheme {
                BleMonitorApp(viewModel = viewModel, pendingOpenEventId = pendingOpenEventId)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        viewModel.setUiVisible(true)
        viewModel.refreshEnvironmentState()
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(bluetoothStateReceiver)
        } catch (error: IllegalArgumentException) {
            AppLogger.d(TAG, "Bluetooth receiver was already unregistered: ${error.message}")
        }
        viewModel.scan.stop()
        viewModel.setUiVisible(false)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val eventId = intent?.getStringExtra(EventNotifier.EXTRA_EVENT_ID)
        if (!eventId.isNullOrBlank()) pendingOpenEventId.value = eventId
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
