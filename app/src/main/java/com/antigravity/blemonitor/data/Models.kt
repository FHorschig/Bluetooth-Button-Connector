package com.antigravity.blemonitor.data

/**
 * Supported BLE device profiles for classifying broadcast payloads into human-readable events.
 */
enum class DeviceProfile(
    val storageKey: String,
    val displayName: String,
    val shortLabel: String,
    val supportedEventsNote: String
) {
    SHELLY_BLU_BUTTON_1(
        storageKey = "shelly_blu_button_1",
        displayName = "Shelly BLU Button 1",
        shortLabel = "Shelly BLU 1",
        supportedEventsNote = "Broadcasts BTHome v2 (0xFCD2): Single Press, Double Press, Triple Press, Long Press, Long Double/Triple Press, Hold Press, Hold Release, and periodic Battery Beacons."
    ),
    FLIC_BUTTON(
        storageKey = "flic_button",
        displayName = "Flic Button",
        shortLabel = "Flic",
        supportedEventsNote = "Pair directly via Flic 2 to receive Single Click, Double Click, and Hold events over an encrypted GATT link (no Flic app required). Passive BLE scanning only sees wake/pairing advertisements."
    ),
    GENERIC(
        storageKey = "generic",
        displayName = "Generic BLE",
        shortLabel = "Generic",
        supportedEventsNote = "Logs raw BLE advertisement payloads and automatically decodes BTHome v2 (0xFCD2) if present."
    );

    companion object {
        fun fromStorageKey(key: String?): DeviceProfile {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: GENERIC
        }
    }
}

/**
 * Result of classifying a BLE advertisement payload into a human-readable event.
 */
data class DetectedEventInfo(
    val eventLabel: String,
    val detail: String? = null,
    val protocolFields: List<Pair<String, String>> = emptyList(),
    val effectiveProfile: DeviceProfile = DeviceProfile.GENERIC
)

/**
 * Snapshot of a BLE advertisement payload captured from a ScanResult.
 */
data class BlePayloadSnapshot(
    val rawHex: String,
    val rawByteCount: Int,
    val advertisedName: String?,
    val advertiseFlags: Int,
    val txPowerLevel: Int,
    val serviceUuids: List<String>,
    val serviceData: Map<String, String>,
    val manufacturerData: Map<Int, String>
)

/**
 * Live record shown on the interactive Scanner page.
 */
data class BleDeviceRecord(
    val address: String,
    val name: String?,
    val broadcastCount: Long,
    val lastSeenEpochMs: Long,
    val firstSeenEpochMs: Long,
    val lastRssi: Int,
    val lastPayload: BlePayloadSnapshot? = null
) {
    val displayName: String
        get() = name?.takeIf { it.isNotBlank() } ?: "Unknown Device"
}

enum class ButtonActionType(
    val storageKey: String,
    val displayName: String,
    val shortLabel: String
) {
    NONE("none", "No Action", "None"),
    TOGGL_START("toggl_start", "Start Timer", "Start Timer"),
    TOGGL_STOP("toggl_stop", "Stop Timer", "Stop Timer");

    companion object {
        fun fromStorageKey(key: String?): ButtonActionType {
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: NONE
        }
    }
}

/**
 * Action bound to a specific button press event (e.g., Single Click, Double Click, Hold).
 */
data class ButtonActionConfig(
    val actionType: ButtonActionType = ButtonActionType.NONE,
    val togglDescription: String = "",
    val togglProjectId: Long? = null,
    val togglProjectName: String? = null,
    val togglTags: List<String> = emptyList(),
    val togglBillable: Boolean = false
) {
    fun summaryLabel(): String = when (actionType) {
        ButtonActionType.NONE -> "No action"
        ButtonActionType.TOGGL_STOP -> "Stop Toggl timer"
        ButtonActionType.TOGGL_START -> buildString {
            append("Start")
            val desc = togglDescription.trim()
            if (desc.isNotEmpty()) {
                append(": $desc")
                if (!togglProjectName.isNullOrBlank()) append(" ($togglProjectName)")
            } else if (!togglProjectName.isNullOrBlank()) {
                append(": $togglProjectName")
            } else {
                append(" Toggl timer")
            }
            if (togglTags.isNotEmpty()) {
                append(" [${togglTags.joinToString(", ")}]")
            }
            if (togglBillable) {
                append(" • Billable")
            }
        }
    }
}

/**
 * Returns the list of assignable press events for a given device profile and Flic 2 pairing state.
 */
fun availableTriggerEvents(deviceProfile: DeviceProfile, isFlic2Paired: Boolean): List<String> {
    return when {
        isFlic2Paired || deviceProfile == DeviceProfile.FLIC_BUTTON ->
            listOf("Single Click", "Double Click", "Hold", "Button Down", "Button Up")
        deviceProfile == DeviceProfile.SHELLY_BLU_BUTTON_1 ->
            listOf("Single Press", "Double Press", "Triple Press", "Long Press", "Hold Press")
        else ->
            listOf("Single Press", "Double Press", "Triple Press", "Long Press", "Hold Press", "Any Event")
    }
}

