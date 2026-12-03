package com.antigravity.blemonitor.flic

import org.junit.Assert.assertEquals
import org.junit.Test

class Flic2TimeUtilTest {

    @Test
    fun liveEventUsesCurrentWallClockTimestamp() {
        val now = 1_764_580_000_000L
        val resolved = Flic2TimeUtil.resolveEventEpochMs(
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
        // Button came ready at t=120_000ms, click happened 45s earlier at t=75_000ms
        val resolved = Flic2TimeUtil.resolveEventEpochMs(
            nowEpochMs = now,
            readyTimestampMs = 120_000L,
            eventTimestampMs = 75_000L,
            wasQueued = true
        )
        assertEquals(now - 45_000L, resolved)
    }

    @Test
    fun formatsFlic2ClickLabelsAccurately() {
        assertEquals("Single Click", Flic2TimeUtil.formatClickLabel(isSingleClick = true, isDoubleClick = false, isHold = false))
        assertEquals("Double Click", Flic2TimeUtil.formatClickLabel(isSingleClick = false, isDoubleClick = true, isHold = false))
        assertEquals("Hold", Flic2TimeUtil.formatClickLabel(isSingleClick = false, isDoubleClick = false, isHold = true))
        assertEquals("Button Down", Flic2TimeUtil.formatUpDownLabel(isUp = false, isDown = true))
        assertEquals("Button Up", Flic2TimeUtil.formatUpDownLabel(isUp = true, isDown = false))
        assertEquals(null, Flic2TimeUtil.formatUpDownLabel(isUp = false, isDown = false))
    }
}
