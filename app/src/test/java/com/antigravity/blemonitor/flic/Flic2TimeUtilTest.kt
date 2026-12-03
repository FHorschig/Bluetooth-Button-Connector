package com.antigravity.blemonitor.flic

import io.flic.flic2libandroid.Flic2ScanCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class Flic2TimeUtilTest {
    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    @Test
    fun liveEventUsesCurrentWallClockTimestamp() {
        val now = 1_764_580_000_000L
        val resolved =
            Flic2TimeUtil.resolveEventEpochMs(
                nowEpochMs = now,
                readyTimestampMs = 50_000L,
                eventTimestampMs = 49_500L,
                wasQueued = false
            )
        assertEquals(now, resolved)
    }

    @Test
    fun queuedEventSubtractsRelativeAgeFromWallClock() {
        val now = 1_764_580_000_000L
        val resolved =
            Flic2TimeUtil.resolveEventEpochMs(
                nowEpochMs = now,
                readyTimestampMs = 120_000L,
                eventTimestampMs = 75_000L,
                wasQueued = true
            )
        assertEquals(now - 45_000L, resolved)
    }

    @Test
    fun formatsFlic2ClickLabelsAccurately() {
        assertEquals(
            "Single Click",
            Flic2TimeUtil.formatClickLabel(
                isSingleClick = true,
                isDoubleClick = false,
                isHold = false
            )
        )
        assertEquals(
            "Double Click",
            Flic2TimeUtil.formatClickLabel(
                isSingleClick = false,
                isDoubleClick = true,
                isHold = false
            )
        )
        assertEquals(
            "Hold",
            Flic2TimeUtil.formatClickLabel(
                isSingleClick = false,
                isDoubleClick = false,
                isHold = true
            )
        )
        assertEquals("Button Down", Flic2TimeUtil.formatUpDownLabel(isUp = false, isDown = true))
        assertEquals("Button Up", Flic2TimeUtil.formatUpDownLabel(isUp = true, isDown = false))
        assertEquals(null, Flic2TimeUtil.formatUpDownLabel(isUp = false, isDown = false))
    }

    @Test
    fun formatsFlic2ScanErrorsAndServiceStatusText() {
        val msg =
            Flic2ErrorFormatter.describeScanError(
                Flic2ScanCallback.RESULT_FAILED_BLUETOOTH_OFF,
                0
            )
        assertTrue(msg.contains("Bluetooth is turned off"))
        val unknown = Flic2ErrorFormatter.describeScanError(999, 7) { "CUSTOM" }
        assertEquals("Pairing failed: CUSTOM (subCode 7)", unknown)
        assertEquals("1 button connected", Flic2ForegroundService.formatStatusText(1, 1))
        assertEquals("1 of 2 buttons connected", Flic2ForegroundService.formatStatusText(1, 2))
    }
}