/**
 * A user-configured device rule monitored in the background (and re-armed on boot).
 */
data class WatchedDevice(
    val id: String,
    val label: String,
    val address: String,
    val name: String?,
    val deviceProfile: DeviceProfile = DeviceProfile.GENERIC,
    val isFlic2Paired: Boolean = false,
    val matchAddress: Boolean = true,
    val matchName: Boolean = false,
    val matchServiceDataUuid: Boolean = false,
    val serviceDataUuid: String? = null,
    val matchManufacturerId: Boolean = false,
    val manufacturerId: Int? = null,
    val useLowPowerScan: Boolean = true,
    val deduplicateBursts: Boolean = true,
    val notifyOnEvent: Boolean = false,
    val notifyIgnoreBeacons: Boolean = true,
    val eventActions: Map<String, ButtonActionConfig> = emptyMap(),
    val enabled: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() = label.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: address

    val activeActionCount: Int
        get() = eventActions.values.count { it.actionType != ButtonActionType.NONE }

    val hasTogglActions: Boolean
        get() = eventActions.values.any {
            it.actionType == ButtonActionType.TOGGL_START || it.actionType == ButtonActionType.TOGGL_STOP
        }

    fun hasValidFilter(): Boolean {
        if (isFlic2Paired) return address.isNotBlank()
        return (matchAddress && address.isNotBlank()) ||
            (matchName && !name.isNullOrBlank()) ||
            (matchServiceDataUuid && !serviceDataUuid.isNullOrBlank()) ||
            (matchManufacturerId && manufacturerId != null)
    }
}

data class RecordEventResult(
    val event: BleRecordedEvent,
    val isNewEvent: Boolean
)

/**
 * A recorded interaction/broadcast event captured for a watched device.
 */
data class BleRecordedEvent(
    val id: String,
    val watchedDeviceId: String,
    val deviceName: String,
    val deviceAddress: String,
    val deviceProfile: DeviceProfile = DeviceProfile.GENERIC,
    val timestampEpochMs: Long,
    val rssi: Int,
    val payload: BlePayloadSnapshot,
    val detectedEvent: String = "BLE Broadcast",
    val detectedEventDetail: String? = null,
    val actionSummary: String? = null,
    val duplicateCount: Int = 1,
    val source: String = "Background"
)

data class TogglWorkspace(
    val id: Long,
    val name: String
)

data class TogglProject(
    val id: Long,
    val workspaceId: Long,
    val name: String
)

data class TogglAccountConfig(
    val apiToken: String = "",
    val accountEmail: String? = null,
    val accountName: String? = null,
    val defaultWorkspaceId: Long? = null,
    val workspaces: List<TogglWorkspace> = emptyList(),
    val projects: List<TogglProject> = emptyList()
) {
    val isConfigured: Boolean
        get() = apiToken.isNotBlank() && defaultWorkspaceId != null
}

enum class TogglOpType {
    START_ENTRY,
    STOP_CURRENT
}

data class TogglQueuedOp(
    val opId: String,
    val type: TogglOpType,
    val workspaceId: Long,
    val description: String = "",
    val projectId: Long? = null,
    val tags: List<String> = emptyList(),
    val billable: Boolean = false,
    val startEpochMs: Long = 0L,
    val stopEpochMs: Long? = null
)

data class TogglSyncState(
    val isSyncing: Boolean = false,
    val lastSyncEpochMs: Long? = null,
    val lastMessage: String? = null,
    val lastError: String? = null,
    val activeLocalStartEpochMs: Long? = null,
    val activeLocalDescription: String? = null
)

data class BTHomeDecoded(
    val encrypted: Boolean,
    val triggerBased: Boolean,
    val packetId: Int?,
    val batteryPercent: Int?,
    val buttonEvents: List<String>,
    val hasExplicitNoneButton: Boolean,
    val deviceTypeId: Int?,
    val firmwareVersion: String?,
    val fields: List<Pair<String, String>>
) {
    fun primaryEventLabel(): String {
        return when {
            encrypted -> "Encrypted BTHome v2"
            buttonEvents.isNotEmpty() -> buttonEvents.joinToString(" + ")
            hasExplicitNoneButton || batteryPercent != null || deviceTypeId != null -> "Beacon / Status Update"
            else -> "BTHome v2 Broadcast"
        }
    }

    fun detailSummary(): String? {
        if (encrypted) return "AES-CCM encrypted payload (key required to decode press type)"
        val parts = mutableListOf<String>()
        if (packetId != null) parts.add("Pkt #$packetId")
        if (batteryPercent != null) parts.add("${batteryPercent}% bat")
        if (firmwareVersion != null) parts.add("FW $firmwareVersion")
        if (parts.isEmpty() && fields.isNotEmpty()) {
            parts.add(fields.take(2).joinToString(" • ") { "${it.first}: ${it.second}" })
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }
}
