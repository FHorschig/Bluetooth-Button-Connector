package com.antigravity.blemonitor.util

import com.antigravity.blemonitor.data.BTHomeDecoded
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.DetectedEventInfo
import com.antigravity.blemonitor.data.DeviceProfile
import java.util.Locale

/**
 * Pure BLE device profile auto-detection and payload classification.
 */
object PayloadClassifier {
    private const val FLIC_NOTE =
        "Click / Double Click / Hold require an encrypted Flic GATT connection " +
            "(not sent in passive broadcasts)"
    private const val FLIC_DETAIL_NOTE =
        "Flic hardware generates Down, Up, Single Click, Double Click, and Hold only over " +
            "an authenticated GATT session. Passive scanning detects button wake-up bursts."

    fun detectDeviceProfile(
        name: String?,
        payload: BlePayloadSnapshot?
    ): DeviceProfile? {
        val resolvedName = (payload?.advertisedName ?: name)?.trim().orEmpty()
        if (matchesShellyProfile(resolvedName, payload)) {
            return DeviceProfile.SHELLY_BLU_BUTTON_1
        }
        if (matchesFlicProfile(resolvedName, payload)) {
            return DeviceProfile.FLIC_BUTTON
        }
        return null
    }

    fun classifyEvent(
        selectedProfile: DeviceProfile,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        val btHome = BtHomeDecoder.decode(payload)
        val effectiveProfile = resolveEffectiveProfile(selectedProfile, btHome, deviceName, payload)
        return when (effectiveProfile) {
            DeviceProfile.SHELLY_BLU_BUTTON_1 -> classifyShellyBlu(btHome, payload)
            DeviceProfile.FLIC_BUTTON -> classifyFlic(deviceName, payload)
            DeviceProfile.GENERIC -> classifyGeneric(btHome, payload)
        }
    }

    private fun matchesShellyProfile(
        name: String,
        payload: BlePayloadSnapshot?
    ): Boolean {
        val hasBtHome =
            payload?.serviceData?.keys?.any {
                it.equals(PayloadParser.BTHOME_V2_UUID, ignoreCase = true) ||
                    it.equals("fcd2", ignoreCase = true)
            } == true
        val hasMfr = payload?.manufacturerData?.containsKey(PayloadParser.SHELLY_COMPANY_ID) == true
        val hasName =
            name.startsWith("SBBT-", ignoreCase = true) ||
                name.startsWith("ShellyBLU", ignoreCase = true) ||
                name.contains("Shelly BLU", ignoreCase = true)
        return hasBtHome || hasMfr || hasName
    }

    private fun matchesFlicProfile(
        name: String,
        payload: BlePayloadSnapshot?
    ): Boolean {
        val hasUuid =
            payload?.serviceUuids?.any {
                it.startsWith("00420000-", ignoreCase = true) ||
                    it.equals(PayloadParser.FLIC_2_SERVICE_UUID, ignoreCase = true)
            } == true
        val hasMfr = payload?.manufacturerData?.containsKey(PayloadParser.FLIC_COMPANY_ID) == true
        return hasUuid || hasMfr || name.startsWith("Flic", ignoreCase = true)
    }

    private fun resolveEffectiveProfile(
        selected: DeviceProfile,
        btHome: BTHomeDecoded?,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): DeviceProfile =
        when {
            selected != DeviceProfile.GENERIC -> selected
            btHome != null -> DeviceProfile.SHELLY_BLU_BUTTON_1
            else -> detectDeviceProfile(deviceName, payload) ?: DeviceProfile.GENERIC
        }

    private fun classifyShellyBlu(
        btHome: BTHomeDecoded?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        if (btHome != null) return buildBtHomeEventInfo(btHome)
        val isDiscoverable = payload.advertiseFlags >= 0 && (payload.advertiseFlags and 0x02) != 0
        val label =
            if (isDiscoverable && payload.serviceUuids.isNotEmpty()) {
                "Pairing / Connectable Broadcast"
            } else {
                "Shelly BLE Broadcast (No BTHome Data)"
            }
        return DetectedEventInfo(
            eventLabel = label,
            detail = "${payload.rawByteCount} B raw advertisement (no 0xFCD2 BTHome payload)",
            protocolFields =
                listOf(
                    "Detected Event" to label,
                    "Note" to "No BTHome v2 (0xFCD2) service data in this packet."
                ),
            effectiveProfile = DeviceProfile.SHELLY_BLU_BUTTON_1
        )
    }

