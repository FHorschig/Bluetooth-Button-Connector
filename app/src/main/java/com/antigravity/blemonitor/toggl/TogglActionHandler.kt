package com.antigravity.blemonitor.toggl

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.TogglStartRequest
import com.antigravity.blemonitor.data.WatchedDevice
import java.util.Locale

/**
 * Resolves per-button-press action bindings on a [WatchedDevice] and executes offline-first
 * Toggl Track timer start/stop operations.
 */
object TogglActionHandler {
    // Keep Shelly "Hold Press" (0x80) and "Long Press" (0x04) distinct so holding an
    // SBBT-002C doesn't fire a Long Press action twice (on hold AND on release).
    private val EVENT_ALIASES: Map<String, List<String>> =
        mapOf(
            "single click" to listOf("Single Press"),
            "single press" to listOf("Single Press", "Single Click"),
            "press" to listOf("Single Press", "Single Click"),
            "double click" to listOf("Double Press"),
            "double press" to listOf("Double Click"),
            "hold" to listOf("Long Press"),
            "long press" to listOf("Hold"),
            "hold press (legacy)" to listOf("Hold Press")
        )

    private val RAW_EDGE_EVENTS = setOf("button down", "button up")

    fun resolveActionConfig(
        rule: WatchedDevice,
        detectedEvent: String
    ): ButtonActionConfig? {
        if (rule.eventActions.isEmpty()) return null
        findActiveBinding(rule, detectedEvent)?.let { return it }

        val aliases = EVENT_ALIASES[detectedEvent.lowercase(Locale.US)].orEmpty()
        for (alias in aliases) {
            findActiveBinding(rule, alias)?.let { return it }
        }
        return resolveWildcardBinding(rule, detectedEvent)
    }

    fun handleEvent(
        context: Context,
        rule: WatchedDevice,
        event: BleRecordedEvent
    ): String? {
        val actionConfig = resolveActionConfig(rule, event.detectedEvent) ?: return null
        val store = TogglQueueStore.getInstance(context)
        val workspaceId =
            resolveConfiguredWorkspaceId(store)
                ?: return "Toggl not configured (add API token)"
        val syncSuffix = if (isNetworkAvailable(context)) "syncing" else "offline, queued"
        return dispatchAction(context, store, workspaceId, actionConfig, event to syncSuffix)
    }

    private fun resolveConfiguredWorkspaceId(store: TogglQueueStore): Long? {
        val config = store.getConfig()
        return if (config.isConfigured) config.defaultWorkspaceId else null
    }

    private fun dispatchAction(
        context: Context,
        store: TogglQueueStore,
        workspaceId: Long,
        actionConfig: ButtonActionConfig,
        eventAndSuffix: Pair<BleRecordedEvent, String>
    ): String? =
        when (actionConfig.actionType) {
            ButtonActionType.NONE -> null
            ButtonActionType.TOGGL_START ->
                enqueueStartAction(context, store, workspaceId, actionConfig, eventAndSuffix)
            ButtonActionType.TOGGL_STOP ->
                enqueueStopAction(
                    context,
                    store,
                    workspaceId,
                    eventAndSuffix.first.timestampEpochMs,
                    eventAndSuffix.second
                )
        }

    private fun findActiveBinding(
        rule: WatchedDevice,
        key: String
    ): ButtonActionConfig? =
        rule.eventActions.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            ?.value?.takeIf { it.actionType != ButtonActionType.NONE }

    private fun resolveWildcardBinding(
        rule: WatchedDevice,
        detectedEvent: String
    ): ButtonActionConfig? {
        val lower = detectedEvent.lowercase(Locale.US)
        if (lower in RAW_EDGE_EVENTS || lower.startsWith("beacon")) return null
        return findActiveBinding(rule, "Any Event")
    }

    private fun enqueueStartAction(
        context: Context,
        store: TogglQueueStore,
        workspaceId: Long,
        actionConfig: ButtonActionConfig,
        eventAndSuffix: Pair<BleRecordedEvent, String>
    ): String {
        val (event, syncSuffix) = eventAndSuffix
        val desc = actionConfig.togglDescription.trim()
        store.enqueueStart(
            TogglStartRequest(
                workspaceId = workspaceId,
                description = desc,
                projectId = actionConfig.togglProjectId,
                tags = actionConfig.togglTags,
                billable = actionConfig.togglBillable,
                startEpochMs = event.timestampEpochMs
            )
        )
        TogglSyncWorker.scheduleSync(context)
        val label = desc.ifBlank { actionConfig.togglProjectName ?: "timer" }
        val tagSuffix =
            if (actionConfig.togglTags.isNotEmpty()) {
                " [${actionConfig.togglTags.joinToString(", ")}]"
            } else {
                ""
            }
        return "Toggl: Started '$label'$tagSuffix ($syncSuffix)"
    }

    private fun enqueueStopAction(
        context: Context,
        store: TogglQueueStore,
        workspaceId: Long,
        stopEpochMs: Long,
        syncSuffix: String
    ): String {
        val elapsedSec = store.enqueueStop(workspaceId, stopEpochMs)
        TogglSyncWorker.scheduleSync(context)
        return if (elapsedSec != null) {
            "Toggl: Stopped (${TogglQueueReducer.formatDurationBrief(elapsedSec)}, $syncSuffix)"
        } else {
            "Toggl: Stop tracking ($syncSuffix)"
        }
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val cm =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
