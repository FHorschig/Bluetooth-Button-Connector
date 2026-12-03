package com.antigravity.blemonitor.ble

import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.WatchedDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class BackgroundScanPlannerTest {
    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    @Test
    fun excludesPairedFlic2AndDisabledRulesWhenPlanningPassiveScans() {
        val lowPower =
            WatchedDevice("1", "Shelly", "AA:BB:CC:DD:EE:01", "SBBT", useLowPowerScan = true)
        val balanced =
            WatchedDevice("2", "Tag", "AA:BB:CC:DD:EE:02", "Tag", useLowPowerScan = false)
        val flicPaired =
            WatchedDevice(
                "3",
                "Flic",
                "AA:BB:CC:DD:EE:03",
                "Flic 2",
                deviceProfile = DeviceProfile.FLIC_BUTTON,
                isFlic2Paired = true
            )
        val disabled = lowPower.copy(id = "4", enabled = false)

        val plan =
            BackgroundScanPlanner.planPassiveScans(
                listOf(lowPower, balanced, flicPaired, disabled)
            )
        assertEquals(listOf("1"), plan.lowPowerDevices.map { it.id })
        assertEquals(listOf("2"), plan.balancedDevices.map { it.id })
    }

    @Test
    fun normalizesShortAndFullBleUuids() {
        assertEquals(
            "0000fcd2-0000-1000-8000-00805f9b34fb",
            BackgroundScanPlanner.normalizeUuid("FCD2")
        )
        assertEquals(
            "0000fcd2-0000-1000-8000-00805f9b34fb",
            BackgroundScanPlanner.normalizeUuid("0000fcd2")
        )
        assertEquals(
            "00420000-8f59-4420-870d-84f3b617e493",
            BackgroundScanPlanner.normalizeUuid("00420000-8F59-4420-870D-84F3B617E493")
        )
        assertNull(BackgroundScanPlanner.normalizeUuid("not-a-uuid"))
    }

    @Test
    fun buildsAccurateBackgroundScanStatusSummaries() {
        val combined = BackgroundScanPlanner.buildStatus(1, 2, emptyList())
        assertTrue(combined.isActive)
        assertEquals("Watching 3 devices (1 Low Power, 2 Balanced)", combined.summary)

        val failed = BackgroundScanPlanner.buildStatus(0, 0, listOf("error 2"))
        assertFalse(failed.isActive)
        assertEquals("Background scan failed: error 2", failed.summary)
    }

    @Test
    fun formatsEventNotificationBodyWithActionPriority() {
        val emptyPayload =
            BlePayloadSnapshot("", 0, null, -1, Int.MIN_VALUE, emptyList(), emptyMap(), emptyMap())
        val base =
            BleRecordedEvent(
                id = "e1",
                watchedDeviceId = "w1",
                deviceName = "Desk",
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                timestampEpochMs = 1_000L,
                rssi = -62,
                payload = emptyPayload,
                detectedEvent = "Single Press",
                detectedEventDetail = "95% bat",
                actionSummary = "Toggl: Started 'Focus'",
                source = "Background"
            )
        assertEquals("Toggl: Started 'Focus'", EventNotifier.formatBody(base))
        assertEquals("95% bat • -62 dBm", EventNotifier.formatBody(base.copy(actionSummary = null)))
        assertEquals(
            "Background",
            EventNotifier.formatBody(
                base.copy(actionSummary = null, detectedEventDetail = null, rssi = 0)
            )
        )
    }
}
