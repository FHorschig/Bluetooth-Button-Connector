package com.antigravity.blemonitor.flic

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.toggl.TogglActionHandler
import io.flic.flic2libandroid.BatteryLevel
import io.flic.flic2libandroid.Flic2Button
import io.flic.flic2libandroid.Flic2ButtonListener
import io.flic.flic2libandroid.Flic2Manager
import io.flic.flic2libandroid.Flic2ScanCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class Flic2ConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting…"),
    STARTING("Verifying…"),
    READY("Connected"),
    UNPAIRED("Unpaired")
}

data class Flic2ButtonStatus(
    val bdAddr: String,
    val name: String,
    val serialNumber: String?,
    val firmwareVersion: Int?,
    val connectionState: Flic2ConnectionState,
    val batteryPercent: Int?,
    val batteryVoltage: Float?,
    val pressCount: Int?,
    val lastError: String? = null
)

data class Flic2ScanUiState(
    val isScanning: Boolean = false,
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val pairedWatchId: String? = null,
    val pairedButtonName: String? = null
)

/**
 * Coordinates Shortcut Labs' official Flic 2 Android SDK (flic2lib-android) inside BLE Monitor:
 * - Initializes Flic2Manager on the main looper
 * - Runs the pairing scan wizard and auto-registers paired buttons as WatchedDevices
 * - Maintains background GATT connections & connectedDevice Foreground Service while enabled
 * - Routes Single Click, Double Click, and Hold into MonitorStorage, TogglActionHandler, and EventNotifier
 */
object Flic2Controller {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val attachedListeners = ConcurrentHashMap<String, Flic2ButtonListener>()
    private val lastErrors = ConcurrentHashMap<String, String>()

    @Volatile
    private var initialized = false

    @Volatile
    private var appContextRef: Context? = null

    private val _scanState = MutableStateFlow(Flic2ScanUiState())
    val scanState: StateFlow<Flic2ScanUiState> = _scanState.asStateFlow()

    private val _buttonStatuses = MutableStateFlow<Map<String, Flic2ButtonStatus>>(emptyMap())
    val buttonStatuses: StateFlow<Map<String, Flic2ButtonStatus>> = _buttonStatuses.asStateFlow()

    fun init(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        runOnMain {
            if (!initialized) {
                runCatching {
                    Flic2Manager.initAndGetInstance(appContext, mainHandler)
                    initialized = true
                }
            }
            syncConnectionsInternal(appContext, allowServiceStart = true)
        }
    }

    /**
     * Called from Flic2ForegroundService on an OS sticky restart (intent == null).
     * Re-initializes Flic2Manager and reconnects buttons without re-calling startForegroundService.
     */
    fun ensureInitializedFromService(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        runOnMain {
            if (!initialized) {
                runCatching {
                    Flic2Manager.initAndGetInstance(appContext, mainHandler)
                    initialized = true
                }
            }
            syncConnectionsInternal(appContext, allowServiceStart = false)
        }
    }

    fun syncConnections(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        runOnMain {
            if (!initialized) {
                runCatching {
                    Flic2Manager.initAndGetInstance(appContext, mainHandler)
                    initialized = true
                }
            }
            syncConnectionsInternal(appContext, allowServiceStart = true)
        }
    }

