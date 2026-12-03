package com.antigravity.blemonitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.antigravity.blemonitor.ble.BackgroundScanController
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.flic.Flic2Controller
import com.antigravity.blemonitor.toggl.TogglQueueStore
import com.antigravity.blemonitor.toggl.TogglSyncWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

class BleMonitorViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    val storage = MonitorStorage.getInstance(appContext)
    val togglStore = TogglQueueStore.getInstance(appContext)
    val scannerManager = BleScannerManager(appContext)

    private var uiTickerJob: Job? = null

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<BleMonitorUiState> = _uiState.asStateFlow()

    val scan = ForegroundScanCoordinator(scannerManager, _uiState)
    val toggl = TogglAccountCoordinator(appContext, togglStore, viewModelScope, _uiState)
    val flic = FlicPairingCoordinator(appContext, scan)

    init {
        collectIntoState(storage.events) { s, v -> s.copy(events = v) }
        collectIntoState(storage.watchedDevices) { s, v -> s.copy(watchedDevices = v) }
        collectIntoState(Flic2Controller.scanState) { s, v -> s.copy(flic2ScanState = v) }
        collectIntoState(Flic2Controller.buttonStatuses) { s, v -> s.copy(flic2Statuses = v) }
        collectIntoState(togglStore.config) { s, v -> s.copy(togglConfig = v) }
        collectIntoState(togglStore.queue) { s, v -> s.copy(togglQueue = v) }
        collectIntoState(togglStore.syncState) { s, v -> s.copy(togglSyncState = v) }
    }

    /**
     * Runs the UI relative-time and scan-coalescing ticker ONLY while MainActivity is foregrounded.
     */
    fun setUiVisible(visible: Boolean) {
        if (!visible) {
            uiTickerJob?.cancel()
            uiTickerJob = null
            return
        }
        scan.publishSnapshot()
        if (uiTickerJob?.isActive == true) return
        uiTickerJob = viewModelScope.launch { runTickerLoop() }
    }

    private val isScannerReady: Boolean
        get() = scannerManager.isBluetoothEnabled() && scannerManager.hasScanPermission()

    private val hasPendingTogglSync: Boolean
        get() = togglStore.getQueue().isNotEmpty() && togglStore.getConfig().isConfigured

    fun refreshEnvironmentState() {
        val canScan = isScannerReady
        if (!canScan) scannerManager.stopScanning()
        val bgStatus = BackgroundScanController.syncScans(appContext)
        Flic2Controller.syncConnections(appContext)
        if (hasPendingTogglSync) TogglSyncWorker.scheduleSync(appContext)
        val clearError = scannerManager.isBleSupported() && canScan
        _uiState.update { state ->
            state.copy(
                isBleSupported = scannerManager.isBleSupported(),
                isBluetoothEnabled = scannerManager.isBluetoothEnabled(),
                hasScanPermission = scannerManager.hasScanPermission(),
                hasConnectPermission = scannerManager.hasConnectPermission(),
                hasBackgroundScanPermission = scannerManager.hasBackgroundScanPermission(),
                hasNotificationPermission = EventNotifier.hasNotificationPermission(appContext),
                isScanning = canScan && state.isScanning,
                scanErrorMessage = if (clearError) null else state.scanErrorMessage,
                backgroundScanStatus = bgStatus
            )
        }
    }

    fun syncBackgroundScans() {
        val status = BackgroundScanController.syncScans(appContext)
        Flic2Controller.syncConnections(appContext)
        _uiState.update { it.copy(backgroundScanStatus = status) }
    }

    fun saveWatchedDevice(device: WatchedDevice) {
        val normalized =
            device.copy(
                id = device.id.ifBlank { UUID.randomUUID().toString() },
                serviceDataUuid =
                    device.serviceDataUuid
                        ?.takeIf { it.isNotBlank() }
                        ?.let { BackgroundScanController.normalizeUuid(it) ?: it.trim() }
            )
        storage.saveWatchedDevice(normalized)
        syncBackgroundScans()
    }

    fun toggleWatchedDeviceEnabled(
        id: String,
        enabled: Boolean
    ) {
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

    fun clearRecordedEvents() = storage.clearEvents()

    override fun onCleared() {
        scannerManager.stopScanning()
        super.onCleared()
    }

    private fun buildInitialState(): BleMonitorUiState =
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

    private fun <T> collectIntoState(
        flow: Flow<T>,
        reducer: (BleMonitorUiState, T) -> BleMonitorUiState
    ) {
        viewModelScope.launch {
            flow.collect { value -> _uiState.update { state -> reducer(state, value) } }
        }
    }

    private suspend fun runTickerLoop() {
        var tickCounter = 0
        while (viewModelScope.isActive) {
            if (_uiState.value.isScanning) {
                delay(250L)
                tickCounter = (tickCounter + 1) % 4
                if (scan.consumeDirtyFlag() || tickCounter == 0) scan.publishSnapshot()
            } else {
                tickCounter = 0
                delay(1_000L)
                scan.publishSnapshot()
            }
        }
    }
}
