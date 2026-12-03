package com.antigravity.blemonitor.ble

import android.annotation.SuppressLint
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.toggl.TogglActionHandler
import com.antigravity.blemonitor.util.PayloadParser

/**
 * Invoked by Android's BLE stack whenever a hardware-filtered PendingIntent scan
 * receives a matching advertisement—even while the app is closed or the screen is off.
 */
class BleBackgroundScanReceiver : BroadcastReceiver() {

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BackgroundScanController.ACTION_BACKGROUND_SCAN_RESULT) return

        val errorCode = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, -1)
        if (errorCode != -1) return

        val results = IntentCompat.getParcelableArrayListExtra(
            intent,
            BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT,
            ScanResult::class.java
        ) ?: return

        if (results.isEmpty()) return

        val storage = MonitorStorage.getInstance(context)
        val activeRules = storage.getWatchedDevices().filter {
            it.enabled && !it.isFlic2Paired && it.hasValidFilter()
        }
        if (activeRules.isEmpty()) return

        val scannerManager = BleScannerManager(context)
        val canReadCachedName = scannerManager.hasConnectPermission()
        val now = System.currentTimeMillis()

        for (result in results) {
            val address = result.device?.address ?: continue
            val payload = PayloadParser.fromScanResult(result)
            val deviceName = payload.advertisedName ?: if (canReadCachedName) {
                try {
                    result.device?.name?.takeIf { it.isNotBlank() }
                } catch (_: SecurityException) {
                    null
                }
            } else {
                null
            }

            for (rule in activeRules) {
                if (PayloadParser.matchesRule(rule, address, deviceName, payload)) {
                    val recorded = storage.recordMatchedEvent(
                        rule = rule,
                        deviceName = deviceName,
                        deviceAddress = address,
                        rssi = result.rssi,
                        payload = payload,
                        timestampEpochMs = now,
                        source = if (rule.useLowPowerScan) "Background (Low Power)" else "Background (Balanced)"
                    )
                    var finalEvent = recorded.event
                    if (recorded.isNewEvent) {
                        val actionSummary = TogglActionHandler.handleEvent(context, rule, finalEvent)
                        if (!actionSummary.isNullOrBlank()) {
                            finalEvent = storage.attachActionSummary(finalEvent.id, actionSummary) ?: finalEvent
                        }
                    }
                    if (EventNotifier.shouldNotify(rule, finalEvent.detectedEvent, recorded.isNewEvent)) {
                        EventNotifier.showEventNotification(context, rule, finalEvent)
                    }
                }
            }
        }
    }
}
