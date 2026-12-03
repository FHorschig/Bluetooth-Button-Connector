package com.antigravity.blemonitor.flic

import io.flic.flic2libandroid.Flic2Manager
import io.flic.flic2libandroid.Flic2ScanCallback

enum class Flic2ConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting…"),
    STARTING("Verifying…"),
    READY("Connected"),
    UNPAIRED("Unpaired")
}

data class Flic2ButtonStatus(
    val bdAddr: String,
    val name: String,
    val serialNumber: String?,
    val firmwareVersion: Int?,
    val connectionState: Flic2ConnectionState,
    val batteryPercent: Int?,
    val batteryVoltage: Float?,
    val pressCount: Int?,
    val lastError: String? = null
)

data class Flic2ScanUiState(
    val isScanning: Boolean = false,
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val pairedWatchId: String? = null,
    val pairedButtonName: String? = null
)

/**
 * Pure user-facing error descriptions for Flic 2 SDK scan result codes.
 */
object Flic2ErrorFormatter {
    private val SCAN_ERRORS =
        mapOf(
            Flic2ScanCallback.RESULT_FAILED_NO_NEW_BUTTONS_FOUND to
                "No Flic 2 button found. Hold the button down for 6–7 seconds until its LED " +
                "flashes, then try again.",
            Flic2ScanCallback.RESULT_FAILED_BLUETOOTH_OFF to
                "Bluetooth is turned off. Enable Bluetooth and try again.",
            Flic2ScanCallback.RESULT_FAILED_BUTTON_ALREADY_CONNECTED_TO_OTHER_DEVICE to
                "This Flic 2 is connected to another device or app (like the Flic app). " +
                "Disconnect it there or hold for 7 seconds to enter pairing mode.",
            Flic2ScanCallback.RESULT_SYSTEM_PAIRING_DIALOG_NOT_ACCEPTED to
                "Android's Bluetooth pairing dialog was dismissed. " +
                "Tap Pair & Connect when prompted.",
            Flic2ScanCallback.RESULT_FAILED_CONNECT_TIMED_OUT to
                "Connection timed out. Hold the button close to your phone and try again.",
            Flic2ScanCallback.RESULT_FAILED_VERIFY_TIMED_OUT to
                "Connection timed out. Hold the button close to your phone and try again.",
            Flic2ScanCallback.RESULT_FAILED_ALREADY_RUNNING to
                "A Flic 2 scan is already running."
        )

    fun describeScanError(
        result: Int,
        subCode: Int,
        fallbackCodeName: (Int) -> String? = { code ->
            runCatching { Flic2Manager.errorCodeToString(code) }.getOrNull()
        }
    ): String {
        SCAN_ERRORS[result]?.let { return it }
        val base = fallbackCodeName(result) ?: "Error $result"
        return if (subCode != 0) {
            "Pairing failed: $base (subCode $subCode)"
        } else {
            "Pairing failed: $base"
        }
    }
}
