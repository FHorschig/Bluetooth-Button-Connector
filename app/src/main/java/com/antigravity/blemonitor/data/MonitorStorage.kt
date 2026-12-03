package com.antigravity.blemonitor.data

import android.content.Context
import com.antigravity.blemonitor.util.AtomicFileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Thread-safe storage shared between the UI ViewModel and background BroadcastReceivers.
 * Accepts an injectable [filesDir] and [clock] so persistence is 100% unit-testable offline.
 */
class MonitorStorage internal constructor(
    filesDir: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val watchedFile = File(filesDir, "watched_devices_v1.json")
    private val eventsFile = File(filesDir, "recorded_events_v1.json")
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

    fun getWatchedDevices(): List<WatchedDevice> = synchronized(lock) { _watchedDevices.value }

    fun getEvents(): List<BleRecordedEvent> = synchronized(lock) { _events.value }

    fun getWatchedById(id: String): WatchedDevice? =
        synchronized(lock) {
            _watchedDevices.value.firstOrNull { it.id == id }
        }

    fun getWatchedByAddress(address: String): WatchedDevice? =
        synchronized(lock) {
            _watchedDevices.value.firstOrNull { it.address.equals(address, ignoreCase = true) }
        }

    fun saveWatchedDevice(device: WatchedDevice) {
        synchronized(lock) {
            val current = _watchedDevices.value.toMutableList()
            val idx = current.indexOfFirst { it.id == device.id }
            if (idx >= 0) current[idx] = device else current.add(0, device)
            _watchedDevices.value = current
            AtomicFileStore.writeUtf8(watchedFile, WatchedDeviceCodec.encodeList(current))
        }
    }

    fun deleteWatchedDevice(id: String) {
        synchronized(lock) {
            val updated = _watchedDevices.value.filterNot { it.id == id }
            _watchedDevices.value = updated
            AtomicFileStore.writeUtf8(watchedFile, WatchedDeviceCodec.encodeList(updated))
        }
    }

    fun recordMatchedEvent(input: MatchedBleEventInput): RecordEventResult {
        synchronized(lock) {
            val current = _events.value
            val dupIndex = EventRecordFactory.findBurstDuplicateIndex(current, input)
            if (dupIndex >= 0) {
                val merged =
                    current[dupIndex].copy(
                        rssi = input.rssi,
                        duplicateCount = current[dupIndex].duplicateCount + 1
                    )
                val updated = current.toMutableList().apply { set(dupIndex, merged) }
                _events.value = updated
                return RecordEventResult(merged, isNewEvent = false)
            }
            val event = EventRecordFactory.buildMatchedEvent(input)
            val updated = EventRecordFactory.prependCapped(current, event)
            _events.value = updated
            AtomicFileStore.writeUtf8(eventsFile, RecordedEventCodec.encodeList(updated))
            return RecordEventResult(event, isNewEvent = true)
        }
    }

    fun recordFlic2Event(input: Flic2EventInput): BleRecordedEvent {
        synchronized(lock) {
            val event = EventRecordFactory.buildFlic2Event(input)
            val updated = EventRecordFactory.prependCapped(_events.value, event)
            _events.value = updated
            AtomicFileStore.writeUtf8(eventsFile, RecordedEventCodec.encodeList(updated))
            return event
        }
    }

    fun clearEvents() {
        synchronized(lock) {
            _events.value = emptyList()
            AtomicFileStore.deleteQuietly(eventsFile)
        }
    }

    fun attachActionSummary(
        eventId: String,
        summary: String
    ): BleRecordedEvent? {
        synchronized(lock) {
            val current = _events.value
            val idx = current.indexOfFirst { it.id == eventId }
            if (idx < 0) return null
            val updatedEvent = current[idx].copy(actionSummary = summary)
            val updatedList = current.toMutableList().apply { set(idx, updatedEvent) }
            _events.value = updatedList
            AtomicFileStore.writeUtf8(eventsFile, RecordedEventCodec.encodeList(updatedList))
            return updatedEvent
        }
    }

    private fun loadWatchedDevicesLocked(): List<WatchedDevice> {
        val text = AtomicFileStore.readUtf8OrNull(watchedFile) ?: return emptyList()
        return WatchedDeviceCodec.decodeList(text, clock)
    }

    private fun loadEventsLocked(): List<BleRecordedEvent> {
        val text = AtomicFileStore.readUtf8OrNull(eventsFile) ?: return emptyList()
        return RecordedEventCodec.decodeList(text)
    }

    companion object {
        @Volatile
        private var instance: MonitorStorage? = null

        fun getInstance(context: Context): MonitorStorage {
            return instance ?: synchronized(this) {
                instance ?: MonitorStorage(context.applicationContext.filesDir)
                    .also { instance = it }
            }
        }
    }
}
