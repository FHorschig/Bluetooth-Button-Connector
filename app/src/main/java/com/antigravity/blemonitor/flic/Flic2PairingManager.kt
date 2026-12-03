package com.antigravity.blemonitor.flic

import android.content.Context
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.util.AppLogger
import io.flic.flic2libandroid.Flic2Button
import io.flic.flic2libandroid.Flic2Manager
import io.flic.flic2libandroid.Flic2ScanCallback
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Coordinates interactive Flic 2 pairing scans and auto-registration into [MonitorStorage].
 */
internal object Flic2PairingManager {
    private const val TAG = "Flic2PairingManager"
    private const val HOLD_PROMPT =
        "Hold your Flic 2 button for 6–7 seconds until its LED flashes…"

    fun validatePrerequisites(appContext: Context): String? {
        val scanner = BleScannerManager(appContext)
        return when {
            !scanner.isBleSupported() -> "Bluetooth LE is not supported on this device."
            !scanner.hasScanPermission() || !scanner.hasConnectPermission() ->
                "Grant Bluetooth scan & connect permissions first."
            !scanner.isBluetoothEnabled() ->
                "Turn on Bluetooth before pairing your Flic 2 button."
            else -> null
        }
    }

    fun startScan(
        appContext: Context,
        manager: Flic2Manager,
        scanState: MutableStateFlow<Flic2ScanUiState>,
        onButtonPaired: (Flic2Button) -> Unit
    ) {
        runCatching { manager.stopScan() }
        scanState.value = Flic2ScanUiState(isScanning = true, statusMessage = HOLD_PROMPT)
        val callback = createCallback(appContext, scanState, onButtonPaired)
        try {
            manager.startScan(callback)
        } catch (error: SecurityException) {
            AppLogger.w(TAG, "Flic 2 scan permission denied", error)
            val detail = error.message ?: "Access denied"
            scanState.value = Flic2ScanUiState(errorMessage = "Missing permission: $detail")
        } catch (error: IllegalStateException) {
            AppLogger.w(TAG, "Failed to start Flic 2 scan", error)
            val detail = error.message ?: "Unavailable"
            scanState.value = Flic2ScanUiState(errorMessage = "Failed to start scan: $detail")
        }
    }

    private fun createCallback(
        appContext: Context,
        scanState: MutableStateFlow<Flic2ScanUiState>,
        onButtonPaired: (Flic2Button) -> Unit
    ): Flic2ScanCallback =
        object : Flic2ScanCallback {
            override fun onDiscoveredAlreadyPairedButton(button: Flic2Button) {
                val watched = upsertWatchedFlic2(appContext, button)
                onButtonPaired(button)
                val msg = "Flic 2 '${watched.displayName}' is already paired and ready!"
                scanState.value =
                    Flic2ScanUiState(
                        statusMessage = msg,
                        pairedWatchId = watched.id,
                        pairedButtonName = watched.displayName
                    )
            }

            override fun onDiscovered(bdAddr: String) {
                scanState.value =
                    scanState.value.copy(
                        isScanning = true,
                        statusMessage = "Found Flic 2 ($bdAddr) — connecting…"
                    )
            }

            override fun onConnected() {
                scanState.value =
                    scanState.value.copy(
                        isScanning = true,
                        statusMessage = "Connected — verifying button…"
                    )
            }

            override fun onAskToAcceptPairRequest() {
                scanState.value =
                    scanState.value.copy(
                        isScanning = true,
                        statusMessage = "Tap 'Pair & Connect' on the Android Bluetooth dialog!"
                    )
            }

            override fun onComplete(
                result: Int,
                subCode: Int,
                button: Flic2Button?
            ) {
                handleScanComplete(appContext, scanState, result to subCode, button, onButtonPaired)
            }
        }

    private fun handleScanComplete(
        appContext: Context,
        scanState: MutableStateFlow<Flic2ScanUiState>,
        codes: Pair<Int, Int>,
        button: Flic2Button?,
        onButtonPaired: (Flic2Button) -> Unit
    ) {
        if (codes.first == Flic2ScanCallback.RESULT_SUCCESS && button != null) {
            val watched = upsertWatchedFlic2(appContext, button)
            onButtonPaired(button)
            scanState.value =
                Flic2ScanUiState(
                    statusMessage = "Paired '${watched.displayName}'!",
                    pairedWatchId = watched.id,
                    pairedButtonName = watched.displayName
                )
            return
        }
        if (scanState.value.pairedWatchId != null) return
        scanState.value =
            Flic2ScanUiState(
                errorMessage = Flic2ErrorFormatter.describeScanError(codes.first, codes.second)
            )
    }

    private fun upsertWatchedFlic2(
        context: Context,
        button: Flic2Button
    ): WatchedDevice {
        val storage = MonitorStorage.getInstance(context)
        val addr = button.bdAddr.trim().uppercase(Locale.US)
        val existing = storage.getWatchedByAddress(addr)
        val btnName = button.name?.takeIf { it.isNotBlank() } ?: "Flic 2"
        val updated =
            existing?.copy(
                name = btnName,
                deviceProfile = DeviceProfile.FLIC_BUTTON,
                isFlic2Paired = true,
                enabled = true
            ) ?: newWatchedFlic2(addr, btnName)
        storage.saveWatchedDevice(updated)
        return updated
    }

    private fun newWatchedFlic2(
        addr: String,
        btnName: String
    ): WatchedDevice =
        WatchedDevice(
            id = UUID.randomUUID().toString(),
            label = btnName,
            address = addr,
            name = btnName,
            deviceProfile = DeviceProfile.FLIC_BUTTON,
            isFlic2Paired = true,
            matchAddress = true,
            deduplicateBursts = false,
            notifyOnEvent = true,
            notifyIgnoreBeacons = true,
            enabled = true
        )
}