    private fun buildBtHomeEventInfo(btHome: BTHomeDecoded): DetectedEventInfo {
        val broadcastType =
            if (btHome.triggerBased) {
                "Trigger-based (Button Press)"
            } else {
                "Periodic / Beacon"
            }
        val fields =
            buildList {
                add("Detected Event" to btHome.primaryEventLabel())
                add("Protocol" to "BTHome v2 (0xFCD2)")
                add("Broadcast Type" to broadcastType)
                addAll(btHome.fields)
            }
        return DetectedEventInfo(
            eventLabel = btHome.primaryEventLabel(),
            detail = btHome.detailSummary(),
            protocolFields = fields,
            effectiveProfile = DeviceProfile.SHELLY_BLU_BUTTON_1
        )
    }

    private fun classifyFlic(
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        val hasFlic2Uuid =
            payload.serviceUuids.any {
                it.startsWith(
                    "00420000-",
                    ignoreCase = true
                )
            }
        val isDiscoverable = payload.advertiseFlags >= 0 && (payload.advertiseFlags and 0x02) != 0
        val label = flicBroadcastLabel(hasFlic2Uuid, isDiscoverable)
        val fields = buildFlicFields(label, hasFlic2Uuid, isDiscoverable, deviceName, payload)
        return DetectedEventInfo(
            eventLabel = label,
            detail = FLIC_NOTE,
            protocolFields = fields,
            effectiveProfile = DeviceProfile.FLIC_BUTTON
        )
    }

    private fun flicBroadcastLabel(
        hasFlic2Uuid: Boolean,
        isDiscoverable: Boolean
    ): String =
        when {
            hasFlic2Uuid && isDiscoverable -> "Public / Pairing Mode Broadcast"
            hasFlic2Uuid -> "Button Wake Advertisement (Flic 2)"
            isDiscoverable -> "Connectable Wake Advertisement"
            else -> "Button Wake Advertisement"
        }

    private fun buildFlicFields(
        label: String,
        hasFlic2Uuid: Boolean,
        isDiscoverable: Boolean,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): List<Pair<String, String>> =
        buildList {
            val proto =
                if (hasFlic2Uuid) {
                    "Flic 2 BLE (Service 00420000-...)"
                } else {
                    "Flic BLE Advertisement"
                }
            add("Detected Event" to label)
            add("Protocol" to proto)
            if (payload.advertiseFlags >= 0) {
                val mode =
                    if (isDiscoverable) {
                        "General Discoverable (Public / Pairing)"
                    } else {
                        "Private / Reconnect"
                    }
                add("Advertising Mode" to mode)
            }
            val name = payload.advertisedName ?: deviceName
            if (!name.isNullOrBlank()) add("Advertised Name" to name)
            add("Event Decoding Note" to FLIC_DETAIL_NOTE)
        }

    private fun classifyGeneric(
        btHome: BTHomeDecoded?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        if (btHome != null) return classifyShellyBlu(btHome, payload)
        val label =
            when {
                payload.serviceData.isNotEmpty() -> "Service Data Broadcast"
                payload.manufacturerData.isNotEmpty() -> "Manufacturer Broadcast"
                payload.serviceUuids.isNotEmpty() -> "Service Advertisement"
                else -> "BLE Advertisement"
            }
        return DetectedEventInfo(
            eventLabel = label,
            detail = genericDetail(payload),
            protocolFields = emptyList(),
            effectiveProfile = DeviceProfile.GENERIC
        )
    }

    private fun genericDetail(payload: BlePayloadSnapshot): String =
        when {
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
}
