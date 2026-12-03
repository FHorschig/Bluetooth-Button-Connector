package com.antigravity.blemonitor.ui.presentation

import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.DetectedEventInfo
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.flic.Flic2ConnectionState
import com.antigravity.blemonitor.toggl.TogglQueueReducer
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.util.PayloadParser
import java.util.Locale

/**
 * Pure Kotlin presentation formatters shared across Compose screens and components.
 */
object UiFormatters {
    fun formatCombinedMonitorSummary(state: BleMonitorUiState): Pair<Boolean, String> {
        val enabledFlics = state.watchedDevices.filter { it.enabled && it.isFlic2Paired }
        val passiveCount =
            state.backgroundScanStatus.lowPowerRuleCount +
                state.backgroundScanStatus.balancedRuleCount
        if (enabledFlics.isEmpty()) {
            return state.backgroundScanStatus.isActive to state.backgroundScanStatus.summary
        }
        val connectedFlics =
            enabledFlics.count { rule ->
                val status = state.flic2Statuses[rule.address.trim().uppercase(Locale.US)]
                status?.connectionState == Flic2ConnectionState.READY
            }
        val flicLabel =
            if (connectedFlics > 0) {
                "Flic 2: $connectedFlics/${enabledFlics.size} connected"
            } else {
                "Flic 2: listening (${enabledFlics.size})"
            }
        val summary = resolveMonitorText(state, passiveCount, flicLabel)
        val isActive =
            state.backgroundScanStatus.isActive ||
                (state.isBluetoothEnabled && state.hasConnectPermission)
        return isActive to summary
    }

    fun resolveEventClassification(
        event: BleRecordedEvent,
        activeProfile: DeviceProfile
    ): DetectedEventInfo {
        if (event.source.startsWith("Flic 2", ignoreCase = true)) {
            return DetectedEventInfo(
                eventLabel = event.detectedEvent,
                detail = event.detectedEventDetail,
                protocolFields = event.payload.serviceData.entries.map { it.key to it.value },
                effectiveProfile = DeviceProfile.FLIC_BUTTON
            )
        }
        return PayloadParser.classifyEvent(activeProfile, event.deviceName, event.payload)
    }

    fun formatTogglStatusSubtitle(state: BleMonitorUiState): String {
        if (!state.togglConfig.isConfigured) return "Tap to add Toggl API token"
        if (state.togglSyncState.isSyncing) return "Syncing with Toggl Track..."
        val runningText = formatRunningTimer(state)
        if (state.togglQueue.isNotEmpty()) {
            return formatPendingQueueText(state.togglQueue.size, runningText)
        }
        val sync = state.togglSyncState
        return listOfNotNull(sync.lastError, runningText, sync.lastMessage)
            .firstOrNull() ?: "Connected • Offline sync ready"
    }

    fun buildWatchedDeviceChips(device: WatchedDevice): List<String> =
        buildList {
            if (!device.isFlic2Paired) add(device.deviceProfile.shortLabel)
            if (device.activeActionCount > 0) add("Toggl (${device.activeActionCount})")
            if (device.notifyOnEvent) add("Notify 5s")
            if (device.isFlic2Paired) add("GATT Direct") else addAll(passiveFilterChips(device))
        }

    fun parseManufacturerId(raw: String): Int? {
        val text = raw.trim()
        return when {
            text.isEmpty() -> null
            text.startsWith("0x", ignoreCase = true) -> text.drop(2).toIntOrNull(16)
            else -> text.toIntOrNull()
        }
    }

    fun formatTriggerNote(eventName: String): String? =
        when {
            eventName.equals("Hold Press", ignoreCase = true) ->
                "Fires while holding (0x80). On SBBT-002C, releasing a hold also emits " +
                    "Long Press—assign one or the other to avoid double-triggering."
            eventName.equals("Button Down", ignoreCase = true) ||
                eventName.equals("Button Up", ignoreCase = true) ->
                "Raw Flic 2 press/release edge (zero latency, fires alongside Click/Hold). " +
                    "Only logged while an action is assigned."
            else -> null
        }

    fun formatQueuedOpTitle(op: TogglQueuedOp): String =
        when (op.type) {
            TogglOpType.STOP_CURRENT -> "Stop Current Running Entry"
            TogglOpType.START_ENTRY -> {
                val desc = op.description.ifBlank { "(no description)" }
                if (op.stopEpochMs != null) {
                    val dur =
                        TogglQueueReducer.formatDurationBrief(
                            (op.stopEpochMs - op.startEpochMs) / 1_000L
                        )
                    "Completed Entry: $desc ($dur)"
                } else {
                    "Start Running Entry: $desc"
                }
            }
        }

    fun formatQueuedOpDetail(
        op: TogglQueuedOp,
        formatTime: (Long) -> String
    ): String =
        when (op.type) {
            TogglOpType.START_ENTRY -> {
                val startStr = formatTime(op.startEpochMs)
                val stopStr = op.stopEpochMs?.let { " → ${formatTime(it)}" } ?: " → running"
                "$startStr$stopStr"
            }
            TogglOpType.STOP_CURRENT -> {
                val stopStr = op.stopEpochMs?.let(formatTime) ?: "now"
                "Stop at $stopStr"
            }
        }

    private fun resolveMonitorText(
        state: BleMonitorUiState,
        passiveCount: Int,
        flicLabel: String
    ): String =
        when {
            passiveCount > 0 -> "$passiveCount BLE • $flicLabel"
            !state.isBluetoothEnabled -> "Bluetooth off — will reconnect when enabled"
            !state.hasScanPermission || !state.hasConnectPermission ->
                "Bluetooth permissions needed"
            else -> flicLabel
        }

    private fun formatRunningTimer(state: BleMonitorUiState): String? {
        val activeStart = state.togglSyncState.activeLocalStartEpochMs ?: return null
        val elapsedSec = ((state.nowEpochMs - activeStart) / 1_000L).coerceAtLeast(0L)
        val desc = state.togglSyncState.activeLocalDescription ?: "timer"
        return "Running '$desc' (${TogglQueueReducer.formatDurationBrief(elapsedSec)})"
    }

    private fun formatPendingQueueText(
        pendingCount: Int,
        runningText: String?
    ): String {
        val unit = if (pendingCount == 1) "entry" else "entries"
        val suffix = runningText?.let { " • $it" }.orEmpty()
        return "$pendingCount $unit queued for sync$suffix"
    }

    private fun passiveFilterChips(device: WatchedDevice): List<String> =
        listOfNotNull(
            "MAC".takeIf { device.matchAddress },
            "Name".takeIf { device.matchName && !device.name.isNullOrBlank() },
            "Service Data".takeIf {
                device.matchServiceDataUuid && !device.serviceDataUuid.isNullOrBlank()
            },
            "Mfr".takeIf { device.matchManufacturerId && device.manufacturerId != null },
            if (device.useLowPowerScan) "Low Power" else "Balanced",
            "Dedup".takeIf { device.deduplicateBursts }
        )
}