    fun startPairingScan(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        runOnMain {
            val scannerManager = BleScannerManager(appContext)
            if (!scannerManager.isBleSupported()) {
                _scanState.value = Flic2ScanUiState(
                    isScanning = false,
                    errorMessage = "Bluetooth LE is not supported on this device."
                )
                return@runOnMain
            }
            if (!scannerManager.hasScanPermission() || !scannerManager.hasConnectPermission()) {
                _scanState.value = Flic2ScanUiState(
                    isScanning = false,
                    errorMessage = "Grant Bluetooth scan & connect permissions first."
                )
                return@runOnMain
            }
            if (!scannerManager.isBluetoothEnabled()) {
                _scanState.value = Flic2ScanUiState(
                    isScanning = false,
                    errorMessage = "Turn on Bluetooth before pairing your Flic 2 button."
                )
                return@runOnMain
            }

            if (!initialized) {
                runCatching {
                    Flic2Manager.initAndGetInstance(appContext, mainHandler)
                    initialized = true
                }
            }
            val manager = runCatching { Flic2Manager.getInstance() }.getOrNull()
            if (manager == null) {
                _scanState.value = Flic2ScanUiState(
                    isScanning = false,
                    errorMessage = "Flic 2 manager could not initialize."
                )
                return@runOnMain
            }

            // Stop any prior scan cleanly before starting a new one
            runCatching { manager.stopScan() }

            _scanState.value = Flic2ScanUiState(
                isScanning = true,
                statusMessage = "Hold your Flic 2 button for 6–7 seconds until its LED flashes…",
                errorMessage = null,
                pairedWatchId = null,
                pairedButtonName = null
            )

            runCatching {
                manager.startScan(object : Flic2ScanCallback {
                    override fun onDiscoveredAlreadyPairedButton(button: Flic2Button) {
                        val watched = upsertWatchedFlic2(appContext, button)
                        attachListenerIfNeeded(appContext, button)
                        runCatching { button.connect() }
                        syncConnectionsInternal(appContext)
                        _scanState.value = Flic2ScanUiState(
                            isScanning = false,
                            statusMessage = "Flic 2 '${watched.displayName}' is already paired and ready!",
                            pairedWatchId = watched.id,
                            pairedButtonName = watched.displayName
                        )
                    }

                    override fun onDiscovered(bdAddr: String) {
                        _scanState.value = _scanState.value.copy(
                            isScanning = true,
                            statusMessage = "Found Flic 2 ($bdAddr) — connecting…"
                        )
                    }

                    override fun onConnected() {
                        _scanState.value = _scanState.value.copy(
                            isScanning = true,
                            statusMessage = "Connected — verifying button…"
                        )
                    }

                    override fun onAskToAcceptPairRequest() {
                        _scanState.value = _scanState.value.copy(
                            isScanning = true,
                            statusMessage = "Tap 'Pair & Connect' on the Android Bluetooth dialog!"
                        )
                    }

                    override fun onComplete(result: Int, subCode: Int, button: Flic2Button?) {
                        if (result == Flic2ScanCallback.RESULT_SUCCESS && button != null) {
                            val watched = upsertWatchedFlic2(appContext, button)
                            attachListenerIfNeeded(appContext, button)
                            runCatching { button.connect() }
                            syncConnectionsInternal(appContext)
                            _scanState.value = Flic2ScanUiState(
                                isScanning = false,
                                statusMessage = "Paired '${watched.displayName}'!",
                                pairedWatchId = watched.id,
                                pairedButtonName = watched.displayName
                            )
                        } else {
                            // If already-paired callback already resolved a button, preserve success
                            if (_scanState.value.pairedWatchId != null) return
                            _scanState.value = Flic2ScanUiState(
                                isScanning = false,
                                statusMessage = "",
                                errorMessage = describeScanError(result, subCode)
                            )
                        }
                    }
                })
            }.onFailure { err ->
                _scanState.value = Flic2ScanUiState(
                    isScanning = false,
                    errorMessage = "Failed to start Flic 2 scan: ${err.message ?: "Unknown error"}"
                )
            }
        }
    }

    fun stopPairingScan() {
        runOnMain {
            if (initialized) {
                runCatching { Flic2Manager.getInstance().stopScan() }
            }
            _scanState.value = _scanState.value.copy(
                isScanning = false,
                statusMessage = ""
            )
        }
    }

    fun clearScanState() {
        runOnMain {
            _scanState.value = Flic2ScanUiState()
        }
    }

    fun forgetButton(context: Context, bdAddr: String) {
        val appContext = context.applicationContext
        appContextRef = appContext
        runOnMain {
            if (!initialized) return@runOnMain
            val manager = runCatching { Flic2Manager.getInstance() }.getOrNull() ?: return@runOnMain
            val key = bdAddr.trim().uppercase(Locale.US)
            val button = manager.buttons.firstOrNull {
                it.bdAddr.equals(key, ignoreCase = true)
            }
            if (button != null) {
                attachedListeners.remove(key)?.let { listener ->
                    runCatching { button.removeListener(listener) }
                }
                lastErrors.remove(key)
                runCatching { manager.forgetButton(button) }
            }
            syncConnectionsInternal(appContext)
        }
    }

