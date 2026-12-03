package com.antigravity.blemonitor.data

import com.antigravity.blemonitor.util.AppLogger
import com.antigravity.blemonitor.util.PayloadParser
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Pure JSON codec for [BleRecordedEvent] and [BlePayloadSnapshot] persistence.
 */
object RecordedEventCodec {
    private const val TAG = "RecordedEventCodec"

    fun decodeList(jsonText: String): List<BleRecordedEvent> {
        return try {
            val arr = JSONArray(jsonText)
            val list = ArrayList<BleRecordedEvent>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseEvent(obj)?.let(list::add)
            }
            list
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to parse recorded events JSON", error)
            emptyList()
        }
    }

    fun encodeList(list: List<BleRecordedEvent>): String {
        val arr = JSONArray()
        for (event in list) arr.put(encodeEvent(event))
        return arr.toString()
    }

    private fun parseEvent(o: JSONObject): BleRecordedEvent? {
        val id = o.optString("id", "")
        val payloadObj = o.optJSONObject("payload")
        if (id.isBlank() || payloadObj == null) return null

        val payload = jsonToPayload(payloadObj)
        val deviceName = o.optString("deviceName", "Unknown Device")
        val profile = resolveProfile(o, deviceName, payload)
        val info = resolveStoredEventInfo(o, profile, deviceName, payload)
        return BleRecordedEvent(
            id = id,
            watchedDeviceId = o.optString("watchedDeviceId", ""),
            deviceName = deviceName,
            deviceAddress = o.optString("deviceAddress", ""),
            deviceProfile = info.effectiveProfile,
            timestampEpochMs = o.optLong("timestampEpochMs", 0L),
            rssi = o.optInt("rssi", 0),
            payload = payload,
            detectedEvent = info.eventLabel,
            detectedEventDetail = info.detail,
            actionSummary = optNullableString(o, "actionSummary"),
            duplicateCount = o.optInt("duplicateCount", 1).coerceAtLeast(1),
            source = o.optString("source", "Background")
        )
    }

    private fun resolveStoredEventInfo(
        o: JSONObject,
        profile: DeviceProfile,
        deviceName: String,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo {
        val storedEvent = optNullableString(o, "detectedEvent")
        val storedDetail = optNullableString(o, "detectedEventDetail")
        if (storedEvent != null) {
            return DetectedEventInfo(storedEvent, storedDetail, effectiveProfile = profile)
        }
        val classified = PayloadParser.classifyEvent(profile, deviceName, payload)
        return classified.copy(detail = storedDetail ?: classified.detail)
    }

    private fun resolveProfile(
        o: JSONObject,
        deviceName: String,
        payload: BlePayloadSnapshot
    ): DeviceProfile {
        val stored = optNullableString(o, "deviceProfile")
        return if (stored != null) {
            DeviceProfile.fromStorageKey(stored)
        } else {
            PayloadParser.detectDeviceProfile(deviceName, payload) ?: DeviceProfile.GENERIC
        }
    }

    private fun encodeEvent(e: BleRecordedEvent): JSONObject =
        JSONObject().apply {
            put("id", e.id)
            put("watchedDeviceId", e.watchedDeviceId)
            put("deviceName", e.deviceName)
            put("deviceAddress", e.deviceAddress)
            put("deviceProfile", e.deviceProfile.storageKey)
            put("timestampEpochMs", e.timestampEpochMs)
            put("rssi", e.rssi)
            put("payload", payloadToJson(e.payload))
            put("detectedEvent", e.detectedEvent)
            put("detectedEventDetail", e.detectedEventDetail ?: JSONObject.NULL)
            put("actionSummary", e.actionSummary ?: JSONObject.NULL)
            put("duplicateCount", e.duplicateCount)
            put("source", e.source)
        }

    private fun payloadToJson(p: BlePayloadSnapshot): JSONObject {
        val sd = JSONObject()
        for ((k, v) in p.serviceData) sd.put(k, v)
        val md = JSONObject()
        for ((k, v) in p.manufacturerData) md.put(k.toString(), v)
        return JSONObject().apply {
            put("rawHex", p.rawHex)
            put("rawByteCount", p.rawByteCount)
            put("advertisedName", p.advertisedName ?: JSONObject.NULL)
            put("advertiseFlags", p.advertiseFlags)
            put("txPowerLevel", p.txPowerLevel)
            put("serviceUuids", JSONArray(p.serviceUuids))
            put("serviceData", sd)
            put("manufacturerData", md)
        }
    }

    private fun jsonToPayload(o: JSONObject): BlePayloadSnapshot =
        BlePayloadSnapshot(
            rawHex = o.optString("rawHex", ""),
            rawByteCount = o.optInt("rawByteCount", 0),
            advertisedName = optNullableString(o, "advertisedName"),
            advertiseFlags = o.optInt("advertiseFlags", -1),
            txPowerLevel = o.optInt("txPowerLevel", Int.MIN_VALUE),
            serviceUuids = parseStringList(o.optJSONArray("serviceUuids")),
            serviceData = parseStringMap(o.optJSONObject("serviceData")),
            manufacturerData = parseIntKeyMap(o.optJSONObject("manufacturerData"))
        )

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "")
            if (s.isNotBlank()) list.add(s)
        }
        return list
    }

    private fun parseStringMap(obj: JSONObject?): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        if (obj == null) return map
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = obj.optString(key, "")
        }
        return map
    }

    private fun parseIntKeyMap(obj: JSONObject?): Map<Int, String> {
        val map = LinkedHashMap<Int, String>()
        if (obj == null) return map
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val id = key.toIntOrNull() ?: continue
            map[id] = obj.optString(key, "")
        }
        return map
    }

    private fun optNullableString(
        o: JSONObject,
        key: String
    ): String? = if (o.isNull(key)) null else o.optString(key, "").ifBlank { null }
}
