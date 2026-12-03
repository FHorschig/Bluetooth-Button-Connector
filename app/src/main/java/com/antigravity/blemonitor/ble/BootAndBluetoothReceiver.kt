package com.antigravity.blemonitor.ble

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.antigravity.blemonitor.flic.Flic2Controller

/**
 * Re-arms PendingIntent background BLE scans and paired Flic 2 GATT links automatically
 * after device reboot, app updates, or when Bluetooth is turned back on.
 */
class BootAndBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent
    ) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                BackgroundScanController.syncScans(context)
                Flic2Controller.syncConnections(context)
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_ON) {
                    BackgroundScanController.syncScans(context)
                    Flic2Controller.syncConnections(context)
                }
            }
        }
    }
}
