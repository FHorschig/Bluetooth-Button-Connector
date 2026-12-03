package com.antigravity.blemonitor.toggl

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.WatchedDevice

/**
 * Resolves per-button-press action bindings on a [WatchedDevice] and executes offline-first
 * Toggl Track timer start/stop operations with per-press description, project, tags, and billable params.
 */
object TogglActionHandler {

    /**
     * Finds the [ButtonActionConfig] assigned to [detectedEvent] on [rule], supporting
     * exact case-insensitive matches, press/click synonyms (e.g. Hold <-> Long Press),
     * and the optional "Any Event" fallback (excluding periodic beacons).
     */
    fun resolveActionConfig(
        rule: WatchedDevice,
        detectedEvent: String
    ): ButtonActionConfig? {
        if (rule.eventActions.isEmpty()) return null

        fun findKey(key: String): ButtonActionConfig? {
            return rule.eventActions.entries.firstOrNull {
                it.key.equals(key, ignoreCase = true)
            }?.value?.takeIf { it.actionType != ButtonActionType.NONE }
        }

        // 1. Direct match
        findKey(detectedEvent)?.let { return it }

        // 2. Synonyms across button families / firmware variants
        // Note: Keep Shelly "Hold Press" (0x80) and "Long Press" (0x04) distinct so holding an
        // SBBT-002C doesn't accidentally fire a Long Press action twice (on hold AND on release).
        val aliases = when {
            detectedEvent.equals("Single Click", ignoreCase = true) -> listOf("Single Press")
            detectedEvent.equals("Single Press", ignoreCase = true) ||
                detectedEvent.equals("Press", ignoreCase = true) -> listOf("Single Press", "Single Click")
            detectedEvent.equals("Double Click", ignoreCase = true) -> listOf("Double Press")
            detectedEvent.equals("Double Press", ignoreCase = true) -> listOf("Double Click")
            detectedEvent.equals("Hold", ignoreCase = true) -> listOf("Long Press")
            detectedEvent.equals("Long Press", ignoreCase = true) -> listOf("Hold")
            detectedEvent.equals("Hold Press (Legacy)", ignoreCase = true) -> listOf("Hold Press")
            else -> emptyList()
        }
        for (alias in aliases) {
            findKey(alias)?.let { return it }
        }

        // 3. Wildcard fallback (never trigger on periodic beacons or raw Button Down/Up edges)
        val isRawEdge = detectedEvent.equals("Button Down", ignoreCase = true) ||
            detectedEvent.equals("Button Up", ignoreCase = true)
        if (!isRawEdge && !detectedEvent.startsWith("Beacon", ignoreCase = true)) {
            findKey("Any Event")?.let { return it }
        }

        return null
    }

    fun handleEvent(
        context: Context,
        rule: WatchedDevice,
        event: BleRecordedEvent
    ): String? {
        val actionConfig = resolveActionConfig(rule, event.detectedEvent) ?: return null

        val store = TogglQueueStore.getInstance(context)
        val config = store.getConfig()
        val workspaceId = config.defaultWorkspaceId
        if (!config.isConfigured || workspaceId == null) {
            return "Toggl not configured (add API token)"
        }

        val online = isNetworkAvailable(context)
        val syncSuffix = if (online) "syncing" else "offline, queued"

        return when (actionConfig.actionType) {
            ButtonActionType.NONE -> null

            ButtonActionType.TOGGL_START -> {
                val desc = actionConfig.togglDescription.trim()
                store.enqueueStart(
                    workspaceId = workspaceId,
                    description = desc,
                    projectId = actionConfig.togglProjectId,
                    tags = actionConfig.togglTags,
                    billable = actionConfig.togglBillable,
                    startEpochMs = event.timestampEpochMs
                )
                TogglSyncWorker.scheduleSync(context)
                val label = desc.ifBlank { actionConfig.togglProjectName ?: "timer" }
                val tagSuffix = if (actionConfig.togglTags.isNotEmpty()) {
                    " [${actionConfig.togglTags.joinToString(", ")}]"
                } else ""
                "Toggl: Started '$label'$tagSuffix ($syncSuffix)"
            }

            ButtonActionType.TOGGL_STOP -> {
                val elapsedSec = store.enqueueStop(
                    workspaceId = workspaceId,
                    stopEpochMs = event.timestampEpochMs
                )
                TogglSyncWorker.scheduleSync(context)
                if (elapsedSec != null) {
                    val dur = TogglQueueReducer.formatDurationBrief(elapsedSec)
                    "Toggl: Stopped ($dur, $syncSuffix)"
                } else {
                    "Toggl: Stop tracking ($syncSuffix)"
                }
            }
        }
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
