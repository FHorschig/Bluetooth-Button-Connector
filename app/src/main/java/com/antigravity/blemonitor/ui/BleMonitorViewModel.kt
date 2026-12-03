package com.antigravity.blemonitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.antigravity.blemonitor.ble.BackgroundScanController
import com.antigravity.blemonitor.ble.BackgroundScanStatus
import com.antigravity.blemonitor.ble.BleBroadcastEvent
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.data.BleDeviceRecord
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglSyncState
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.flic.Flic2Controller
import com.antigravity.blemonitor.flic.Flic2ScanUiState
import com.antigravity.blemonitor.toggl.TogglApiClient
import com.antigravity.blemonitor.toggl.TogglApiResult
import com.antigravity.blemonitor.toggl.TogglQueueStore
import com.antigravity.blemonitor.toggl.TogglSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
    val backgroundScanStatus: BackgroundScanStatus = BackgroundScanStatus(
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

class BleMonitorViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    val storage = MonitorStorage.getInstance(appContext)
    val togglStore = TogglQueueStore.getInstance(appContext)
    val scannerManager = BleScannerManager(appContext)

    private val scannedMap = ConcurrentHashMap<String, BleDeviceRecord>()
    private val scanUiDirty = AtomicBoolean(false)
    private var uiTickerJob: Job? = null

    private val _uiState = MutableStateFlow(
        BleMonitorUiState(
            events = storage.getEvents(),
            watchedDevices = storage.getWatchedDevices(),
            flic2ScanState = Flic2Controller.scanState.value,
            flic2Statuses = Flic2Controller.buttonStatuses.value,
            togglConfig = togglStore.getConfig(),
            togglQueue = togglStore.getQueue(),
            togglSyncState = togglStore.syncState.value,
            isBleSupported = scannerManager.isBleSupported(),
            isBluetoothEnabled = scannerManager.isBluetoothEnabled(),
            hasScanPermission = scannerManager.hasScanPermission(),
            hasConnectPermission = scannerManager.hasConnectPermission(),
            hasBackgroundScanPermission = scannerManager.hasBackgroundScanPermission(),
            hasNotificationPermission = EventNotifier.hasNotificationPermission(appContext)
        )
    )
    val uiState: StateFlow<BleMonitorUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            storage.events.collect { events ->
                _uiState.update { it.copy(events = events) }
            }
        }

        viewModelScope.launch {
            storage.watchedDevices.collect { watched ->
                _uiState.update { it.copy(watchedDevices = watched) }
            }
        }

        viewModelScope.launch {
            Flic2Controller.scanState.collect { scanState ->
                _uiState.update { it.copy(flic2ScanState = scanState) }
            }
        }

        viewModelScope.launch {
            Flic2Controller.buttonStatuses.collect { statuses ->
                _uiState.update { it.copy(flic2Statuses = statuses) }
            }
        }

        viewModelScope.launch {
            togglStore.config.collect { cfg ->
                _uiState.update { it.copy(togglConfig = cfg) }
            }
        }

        viewModelScope.launch {
            togglStore.queue.collect { queue ->
                _uiState.update { it.copy(togglQueue = queue) }
            }
        }

        viewModelScope.launch {
            togglStore.syncState.collect { syncState ->
                _uiState.update { it.copy(togglSyncState = syncState) }
            }
        }
    }

    /**
     * Runs the UI relative-time and scan-coalescing ticker ONLY while MainActivity is in the foreground.
     * Cancels completely in onStop() so the ViewModel triggers zero CPU wakeups while backgrounded.
     */
    fun setUiVisible(visible: Boolean) {
        if (!visible) {
            uiTickerJob?.cancel()
            uiTickerJob = null
            return
        }
        publishScanAndTimeSnapshot()
        if (uiTickerJob?.isActive == true) return
        uiTickerJob = viewModelScope.launch {
            var tickCounter = 0
            while (isActive) {
                val scanningNow = _uiState.value.isScanning
                if (scanningNow) {
                    delay(250L)
                    tickCounter++
                    val needsTimeTick = tickCounter >= 4
                    if (needsTimeTick) tickCounter = 0
                    if (scanUiDirty.getAndSet(false) || needsTimeTick) {
                        publishScanAndTimeSnapshot()
                    }
                } else {
                    tickCounter = 0
                    delay(1_000L)
                    publishScanAndTimeSnapshot()
                }
            }
        }
    }

    fun refreshEnvironmentState() {
        val supported = scannerManager.isBleSupported()
        val btEnabled = scannerManager.isBluetoothEnabled()
        val hasPerm = scannerManager.hasScanPermission()
        val hasConnPerm = scannerManager.hasConnectPermission()
        val hasBgPerm = scannerManager.hasBackgroundScanPermission()
        val hasNotifPerm = EventNotifier.hasNotificationPermission(appContext)

        if (!btEnabled || !hasPerm) {
            scannerManager.stopScanning()
        }

        val bgStatus = BackgroundScanController.syncScans(appContext)
        Flic2Controller.syncConnections(appContext)

        if (togglStore.getQueue().isNotEmpty() && togglStore.getConfig().isConfigured) {
            TogglSyncWorker.scheduleSync(appContext)
        }

        _uiState.update { state ->
            state.copy(
                isBleSupported = supported,
                isBluetoothEnabled = btEnabled,
                hasScanPermission = hasPerm,
                hasConnectPermission = hasConnPerm,
                hasBackgroundScanPermission = hasBgPerm,
                hasNotificationPermission = hasNotifPerm,
                isScanning = if (!btEnabled || !hasPerm) false else state.isScanning,
                scanErrorMessage = if (supported && btEnabled && hasPerm) null else state.scanErrorMessage,
                backgroundScanStatus = bgStatus
            )
        }
    }

    fun syncBackgroundScans() {
        val status = BackgroundScanController.syncScans(appContext)
        Flic2Controller.syncConnections(appContext)
        _uiState.update { it.copy(backgroundScanStatus = status) }
    }

    fun startFlic2Pairing() {
        stopForegroundScan()
        Flic2Controller.startPairingScan(appContext)
    }

    fun stopFlic2Pairing() {
        Flic2Controller.stopPairingScan()
        Flic2Controller.clearScanState()
    }

    fun clearFlic2ScanResult() {
        Flic2Controller.clearScanState()
    }

    fun startForegroundScan() {
        val started = scannerManager.startScanning(
            onEvent = ::recordScanBroadcast,
            onError = { error ->
                _uiState.update { it.copy(isScanning = false, scanErrorMessage = error) }
            }
        )
        _uiState.update {
            it.copy(
                isScanning = started,
                isBluetoothEnabled = scannerManager.isBluetoothEnabled(),
                hasScanPermission = scannerManager.hasScanPermission(),
                hasConnectPermission = scannerManager.hasConnectPermission(),
                scanErrorMessage = if (started) null else it.scanErrorMessage
            )
        }
    }

    fun stopForegroundScan() {
        scannerManager.stopScanning()
        _uiState.update { it.copy(isScanning = false) }
    }

    fun toggleForegroundScan() {
        if (_uiState.value.isScanning) {
            stopForegroundScan()
        } else {
            startForegroundScan()
        }
    }

    fun clearScanResults() {
        scannedMap.clear()
        scanUiDirty.set(false)
        publishScanAndTimeSnapshot()
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        publishScanAndTimeSnapshot()
    }

    fun onSortOptionSelected(option: DeviceSortOption) {
        _uiState.update { it.copy(sortOption = option) }
        publishScanAndTimeSnapshot()
    }

    fun saveWatchedDevice(device: WatchedDevice) {
        val normalized = device.copy(
            id = device.id.ifBlank { UUID.randomUUID().toString() },
            serviceDataUuid = device.serviceDataUuid
                ?.takeIf { it.isNotBlank() }
                ?.let { BackgroundScanController.normalizeUuid(it) ?: it.trim() }
        )
        storage.saveWatchedDevice(normalized)
        syncBackgroundScans()
    }

    fun toggleWatchedDeviceEnabled(id: String, enabled: Boolean) {
        val existing = storage.getWatchedById(id) ?: return
        storage.saveWatchedDevice(existing.copy(enabled = enabled))
        syncBackgroundScans()
    }

    fun deleteWatchedDevice(id: String) {
        val existing = storage.getWatchedById(id)
        storage.deleteWatchedDevice(id)
        if (existing?.isFlic2Paired == true) {
            Flic2Controller.forgetButton(appContext, existing.address)
        }
        syncBackgroundScans()
    }

    fun clearRecordedEvents() {
        storage.clearEvents()
    }

    // --- Toggl Account & Offline Queue Controls ---

    fun connectTogglAccount(apiToken: String) {
        val trimmed = apiToken.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(togglSetupError = "Enter your Toggl Track API token.", togglSetupMessage = null) }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isFetchingTogglAccount = true, togglSetupError = null, togglSetupMessage = null) }
            when (val res = TogglApiClient.fetchAccountAndProjects(trimmed)) {
                is TogglApiResult.Success -> {
                    togglStore.saveConfig(res.data)
                    if (togglStore.getQueue().isNotEmpty()) {
                        TogglSyncWorker.scheduleSync(appContext)
                    }
                    val who = res.data.accountName ?: res.data.accountEmail ?: "Toggl account"
                    _uiState.update {
                        it.copy(
                            isFetchingTogglAccount = false,
                            togglSetupMessage = "Connected as $who (${res.data.projects.size} projects loaded)",
                            togglSetupError = null
                        )
                    }
                }
                is TogglApiResult.RetryableError -> {
                    _uiState.update {
                        it.copy(
                            isFetchingTogglAccount = false,
                            togglSetupError = "Network error: ${res.message}"
                        )
                    }
                }
                is TogglApiResult.PermanentError -> {
                    _uiState.update {
                        it.copy(
                            isFetchingTogglAccount = false,
                            togglSetupError = res.message
                        )
                    }
                }
            }
        }
    }

    fun selectTogglWorkspace(workspaceId: Long) {
        val current = togglStore.getConfig()
        if (current.apiToken.isBlank()) return
        togglStore.saveConfig(current.copy(defaultWorkspaceId = workspaceId))
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isFetchingTogglAccount = true, togglSetupError = null) }
            when (val res = TogglApiClient.fetchProjectsForWorkspace(current.apiToken, workspaceId)) {
                is TogglApiResult.Success -> {
                    togglStore.saveConfig(
                        togglStore.getConfig().copy(
                            defaultWorkspaceId = workspaceId,
                            projects = res.data
                        )
                    )
                    _uiState.update {
                        it.copy(
                            isFetchingTogglAccount = false,
                            togglSetupMessage = "Workspace updated (${res.data.size} projects loaded)"
                        )
                    }
                }
                is TogglApiResult.RetryableError -> {
                    _uiState.update {
                        it.copy(isFetchingTogglAccount = false, togglSetupError = "Saved workspace; offline for projects: ${res.message}")
                    }
                }
                is TogglApiResult.PermanentError -> {
                    _uiState.update {
                        it.copy(isFetchingTogglAccount = false, togglSetupError = res.message)
                    }
                }
            }
        }
    }

    fun disconnectTogglAccount() {
        togglStore.clearAccount()
        _uiState.update { it.copy(togglSetupMessage = "Disconnected Toggl account.", togglSetupError = null) }
    }

    fun triggerTogglSyncNow() {
        if (togglStore.getConfig().isConfigured) {
            TogglSyncWorker.scheduleSync(appContext)
        }
    }

    fun clearTogglQueue() {
        togglStore.clearQueue()
    }

    fun testTogglStart(description: String, projectId: Long?, tags: List<String>, billable: Boolean) {
        val wid = togglStore.getConfig().defaultWorkspaceId ?: return
        togglStore.enqueueStart(
            workspaceId = wid,
            description = description.trim(),
            projectId = projectId,
            tags = tags,
            billable = billable,
            startEpochMs = System.currentTimeMillis()
        )
        TogglSyncWorker.scheduleSync(appContext)
    }

    fun testTogglStop() {
        val wid = togglStore.getConfig().defaultWorkspaceId ?: return
        togglStore.enqueueStop(
            workspaceId = wid,
            stopEpochMs = System.currentTimeMillis()
        )
        TogglSyncWorker.scheduleSync(appContext)
    }

    private fun recordScanBroadcast(event: BleBroadcastEvent) {
        scannedMap.compute(event.address) { _, existing ->
            if (existing == null) {
                BleDeviceRecord(
                    address = event.address,
                    name = event.name,
                    broadcastCount = 1L,
                    lastSeenEpochMs = event.timestampEpochMs,
                    firstSeenEpochMs = event.timestampEpochMs,
                    lastRssi = event.rssi,
                    lastPayload = event.payload
                )
            } else {
                existing.copy(
                    name = event.name ?: existing.name,
                    broadcastCount = existing.broadcastCount + 1L,
                    lastSeenEpochMs = maxOf(existing.lastSeenEpochMs, event.timestampEpochMs),
                    lastRssi = event.rssi,
                    lastPayload = event.payload
                )
            }
        }
        scanUiDirty.set(true)
    }

    private fun publishScanAndTimeSnapshot() {
        val now = System.currentTimeMillis()
        val allRecords = scannedMap.values.toList()
        val total = allRecords.sumOf { it.broadcastCount }
        val activeNow = allRecords.count { (now - it.lastSeenEpochMs) <= 10_000L }

        val current = _uiState.value
        val query = current.searchQuery.trim().lowercase()
        val filtered = if (query.isEmpty()) {
            allRecords
        } else {
            allRecords.filter { record ->
                record.displayName.lowercase().contains(query) ||
                    record.address.lowercase().contains(query)
            }
        }

        val sorted = when (current.sortOption) {
            DeviceSortOption.LAST_SEEN -> filtered.sortedWith(
                compareByDescending<BleDeviceRecord> { it.lastSeenEpochMs }
                    .thenByDescending { it.broadcastCount }
            )
            DeviceSortOption.MOST_REQUESTS -> filtered.sortedWith(
                compareByDescending<BleDeviceRecord> { it.broadcastCount }
                    .thenByDescending { it.lastSeenEpochMs }
            )
            DeviceSortOption.STRONGEST_SIGNAL -> filtered.sortedWith(
                compareByDescending<BleDeviceRecord> { it.lastRssi }
                    .thenByDescending { it.lastSeenEpochMs }
            )
            DeviceSortOption.NAME -> filtered.sortedWith(
                compareBy<BleDeviceRecord> { it.name.isNullOrBlank() }
                    .thenBy { it.displayName.lowercase() }
                    .thenBy { it.address }
            )
        }

        _uiState.update { state ->
            state.copy(
                scannedDevices = sorted,
                totalScanBroadcasts = total,
                uniqueScanDevices = allRecords.size,
                activeRecentlyCount = activeNow,
                nowEpochMs = now
            )
        }
    }

    override fun onCleared() {
        scannerManager.stopScanning()
        super.onCleared()
    }
}
