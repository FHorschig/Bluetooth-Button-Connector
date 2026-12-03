package com.antigravity.blemonitor.data

import com.antigravity.blemonitor.util.AppLogger
import com.antigravity.blemonitor.util.PayloadParser
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Pure JSON codec for [WatchedDevice] persistence, delegating per-press action
 * serialization and legacy v1.4/v1.5 migration to [ButtonActionCodec].
 */
object WatchedDeviceCodec {
    private const val TAG = "WatchedDeviceCodec"

    fun decodeList(
        jsonText: String,
        defaultClock: () -> Long = System::currentTimeMillis
    ): List<WatchedDevice> {
        return try {
            val arr = JSONArray(jsonText)
            val list = ArrayList<WatchedDevice>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseDevice(obj, defaultClock)?.let(list::add)
            }
            list
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to parse watched devices JSON", error)
            emptyList()
        }
    }

    fun encodeList(list: List<WatchedDevice>): String {
        val arr = JSONArray()
        for (device in list) arr.put(encodeDevice(device))
        return arr.toString()
    }

    private fun parseDevice(
        o: JSONObject,
        defaultClock: () -> Long
    ): WatchedDevice? {
        val id = o.optString("id", "")
        if (id.isBlank()) return null
        val name = ButtonActionCodec.optNullableString(o, "name")
        val profile = resolveProfile(o, name)
        val isFlic = o.optBoolean("isFlic2Paired", false)
        val base =
            WatchedDevice(
                id = id,
                label = o.optString("label", ""),
                address = o.optString("address", ""),
                name = name,
                deviceProfile = profile,
                isFlic2Paired = isFlic,
                eventActions = ButtonActionCodec.parseEventActions(o, isFlic, profile),
                enabled = o.optBoolean("enabled", true),
                createdAtEpochMs = o.optLong("createdAtEpochMs", defaultClock())
            )
        return applyScanAndFilterOptions(base, o)
    }

    private fun applyScanAndFilterOptions(
        base: WatchedDevice,
        o: JSONObject
    ): WatchedDevice {
        val mfrId = if (o.isNull("manufacturerId")) null else o.optInt("manufacturerId")
        return base.copy(
            matchAddress = o.optBoolean("matchAddress", true),
            matchName = o.optBoolean("matchName", false),
            matchServiceDataUuid = o.optBoolean("matchServiceDataUuid", false),
            serviceDataUuid = ButtonActionCodec.optNullableString(o, "serviceDataUuid"),
            matchManufacturerId = o.optBoolean("matchManufacturerId", false),
            manufacturerId = mfrId,
            useLowPowerScan = o.optBoolean("useLowPowerScan", true),
            deduplicateBursts = o.optBoolean("deduplicateBursts", true),
            notifyOnEvent = o.optBoolean("notifyOnEvent", false),
            notifyIgnoreBeacons = o.optBoolean("notifyIgnoreBeacons", true)
        )
    }

    private fun resolveProfile(
        o: JSONObject,
        name: String?
    ): DeviceProfile {
        val storedProfile = ButtonActionCodec.optNullableString(o, "deviceProfile")
        return if (storedProfile != null) {
            DeviceProfile.fromStorageKey(storedProfile)
        } else {
            PayloadParser.detectDeviceProfile(name, null) ?: DeviceProfile.GENERIC
        }
    }

    private fun encodeDevice(d: WatchedDevice): JSONObject =
        JSONObject().apply {
            put("id", d.id)
            put("label", d.label)
            put("address", d.address)
            put("name", d.name ?: JSONObject.NULL)
            put("deviceProfile", d.deviceProfile.storageKey)
            put("isFlic2Paired", d.isFlic2Paired)
            put("matchAddress", d.matchAddress)
            put("matchName", d.matchName)
            put("matchServiceDataUuid", d.matchServiceDataUuid)
            put("serviceDataUuid", d.serviceDataUuid ?: JSONObject.NULL)
            put("matchManufacturerId", d.matchManufacturerId)
            put("manufacturerId", d.manufacturerId ?: JSONObject.NULL)
            put("useLowPowerScan", d.useLowPowerScan)
            put("deduplicateBursts", d.deduplicateBursts)
            put("notifyOnEvent", d.notifyOnEvent)
            put("notifyIgnoreBeacons", d.notifyIgnoreBeacons)
            put("eventActions", ButtonActionCodec.encodeActionsMap(d.eventActions))
            put("enabled", d.enabled)
            put("createdAtEpochMs", d.createdAtEpochMs)
        }
}
