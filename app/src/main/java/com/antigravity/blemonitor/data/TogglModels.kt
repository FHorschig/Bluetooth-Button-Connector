package com.antigravity.blemonitor.data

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

data class TogglStartRequest(
    val workspaceId: Long,
    val description: String,
    val projectId: Long?,
    val tags: List<String>,
    val billable: Boolean,
    val startEpochMs: Long,
    val stopEpochMs: Long? = null
)

data class MatchedBleEventInput(
    val rule: WatchedDevice,
    val deviceName: String?,
    val deviceAddress: String,
    val rssi: Int,
    val payload: BlePayloadSnapshot,
    val timestampEpochMs: Long,
    val source: String
)

data class Flic2EventInput(
    val rule: WatchedDevice,
    val buttonName: String?,
    val bdAddr: String,
    val eventLabel: String,
    val timestampEpochMs: Long,
    val batteryPercent: Int?,
    val batteryVoltage: Float?,
    val serialNumber: String?,
    val firmwareVersion: Int?,
    val pressCount: Int?,
    val wasQueued: Boolean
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
    private val isBeaconPayload: Boolean
        get() = hasExplicitNoneButton || batteryPercent != null || deviceTypeId != null

    fun primaryEventLabel(): String =
        when {
            encrypted -> "Encrypted BTHome v2"
            buttonEvents.isNotEmpty() -> buttonEvents.joinToString(" + ")
            isBeaconPayload -> "Beacon / Status Update"
            else -> "BTHome v2 Broadcast"
        }

    fun detailSummary(): String? {
        if (encrypted) return "AES-CCM encrypted payload (key required to decode press type)"
        val parts =
            listOfNotNull(
                packetId?.let { "Pkt #$it" },
                batteryPercent?.let { "$it% bat" },
                firmwareVersion?.let { "FW $it" }
            )
        if (parts.isNotEmpty()) return parts.joinToString(" • ")
        return fields.take(2)
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" • ") { "${it.first}: ${it.second}" }
    }
}
