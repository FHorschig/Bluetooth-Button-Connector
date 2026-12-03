package com.antigravity.blemonitor.ui

import android.content.Context
import com.antigravity.blemonitor.flic.Flic2Controller

/**
 * Coordinates Flic 2 pairing UI actions on behalf of [BleMonitorViewModel].
 */
class FlicPairingCoordinator(
    private val appContext: Context,
    private val scan: ForegroundScanCoordinator
) {
    fun startPairing() {
        scan.stop()
        Flic2Controller.startPairingScan(appContext)
    }

    fun stopPairing() {
        Flic2Controller.stopPairingScan()
        Flic2Controller.clearScanState()
    }

    fun clearScanResult() = Flic2Controller.clearScanState()
}