    private fun upsertWatchedFlic2(context: Context, button: Flic2Button): WatchedDevice {
        val storage = MonitorStorage.getInstance(context)
        val addr = button.bdAddr.trim().uppercase(Locale.US)
        val existing = storage.getWatchedByAddress(addr)
        val btnName = button.name?.takeIf { it.isNotBlank() } ?: "Flic 2"
        val updated = if (existing != null) {
            existing.copy(
                name = btnName,
                deviceProfile = DeviceProfile.FLIC_BUTTON,
                isFlic2Paired = true,
                enabled = true
            )
        } else {
            WatchedDevice(
                id = UUID.randomUUID().toString(),
                label = btnName,
                address = addr,
                name = btnName,
                deviceProfile = DeviceProfile.FLIC_BUTTON,
                isFlic2Paired = true,
                matchAddress = true,
                matchName = false,
                matchServiceDataUuid = false,
                matchManufacturerId = false,
                useLowPowerScan = true,
                deduplicateBursts = false,
                notifyOnEvent = true,
                notifyIgnoreBeacons = true,
                enabled = true
            )
        }
        storage.saveWatchedDevice(updated)
        return updated
    }

    private fun syncConnectionsInternal(
        context: Context,
        allowServiceStart: Boolean = true
    ) {
        val manager = if (initialized) {
            runCatching { Flic2Manager.getInstance() }.getOrNull()
        } else {
            null
        }
        if (manager == null) {
            _buttonStatuses.value = emptyMap()
            Flic2ForegroundService.stop(context)
            return
        }

        val scannerManager = BleScannerManager(context)
        val canConnect = scannerManager.hasConnectPermission() && scannerManager.isBluetoothEnabled()
        val storage = MonitorStorage.getInstance(context)
        val watchedByAddr = storage.getWatchedDevices().associateBy { it.address.trim().uppercase(Locale.US) }

        val pairedButtons = runCatching { manager.buttons }.getOrDefault(emptyList())
        var enabledFlicCount = 0
        var readyFlicCount = 0

        for (button in pairedButtons) {
            val addr = button.bdAddr.trim().uppercase(Locale.US)
            val rule = watchedByAddr[addr]
            if (rule != null && rule.isFlic2Paired && rule.enabled) {
                enabledFlicCount++
                attachListenerIfNeeded(context, button)
                if (canConnect && !button.isUnpaired) {
                    val state = button.connectionState
                    if (state == Flic2Button.CONNECTION_STATE_DISCONNECTED) {
                        runCatching { button.connect() }
                    }
                    if (state == Flic2Button.CONNECTION_STATE_CONNECTED_READY) {
                        readyFlicCount++
                    }
                }
            } else {
                // Disabled or not actively watched as Flic 2 -> keep disconnected
                if (button.connectionState != Flic2Button.CONNECTION_STATE_DISCONNECTED) {
                    runCatching { button.disconnectOrAbortPendingConnection() }
                }
            }
        }

        publishStatusesLocked(pairedButtons)

        if (enabledFlicCount > 0 && scannerManager.hasConnectPermission()) {
            if (allowServiceStart) {
                Flic2ForegroundService.startOrUpdate(context, readyFlicCount, enabledFlicCount)
            }
        } else {
            Flic2ForegroundService.stop(context)
        }
    }

