package com.antigravity.blemonitor.data

import com.antigravity.blemonitor.util.PayloadParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.io.File

class MonitorStorageTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    private fun shellyPayload(serviceHex: String = "44002A01623A01") =
        BlePayloadSnapshot(
            rawHex = "0201060A16D2FC$serviceHex",
            rawByteCount = 14,
            advertisedName = "SBBT-002C",
            advertiseFlags = 0x06,
            txPowerLevel = Int.MIN_VALUE,
            serviceUuids = emptyList(),
            serviceData = mapOf(PayloadParser.BTHOME_V2_UUID to serviceHex),
            manufacturerData = emptyMap()
        )

    private fun shellyRule(id: String = "r1") =
        WatchedDevice(
            id = id,
            label = "Shelly",
            address = "AA:BB:CC:DD:EE:FF",
            name = "SBBT-002C",
            deviceProfile = DeviceProfile.SHELLY_BLU_BUTTON_1,
            deduplicateBursts = true
        )

    private fun shellyInput(
        rule: WatchedDevice,
        rssi: Int,
        timestampMs: Long
    ) = MatchedBleEventInput(
        rule,
        "SBBT-002C",
        rule.address,
        rssi,
        shellyPayload(),
        timestampMs,
        "BG"
    )

    @Test
    fun persistsAndReloadsWatchedDevicesAtomically() {
        val dir = tempFolder.newFolder("store1")
        val storage = MonitorStorage(dir, clock = { 1_000L })
        val action =
            ButtonActionConfig(
                actionType = ButtonActionType.TOGGL_START,
                togglDescription = "Deep Work",
                togglTags = listOf("focus")
            )
        val device = shellyRule("dev-1").copy(eventActions = mapOf("Single Press" to action))
        storage.saveWatchedDevice(device)
        val reloaded = MonitorStorage(dir, clock = { 2_000L })
        assertEquals(1, reloaded.getWatchedDevices().size)
        assertEquals(
            "Deep Work",
            reloaded.getWatchedById("dev-1")?.eventActions?.get("Single Press")?.togglDescription
        )
    }

    @Test
    fun migratesLegacyV15TogglFieldsIntoEventActions() {
        val dir = tempFolder.newFolder("legacy")
        val legacyJson =
            """
            [{
              "id": "legacy-1",
              "label": "Old Shelly",
              "address": "11:22:33:44:55:66",
              "name": "SBBT-002C",
              "togglEnabled": true,
              "togglDescription": "Study",
              "togglProjectId": 42,
              "togglTags": ["uni"],
              "togglBillable": true
            }]
            """.trimIndent()
        File(dir, "watched_devices_v1.json").writeText(legacyJson, Charsets.UTF_8)

        val loaded = MonitorStorage(dir, clock = { 5_000L }).getWatchedById("legacy-1")!!
        assertEquals(DeviceProfile.SHELLY_BLU_BUTTON_1, loaded.deviceProfile)
        assertEquals(ButtonActionType.TOGGL_START, loaded.eventActions["Single Press"]?.actionType)
        assertEquals("Study", loaded.eventActions["Single Press"]?.togglDescription)
        assertEquals(ButtonActionType.TOGGL_STOP, loaded.eventActions["Long Press"]?.actionType)
    }

    @Test
    fun deduplicatesBurstPacketsWithinFiveSecondsAndAttachesActionSummary() {
        val dir = tempFolder.newFolder("burst")
        val storage = MonitorStorage(dir)
        val rule = shellyRule()
        val first = storage.recordMatchedEvent(shellyInput(rule, rssi = -60, timestampMs = 10_000L))
        val dup = storage.recordMatchedEvent(shellyInput(rule, rssi = -58, timestampMs = 12_000L))
        assertTrue(first.isNewEvent)
        assertFalse(dup.isNewEvent)
        assertEquals(2, dup.event.duplicateCount)
        assertEquals(-58, dup.event.rssi)

        val updated = storage.attachActionSummary(first.event.id, "Toggl: Started 'Work'")
        assertEquals("Toggl: Started 'Work'", updated?.actionSummary)
        assertEquals(1, MonitorStorage(dir).getEvents().size)
    }

    @Test
    fun recordsAndReloadsFlic2GattEvents() {
        val dir = tempFolder.newFolder("flic")
        val storage = MonitorStorage(dir)
        val rule =
            WatchedDevice(
                id = "f1",
                label = "Flic Desk",
                address = "FF:EE:DD:CC:BB:AA",
                name = "Flic 2",
                deviceProfile = DeviceProfile.FLIC_BUTTON,
                isFlic2Paired = true
            )
        val input =
            Flic2EventInput(
                rule, "Flic 2", rule.address, "Single Click",
                50_000L, 88, 2.95f, "BH01-1234", 12, 42, wasQueued = true
            )
        val event = storage.recordFlic2Event(input)
        assertEquals("Flic 2 GATT (Queued)", event.source)
        assertTrue(event.detectedEventDetail!!.contains("88% bat"))
        assertEquals(1, MonitorStorage(dir).getEvents().size)
    }
}
