package com.antigravity.blemonitor.util

import android.bluetooth.le.ScanResult
import com.antigravity.blemonitor.data.BTHomeDecoded
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.DetectedEventInfo
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.WatchedDevice
import java.util.Locale

object PayloadParser {

    const val BTHOME_V2_UUID = "0000fcd2-0000-1000-8000-00805f9b34fb"
    const val FLIC_2_SERVICE_UUID = "00420000-8f59-4420-870d-84f3b617e493"
    const val FLIC_COMPANY_ID = 0x030F // Shortcut Labs
    const val SHELLY_COMPANY_ID = 0x0BA9 // Allterco Robotics / Shelly

    fun bytesToHex(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace(":", "").trim()
        if (clean.length % 2 != 0) return ByteArray(0)
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            ByteArray(0)
        }
    }

    fun formatHexDump(hex: String, bytesPerLine: Int = 8): String {
        if (hex.isBlank()) return "(empty)"
        val clean = hex.trim()
        val byteStrings = clean.chunked(2)
        val lines = mutableListOf<String>()
        var offset = 0
        while (offset < byteStrings.size) {
            val end = minOf(offset + bytesPerLine, byteStrings.size)
            val slice = byteStrings.subList(offset, end)
            val offsetLabel = String.format(Locale.US, "%04X", offset)
            val hexPart = slice.joinToString(" ")
            lines.add("$offsetLabel:  $hexPart")
            offset = end
        }
        return lines.joinToString("\n")
    }

    fun fromScanResult(result: ScanResult): BlePayloadSnapshot {
        val record = result.scanRecord
        val rawBytes = trimTrailingZeros(record?.bytes)
        val serviceUuids = record?.serviceUuids?.map { it.uuid.toString().lowercase(Locale.US) } ?: emptyList()

        val serviceData = LinkedHashMap<String, String>()
        record?.serviceData?.forEach { (parcelUuid, data) ->
            serviceData[parcelUuid.uuid.toString().lowercase(Locale.US)] = bytesToHex(data)
        }

        val manufacturerData = LinkedHashMap<Int, String>()
        val sparse = record?.manufacturerSpecificData
        if (sparse != null) {
            for (i in 0 until sparse.size()) {
                val id = sparse.keyAt(i)
                val data = sparse.valueAt(i)
                manufacturerData[id] = bytesToHex(data)
            }
        }

        return BlePayloadSnapshot(
            rawHex = bytesToHex(rawBytes),
            rawByteCount = rawBytes.size,
            advertisedName = record?.deviceName?.takeIf { it.isNotBlank() },
            advertiseFlags = record?.advertiseFlags ?: -1,
            txPowerLevel = record?.txPowerLevel ?: Int.MIN_VALUE,
            serviceUuids = serviceUuids,
            serviceData = serviceData,
            manufacturerData = manufacturerData
        )
    }

    /**
     * Auto-detects whether a BLE broadcast identifies itself as a Shelly BLU Button
     * or a Flic Button. Returns null if the device does not self-identify.
     */
    fun detectDeviceProfile(name: String?, payload: BlePayloadSnapshot?): DeviceProfile? {
        val resolvedName = (payload?.advertisedName ?: name)?.trim() ?: ""

        val hasBtHomeUuid = payload?.serviceData?.keys?.any {
            it.equals(BTHOME_V2_UUID, ignoreCase = true) || it.equals("fcd2", ignoreCase = true)
        } == true
        val hasShellyMfr = payload?.manufacturerData?.containsKey(SHELLY_COMPANY_ID) == true
        val looksLikeShellyButton = resolvedName.startsWith("SBBT-", ignoreCase = true) ||
            resolvedName.startsWith("ShellyBLU", ignoreCase = true) ||
            resolvedName.contains("Shelly BLU", ignoreCase = true)

        if (hasBtHomeUuid || looksLikeShellyButton || hasShellyMfr) {
            return DeviceProfile.SHELLY_BLU_BUTTON_1
        }

        val hasFlicServiceUuid = payload?.serviceUuids?.any {
            it.startsWith("00420000-", ignoreCase = true) || it.equals(FLIC_2_SERVICE_UUID, ignoreCase = true)
        } == true
        val hasFlicMfr = payload?.manufacturerData?.containsKey(FLIC_COMPANY_ID) == true
        val looksLikeFlicName = resolvedName.startsWith("Flic", ignoreCase = true)

        if (hasFlicServiceUuid || hasFlicMfr || looksLikeFlicName) {
            return DeviceProfile.FLIC_BUTTON
        }

        return null
    }

    /**
     * Classifies a captured BLE payload into a human-readable detected event based on
     * the user-selected [DeviceProfile] (or auto-detected protocol if broadcast self-identifies).
     */
    fun classifyEvent(
        selectedProfile: DeviceProfile,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        val btHome = decodeBTHome(payload)
        val effectiveProfile = when {
            selectedProfile != DeviceProfile.GENERIC -> selectedProfile
            btHome != null -> DeviceProfile.SHELLY_BLU_BUTTON_1
            else -> detectDeviceProfile(deviceName, payload) ?: DeviceProfile.GENERIC
        }

        return when (effectiveProfile) {
            DeviceProfile.SHELLY_BLU_BUTTON_1 -> classifyShellyBlu(btHome, payload)
            DeviceProfile.FLIC_BUTTON -> classifyFlic(deviceName, payload)
            DeviceProfile.GENERIC -> classifyGeneric(btHome, payload)
        }
    }

    private fun classifyShellyBlu(
        btHome: BTHomeDecoded?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        if (btHome != null) {
            val fields = mutableListOf<Pair<String, String>>()
            fields.add("Detected Event" to btHome.primaryEventLabel())
            fields.add("Protocol" to "BTHome v2 (0xFCD2)")
            fields.add("Broadcast Type" to if (btHome.triggerBased) "Trigger-based (Button Press)" else "Periodic / Beacon")
            fields.addAll(btHome.fields)
            return DetectedEventInfo(
                eventLabel = btHome.primaryEventLabel(),
                detail = btHome.detailSummary(),
                protocolFields = fields,
                effectiveProfile = DeviceProfile.SHELLY_BLU_BUTTON_1
            )
        }

        // Shelly BLU Button in BLE pairing mode or scan response without 0xFCD2 service data
        val isDiscoverable = payload.advertiseFlags >= 0 && (payload.advertiseFlags and 0x02) != 0
        val label = if (isDiscoverable && payload.serviceUuids.isNotEmpty()) {
            "Pairing / Connectable Broadcast"
        } else {
            "Shelly BLE Broadcast (No BTHome Data)"
        }
        return DetectedEventInfo(
            eventLabel = label,
            detail = "${payload.rawByteCount} B raw advertisement (no 0xFCD2 BTHome payload)",
            protocolFields = listOf(
                "Detected Event" to label,
                "Note" to "No BTHome v2 (0xFCD2) service data in this packet."
            ),
            effectiveProfile = DeviceProfile.SHELLY_BLU_BUTTON_1
        )
    }

    private fun classifyFlic(
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        val hasFlic2Uuid = payload.serviceUuids.any { it.startsWith("00420000-", ignoreCase = true) }
        val isDiscoverable = payload.advertiseFlags >= 0 && (payload.advertiseFlags and 0x02) != 0
        val hasName = !payload.advertisedName.isNullOrBlank() || !deviceName.isNullOrBlank()

        // Flic buttons advertise in "Public" (pairing) mode when held 7s (general discoverable + Flic service UUID),
        // and send wake/connect advertisements when pressed while disconnected.
        // Click / Double Click / Hold are only transmitted over Flic's encrypted GATT connection.
        val label = when {
            hasFlic2Uuid && isDiscoverable -> "Public / Pairing Mode Broadcast"
            hasFlic2Uuid -> "Button Wake Advertisement (Flic 2)"
            isDiscoverable -> "Connectable Wake Advertisement"
            else -> "Button Wake Advertisement"
        }

        val detail = "Click / Double Click / Hold require an encrypted Flic GATT connection (not sent in passive broadcasts)"

        val fields = mutableListOf<Pair<String, String>>()
        fields.add("Detected Event" to label)
        fields.add("Protocol" to if (hasFlic2Uuid) "Flic 2 BLE (Service 00420000-...)" else "Flic BLE Advertisement")
        if (payload.advertiseFlags >= 0) {
            fields.add(
                "Advertising Mode" to if (isDiscoverable) "General Discoverable (Public / Pairing)" else "Private / Reconnect"
            )
        }
        if (hasName) {
            fields.add("Advertised Name" to (payload.advertisedName ?: deviceName ?: ""))
        }
        fields.add(
            "Event Decoding Note" to "Flic hardware generates Down, Up, Single Click, Double Click, and Hold only over an authenticated GATT session. Passive scanning detects button wake-up bursts."
        )

        return DetectedEventInfo(
            eventLabel = label,
            detail = detail,
            protocolFields = fields,
            effectiveProfile = DeviceProfile.FLIC_BUTTON
        )
    }

    private fun classifyGeneric(
        btHome: BTHomeDecoded?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        if (btHome != null) {
            return classifyShellyBlu(btHome, payload)
        }
        val label = when {
            payload.serviceData.isNotEmpty() -> "Service Data Broadcast"
            payload.manufacturerData.isNotEmpty() -> "Manufacturer Broadcast"
            payload.serviceUuids.isNotEmpty() -> "Service Advertisement"
            else -> "BLE Advertisement"
        }
        val detail = when {
            payload.serviceData.isNotEmpty() -> {
                val first = payload.serviceData.entries.first()
                "UUID ${first.key.take(8)}… (${first.value.length / 2} B)"
            }
            payload.manufacturerData.isNotEmpty() -> {
                val first = payload.manufacturerData.entries.first()
                String.format(Locale.US, "Mfr 0x%04X (%d B)", first.key, first.value.length / 2)
            }
            else -> "${payload.rawByteCount} B raw payload"
        }
        return DetectedEventInfo(
            eventLabel = label,
            detail = detail,
            protocolFields = emptyList(),
            effectiveProfile = DeviceProfile.GENERIC
        )
    }

    /**
     * Android pads legacy 31/62-byte scanRecord.bytes arrays with trailing 0x00 bytes
     * after the last AD structure. Walk TLV length prefixes to extract the actual payload.
     */
    internal fun trimTrailingZeros(raw: ByteArray?): ByteArray {
        if (raw == null || raw.isEmpty()) return ByteArray(0)
        var index = 0
        while (index < raw.size) {
            val length = raw[index].toInt() and 0xFF
            if (length == 0) break
            val next = index + 1 + length
            if (next > raw.size) {
                return raw
            }
            index = next
        }
        return if (index > 0) raw.copyOf(index) else raw
    }

    /**
     * Decodes BTHome v2 service data (UUID 0xFCD2), used by Shelly BLU Button & sensors.
     */
    fun decodeBTHome(payload: BlePayloadSnapshot): BTHomeDecoded? {
        val hex = payload.serviceData.entries.firstOrNull { (uuid, _) ->
            uuid.equals(BTHOME_V2_UUID, ignoreCase = true) || uuid.equals("fcd2", ignoreCase = true)
        }?.value ?: return null
        return decodeBTHomeBytes(hexToBytes(hex))
    }

    fun decodeBTHomeBytes(bytes: ByteArray): BTHomeDecoded? {
        if (bytes.isEmpty()) return null
        val header = bytes[0].toInt() and 0xFF
        val version = (header shr 5) and 0x07
        if (version != 2) return null

        val encrypted = (header and 0x01) != 0
        val triggerBased = (header and 0x04) != 0
        if (encrypted) {
            return BTHomeDecoded(
                encrypted = true,
                triggerBased = triggerBased,
                packetId = null,
                batteryPercent = null,
                buttonEvents = emptyList(),
                hasExplicitNoneButton = false,
                deviceTypeId = null,
                firmwareVersion = null,
                fields = listOf("Encryption" to "Encrypted (AES-CCM)")
            )
        }

        var packetId: Int? = null
        var battery: Int? = null
        var hasExplicitNoneButton = false
        var deviceTypeId: Int? = null
        var firmwareVersion: String? = null
        val buttonEvents = mutableListOf<String>()
        val fields = mutableListOf<Pair<String, String>>()

        var i = 1
        while (i < bytes.size) {
            val objId = bytes[i].toInt() and 0xFF
            i++
            when (objId) {
                0x00 -> { // Packet ID (uint8)
                    if (i + 1 > bytes.size) break
                    val v = bytes[i].toInt() and 0xFF
                    packetId = v
                    fields.add("Packet ID" to "#$v")
                    i += 1
                }
                0x01 -> { // Battery (uint8, %)
                    if (i + 1 > bytes.size) break
                    val v = bytes[i].toInt() and 0xFF
                    battery = v
                    fields.add("Battery" to "$v%")
                    i += 1
                }
                0x02 -> { // Temperature (sint16 LE, 0.01 C)
                    if (i + 2 > bytes.size) break
                    val rawVal = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF))
                    fields.add("Temperature" to String.format(Locale.US, "%.2f °C", rawVal * 0.01))
                    i += 2
                }
                0x03 -> { // Humidity (uint16 LE, 0.01 %)
                    if (i + 2 > bytes.size) break
                    val rawVal = ((bytes[i + 1].toInt() and 0xFF) shl 8) or (bytes[i].toInt() and 0xFF)
                    fields.add("Humidity" to String.format(Locale.US, "%.2f%%", rawVal * 0.01))
                    i += 2
                }
                0x05 -> { // Illuminance (uint24 LE, 0.01 lux)
                    if (i + 3 > bytes.size) break
                    val rawVal = ((bytes[i + 2].toInt() and 0xFF) shl 16) or
                        ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                        (bytes[i].toInt() and 0xFF)
                    fields.add("Illuminance" to String.format(Locale.US, "%.2f lx", rawVal * 0.01))
                    i += 3
                }
                0x21 -> { // Motion (uint8)
                    if (i + 1 > bytes.size) break
                    val v = bytes[i].toInt() and 0xFF
                    fields.add("Motion" to if (v == 0) "Clear" else "Detected")
                    i += 1
                }
                0x2D -> { // Window / Door (uint8)
                    if (i + 1 > bytes.size) break
                    val v = bytes[i].toInt() and 0xFF
                    fields.add("Window/Door" to if (v == 0) "Closed" else "Open")
                    i += 1
                }
                0x3A -> { // Button event (uint8) — BTHome v2 spec
                    if (i + 1 > bytes.size) break
                    val code = bytes[i].toInt() and 0xFF
                    val label = when (code) {
                        0x00 -> "None"
                        0x01 -> "Single Press"
                        0x02 -> "Double Press"
                        0x03 -> "Triple Press"
                        0x04 -> "Long Press"
                        0x05 -> "Long Double Press"
                        0x06 -> "Long Triple Press"
                        0x80 -> "Hold Press"
                        0x81 -> "Hold Release"
                        0xFE -> "Hold Press (Legacy)"
                        else -> String.format(Locale.US, "Button 0x%02X", code)
                    }
                    if (code == 0x00) {
                        hasExplicitNoneButton = true
                    } else {
                        buttonEvents.add(label)
                    }
                    fields.add("Button (0x3A)" to "$label (0x${String.format(Locale.US, "%02X", code)})")
                    i += 1
                }
                0x3B -> { // Command (variable length: 1 byte argLen + 1 byte opcode + argLen bytes)
                    if (i + 2 > bytes.size) break
                    val argLen = bytes[i].toInt() and 0x1F
                    val opcode = bytes[i + 1].toInt() and 0xFF
                    if (i + 2 + argLen > bytes.size) break
                    val cmdName = when (opcode) {
                        0x00 -> "Off"
                        0x01 -> "On"
                        0x02 -> "Toggle"
                        0x03 -> "Step Up"
                        0x04 -> "Step Down"
                        else -> String.format(Locale.US, "Opcode 0x%02X", opcode)
                    }
                    fields.add("Command (0x3B)" to cmdName)
                    i += 2 + argLen
                }
                0x3C -> { // Dimmer (2 bytes: event + steps)
                    if (i + 2 > bytes.size) break
                    val event = bytes[i].toInt() and 0xFF
                    val steps = bytes[i + 1].toInt() and 0xFF
                    val dir = when (event) {
                        0x01 -> "Rotate Left ($steps)"
                        0x02 -> "Rotate Right ($steps)"
                        else -> "None"
                    }
                    fields.add("Dimmer (0x3C)" to dir)
                    i += 2
                }
                0x3F -> { // Rotation (sint16 LE, 0.1 deg)
                    if (i + 2 > bytes.size) break
                    val rawVal = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF))
                    fields.add("Rotation" to String.format(Locale.US, "%.1f°", rawVal * 0.1))
                    i += 2
                }
                0xF0 -> { // Device Type ID (uint16 LE)
                    if (i + 2 > bytes.size) break
                    val v = ((bytes[i + 1].toInt() and 0xFF) shl 8) or (bytes[i].toInt() and 0xFF)
                    deviceTypeId = v
                    val modelHint = when (v) {
                        0x0001 -> "Shelly BLU Button1"
                        0x0017 -> "Shelly BLU Button Tough 1 ZB"
                        else -> null
                    }
                    val formatted = if (modelHint != null) {
                        String.format(Locale.US, "0x%04X (%s)", v, modelHint)
                    } else {
                        String.format(Locale.US, "0x%04X", v)
                    }
                    fields.add("Device Type ID" to formatted)
                    i += 2
                }
                0xF1 -> { // Firmware version (uint32: build.patch.minor.major in LE -> major.minor.patch.build)
                    if (i + 4 > bytes.size) break
                    val b0 = bytes[i].toInt() and 0xFF
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    val b3 = bytes[i + 3].toInt() and 0xFF
                    val fw = "$b3.$b2.$b1.$b0"
                    firmwareVersion = fw
                    fields.add("Firmware" to fw)
                    i += 4
                }
                0xF2 -> { // Firmware version (uint24: patch.minor.major in LE -> major.minor.patch)
                    if (i + 3 > bytes.size) break
                    val b0 = bytes[i].toInt() and 0xFF
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    val fw = "$b2.$b1.$b0"
                    firmwareVersion = fw
                    fields.add("Firmware" to fw)
                    i += 3
                }
                else -> {
                    val remaining = bytes.copyOfRange(i - 1, bytes.size)
                    fields.add("Unparsed Raw" to bytesToHex(remaining))
                    break
                }
            }
        }

        return BTHomeDecoded(
            encrypted = false,
            triggerBased = triggerBased,
            packetId = packetId,
            batteryPercent = battery,
            buttonEvents = buttonEvents,
            hasExplicitNoneButton = hasExplicitNoneButton,
            deviceTypeId = deviceTypeId,
            firmwareVersion = firmwareVersion,
            fields = fields
        )
    }

    fun matchesRule(
        rule: WatchedDevice,
        address: String,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): Boolean {
        if (!rule.enabled || !rule.hasValidFilter()) return false

        if (rule.matchAddress && !rule.address.equals(address, ignoreCase = true)) {
            return false
        }
        if (rule.matchName && !rule.name.isNullOrBlank()) {
            val candidateName = payload.advertisedName ?: deviceName
            if (!rule.name.equals(candidateName, ignoreCase = true)) {
                return false
            }
        }
        if (rule.matchServiceDataUuid && !rule.serviceDataUuid.isNullOrBlank()) {
            val target = rule.serviceDataUuid.trim().lowercase(Locale.US)
            val matched = payload.serviceData.keys.any { it.lowercase(Locale.US) == target }
            if (!matched) return false
        }
        if (rule.matchManufacturerId && rule.manufacturerId != null) {
            if (!payload.manufacturerData.containsKey(rule.manufacturerId)) {
                return false
            }
        }
        return true
    }
}
