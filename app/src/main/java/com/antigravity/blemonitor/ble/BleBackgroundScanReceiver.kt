package com.antigravity.blemonitor.ble

import android.annotation.SuppressLint
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat
import com.antigravity.blemonitor.data.MatchedBleEventInput
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.toggl.TogglActionHandler
import com.antigravity.blemonitor.util.AppLogger
import com.antigravity.blemonitor.util.PayloadParser

/**
 * Invoked by Android's BLE stack whenever a hardware-filtered PendingIntent scan
 * receives a matching advertisement—even while the app is closed or the screen is off.
 */
class BleBackgroundScanReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent
    ) {
        val results = extractValidResults(intent) ?: return
        val storage = MonitorStorage.getInstance(context)
        val plan = BackgroundScanPlanner.planPassiveScans(storage.getWatchedDevices())
        val activeRules = plan.lowPowerDevices + plan.balancedDevices
        if (activeRules.isEmpty()) return

        val meta = BleScannerManager(context).hasConnectPermission() to System.currentTimeMillis()
        for (result in results) {
            processScanResult(context, storage, activeRules, result, meta)
        }
    }

    private fun extractValidResults(intent: Intent): List<ScanResult>? {
        if (intent.action != BackgroundScanController.ACTION_BACKGROUND_SCAN_RESULT) return null
        if (intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, -1) != -1) return null
        return IntentCompat.getParcelableArrayListExtra(
            intent,
            BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT,
            ScanResult::class.java
        )?.takeIf { it.isNotEmpty() }
    }

    private fun processScanResult(
        context: Context,
        storage: MonitorStorage,
        activeRules: List<WatchedDevice>,
        result: ScanResult,
        meta: Pair<Boolean, Long>
    ) {
        val addr = result.device?.address ?: return
        val payload = PayloadParser.fromScanResult(result)
        val name = payload.advertisedName ?: readCachedName(result, meta.first)
        val matched = activeRules.filter { PayloadParser.matchesRule(it, addr, name, payload) }
        val ts = meta.second
        for (rule in matched) {
            val src = scanSourceLabel(rule)
            val input = MatchedBleEventInput(rule, name, addr, result.rssi, payload, ts, src)
            dispatchMatchedEvent(context, storage, input)
        }
    }

    private fun scanSourceLabel(rule: WatchedDevice): String =
        if (rule.useLowPowerScan) "Background (Low Power)" else "Background (Balanced)"

    private fun dispatchMatchedEvent(
        context: Context,
        storage: MonitorStorage,
        input: MatchedBleEventInput
    ) {
        val recorded = storage.recordMatchedEvent(input)
        var finalEvent = recorded.event
        if (recorded.isNewEvent) {
            val summary = TogglActionHandler.handleEvent(context, input.rule, finalEvent)
            if (!summary.isNullOrBlank()) {
                finalEvent = storage.attachActionSummary(finalEvent.id, summary) ?: finalEvent
            }
        }
        if (EventNotifier.shouldNotify(input.rule, finalEvent.detectedEvent, recorded.isNewEvent)) {
            EventNotifier.showEventNotification(context, input.rule, finalEvent)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readCachedName(
        result: ScanResult,
        canReadName: Boolean
    ): String? {
        if (!canReadName) return null
        return try {
            result.device?.name?.takeIf { it.isNotBlank() }
        } catch (error: SecurityException) {
            AppLogger.w(TAG, "Cannot read cached BLE device name", error)
            null
        }
    }

    companion object {
        private const val TAG = "BleBackgroundScanRx"
    }
}
