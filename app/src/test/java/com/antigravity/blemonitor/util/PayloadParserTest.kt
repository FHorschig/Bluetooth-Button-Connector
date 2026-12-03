package com.antigravity.blemonitor.util

import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.WatchedDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PayloadParserTest {

    private fun btHomePayload(serviceHex: String, name: String? = "SBBT-002C") = BlePayloadSnapshot(
        rawHex = "0201060A16D2FC$serviceHex",
        rawByteCount = 7 + serviceHex.length / 2,
        advertisedName = name,
        advertiseFlags = 0x06,
        txPowerLevel = Int.MIN_VALUE,
        serviceUuids = emptyList(),
        serviceData = mapOf(PayloadParser.BTHOME_V2_UUID to serviceHex),
        manufacturerData = emptyMap()
    )

    @Test
    fun decodesAllShellyBluButton1Events() {
        val cases = listOf(
            "44002A01623A01" to "Single Press",
            "44002B01623A02" to "Double Press",
            "44002C01623A03" to "Triple Press",
            "44002D01623A04" to "Long Press",
            "44002E01623A05" to "Long Double Press",
            "44002F01623A06" to "Long Triple Press",
            "44003001623A80" to "Hold Press",
            "44003101623A81" to "Hold Release",
            "44003201623AFE" to "Hold Press (Legacy)",
            "44003301623A00" to "Beacon / Status Update"
        )
        for ((hex, expectedLabel) in cases) {
            val classified = PayloadParser.classifyEvent(
                selectedProfile = DeviceProfile.SHELLY_BLU_BUTTON_1,
                deviceName = "SBBT-002C",
                payload = btHomePayload(hex)
            )
            assertEquals("Failed for $hex", expectedLabel, classified.eventLabel)
            assertEquals(DeviceProfile.SHELLY_BLU_BUTTON_1, classified.effectiveProfile)
        }
    }

    @Test
    fun decodesShellyBeaconWithDeviceTypeAndFirmware() {
        // BTHome v2 regular (0x40): Battery 95% (0x01 5F), Device Type 0x0001 (0xF0 01 00), FW 1.0.22 (0xF2 16 00 01)
        val decoded = PayloadParser.decodeBTHomeBytes(PayloadParser.hexToBytes("40015FF00100F2160001"))
        assertNotNull(decoded)
        assertEquals(95, decoded!!.batteryPercent)
        assertEquals(0x0001, decoded.deviceTypeId)
        assertEquals("1.0.22", decoded.firmwareVersion)
        assertEquals("Beacon / Status Update", decoded.primaryEventLabel())
        assertEquals("95% bat • FW 1.0.22", decoded.detailSummary())
    }

    @Test
    fun decodesEncryptedBTHomePayload() {
        val classified = PayloadParser.classifyEvent(
            selectedProfile = DeviceProfile.SHELLY_BLU_BUTTON_1,
            deviceName = "SBBT-002C",
            payload = btHomePayload("45AABBCCDDEE")
        )
        assertEquals("Encrypted BTHome v2", classified.eventLabel)
        assertTrue(classified.detail!!.contains("encrypted", ignoreCase = true))
    }

    @Test
    fun autoDetectsShellyAndFlicProfilesFromBroadcasts() {
        val shellyPayload = btHomePayload("44002A01623A01", name = null)
        assertEquals(
            DeviceProfile.SHELLY_BLU_BUTTON_1,
            PayloadParser.detectDeviceProfile(null, shellyPayload)
        )

        val flicPayload = BlePayloadSnapshot(
            rawHex = "020106110793E417B6F3840D872044598F00004200",
            rawByteCount = 21,
            advertisedName = "Flic 2",
            advertiseFlags = 0x06,
            txPowerLevel = Int.MIN_VALUE,
            serviceUuids = listOf(PayloadParser.FLIC_2_SERVICE_UUID),
            serviceData = emptyMap(),
            manufacturerData = emptyMap()
        )
        assertEquals(
            DeviceProfile.FLIC_BUTTON,
            PayloadParser.detectDeviceProfile("Flic 2", flicPayload)
        )

        val genericPayload = BlePayloadSnapshot(
            rawHex = "020106",
            rawByteCount = 3,
            advertisedName = "My Custom Beacon",
            advertiseFlags = 0x06,
            txPowerLevel = Int.MIN_VALUE,
            serviceUuids = emptyList(),
            serviceData = emptyMap(),
            manufacturerData = emptyMap()
        )
        assertNull(PayloadParser.detectDeviceProfile("My Custom Beacon", genericPayload))
    }

    @Test
    fun classifiesFlicPassiveBroadcastsClearly() {
        val publicFlic = BlePayloadSnapshot(
            rawHex = "020106",
            rawByteCount = 3,
            advertisedName = "Flic 2",
            advertiseFlags = 0x06,
            txPowerLevel = Int.MIN_VALUE,
            serviceUuids = listOf(PayloadParser.FLIC_2_SERVICE_UUID),
            serviceData = emptyMap(),
            manufacturerData = emptyMap()
        )
        val classifiedPublic = PayloadParser.classifyEvent(DeviceProfile.FLIC_BUTTON, "Flic 2", publicFlic)
        assertEquals("Public / Pairing Mode Broadcast", classifiedPublic.eventLabel)
        assertTrue(classifiedPublic.detail!!.contains("GATT", ignoreCase = true))

        val privateFlic = publicFlic.copy(advertiseFlags = 0x04)
        val classifiedPrivate = PayloadParser.classifyEvent(DeviceProfile.FLIC_BUTTON, "Flic 2", privateFlic)
        assertEquals("Button Wake Advertisement (Flic 2)", classifiedPrivate.eventLabel)
    }

    @Test
    fun trimsTrailingZeroPaddingFromBleScanRecord() {
        val padded = PayloadParser.hexToBytes("0201060303D2FC0000000000")
        val trimmed = PayloadParser.trimTrailingZeros(padded)
        assertEquals("0201060303D2FC", PayloadParser.bytesToHex(trimmed))
    }

    @Test
    fun matchesWatchedRuleFiltersAccurately() {
        val payload = btHomePayload("44002A01623A01").copy(
            manufacturerData = mapOf(PayloadParser.SHELLY_COMPANY_ID to "0102")
        )

        val rule = WatchedDevice(
            id = "1",
            label = "Shelly Button",
            address = "AA:BB:CC:DD:EE:FF",
            name = "SBBT-002C",
            deviceProfile = DeviceProfile.SHELLY_BLU_BUTTON_1,
            matchAddress = true,
            matchName = true,
            matchServiceDataUuid = true,
            serviceDataUuid = PayloadParser.BTHOME_V2_UUID,
            matchManufacturerId = true,
            manufacturerId = PayloadParser.SHELLY_COMPANY_ID
        )

        assertTrue(PayloadParser.matchesRule(rule, "aa:bb:cc:dd:ee:ff", "SBBT-002C", payload))
        assertFalse(PayloadParser.matchesRule(rule, "11:22:33:44:55:66", "SBBT-002C", payload))
        assertFalse(PayloadParser.matchesRule(rule.copy(name = "Other"), "AA:BB:CC:DD:EE:FF", "SBBT-002C", payload))
    }

    @Test
    fun formatsAndFiltersSystemNotificationsCorrectly() {
        assertEquals(
            "Single Press on Desk Button",
            com.antigravity.blemonitor.ble.EventNotifier.formatTitle("Single Press", "Desk Button")
        )

        val notifyRule = WatchedDevice(
            id = "n1",
            label = "Desk Button",
            address = "AA:BB:CC:DD:EE:FF",
            name = "SBBT-002C",
            notifyOnEvent = true,
            notifyIgnoreBeacons = true
        )
        assertTrue(com.antigravity.blemonitor.ble.EventNotifier.shouldNotify(notifyRule, "Single Press", isNewEvent = true))
        assertFalse(com.antigravity.blemonitor.ble.EventNotifier.shouldNotify(notifyRule, "Single Press", isNewEvent = false))
        assertFalse(com.antigravity.blemonitor.ble.EventNotifier.shouldNotify(notifyRule, "Beacon / Status Update", isNewEvent = true))
        assertTrue(
            com.antigravity.blemonitor.ble.EventNotifier.shouldNotify(
                notifyRule.copy(notifyIgnoreBeacons = false),
                "Beacon / Status Update",
                isNewEvent = true
            )
        )
        assertFalse(
            com.antigravity.blemonitor.ble.EventNotifier.shouldNotify(
                notifyRule.copy(notifyOnEvent = false),
                "Double Press",
                isNewEvent = true
            )
        )
    }
}