    private fun attachListenerIfNeeded(context: Context, button: Flic2Button) {
        val addr = button.bdAddr.trim().uppercase(Locale.US)
        if (attachedListeners.containsKey(addr)) return

        val listener = object : Flic2ButtonListener() {
            override fun onConnect(btn: Flic2Button) {
                lastErrors.remove(addr)
                refreshStatusesAndService(context)
            }

            override fun onReady(btn: Flic2Button, timestamp: Long) {
                lastErrors.remove(addr)
                refreshStatusesAndService(context)
            }

            override fun onDisconnect(btn: Flic2Button) {
                refreshStatusesAndService(context)
            }

            override fun onUnpaired(btn: Flic2Button) {
                lastErrors[addr] = "Button was unpaired or reset. Remove and pair again."
                refreshStatusesAndService(context)
            }

            override fun onFailure(btn: Flic2Button, errorCode: Int, subCode: Int) {
                lastErrors[addr] = "Connection error ($errorCode/$subCode)"
                refreshStatusesAndService(context)
            }

            override fun onBatteryLevelUpdated(btn: Flic2Button, level: BatteryLevel) {
                refreshStatusesAndService(context)
            }

            override fun onButtonUpOrDown(
                btn: Flic2Button,
                wasQueued: Boolean,
                lastQueued: Boolean,
                timestamp: Long,
                isUp: Boolean,
                isDown: Boolean
            ) {
                val label = Flic2TimeUtil.formatUpDownLabel(isUp = isUp, isDown = isDown) ?: return
                handleButtonEdgeEvent(
                    context = context,
                    button = btn,
                    wasQueued = wasQueued,
                    eventTimestampMs = timestamp,
                    eventLabel = label
                )
            }

            override fun onButtonSingleOrDoubleClickOrHold(
                btn: Flic2Button,
                wasQueued: Boolean,
                lastQueued: Boolean,
                timestamp: Long,
                isSingleClick: Boolean,
                isDoubleClick: Boolean,
                isHold: Boolean
            ) {
                val eventLabel = Flic2TimeUtil.formatClickLabel(
                    isSingleClick = isSingleClick,
                    isDoubleClick = isDoubleClick,
                    isHold = isHold
                )
                dispatchButtonEvent(
                    context = context,
                    button = btn,
                    wasQueued = wasQueued,
                    eventTimestampMs = timestamp,
                    eventLabel = eventLabel,
                    onlyIfActionAssigned = false
                )
            }
        }

        attachedListeners[addr] = listener
        runCatching { button.addListener(listener) }
    }

    private fun handleButtonEdgeEvent(
        context: Context,
        button: Flic2Button,
        wasQueued: Boolean,
        eventTimestampMs: Long,
        eventLabel: String
    ) {
        dispatchButtonEvent(
            context = context,
            button = button,
            wasQueued = wasQueued,
            eventTimestampMs = eventTimestampMs,
            eventLabel = eventLabel,
            onlyIfActionAssigned = true
        )
    }

    private fun dispatchButtonEvent(
        context: Context,
        button: Flic2Button,
        wasQueued: Boolean,
        eventTimestampMs: Long,
        eventLabel: String,
        onlyIfActionAssigned: Boolean
    ) {
        val storage = MonitorStorage.getInstance(context)
        val addr = button.bdAddr.trim().uppercase(Locale.US)
        val rule = storage.getWatchedByAddress(addr) ?: return
        if (!rule.enabled) return

        if (onlyIfActionAssigned) {
            val hasExplicitBinding = rule.eventActions.entries.any { (key, cfg) ->
                key.equals(eventLabel, ignoreCase = true) &&
                    cfg.actionType != com.antigravity.blemonitor.data.ButtonActionType.NONE
            }
            if (!hasExplicitBinding) return
        }

        val epochMs = Flic2TimeUtil.resolveEventEpochMs(
            nowEpochMs = System.currentTimeMillis(),
            readyTimestampMs = button.readyTimestamp,
            eventTimestampMs = eventTimestampMs,
            wasQueued = wasQueued
        )
        val battery = runCatching { button.lastKnownBatteryLevel }.getOrNull()
        val pressCount = runCatching { button.pressCount }.getOrNull()
        val firmware = runCatching { button.firmwareVersion }.getOrNull()
        val serial = runCatching { button.serialNumber }.getOrNull()

        var event = storage.recordFlic2Event(
            rule = rule,
            buttonName = button.name,
            bdAddr = addr,
            eventLabel = eventLabel,
            timestampEpochMs = epochMs,
            batteryPercent = battery?.estimatedPercentage,
            batteryVoltage = battery?.voltage,
            serialNumber = serial,
            firmwareVersion = firmware,
            pressCount = pressCount,
            wasQueued = wasQueued
        )

        val actionSummary = TogglActionHandler.handleEvent(context, rule, event)
        if (!actionSummary.isNullOrBlank()) {
            event = storage.attachActionSummary(event.id, actionSummary) ?: event
        }

        if (EventNotifier.shouldNotify(rule, event.detectedEvent, isNewEvent = true)) {
            EventNotifier.showEventNotification(context, rule, event)
        }

        refreshStatusesAndService(context)
    }

