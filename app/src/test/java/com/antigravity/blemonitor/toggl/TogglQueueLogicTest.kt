package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.WatchedDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TogglQueueLogicTest {

    private val base = 1_764_580_000_000L // 2025-12-01T09:06:40Z

    @Test
    fun singlePressThenLongPressOfflineCollapsesIntoCompletedEntry() {
        val startOp = TogglQueuedOp(
            opId = "op-1",
            type = TogglOpType.START_ENTRY,
            workspaceId = 100L,
            description = "Teaching",
            startEpochMs = base
        )
        val q1 = TogglQueueReducer.applyStart(emptyList(), startOp)
        assertEquals(1, q1.size)
        assertNull(q1[0].stopEpochMs)

        // Long press 15m 30s later while still offline
        val stopOutcome = TogglQueueReducer.applyStop(q1, 100L, base + 930_000L)
        assertEquals(1, stopOutcome.updatedQueue.size)
        assertEquals(930L, stopOutcome.closedLocalEntryDurationSec)
        assertEquals(base + 930_000L, stopOutcome.updatedQueue[0].stopEpochMs)
    }

    @Test
    fun secondSinglePressOfflineClosesFirstEntryAndStartsNewOne() {
        val op1 = TogglQueuedOp(
            opId = "op-1",
            type = TogglOpType.START_ENTRY,
            workspaceId = 100L,
            description = "Session",
            startEpochMs = base
        )
        val op2 = TogglQueuedOp(
            opId = "op-2",
            type = TogglOpType.START_ENTRY,
            workspaceId = 100L,
            description = "Session",
            startEpochMs = base + 600_000L // +10 min
        )

        val q1 = TogglQueueReducer.applyStart(emptyList(), op1)
        val q2 = TogglQueueReducer.applyStart(q1, op2)
        assertEquals(2, q2.size)
        assertEquals(base + 600_000L, q2[0].stopEpochMs)
        assertNull(q2[1].stopEpochMs)

        // Long press 5 minutes after second press
        val stopOutcome = TogglQueueReducer.applyStop(q2, 100L, base + 900_000L)
        assertEquals(2, stopOutcome.updatedQueue.size)
        assertEquals(300L, stopOutcome.closedLocalEntryDurationSec)
        assertEquals(base + 600_000L, stopOutcome.updatedQueue[0].stopEpochMs)
        assertEquals(base + 900_000L, stopOutcome.updatedQueue[1].stopEpochMs)
    }

    @Test
    fun longPressWithEmptyQueueEnqueuesRemoteStopAtExactTimestamp() {
        val outcome = TogglQueueReducer.applyStop(emptyList(), 100L, base + 120_000L, opId = "stop-1")
        assertNull(outcome.closedLocalEntryDurationSec)
        assertEquals(1, outcome.updatedQueue.size)
        assertEquals(TogglOpType.STOP_CURRENT, outcome.updatedQueue[0].type)
        assertEquals(base + 120_000L, outcome.updatedQueue[0].stopEpochMs)

        // Second redundant stop while offline should not duplicate STOP_CURRENT
        val outcome2 = TogglQueueReducer.applyStop(outcome.updatedQueue, 100L, base + 130_000L, opId = "stop-2")
        assertEquals(1, outcome2.updatedQueue.size)
        assertEquals(base + 120_000L, outcome2.updatedQueue[0].stopEpochMs)
    }

    @Test
    fun resolvesPerPressButtonActionsWithDistinctProjectAndTags() {
        val teachingCfg = ButtonActionConfig(
            actionType = ButtonActionType.TOGGL_START,
            togglDescription = "Teaching",
            togglProjectId = 11L,
            togglProjectName = "Classes",
            togglTags = listOf("teaching", "live")
        )
        val adminCfg = ButtonActionConfig(
            actionType = ButtonActionType.TOGGL_START,
            togglDescription = "Admin",
            togglProjectId = 22L,
            togglProjectName = "Ops",
            togglTags = listOf("admin"),
            togglBillable = true
        )
        val stopCfg = ButtonActionConfig(actionType = ButtonActionType.TOGGL_STOP)

        val rule = WatchedDevice(
            id = "flic-1",
            label = "Desk Flic",
            address = "AA:BB:CC:DD:EE:FF",
            name = "Flic 2",
            deviceProfile = DeviceProfile.FLIC_BUTTON,
            isFlic2Paired = true,
            eventActions = mapOf(
                "Single Click" to teachingCfg,
                "Double Click" to adminCfg,
                "Hold" to stopCfg
            )
        )

        assertEquals(teachingCfg, TogglActionHandler.resolveActionConfig(rule, "Single Click"))
        assertEquals(adminCfg, TogglActionHandler.resolveActionConfig(rule, "Double Click"))
        assertEquals(stopCfg, TogglActionHandler.resolveActionConfig(rule, "Hold"))
        // Synonym fallback works if Shelly-style event name hits a Flic binding or vice versa
        assertEquals(stopCfg, TogglActionHandler.resolveActionConfig(rule, "Long Press"))
        assertNull(TogglActionHandler.resolveActionConfig(rule, "Triple Press"))
        assertNull(TogglActionHandler.resolveActionConfig(rule, "Beacon / Status Update"))
    }

    @Test
    fun shellyHoldPressAndLongPressRemainDistinct() {
        val stopCfg = ButtonActionConfig(actionType = ButtonActionType.TOGGL_STOP)
        val longOnlyRule = WatchedDevice(
            id = "shelly-1",
            label = "Shelly",
            address = "AA:BB:CC:DD:EE:01",
            name = "SBBT-002C",
            deviceProfile = DeviceProfile.SHELLY_BLU_BUTTON_1,
            eventActions = mapOf("Long Press" to stopCfg)
        )
        assertEquals(stopCfg, TogglActionHandler.resolveActionConfig(longOnlyRule, "Long Press"))
        // Must NOT double-trigger when SBBT-002C emits Hold Press (0x80) before Long Press (0x04)
        assertNull(TogglActionHandler.resolveActionConfig(longOnlyRule, "Hold Press"))

        val holdOnlyRule = longOnlyRule.copy(eventActions = mapOf("Hold Press" to stopCfg))
        assertEquals(stopCfg, TogglActionHandler.resolveActionConfig(holdOnlyRule, "Hold Press"))
        assertEquals(stopCfg, TogglActionHandler.resolveActionConfig(holdOnlyRule, "Hold Press (Legacy)"))
        assertNull(TogglActionHandler.resolveActionConfig(holdOnlyRule, "Long Press"))
    }

    @Test
    fun wildcardAnyEventMatchesNonBeaconsAndSkipsRawEdges() {
        val startCfg = ButtonActionConfig(
            actionType = ButtonActionType.TOGGL_START,
            togglDescription = "Ping"
        )
        val rule = WatchedDevice(
            id = "gen-1",
            label = "Generic",
            address = "11:22:33:44:55:66",
            name = null,
            deviceProfile = DeviceProfile.GENERIC,
            eventActions = mapOf("Any Event" to startCfg)
        )
        assertEquals(startCfg, TogglActionHandler.resolveActionConfig(rule, "Triple Press"))
        assertNull(TogglActionHandler.resolveActionConfig(rule, "Beacon / Status Update"))
        assertNull(TogglActionHandler.resolveActionConfig(rule, "Button Down"))
        assertNull(TogglActionHandler.resolveActionConfig(rule, "Button Up"))
    }

    @Test
    fun formatsUtcIsoAndBriefDurationsAccurately() {
        assertEquals("2025-12-01T09:06:40Z", TogglApiClient.formatIsoUtc(base))
        assertEquals(base, TogglApiClient.parseIsoUtc("2025-12-01T09:06:40Z"))
        assertEquals("45s", TogglQueueReducer.formatDurationBrief(45L))
        assertEquals("12m 5s", TogglQueueReducer.formatDurationBrief(725L))
        assertEquals("1h 15m", TogglQueueReducer.formatDurationBrief(4500L))
    }
}
