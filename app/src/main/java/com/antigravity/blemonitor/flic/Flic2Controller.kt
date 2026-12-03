package com.antigravity.blemonitor.flic

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.data.MonitorStorage
import io.flic.flic2libandroid.Flic2Button
import io.flic.flic2libandroid.Flic2ButtonListener
import io.flic.flic2libandroid.Flic2Manager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates Shortcut Labs' official Flic 2 Android SDK (flic2lib-android) inside BLE Monitor:
 * initializes [Flic2Manager] on the main looper, manages GATT connections, and publishes status.
 */
object Flic2Controller {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val attachedListeners = ConcurrentHashMap<String, Flic2ButtonListener>()
    private val lastErrors = ConcurrentHashMap<String, String>()

    @Volatile
    private var initialized = false

    private val _scanState = MutableStateFlow(Flic2ScanUiState())
    val scanState: StateFlow<Flic2ScanUiState> = _scanState.asStateFlow()

    private val _buttonStatuses = MutableStateFlow<Map<String, Flic2ButtonStatus>>(emptyMap())
    val buttonStatuses: StateFlow<Map<String, Flic2ButtonStatus>> = _buttonStatuses.asStateFlow()

    fun init(context: Context) = syncOnMain(context, allowServiceStart = true)

    fun ensureInitializedFromService(context: Context) =
        syncOnMain(context, allowServiceStart = false)

    fun syncConnections(context: Context) = syncOnMain(context, allowServiceStart = true)

    fun startPairingScan(context: Context) {
        val appContext = context.applicationContext
        runOnMain {
            val prereqError = Flic2PairingManager.validatePrerequisites(appContext)
            if (prereqError != null) {
                _scanState.value = Flic2ScanUiState(errorMessage = prereqError)
                return@runOnMain
            }
            val manager = resolveManager(appContext, allowInit = true)
            if (manager == null) {
                _scanState.value =
                    Flic2ScanUiState(
                        errorMessage = "Flic 2 manager could not initialize."
                    )
                return@runOnMain
            }
            Flic2PairingManager.startScan(appContext, manager, _scanState) { button ->
                attachListenerIfNeeded(appContext, button)
                runCatching { button.connect() }
                syncConnectionsInternal(appContext, allowServiceStart = true)
            }
        }
    }

    fun stopPairingScan() {
        runOnMain {
            if (initialized) runCatching { Flic2Manager.getInstance().stopScan() }
            _scanState.value = _scanState.value.copy(isScanning = false, statusMessage = "")
        }
    }

    fun clearScanState() {
        runOnMain { _scanState.value = Flic2ScanUiState() }
    }

    fun forgetButton(
        context: Context,
        bdAddr: String
    ) {
        val appContext = context.applicationContext
        runOnMain {
            val manager = resolveManager(appContext, allowInit = false) ?: return@runOnMain
            val key = bdAddr.trim().uppercase(Locale.US)
            val button = manager.buttons.firstOrNull { it.bdAddr.equals(key, ignoreCase = true) }
            if (button != null) {
                attachedListeners.remove(key)?.let { runCatching { button.removeListener(it) } }
                lastErrors.remove(key)
                runCatching { manager.forgetButton(button) }
            }
            syncConnectionsInternal(appContext, allowServiceStart = true)
        }
    }

    private fun syncOnMain(
        context: Context,
        allowServiceStart: Boolean
    ) {
        val appContext = context.applicationContext
        runOnMain {
            resolveManager(appContext, allowInit = true)
            syncConnectionsInternal(appContext, allowServiceStart)
        }
    }

    private fun resolveManager(
        appContext: Context,
        allowInit: Boolean
    ): Flic2Manager? {
        if (!initialized && allowInit) {
            runCatching {
                Flic2Manager.initAndGetInstance(appContext, mainHandler)
                initialized = true
            }
        }
        return if (initialized) runCatching { Flic2Manager.getInstance() }.getOrNull() else null
    }

    private fun syncConnectionsInternal(
        context: Context,
        allowServiceStart: Boolean
    ) {
        val manager = resolveManager(context, allowInit = false)
        if (manager == null) {
            _buttonStatuses.value = emptyMap()
            Flic2ForegroundService.stop(context)
            return
        }
        val scanner = BleScannerManager(context)
        val canConnect = scanner.hasConnectPermission() && scanner.isBluetoothEnabled()
        val watchedByAddr =
            MonitorStorage.getInstance(context)
                .getWatchedDevices()
                .associateBy { it.address.trim().uppercase(Locale.US) }
        val buttons = runCatching { manager.buttons }.getOrDefault(emptyList())
        buttons.forEach { btn ->
            val rule = watchedByAddr[btn.bdAddr.trim().uppercase(Locale.US)]
            Flic2StatusHelper.reconcileButton(btn, rule, canConnect) {
                attachListenerIfNeeded(context, it)
            }
        }
        _buttonStatuses.value = Flic2StatusHelper.buildStatusMap(buttons, lastErrors)
        Flic2StatusHelper.syncForegroundService(context, buttons, allowServiceStart)
    }

    private fun attachListenerIfNeeded(
        context: Context,
        button: Flic2Button
    ) {
        val addr = button.bdAddr.trim().uppercase(Locale.US)
        if (attachedListeners.containsKey(addr)) return
        val listener =
            Flic2StatusHelper.createListener(
                context = context,
                addr = addr,
                onError = { key, msg ->
                    if (msg == null) lastErrors.remove(key) else lastErrors[key] = msg
                },
                onRefresh = { syncConnectionsInternal(context, allowServiceStart = true) }
            )
        attachedListeners[addr] = listener
        runCatching { button.addListener(listener) }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }
}
