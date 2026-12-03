package com.antigravity.blemonitor.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.util.PayloadParser

data class BleBroadcastEvent(
    val address: String,
    val name: String?,
    val rssi: Int,
    val timestampEpochMs: Long,
    val payload: BlePayloadSnapshot
)

class BleScannerManager(private val context: Context) {

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val leScanner: BluetoothLeScanner?
        get() = bluetoothAdapter?.bluetoothLeScanner

    private var activeCallback: ScanCallback? = null

    fun isBleSupported(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
            bluetoothAdapter != null
    }

    fun isBluetoothEnabled(): Boolean {
        return bluetoothAdapter?.isEnabled == true
    }

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasBackgroundScanPermission(): Boolean {
        if (!hasScanPermission()) return false
        return if (Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.R) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun startScanning(
        onEvent: (BleBroadcastEvent) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (!isBleSupported()) {
            onError("Bluetooth LE is not supported on this device.")
            return false
        }
        if (!hasScanPermission()) {
            onError("Bluetooth scan permission is required.")
            return false
        }
        if (!isBluetoothEnabled()) {
            onError("Bluetooth is turned off. Enable Bluetooth to scan for BLE devices.")
            return false
        }
        val scanner = leScanner
        if (scanner == null) {
            onError("BLE scanner is unavailable. Try toggling Bluetooth.")
            return false
        }

        if (activeCallback != null) {
            return true
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                emitResult(result, onEvent)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                for (result in results) {
                    emitResult(result, onEvent)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                activeCallback = null
                val message = when (errorCode) {
                    SCAN_FAILED_ALREADY_STARTED -> "BLE scan already started."
                    SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "Failed to register BLE scanner app."
                    SCAN_FAILED_FEATURE_UNSUPPORTED -> "BLE scanning feature unsupported on this device."
                    SCAN_FAILED_INTERNAL_ERROR -> "Internal Bluetooth stack error."
                    else -> "BLE scan failed (error code $errorCode)."
                }
                onError(message)
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setReportDelay(0L)
            .build()

        return try {
            scanner.startScan(null, settings, callback)
            activeCallback = callback
            true
        } catch (se: SecurityException) {
            onError("Missing Bluetooth permission: ${se.message ?: "Access denied"}")
            false
        } catch (e: Exception) {
            onError("Unable to start BLE scan: ${e.message ?: "Unknown error"}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        val callback = activeCallback ?: return
        activeCallback = null
        try {
            if (isBluetoothEnabled() && hasScanPermission()) {
                leScanner?.stopScan(callback)
            }
        } catch (_: Exception) {
            // Safe cleanup if Bluetooth turned off or permissions revoked
        }
    }

    @SuppressLint("MissingPermission")
    private fun emitResult(result: ScanResult, onEvent: (BleBroadcastEvent) -> Unit) {
        val address = result.device?.address ?: return
        val payload = PayloadParser.fromScanResult(result)
        val advertisedName = payload.advertisedName
        val cachedName = if (advertisedName == null && hasConnectPermission()) {
            try {
                result.device?.name?.takeIf { it.isNotBlank() }
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }
        onEvent(
            BleBroadcastEvent(
                address = address,
                name = advertisedName ?: cachedName,
                rssi = result.rssi,
                timestampEpochMs = System.currentTimeMillis(),
                payload = payload
            )
        )
    }
}
