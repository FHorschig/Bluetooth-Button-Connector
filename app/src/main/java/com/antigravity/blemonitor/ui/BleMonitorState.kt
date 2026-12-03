package com.antigravity.blemonitor.ui

import com.antigravity.blemonitor.ble.BackgroundScanStatus
import com.antigravity.blemonitor.data.BleDeviceRecord
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglSyncState
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.flic.Flic2ScanUiState

enum class DeviceSortOption(val label: String) {
    LAST_SEEN("Last Seen"),
    MOST_REQUESTS("Most Requests"),
    STRONGEST_SIGNAL("Signal"),
    NAME("Name")
}

sealed class AppScreen {
    data object Events : AppScreen()

    data class EventDetail(val eventId: String) : AppScreen()

    data object Scanner : AppScreen()

    data class ConfigureWatch(
        val existingWatchId: String? = null,
        val initialAddress: String,
        val initialName: String?,
        val initialPayload: BlePayloadSnapshot? = null
    ) : AppScreen()

    data object WatchedDevices : AppScreen()

    data object TogglSettings : AppScreen()
}

data class BleMonitorUiState(
    val events: List<BleRecordedEvent> = emptyList(),
    val watchedDevices: List<WatchedDevice> = emptyList(),
    val backgroundScanStatus: BackgroundScanStatus =
        BackgroundScanStatus(
            isActive = false,
            lowPowerRuleCount = 0,
            balancedRuleCount = 0,
            summary = "No active watched devices"
        ),
    val flic2ScanState: Flic2ScanUiState = Flic2ScanUiState(),
    val flic2Statuses: Map<String, Flic2ButtonStatus> = emptyMap(),
    val togglConfig: TogglAccountConfig = TogglAccountConfig(),
    val togglQueue: List<TogglQueuedOp> = emptyList(),
    val togglSyncState: TogglSyncState = TogglSyncState(),
    val isFetchingTogglAccount: Boolean = false,
    val togglSetupMessage: String? = null,
    val togglSetupError: String? = null,
    val scannedDevices: List<BleDeviceRecord> = emptyList(),
    val totalScanBroadcasts: Long = 0L,
    val uniqueScanDevices: Int = 0,
    val activeRecentlyCount: Int = 0,
    val isScanning: Boolean = false,
    val isBleSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = true,
    val hasScanPermission: Boolean = false,
    val hasConnectPermission: Boolean = false,
    val hasBackgroundScanPermission: Boolean = true,
    val hasNotificationPermission: Boolean = true,
    val scanErrorMessage: String? = null,
    val searchQuery: String = "",
    val sortOption: DeviceSortOption = DeviceSortOption.LAST_SEEN,
    val nowEpochMs: Long = System.currentTimeMillis()
)

data class ScanSnapshot(
    val devices: List<BleDeviceRecord>,
    val totalBroadcasts: Long,
    val uniqueDevices: Int,
    val activeRecentlyCount: Int
)

/**
 * Pure filtering, sorting, and statistics reducer for discovered BLE scan records.
 */
object ScanSnapshotReducer {
    const val ACTIVE_RECENTLY_WINDOW_MS = 10_000L

    fun buildSnapshot(
        allRecords: List<BleDeviceRecord>,
        searchQuery: String,
        sortOption: DeviceSortOption,
        nowEpochMs: Long
    ): ScanSnapshot {
        val total = allRecords.sumOf { it.broadcastCount }
        val activeNow =
            allRecords.count {
                (nowEpochMs - it.lastSeenEpochMs) <= ACTIVE_RECENTLY_WINDOW_MS
            }
        val filtered = filterRecords(allRecords, searchQuery)
        val sorted = sortRecords(filtered, sortOption)
        return ScanSnapshot(
            devices = sorted,
            totalBroadcasts = total,
            uniqueDevices = allRecords.size,
            activeRecentlyCount = activeNow
        )
    }

    private fun filterRecords(
        records: List<BleDeviceRecord>,
        searchQuery: String
    ): List<BleDeviceRecord> {
        val query = searchQuery.trim().lowercase()
        if (query.isEmpty()) return records
        return records.filter { record ->
            record.displayName.lowercase().contains(query) ||
                record.address.lowercase().contains(query)
        }
    }

    private fun sortRecords(
        records: List<BleDeviceRecord>,
        option: DeviceSortOption
    ): List<BleDeviceRecord> =
        when (option) {
            DeviceSortOption.LAST_SEEN ->
                records.sortedWith(
                    compareByDescending<BleDeviceRecord> { it.lastSeenEpochMs }
                        .thenByDescending { it.broadcastCount }
                )
            DeviceSortOption.MOST_REQUESTS ->
                records.sortedWith(
                    compareByDescending<BleDeviceRecord> { it.broadcastCount }
                        .thenByDescending { it.lastSeenEpochMs }
                )
            DeviceSortOption.STRONGEST_SIGNAL ->
                records.sortedWith(
                    compareByDescending<BleDeviceRecord> { it.lastRssi }
                        .thenByDescending { it.lastSeenEpochMs }
                )
            DeviceSortOption.NAME ->
                records.sortedWith(
                    compareBy<BleDeviceRecord> { it.name.isNullOrBlank() }
                        .thenBy { it.displayName.lowercase() }
                        .thenBy { it.address }
                )
        }
}
