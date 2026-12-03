package com.antigravity.blemonitor.data

import android.content.Context
import com.antigravity.blemonitor.util.PayloadParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Thread-safe singleton storage shared between the UI ViewModel and background
 * BroadcastReceivers (BleBackgroundScanReceiver, BootAndBluetoothReceiver).
 */
class MonitorStorage private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val watchedFile = File(appContext.filesDir, "watched_devices_v1.json")
    private val eventsFile = File(appContext.filesDir, "recorded_events_v1.json")
    private val lock = Any()

    private val _watchedDevices = MutableStateFlow<List<WatchedDevice>>(emptyList())
    val watchedDevices: StateFlow<List<WatchedDevice>> = _watchedDevices.asStateFlow()

    private val _events = MutableStateFlow<List<BleRecordedEvent>>(emptyList())
    val events: StateFlow<List<BleRecordedEvent>> = _events.asStateFlow()

    init {
        synchronized(lock) {
            _watchedDevices.value = loadWatchedDevicesLocked()
            _events.value = loadEventsLocked()
        }
    }

    fun getWatchedDevices(): List<WatchedDevice> = synchronized(lock) {
        _watchedDevices.value
    }

    fun getEvents(): List<BleRecordedEvent> = synchronized(lock) {
        _events.value
    }

    fun getEventById(id: String): BleRecordedEvent? = synchronized(lock) {
        _events.value.firstOrNull { it.id == id }
    }

    fun getWatchedById(id: String): WatchedDevice? = synchronized(lock) {
        _watchedDevices.value.firstOrNull { it.id == id }
    }

    fun getWatchedByAddress(address: String): WatchedDevice? = synchronized(lock) {
        _watchedDevices.value.firstOrNull { it.address.equals(address, ignoreCase = true) }
    }

    fun saveWatchedDevice(device: WatchedDevice) {
        synchronized(lock) {
            val current = _watchedDevices.value.toMutableList()
            val idx = current.indexOfFirst { it.id == device.id }
            if (idx >= 0) {
                current[idx] = device
            } else {
                current.add(0, device)
            }
            _watchedDevices.value = current
            writeWatchedDevicesLocked(current)
        }
    }

    fun deleteWatchedDevice(id: String) {
        synchronized(lock) {
            val updated = _watchedDevices.value.filterNot { it.id == id }
            _watchedDevices.value = updated
            writeWatchedDevicesLocked(updated)
        }
    }

    /**
     * Records a matched BLE broadcast event. When [rule.deduplicateBursts] is enabled,
     * identical raw payloads received from the same watched device within [BURST_DEDUP_WINDOW_MS]
     * increment [duplicateCount] on the existing event instead of creating duplicate rows.
     */
    fun recordMatchedEvent(
        rule: WatchedDevice,
        deviceName: String?,
        deviceAddress: String,
        rssi: Int,
        payload: BlePayloadSnapshot,
        timestampEpochMs: Long,
        source: String
    ): RecordEventResult {
        synchronized(lock) {
            val current = _events.value.toMutableList()
            val resolvedName = deviceName?.takeIf { it.isNotBlank() }
                ?: payload.advertisedName?.takeIf { it.isNotBlank() }
                ?: rule.displayName
            val classified = PayloadParser.classifyEvent(
                selectedProfile = rule.deviceProfile,
                deviceName = resolvedName,
                payload = payload
            )

            if (rule.deduplicateBursts) {
                val recentIdx = current.indexOfFirst { existing ->
                    existing.watchedDeviceId == rule.id &&
                        existing.deviceAddress.equals(deviceAddress, ignoreCase = true) &&
                        existing.payload.rawHex == payload.rawHex &&
                        (timestampEpochMs - existing.timestampEpochMs) in 0L..BURST_DEDUP_WINDOW_MS
                }
                if (recentIdx >= 0) {
                    val existing = current[recentIdx]
                    val merged = existing.copy(
                        rssi = rssi,
                        duplicateCount = existing.duplicateCount + 1
                    )
                    current[recentIdx] = merged
                    _events.value = current
                    // Skip rewriting recorded_events_v1.json on burst duplicates to save CPU and flash I/O;
                    // the event itself was already persisted when first received.
                    return RecordEventResult(merged, isNewEvent = false)
                }
            }

            val event = BleRecordedEvent(
                id = UUID.randomUUID().toString(),
                watchedDeviceId = rule.id,
                deviceName = resolvedName,
                deviceAddress = deviceAddress,
                deviceProfile = classified.effectiveProfile,
                timestampEpochMs = timestampEpochMs,
                rssi = rssi,
                payload = payload,
                detectedEvent = classified.eventLabel,
                detectedEventDetail = classified.detail,
                duplicateCount = 1,
                source = source
            )
            current.add(0, event)
            if (current.size > MAX_EVENTS) {
                current.subList(MAX_EVENTS, current.size).clear()
            }
            _events.value = current
            writeEventsLocked(current)
            return RecordEventResult(event, isNewEvent = true)
        }
    }

    /**
     * Records an authenticated click event delivered directly from a paired Flic 2 button
     * over its encrypted GATT connection.
     */
    fun recordFlic2Event(
        rule: WatchedDevice,
        buttonName: String?,
        bdAddr: String,
        eventLabel: String,
        timestampEpochMs: Long,
        batteryPercent: Int?,
        batteryVoltage: Float?,
        serialNumber: String?,
        firmwareVersion: Int?,
        pressCount: Int?,
        wasQueued: Boolean
    ): BleRecordedEvent {
        synchronized(lock) {
            val current = _events.value.toMutableList()
            val resolvedName = rule.displayName.ifBlank { buttonName?.ifBlank { null } ?: bdAddr }
            val detailParts = mutableListOf<String>()
            if (batteryPercent != null) detailParts.add("${batteryPercent}% bat")
            if (pressCount != null && pressCount > 0) detailParts.add("Press #$pressCount")
            if (!serialNumber.isNullOrBlank()) detailParts.add("SN $serialNumber")
            if (wasQueued) detailParts.add("Queued offline on button")
            val detail = detailParts.takeIf { it.isNotEmpty() }?.joinToString(" • ")

            val meta = LinkedHashMap<String, String>()
            meta["Event"] = eventLabel
            meta["Transport"] = "Flic 2 Encrypted GATT"
            if (!serialNumber.isNullOrBlank()) meta["Serial Number"] = serialNumber
            if (firmwareVersion != null && firmwareVersion > 0) meta["Firmware"] = "v$firmwareVersion"
            if (batteryPercent != null) {
                val voltStr = batteryVoltage?.let { String.format(java.util.Locale.US, " (%.2f V)", it) } ?: ""
                meta["Battery"] = "$batteryPercent%$voltStr"
            }
            if (pressCount != null && pressCount > 0) meta["Press Count"] = "#$pressCount"
            meta["Queued On Button"] = if (wasQueued) "Yes (timestamp preserved)" else "No (live)"

            val payload = BlePayloadSnapshot(
                rawHex = "",
                rawByteCount = 0,
                advertisedName = buttonName?.takeIf { it.isNotBlank() },
                advertiseFlags = -1,
                txPowerLevel = Int.MIN_VALUE,
                serviceUuids = listOf(PayloadParser.FLIC_2_SERVICE_UUID),
                serviceData = meta,
                manufacturerData = emptyMap()
            )

            val event = BleRecordedEvent(
                id = UUID.randomUUID().toString(),
                watchedDeviceId = rule.id,
                deviceName = resolvedName,
                deviceAddress = bdAddr,
                deviceProfile = DeviceProfile.FLIC_BUTTON,
                timestampEpochMs = timestampEpochMs,
                rssi = 0,
                payload = payload,
                detectedEvent = eventLabel,
                detectedEventDetail = detail,
                duplicateCount = 1,
                source = if (wasQueued) "Flic 2 GATT (Queued)" else "Flic 2 GATT"
            )
            current.add(0, event)
            if (current.size > MAX_EVENTS) {
                current.subList(MAX_EVENTS, current.size).clear()
            }
            _events.value = current
            writeEventsLocked(current)
            return event
        }
    }

    fun clearEvents() {
        synchronized(lock) {
            _events.value = emptyList()
            runCatching { eventsFile.delete() }
        }
    }

    fun attachActionSummary(eventId: String, summary: String): BleRecordedEvent? {
        synchronized(lock) {
            val current = _events.value.toMutableList()
            val idx = current.indexOfFirst { it.id == eventId }
            if (idx < 0) return null
            val updated = current[idx].copy(actionSummary = summary)
            current[idx] = updated
            _events.value = current
            writeEventsLocked(current)
            return updated
        }
    }

    private fun loadWatchedDevicesLocked(): List<WatchedDevice> {
        if (!watchedFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(watchedFile.readText(Charsets.UTF_8))
            val list = ArrayList<WatchedDevice>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id.isBlank()) continue
                val address = o.optString("address", "")
                val name = if (o.isNull("name")) null else o.optString("name", "").ifBlank { null }
                val storedProfile = if (o.isNull("deviceProfile")) null else o.optString("deviceProfile", "").ifBlank { null }
                val profile = if (storedProfile != null) {
                    DeviceProfile.fromStorageKey(storedProfile)
                } else {
                    PayloadParser.detectDeviceProfile(name, null) ?: DeviceProfile.GENERIC
                }
                val isFlic2Paired = o.optBoolean("isFlic2Paired", false)
                val eventActions = LinkedHashMap<String, ButtonActionConfig>()
                val actionsObj = o.optJSONObject("eventActions")
                if (actionsObj != null) {
                    val keys = actionsObj.keys()
                    while (keys.hasNext()) {
                        val eventKey = keys.next()
                        val cfgObj = actionsObj.optJSONObject(eventKey) ?: continue
                        val actionType = ButtonActionType.fromStorageKey(cfgObj.optString("actionType", "none"))
                        if (actionType == ButtonActionType.NONE) continue
                        val cfgTags = mutableListOf<String>()
                        val cfgTagsArr = cfgObj.optJSONArray("togglTags")
                        if (cfgTagsArr != null) {
                            for (t in 0 until cfgTagsArr.length()) {
                                val v = cfgTagsArr.optString(t, "")
                                if (v.isNotBlank()) cfgTags.add(v)
                            }
                        }
                        eventActions[eventKey] = ButtonActionConfig(
                            actionType = actionType,
                            togglDescription = cfgObj.optString("togglDescription", ""),
                            togglProjectId = if (cfgObj.isNull("togglProjectId")) null else cfgObj.optLong("togglProjectId", -1L).takeIf { it > 0L },
                            togglProjectName = if (cfgObj.isNull("togglProjectName")) null else cfgObj.optString("togglProjectName", "").ifBlank { null },
                            togglTags = cfgTags,
                            togglBillable = cfgObj.optBoolean("togglBillable", false)
                        )
                    }
                } else if (o.optBoolean("togglEnabled", false)) {
                    // Seamless migration from v1.4/v1.5 single-device Toggl settings
                    val legacyTags = mutableListOf<String>()
                    val tagsArr = o.optJSONArray("togglTags")
                    if (tagsArr != null) {
                        for (t in 0 until tagsArr.length()) {
                            val v = tagsArr.optString(t, "")
                            if (v.isNotBlank()) legacyTags.add(v)
                        }
                    }
                    val startKey = if (isFlic2Paired || profile == DeviceProfile.FLIC_BUTTON) "Single Click" else "Single Press"
                    val stopKey = if (isFlic2Paired || profile == DeviceProfile.FLIC_BUTTON) "Hold" else "Long Press"
                    eventActions[startKey] = ButtonActionConfig(
                        actionType = ButtonActionType.TOGGL_START,
                        togglDescription = o.optString("togglDescription", ""),
                        togglProjectId = if (o.isNull("togglProjectId")) null else o.optLong("togglProjectId", -1L).takeIf { it > 0L },
                        togglProjectName = if (o.isNull("togglProjectName")) null else o.optString("togglProjectName", "").ifBlank { null },
                        togglTags = legacyTags,
                        togglBillable = o.optBoolean("togglBillable", false)
                    )
                    eventActions[stopKey] = ButtonActionConfig(actionType = ButtonActionType.TOGGL_STOP)
                }

                list.add(
                    WatchedDevice(
                        id = id,
                        label = o.optString("label", ""),
                        address = address,
                        name = name,
                        deviceProfile = profile,
                        isFlic2Paired = isFlic2Paired,
                        matchAddress = o.optBoolean("matchAddress", true),
                        matchName = o.optBoolean("matchName", false),
                        matchServiceDataUuid = o.optBoolean("matchServiceDataUuid", false),
                        serviceDataUuid = if (o.isNull("serviceDataUuid")) null else o.optString("serviceDataUuid", "").ifBlank { null },
                        matchManufacturerId = o.optBoolean("matchManufacturerId", false),
                        manufacturerId = if (o.isNull("manufacturerId")) null else o.optInt("manufacturerId"),
                        useLowPowerScan = o.optBoolean("useLowPowerScan", true),
                        deduplicateBursts = o.optBoolean("deduplicateBursts", true),
                        notifyOnEvent = o.optBoolean("notifyOnEvent", false),
                        notifyIgnoreBeacons = o.optBoolean("notifyIgnoreBeacons", true),
                        eventActions = eventActions,
                        enabled = o.optBoolean("enabled", true),
                        createdAtEpochMs = o.optLong("createdAtEpochMs", System.currentTimeMillis())
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeWatchedDevicesLocked(list: List<WatchedDevice>) {
        try {
            val arr = JSONArray()
            for (d in list) {
                val o = JSONObject()
                o.put("id", d.id)
                o.put("label", d.label)
                o.put("address", d.address)
                o.put("name", d.name ?: JSONObject.NULL)
                o.put("deviceProfile", d.deviceProfile.storageKey)
                o.put("isFlic2Paired", d.isFlic2Paired)
                o.put("matchAddress", d.matchAddress)
                o.put("matchName", d.matchName)
                o.put("matchServiceDataUuid", d.matchServiceDataUuid)
                o.put("serviceDataUuid", d.serviceDataUuid ?: JSONObject.NULL)
                o.put("matchManufacturerId", d.matchManufacturerId)
                o.put("manufacturerId", d.manufacturerId ?: JSONObject.NULL)
                o.put("useLowPowerScan", d.useLowPowerScan)
                o.put("deduplicateBursts", d.deduplicateBursts)
                o.put("notifyOnEvent", d.notifyOnEvent)
                o.put("notifyIgnoreBeacons", d.notifyIgnoreBeacons)

                val actionsObj = JSONObject()
                d.eventActions.forEach { (eventKey, cfg) ->
                    if (cfg.actionType != ButtonActionType.NONE) {
                        val c = JSONObject()
                        c.put("actionType", cfg.actionType.storageKey)
                        c.put("togglDescription", cfg.togglDescription)
                        c.put("togglProjectId", cfg.togglProjectId ?: JSONObject.NULL)
                        c.put("togglProjectName", cfg.togglProjectName ?: JSONObject.NULL)
                        c.put("togglTags", JSONArray(cfg.togglTags))
                        c.put("togglBillable", cfg.togglBillable)
                        actionsObj.put(eventKey, c)
                    }
                }
                o.put("eventActions", actionsObj)

                o.put("enabled", d.enabled)
                o.put("createdAtEpochMs", d.createdAtEpochMs)
                arr.put(o)
            }
            atomicWrite(watchedFile, arr.toString())
        } catch (_: Exception) {
            // Ignore transient I/O errors
        }
    }

    private fun loadEventsLocked(): List<BleRecordedEvent> {
        if (!eventsFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(eventsFile.readText(Charsets.UTF_8))
            val list = ArrayList<BleRecordedEvent>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id.isBlank()) continue
                val payloadObj = o.optJSONObject("payload") ?: continue
                val payload = jsonToPayload(payloadObj)
                val deviceName = o.optString("deviceName", "Unknown Device")
                val storedProfile = if (o.isNull("deviceProfile")) null else o.optString("deviceProfile", "").ifBlank { null }
                val profile = if (storedProfile != null) {
                    DeviceProfile.fromStorageKey(storedProfile)
                } else {
                    PayloadParser.detectDeviceProfile(deviceName, payload) ?: DeviceProfile.GENERIC
                }
                val storedEvent = if (o.isNull("detectedEvent")) null else o.optString("detectedEvent", "").ifBlank { null }
                val storedDetail = if (o.isNull("detectedEventDetail")) null else o.optString("detectedEventDetail", "").ifBlank { null }
                val storedAction = if (o.isNull("actionSummary")) null else o.optString("actionSummary", "").ifBlank { null }
                val fallbackClassified = if (storedEvent == null) {
                    PayloadParser.classifyEvent(profile, deviceName, payload)
                } else {
                    null
                }
                list.add(
                    BleRecordedEvent(
                        id = id,
                        watchedDeviceId = o.optString("watchedDeviceId", ""),
                        deviceName = deviceName,
                        deviceAddress = o.optString("deviceAddress", ""),
                        deviceProfile = fallbackClassified?.effectiveProfile ?: profile,
                        timestampEpochMs = o.optLong("timestampEpochMs", 0L),
                        rssi = o.optInt("rssi", 0),
                        payload = payload,
                        detectedEvent = storedEvent ?: fallbackClassified?.eventLabel ?: "BLE Broadcast",
                        detectedEventDetail = storedDetail ?: fallbackClassified?.detail,
                        actionSummary = storedAction,
                        duplicateCount = o.optInt("duplicateCount", 1).coerceAtLeast(1),
                        source = o.optString("source", "Background")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeEventsLocked(list: List<BleRecordedEvent>) {
        try {
            val arr = JSONArray()
            for (e in list) {
                val o = JSONObject()
                o.put("id", e.id)
                o.put("watchedDeviceId", e.watchedDeviceId)
                o.put("deviceName", e.deviceName)
                o.put("deviceAddress", e.deviceAddress)
                o.put("deviceProfile", e.deviceProfile.storageKey)
                o.put("timestampEpochMs", e.timestampEpochMs)
                o.put("rssi", e.rssi)
                o.put("payload", payloadToJson(e.payload))
                o.put("detectedEvent", e.detectedEvent)
                o.put("detectedEventDetail", e.detectedEventDetail ?: JSONObject.NULL)
                o.put("actionSummary", e.actionSummary ?: JSONObject.NULL)
                o.put("duplicateCount", e.duplicateCount)
                o.put("source", e.source)
                arr.put(o)
            }
            atomicWrite(eventsFile, arr.toString())
        } catch (_: Exception) {
            // Ignore transient I/O errors
        }
    }

    private fun payloadToJson(p: BlePayloadSnapshot): JSONObject {
        val o = JSONObject()
        o.put("rawHex", p.rawHex)
        o.put("rawByteCount", p.rawByteCount)
        o.put("advertisedName", p.advertisedName ?: JSONObject.NULL)
        o.put("advertiseFlags", p.advertiseFlags)
        o.put("txPowerLevel", p.txPowerLevel)
        o.put("serviceUuids", JSONArray(p.serviceUuids))

        val sd = JSONObject()
        p.serviceData.forEach { (k, v) -> sd.put(k, v) }
        o.put("serviceData", sd)

        val md = JSONObject()
        p.manufacturerData.forEach { (k, v) -> md.put(k.toString(), v) }
        o.put("manufacturerData", md)
        return o
    }

    private fun jsonToPayload(o: JSONObject): BlePayloadSnapshot {
        val uuids = mutableListOf<String>()
        val uuidsArr = o.optJSONArray("serviceUuids")
        if (uuidsArr != null) {
            for (i in 0 until uuidsArr.length()) {
                val s = uuidsArr.optString(i, "")
                if (s.isNotBlank()) uuids.add(s)
            }
        }

        val sd = LinkedHashMap<String, String>()
        val sdObj = o.optJSONObject("serviceData")
        if (sdObj != null) {
            val keys = sdObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                sd[k] = sdObj.optString(k, "")
            }
        }

        val md = LinkedHashMap<Int, String>()
        val mdObj = o.optJSONObject("manufacturerData")
        if (mdObj != null) {
            val keys = mdObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = k.toIntOrNull() ?: continue
                md[id] = mdObj.optString(k, "")
            }
        }

        return BlePayloadSnapshot(
            rawHex = o.optString("rawHex", ""),
            rawByteCount = o.optInt("rawByteCount", 0),
            advertisedName = if (o.isNull("advertisedName")) null else o.optString("advertisedName", "").ifBlank { null },
            advertiseFlags = o.optInt("advertiseFlags", -1),
            txPowerLevel = o.optInt("txPowerLevel", Int.MIN_VALUE),
            serviceUuids = uuids,
            serviceData = sd,
            manufacturerData = md
        )
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        private const val BURST_DEDUP_WINDOW_MS = 5_000L
        private const val MAX_EVENTS = 2_000

        @Volatile
        private var instance: MonitorStorage? = null

        fun getInstance(context: Context): MonitorStorage {
            return instance ?: synchronized(this) {
                instance ?: MonitorStorage(context).also { instance = it }
            }
        }
    }
}
