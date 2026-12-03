package com.antigravity.blemonitor.flic

import android.content.Context
import com.antigravity.blemonitor.ble.BleScannerManager
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import io.flic.flic2libandroid.BatteryLevel
import io.flic.flic2libandroid.Flic2Button
import io.flic.flic2libandroid.Flic2ButtonListener
import java.util.Locale

/**
 * Helpers for mapping [Flic2Button] state into [Flic2ButtonStatus],
 * reconciling connections, syncing [Flic2ForegroundService], and building button listeners.
 */
internal object Flic2StatusHelper {
    fun reconcileButton(
        button: Flic2Button,
        rule: WatchedDevice?,
        canConnect: Boolean,
        attachListener: (Flic2Button) -> Unit
    ) {
        val active = rule?.let { it.isFlic2Paired && it.enabled } == true
        if (!active) {
            disconnectIfNeeded(button)
            return
        }
        attachListener(button)
        if (canConnect) connectIfNeeded(button)
    }

    private fun disconnectIfNeeded(button: Flic2Button) {
        if (button.connectionState != Flic2Button.CONNECTION_STATE_DISCONNECTED) {
            runCatching { button.disconnectOrAbortPendingConnection() }
        }
    }

    private fun connectIfNeeded(button: Flic2Button) {
        val disconnected = button.connectionState == Flic2Button.CONNECTION_STATE_DISCONNECTED
        if (!button.isUnpaired && disconnected) {
            runCatching { button.connect() }
        }
    }

    fun buildStatusMap(
        buttons: List<Flic2Button>,
        lastErrors: Map<String, String>
    ): Map<String, Flic2ButtonStatus> {
        val map = LinkedHashMap<String, Flic2ButtonStatus>()
        for (btn in buttons) {
            val addr = btn.bdAddr.trim().uppercase(Locale.US)
            val battery = runCatching { btn.lastKnownBatteryLevel }.getOrNull()
            val fw = runCatching { btn.firmwareVersion }.getOrNull()?.takeIf { it > 0 }
            val presses = runCatching { btn.pressCount }.getOrNull()?.takeIf { it > 0 }
            map[addr] =
                Flic2ButtonStatus(
                    bdAddr = addr,
                    name = btn.name?.takeIf { it.isNotBlank() } ?: "Flic 2",
                    serialNumber = runCatching { btn.serialNumber }.getOrNull(),
                    firmwareVersion = fw,
                    connectionState = mapConnectionState(btn),
                    batteryPercent = battery?.estimatedPercentage,
                    batteryVoltage = battery?.voltage,
                    pressCount = presses,
                    lastError = lastErrors[addr]
                )
        }
        return map
    }

    fun syncForegroundService(
        context: Context,
        buttons: List<Flic2Button>,
        allowServiceStart: Boolean
    ) {
        val enabledAddrs =
            MonitorStorage.getInstance(context).getWatchedDevices()
                .filter { it.enabled && it.isFlic2Paired }
                .map { it.address.trim().uppercase(Locale.US) }
                .toSet()
        val readyCount =
            buttons.count { btn ->
                enabledAddrs.contains(btn.bdAddr.trim().uppercase(Locale.US)) &&
                    btn.connectionState == Flic2Button.CONNECTION_STATE_CONNECTED_READY
            }
        val hasPerm = BleScannerManager(context).hasConnectPermission()
        if (enabledAddrs.isNotEmpty() && hasPerm) {
            if (allowServiceStart) {
                Flic2ForegroundService.startOrUpdate(context, readyCount, enabledAddrs.size)
            }
        } else {
            Flic2ForegroundService.stop(context)
        }
    }

    fun createListener(
        context: Context,
        addr: String,
        onError: (String, String?) -> Unit,
        onRefresh: () -> Unit
    ): Flic2ButtonListener =
        object : Flic2ButtonListener() {
            override fun onConnect(btn: Flic2Button) {
                onError(addr, null)
                onRefresh()
            }

            override fun onReady(
                btn: Flic2Button,
                timestamp: Long
            ) {
                onError(addr, null)
                onRefresh()
            }

            override fun onDisconnect(btn: Flic2Button) = onRefresh()

            override fun onBatteryLevelUpdated(
                btn: Flic2Button,
                level: BatteryLevel
            ) = onRefresh()

            override fun onUnpaired(btn: Flic2Button) {
                onError(addr, "Button was unpaired or reset. Remove and pair again.")
                onRefresh()
            }

            override fun onFailure(
                btn: Flic2Button,
                errorCode: Int,
                subCode: Int
            ) {
                onError(addr, "Connection error ($errorCode/$subCode)")
                onRefresh()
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
                val req = Flic2DispatchRequest(btn, wasQueued, timestamp, label, true)
                Flic2EventDispatcher.dispatch(context, req, onRefresh)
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
                val label = Flic2TimeUtil.formatClickLabel(isSingleClick, isDoubleClick, isHold)
                val req = Flic2DispatchRequest(btn, wasQueued, timestamp, label, false)
                Flic2EventDispatcher.dispatch(context, req, onRefresh)
            }
        }

    private fun mapConnectionState(btn: Flic2Button): Flic2ConnectionState =
        when {
            btn.isUnpaired -> Flic2ConnectionState.UNPAIRED
            btn.connectionState == Flic2Button.CONNECTION_STATE_CONNECTED_READY ->
                Flic2ConnectionState.READY
            btn.connectionState == Flic2Button.CONNECTION_STATE_CONNECTED_STARTING ->
                Flic2ConnectionState.STARTING
            btn.connectionState == Flic2Button.CONNECTION_STATE_CONNECTING ->
                Flic2ConnectionState.CONNECTING
            else -> Flic2ConnectionState.DISCONNECTED
        }
}
