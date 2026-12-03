package com.antigravity.blemonitor.flic

import android.content.Context
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.Flic2EventInput
import com.antigravity.blemonitor.data.MonitorStorage
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.toggl.TogglActionHandler
import io.flic.flic2libandroid.Flic2Button
import java.util.Locale

internal data class Flic2DispatchRequest(
    val button: Flic2Button,
    val wasQueued: Boolean,
    val eventTimestampMs: Long,
    val eventLabel: String,
    val onlyIfActionAssigned: Boolean
)

/**
 * Routes authenticated Flic 2 click and press/release edge events into storage,
 * Toggl actions, and brief notifications.
 */
internal object Flic2EventDispatcher {
    fun hasExplicitBinding(
        rule: WatchedDevice,
        eventLabel: String
    ): Boolean =
        rule.eventActions.entries.any { (key, cfg) ->
            key.equals(eventLabel, ignoreCase = true) && cfg.actionType != ButtonActionType.NONE
        }

    fun dispatch(
        context: Context,
        request: Flic2DispatchRequest,
        onAfterDispatch: () -> Unit
    ) {
        val storage = MonitorStorage.getInstance(context)
        val addr = request.button.bdAddr.trim().uppercase(Locale.US)
        val rule = resolveActiveRule(storage, addr, request) ?: return

        val recorded = storage.recordFlic2Event(buildEventInput(rule, addr, request))
        val finalEvent = executeActions(context, storage, rule, recorded)
        if (EventNotifier.shouldNotify(rule, finalEvent.detectedEvent, isNewEvent = true)) {
            EventNotifier.showEventNotification(context, rule, finalEvent)
        }
        onAfterDispatch()
    }

    private fun resolveActiveRule(
        storage: MonitorStorage,
        addr: String,
        request: Flic2DispatchRequest
    ): WatchedDevice? {
        val rule = storage.getWatchedByAddress(addr)?.takeIf { it.enabled } ?: return null
        val allowed = !request.onlyIfActionAssigned || hasExplicitBinding(rule, request.eventLabel)
        return if (allowed) rule else null
    }

    private fun executeActions(
        context: Context,
        storage: MonitorStorage,
        rule: WatchedDevice,
        recorded: BleRecordedEvent
    ): BleRecordedEvent {
        val actionSummary = TogglActionHandler.handleEvent(context, rule, recorded)
        if (actionSummary.isNullOrBlank()) return recorded
        return storage.attachActionSummary(recorded.id, actionSummary) ?: recorded
    }

    private fun buildEventInput(
        rule: WatchedDevice,
        addr: String,
        request: Flic2DispatchRequest
    ): Flic2EventInput {
        val btn = request.button
        val epochMs =
            Flic2TimeUtil.resolveEventEpochMs(
                nowEpochMs = System.currentTimeMillis(),
                readyTimestampMs = btn.readyTimestamp,
                eventTimestampMs = request.eventTimestampMs,
                wasQueued = request.wasQueued
            )
        val battery = runCatching { btn.lastKnownBatteryLevel }.getOrNull()
        return Flic2EventInput(
            rule = rule,
            buttonName = btn.name,
            bdAddr = addr,
            eventLabel = request.eventLabel,
            timestampEpochMs = epochMs,
            batteryPercent = battery?.estimatedPercentage,
            batteryVoltage = battery?.voltage,
            serialNumber = runCatching { btn.serialNumber }.getOrNull(),
            firmwareVersion = runCatching { btn.firmwareVersion }.getOrNull(),
            pressCount = runCatching { btn.pressCount }.getOrNull(),
            wasQueued = request.wasQueued
        )
    }
}
