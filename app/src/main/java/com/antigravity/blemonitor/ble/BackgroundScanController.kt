package com.antigravity.blemonitor.ble

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.util.AppLogger

private data class ScanStartRequest(
    val scanner: BluetoothLeScanner,
    val filters: List<ScanFilter>,
    val scanMode: Int,
    val pendingIntent: PendingIntent,
    val label: String
)

/**
 * Registers hardware-filtered PendingIntent BLE scans with Android's BluetoothLeScanner
 * so watched devices are detected in the background and automatically re-armed after boot.
 */
object BackgroundScanController {
    const val ACTION_BACKGROUND_SCAN_RESULT =
        "com.antigravity.blemonitor.action.BACKGROUND_SCAN_RESULT"

    private const val TAG = "BackgroundScanController"
    private const val REQ_LOW_POWER = 1001
    private const val REQ_BALANCED = 1002

    fun normalizeUuid(raw: String): String? = BackgroundScanPlanner.normalizeUuid(raw)

    @SuppressLint("MissingPermission")
    fun syncScans(context: Context): BackgroundScanStatus {
        val appContext = context.applicationContext
        val scanner = resolveReadyScanner(appContext) ?: return unavailableStatus(appContext)
        val plan =
            BackgroundScanPlanner.planPassiveScans(
                MonitorStorage.getInstance(appContext).getWatchedDevices()
            )
        val lowFilters = plan.lowPowerDevices.mapNotNull(ScanFilterBuilder::build)
        val balancedFilters = plan.balancedDevices.mapNotNull(ScanFilterBuilder::build)
        val lowPi = createPendingIntent(appContext, REQ_LOW_POWER)
        val balancedPi = createPendingIntent(appContext, REQ_BALANCED)
        stopSafely(scanner, lowPi)
        stopSafely(scanner, balancedPi)

        if (lowFilters.isEmpty() && balancedFilters.isEmpty()) {
            return BackgroundScanStatus(false, 0, 0, "No active watched devices")
        }
        return startPlannedScans(scanner, lowFilters, balancedFilters, lowPi, balancedPi)
    }

    private fun startPlannedScans(
        scanner: BluetoothLeScanner,
        lowFilters: List<ScanFilter>,
        balancedFilters: List<ScanFilter>,
        lowPi: PendingIntent,
        balancedPi: PendingIntent
    ): BackgroundScanStatus {
        val errors = mutableListOf<String>()
        val lowMode = ScanSettings.SCAN_MODE_LOW_POWER
        val balMode = ScanSettings.SCAN_MODE_BALANCED
        val lowReq = ScanStartRequest(scanner, lowFilters, lowMode, lowPi, "Low power")
        val balReq = ScanStartRequest(scanner, balancedFilters, balMode, balancedPi, "Balanced")
        val lowStarted = startGroup(lowReq, errors)
        val balStarted = startGroup(balReq, errors)
        return BackgroundScanPlanner.buildStatus(
            activeLow = if (lowStarted) lowFilters.size else 0,
            activeBalanced = if (balStarted) balancedFilters.size else 0,
            errors = errors
        )
    }

    private fun resolveReadyScanner(appContext: Context): BluetoothLeScanner? {
        val manager = BleScannerManager(appContext)
        val ready =
            manager.isBleSupported() &&
                manager.hasScanPermission() &&
                manager.isBluetoothEnabled()
        if (!ready) return null
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btManager?.adapter?.bluetoothLeScanner
    }

    private fun unavailableStatus(appContext: Context): BackgroundScanStatus {
        val manager = BleScannerManager(appContext)
        val summary =
            when {
                !manager.isBleSupported() -> "BLE unsupported"
                !manager.hasScanPermission() -> "Bluetooth scan permission needed"
                else -> "Bluetooth off — will re-arm when enabled"
            }
        return BackgroundScanStatus(false, 0, 0, summary)
    }

    @SuppressLint("MissingPermission")
    private fun startGroup(
        request: ScanStartRequest,
        errors: MutableList<String>
    ): Boolean {
        if (request.filters.isEmpty()) return false
        return try {
            val settings = buildScanSettings(request.scanMode)
            val code = request.scanner.startScan(request.filters, settings, request.pendingIntent)
            if (code == 0) true else recordError(errors, "${request.label} scan error $code")
        } catch (error: SecurityException) {
            logAndRecordError(errors, "${request.label} permission denied", error)
        } catch (error: IllegalStateException) {
            logAndRecordError(errors, "${request.label} start error", error)
        }
    }

    private fun buildScanSettings(scanMode: Int): ScanSettings =
        ScanSettings.Builder()
            .setScanMode(scanMode)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setReportDelay(0L)
            .build()

    private fun logAndRecordError(
        errors: MutableList<String>,
        fallback: String,
        error: Exception
    ): Boolean {
        AppLogger.w(TAG, fallback, error)
        return recordError(errors, error.message ?: fallback)
    }

    private fun recordError(
        errors: MutableList<String>,
        message: String
    ): Boolean {
        errors.add(message)
        return false
    }

    @SuppressLint("MissingPermission")
    private fun stopSafely(
        scanner: BluetoothLeScanner,
        pendingIntent: PendingIntent
    ) {
        try {
            scanner.stopScan(pendingIntent)
        } catch (error: SecurityException) {
            AppLogger.w(TAG, "Unable to stop background scan (permission)", error)
        } catch (error: IllegalStateException) {
            AppLogger.w(TAG, "Unable to stop background scan (adapter state)", error)
        }
    }

    private fun createPendingIntent(
        context: Context,
        requestCode: Int
    ): PendingIntent {
        val intent =
            Intent(context, BleBackgroundScanReceiver::class.java).apply {
                action = ACTION_BACKGROUND_SCAN_RESULT
            }
        val flags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }
}
