package com.antigravity.blemonitor.data

import com.antigravity.blemonitor.util.PayloadParser
import java.util.Locale
import java.util.UUID

/**
 * Pure event-construction and burst-deduplication helpers for [MonitorStorage].
 */
object EventRecordFactory {
    const val BURST_DEDUP_WINDOW_MS = 5_000L
    const val MAX_EVENTS = 2_000

    fun findBurstDuplicateIndex(
        events: List<BleRecordedEvent>,
        input: MatchedBleEventInput
    ): Int {
        if (!input.rule.deduplicateBursts) return -1
        return events.indexOfFirst { existing ->
            existing.watchedDeviceId == input.rule.id &&
                existing.deviceAddress.equals(input.deviceAddress, ignoreCase = true) &&
                existing.payload.rawHex == input.payload.rawHex &&
                (input.timestampEpochMs - existing.timestampEpochMs) in 0L..BURST_DEDUP_WINDOW_MS
        }
    }

    fun buildMatchedEvent(
        input: MatchedBleEventInput,
        eventId: String = UUID.randomUUID().toString()
    ): BleRecordedEvent {
        val name = resolveMatchedName(input)
        val info = PayloadParser.classifyEvent(input.rule.deviceProfile, name, input.payload)
        return BleRecordedEvent(
            id = eventId,
            watchedDeviceId = input.rule.id,
            deviceName = name,
            deviceAddress = input.deviceAddress,
            deviceProfile = info.effectiveProfile,
            timestampEpochMs = input.timestampEpochMs,
            rssi = input.rssi,
            payload = input.payload,
            detectedEvent = info.eventLabel,
            detectedEventDetail = info.detail,
            duplicateCount = 1,
            source = input.source
        )
    }

    private fun resolveMatchedName(input: MatchedBleEventInput): String =
        input.deviceName?.takeIf { it.isNotBlank() }
            ?: input.payload.advertisedName?.takeIf { it.isNotBlank() }
            ?: input.rule.displayName

    fun buildFlic2Event(
        input: Flic2EventInput,
        eventId: String = UUID.randomUUID().toString()
    ): BleRecordedEvent {
        val resolvedName =
            input.rule.displayName.ifBlank {
                input.buttonName?.ifBlank { null } ?: input.bdAddr
            }
        return BleRecordedEvent(
            id = eventId,
            watchedDeviceId = input.rule.id,
            deviceName = resolvedName,
            deviceAddress = input.bdAddr,
            deviceProfile = DeviceProfile.FLIC_BUTTON,
            timestampEpochMs = input.timestampEpochMs,
            rssi = 0,
            payload = buildFlic2Payload(input),
            detectedEvent = input.eventLabel,
            detectedEventDetail = buildFlic2Detail(input),
            duplicateCount = 1,
            source = if (input.wasQueued) "Flic 2 GATT (Queued)" else "Flic 2 GATT"
        )
    }

    fun prependCapped(
        events: List<BleRecordedEvent>,
        newEvent: BleRecordedEvent
    ): List<BleRecordedEvent> {
        val updated = ArrayList<BleRecordedEvent>(minOf(events.size + 1, MAX_EVENTS))
        updated.add(newEvent)
        val remaining = (MAX_EVENTS - 1).coerceAtLeast(0)
        updated.addAll(events.take(remaining))
        return updated
    }

    private fun buildFlic2Payload(input: Flic2EventInput): BlePayloadSnapshot =
        BlePayloadSnapshot(
            rawHex = "",
            rawByteCount = 0,
            advertisedName = input.buttonName?.takeIf { it.isNotBlank() },
            advertiseFlags = -1,
            txPowerLevel = Int.MIN_VALUE,
            serviceUuids = listOf(PayloadParser.FLIC_2_SERVICE_UUID),
            serviceData = buildFlic2Metadata(input),
            manufacturerData = emptyMap()
        )

    private fun buildFlic2Detail(input: Flic2EventInput): String? {
        val parts =
            listOfNotNull(
                input.batteryPercent?.let { "$it% bat" },
                input.pressCount?.takeIf { it > 0 }?.let { "Press #$it" },
                input.serialNumber?.takeIf { it.isNotBlank() }?.let { "SN $it" },
                if (input.wasQueued) "Queued offline on button" else null
            )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }

    private fun buildFlic2Metadata(input: Flic2EventInput): Map<String, String> {
        val queuedLabel = if (input.wasQueued) "Yes (timestamp preserved)" else "No (live)"
        val entries =
            listOfNotNull(
                "Event" to input.eventLabel,
                "Transport" to "Flic 2 Encrypted GATT",
                input.serialNumber?.takeIf { it.isNotBlank() }?.let { "Serial Number" to it },
                input.firmwareVersion?.takeIf { it > 0 }?.let { "Firmware" to "v$it" },
                formatBatteryMeta(input)?.let { "Battery" to it },
                input.pressCount?.takeIf { it > 0 }?.let { "Press Count" to "#$it" },
                "Queued On Button" to queuedLabel
            )
        return entries.toMap(LinkedHashMap())
    }

    private fun formatBatteryMeta(input: Flic2EventInput): String? {
        val pct = input.batteryPercent ?: return null
        val volt = input.batteryVoltage?.let { String.format(Locale.US, " (%.2f V)", it) }.orEmpty()
        return "$pct%$volt"
    }
}