    private fun refreshStatusesAndService(context: Context) {
        if (!initialized) return
        val manager = runCatching { Flic2Manager.getInstance() }.getOrNull() ?: return
        val buttons = runCatching { manager.buttons }.getOrDefault(emptyList())
        publishStatusesLocked(buttons)

        val storage = MonitorStorage.getInstance(context)
        val enabledAddrs = storage.getWatchedDevices()
            .filter { it.enabled && it.isFlic2Paired }
            .map { it.address.trim().uppercase(Locale.US) }
            .toSet()

        val enabledCount = enabledAddrs.size
        val readyCount = buttons.count { btn ->
            enabledAddrs.contains(btn.bdAddr.trim().uppercase(Locale.US)) &&
                btn.connectionState == Flic2Button.CONNECTION_STATE_CONNECTED_READY
        }

        val scannerManager = BleScannerManager(context)
        if (enabledCount > 0 && scannerManager.hasConnectPermission()) {
            Flic2ForegroundService.startOrUpdate(context, readyCount, enabledCount)
        } else {
            Flic2ForegroundService.stop(context)
        }
    }

    private fun publishStatusesLocked(buttons: List<Flic2Button>) {
        val map = LinkedHashMap<String, Flic2ButtonStatus>()
        for (btn in buttons) {
            val addr = btn.bdAddr.trim().uppercase(Locale.US)
            val battery = runCatching { btn.lastKnownBatteryLevel }.getOrNull()
            val connState = if (btn.isUnpaired) {
                Flic2ConnectionState.UNPAIRED
            } else {
                when (btn.connectionState) {
                    Flic2Button.CONNECTION_STATE_CONNECTED_READY -> Flic2ConnectionState.READY
                    Flic2Button.CONNECTION_STATE_CONNECTED_STARTING -> Flic2ConnectionState.STARTING
                    Flic2Button.CONNECTION_STATE_CONNECTING -> Flic2ConnectionState.CONNECTING
                    else -> Flic2ConnectionState.DISCONNECTED
                }
            }
            map[addr] = Flic2ButtonStatus(
                bdAddr = addr,
                name = btn.name?.takeIf { it.isNotBlank() } ?: "Flic 2",
                serialNumber = runCatching { btn.serialNumber }.getOrNull(),
                firmwareVersion = runCatching { btn.firmwareVersion }.getOrNull()?.takeIf { it > 0 },
                connectionState = connState,
                batteryPercent = battery?.estimatedPercentage,
                batteryVoltage = battery?.voltage,
                pressCount = runCatching { btn.pressCount }.getOrNull()?.takeIf { it > 0 },
                lastError = lastErrors[addr]
            )
        }
        _buttonStatuses.value = map
    }

    private fun describeScanError(result: Int, subCode: Int): String {
        return when (result) {
            Flic2ScanCallback.RESULT_FAILED_NO_NEW_BUTTONS_FOUND ->
                "No Flic 2 button found. Hold the button down for 6–7 seconds until its LED flashes, then try again."
            Flic2ScanCallback.RESULT_FAILED_BLUETOOTH_OFF ->
                "Bluetooth is turned off. Enable Bluetooth and try again."
            Flic2ScanCallback.RESULT_FAILED_BUTTON_ALREADY_CONNECTED_TO_OTHER_DEVICE ->
                "This Flic 2 is connected to another device or app (like the Flic app). Disconnect it there or hold for 7 seconds to enter pairing mode."
            Flic2ScanCallback.RESULT_SYSTEM_PAIRING_DIALOG_NOT_ACCEPTED ->
                "Android's Bluetooth pairing dialog was dismissed. Tap Pair & Connect when prompted."
            Flic2ScanCallback.RESULT_FAILED_CONNECT_TIMED_OUT,
            Flic2ScanCallback.RESULT_FAILED_VERIFY_TIMED_OUT ->
                "Connection timed out. Hold the button close to your phone and try again."
            Flic2ScanCallback.RESULT_FAILED_ALREADY_RUNNING ->
                "A Flic 2 scan is already running."
            else -> {
                val base = runCatching { Flic2Manager.errorCodeToString(result) }.getOrNull()
                    ?: "Error $result"
                if (subCode != 0) "Pairing failed: $base (subCode $subCode)" else "Pairing failed: $base"
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
