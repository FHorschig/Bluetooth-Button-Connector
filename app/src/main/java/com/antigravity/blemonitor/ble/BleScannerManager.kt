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
import com.antigravity.blemonitor.util.AppLogger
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

    fun isBleSupported(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
            bluetoothAdapter != null

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasScanPermission(): Boolean {
        val perm =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Manifest.permission.BLUETOOTH_SCAN
            } else {
                Manifest.permission.ACCESS_FINE_LOCATION
            }
        return ContextCompat.checkSelfPermission(context, perm) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasBackgroundScanPermission(): Boolean {
        if (!hasScanPermission()) return false
        val needsBg = Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.R
        return !needsBg || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startScanning(
        onEvent: (BleBroadcastEvent) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        val error = validateScanPrerequisites()
        if (error != null) {
            onError(error)
            return false
        }
        val scanner = leScanner ?: return false
        if (activeCallback != null) return true
        return startScanInternal(scanner, onEvent, onError)
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        val callback = activeCallback ?: return
        activeCallback = null
        if (!isBluetoothEnabled() || !hasScanPermission()) return
        try {
            leScanner?.stopScan(callback)
        } catch (error: SecurityException) {
            AppLogger.w(TAG, "Stop scan permission denied", error)
        } catch (error: IllegalStateException) {
            AppLogger.w(TAG, "Stop scan failed (adapter state)", error)
        }
    }

    private fun validateScanPrerequisites(): String? =
        when {
            !isBleSupported() -> "Bluetooth LE is not supported on this device."
            !hasScanPermission() -> "Bluetooth scan permission is required."
            !isBluetoothEnabled() ->
                "Bluetooth is turned off. Enable Bluetooth to scan for BLE devices."
            leScanner == null -> "BLE scanner is unavailable. Try toggling Bluetooth."
            else -> null
        }

    @SuppressLint("MissingPermission")
    private fun startScanInternal(
        scanner: BluetoothLeScanner,
        onEvent: (BleBroadcastEvent) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        val callback = createScanCallback(onEvent, onError)
        val settings =
            ScanSettings.Builder()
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
            AppLogger.w(TAG, "Missing Bluetooth permission", se)
            onError("Missing Bluetooth permission: ${se.message ?: "Access denied"}")
            false
        } catch (ise: IllegalStateException) {
            AppLogger.w(TAG, "Unable to start BLE scan", ise)
            onError("Unable to start BLE scan: ${ise.message ?: "Bluetooth unavailable"}")
            false
        }
    }

    private fun createScanCallback(
        onEvent: (BleBroadcastEvent) -> Unit,
        onError: (String) -> Unit
    ): ScanCallback =
        object : ScanCallback() {
            override fun onScanResult(
                callbackType: Int,
                result: ScanResult
            ) {
                emitResult(result, onEvent)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                for (result in results) emitResult(result, onEvent)
            }

            override fun onScanFailed(errorCode: Int) {
                activeCallback = null
                onError(describeScanError(errorCode))
            }
        }

    @SuppressLint("MissingPermission")
    private fun emitResult(
        result: ScanResult,
        onEvent: (BleBroadcastEvent) -> Unit
    ) {
        val address = result.device?.address ?: return
        val payload = PayloadParser.fromScanResult(result)
        val cachedName =
            if (payload.advertisedName == null && hasConnectPermission()) {
                try {
                    result.device?.name?.takeIf { it.isNotBlank() }
                } catch (error: SecurityException) {
                    AppLogger.w(TAG, "Cannot read cached device name", error)
                    null
                }
            } else {
                null
            }
        onEvent(
            BleBroadcastEvent(
                address = address,
                name = payload.advertisedName ?: cachedName,
                rssi = result.rssi,
                timestampEpochMs = System.currentTimeMillis(),
                payload = payload
            )
        )
    }

    companion object {
        private const val TAG = "BleScannerManager"

        private val SCAN_ERRORS =
            mapOf(
                ScanCallback.SCAN_FAILED_ALREADY_STARTED to "BLE scan already started.",
                ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED to
                    "Failed to register BLE scanner app.",
                ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED to
                    "BLE scanning feature unsupported on this device.",
                ScanCallback.SCAN_FAILED_INTERNAL_ERROR to "Internal Bluetooth stack error."
            )

        internal fun describeScanError(errorCode: Int): String =
            SCAN_ERRORS[errorCode] ?: "BLE scan failed (error code $errorCode)."
    }
}
