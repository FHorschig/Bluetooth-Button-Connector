package com.antigravity.blemonitor.ui

import com.antigravity.blemonitor.ble.BleBroadcastEvent
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.data.BleDeviceRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates interactive foreground BLE scanning, scan record coalescing, search, and sorting.
 */
class ForegroundScanCoordinator(
    private val scannerManager: BleScannerManager,
    private val uiState: MutableStateFlow<BleMonitorUiState>
) {
    private val scannedMap = ConcurrentHashMap<String, BleDeviceRecord>()
    private val scanUiDirty = AtomicBoolean(false)

    fun start() {
        val started =
            scannerManager.startScanning(
                onEvent = ::recordBroadcast,
                onError = { error ->
                    uiState.update { it.copy(isScanning = false, scanErrorMessage = error) }
                }
            )
        uiState.update {
            it.copy(
                isScanning = started,
                isBluetoothEnabled = scannerManager.isBluetoothEnabled(),
                hasScanPermission = scannerManager.hasScanPermission(),
                hasConnectPermission = scannerManager.hasConnectPermission(),
                scanErrorMessage = if (started) null else it.scanErrorMessage
            )
        }
    }

    fun stop() {
        scannerManager.stopScanning()
        uiState.update { it.copy(isScanning = false) }
    }

    fun toggle() {
        if (uiState.value.isScanning) stop() else start()
    }

    fun clearResults() {
        scannedMap.clear()
        scanUiDirty.set(false)
        publishSnapshot()
    }

    fun onSearchQueryChanged(query: String) {
        uiState.update { it.copy(searchQuery = query) }
        publishSnapshot()
    }

    fun onSortOptionSelected(option: DeviceSortOption) {
        uiState.update { it.copy(sortOption = option) }
        publishSnapshot()
    }

    fun consumeDirtyFlag(): Boolean = scanUiDirty.getAndSet(false)

    fun publishSnapshot(nowEpochMs: Long = System.currentTimeMillis()) {
        val current = uiState.value
        val snapshot =
            ScanSnapshotReducer.buildSnapshot(
                allRecords = scannedMap.values.toList(),
                searchQuery = current.searchQuery,
                sortOption = current.sortOption,
                nowEpochMs = nowEpochMs
            )
        uiState.update { state ->
            state.copy(
                scannedDevices = snapshot.devices,
                totalScanBroadcasts = snapshot.totalBroadcasts,
                uniqueScanDevices = snapshot.uniqueDevices,
                activeRecentlyCount = snapshot.activeRecentlyCount,
                nowEpochMs = nowEpochMs
            )
        }
    }

    private fun recordBroadcast(event: BleBroadcastEvent) {
        scannedMap.compute(event.address) { _, existing ->
            existing?.copy(
                name = event.name ?: existing.name,
                broadcastCount = existing.broadcastCount + 1L,
                lastSeenEpochMs = maxOf(existing.lastSeenEpochMs, event.timestampEpochMs),
                lastRssi = event.rssi,
                lastPayload = event.payload
            ) ?: BleDeviceRecord(
                address = event.address,
                name = event.name,
                broadcastCount = 1L,
                lastSeenEpochMs = event.timestampEpochMs,
                firstSeenEpochMs = event.timestampEpochMs,
                lastRssi = event.rssi,
                lastPayload = event.payload
            )
        }
        scanUiDirty.set(true)
    }
}
