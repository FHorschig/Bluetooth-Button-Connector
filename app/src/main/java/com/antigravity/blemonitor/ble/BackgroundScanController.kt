package com.antigravity.blemonitor.ble

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelUuid
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import java.util.Locale

data class BackgroundScanStatus(
    val isActive: Boolean,
    val lowPowerRuleCount: Int,
    val balancedRuleCount: Int,
    val summary: String
)

/**
 * Registers hardware-filtered PendingIntent BLE scans with Android's BluetoothLeScanner
 * so watched devices are detected in the background and automatically re-armed after boot.
 */
object BackgroundScanController {

    const val ACTION_BACKGROUND_SCAN_RESULT =
        "com.antigravity.blemonitor.action.BACKGROUND_SCAN_RESULT"

    private const val REQ_LOW_POWER = 1001
    private const val REQ_BALANCED = 1002

    @SuppressLint("MissingPermission")
    fun syncScans(context: Context): BackgroundScanStatus {
        val appContext = context.applicationContext
        val scannerManager = BleScannerManager(appContext)
        val storage = MonitorStorage.getInstance(appContext)
        val enabledDevices = storage.getWatchedDevices().filter {
            it.enabled && !it.isFlic2Paired && it.hasValidFilter()
        }

        if (!scannerManager.isBleSupported()) {
            return BackgroundScanStatus(false, 0, 0, "BLE unsupported")
        }
        if (!scannerManager.hasScanPermission()) {
            return BackgroundScanStatus(false, 0, 0, "Bluetooth scan permission needed")
        }

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        if (!scannerManager.isBluetoothEnabled() || scanner == null) {
            return BackgroundScanStatus(false, 0, 0, "Bluetooth off — will re-arm when enabled")
        }

        val lowPowerDevices = enabledDevices.filter { it.useLowPowerScan }
        val balancedDevices = enabledDevices.filter { !it.useLowPowerScan }

        val lowPowerFilters = lowPowerDevices.mapNotNull(::buildScanFilter)
        val balancedFilters = balancedDevices.mapNotNull(::buildScanFilter)

        val lowPowerPi = createPendingIntent(appContext, REQ_LOW_POWER)
        val balancedPi = createPendingIntent(appContext, REQ_BALANCED)

        // Always stop existing registrations first so removed/edited filters are replaced cleanly
        runCatching { scanner.stopScan(lowPowerPi) }
        runCatching { scanner.stopScan(balancedPi) }

        if (lowPowerFilters.isEmpty() && balancedFilters.isEmpty()) {
            return BackgroundScanStatus(false, 0, 0, "No active watched devices")
        }

        var lowPowerStarted = false
        var balancedStarted = false
        val errors = mutableListOf<String>()

        if (lowPowerFilters.isNotEmpty()) {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setReportDelay(0L)
                .build()
            val code = runCatching {
                scanner.startScan(lowPowerFilters, settings, lowPowerPi)
            }.getOrElse {
                errors.add(it.message ?: "Low power start error")
                -1
            }
            if (code == 0) {
                lowPowerStarted = true
            } else if (code > 0) {
                errors.add("Low power scan error $code")
            }
        }

        if (balancedFilters.isNotEmpty()) {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setReportDelay(0L)
                .build()
            val code = runCatching {
                scanner.startScan(balancedFilters, settings, balancedPi)
            }.getOrElse {
                errors.add(it.message ?: "Balanced start error")
                -1
            }
            if (code == 0) {
                balancedStarted = true
            } else if (code > 0) {
                errors.add("Balanced scan error $code")
            }
        }

        val activeLow = if (lowPowerStarted) lowPowerFilters.size else 0
        val activeBal = if (balancedStarted) balancedFilters.size else 0
        val isActive = activeLow > 0 || activeBal > 0

        val summary = when {
            errors.isNotEmpty() && !isActive -> "Background scan failed: ${errors.joinToString("; ")}"
            activeLow > 0 && activeBal > 0 ->
                "Watching ${activeLow + activeBal} devices ($activeLow Low Power, $activeBal Balanced)"
            activeLow > 0 ->
                "Watching $activeLow ${if (activeLow == 1) "device" else "devices"} • Low Power"
            activeBal > 0 ->
                "Watching $activeBal ${if (activeBal == 1) "device" else "devices"} • Balanced"
            else -> "No active watched devices"
        }

        return BackgroundScanStatus(
            isActive = isActive,
            lowPowerRuleCount = activeLow,
            balancedRuleCount = activeBal,
            summary = summary
        )
    }

    fun normalizeUuid(raw: String): String? {
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.isEmpty()) return null
        val expanded = when (trimmed.length) {
            4 -> "0000$trimmed-0000-1000-8000-00805f9b34fb"
            8 -> "$trimmed-0000-1000-8000-00805f9b34fb"
            else -> trimmed
        }
        return runCatching { ParcelUuid.fromString(expanded).uuid.toString().lowercase(Locale.US) }.getOrNull()
    }

    private fun buildScanFilter(device: WatchedDevice): ScanFilter? {
        val builder = ScanFilter.Builder()
        var hasCondition = false

        if (device.matchAddress) {
            val upper = device.address.trim().uppercase(Locale.US)
            if (BluetoothAdapter.checkBluetoothAddress(upper)) {
                builder.setDeviceAddress(upper)
                hasCondition = true
            }
        }

        if (device.matchName && !device.name.isNullOrBlank()) {
            builder.setDeviceName(device.name.trim())
            hasCondition = true
        }

        if (device.matchServiceDataUuid && !device.serviceDataUuid.isNullOrBlank()) {
            val normalized = normalizeUuid(device.serviceDataUuid)
            if (normalized != null) {
                runCatching {
                    builder.setServiceData(
                        ParcelUuid.fromString(normalized),
                        byteArrayOf(),
                        byteArrayOf()
                    )
                    hasCondition = true
                }
            }
        }

        if (device.matchManufacturerId && device.manufacturerId != null && device.manufacturerId >= 0) {
            runCatching {
                builder.setManufacturerData(
                    device.manufacturerId,
                    byteArrayOf(),
                    byteArrayOf()
                )
                hasCondition = true
            }
        }

        return if (hasCondition) builder.build() else null
    }

    private fun createPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, BleBackgroundScanReceiver::class.java).apply {
            action = ACTION_BACKGROUND_SCAN_RESULT
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }
}
