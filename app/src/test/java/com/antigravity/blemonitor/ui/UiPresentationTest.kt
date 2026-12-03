package com.antigravity.blemonitor.ui

import com.antigravity.blemonitor.data.BleDeviceRecord
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.flic.Flic2ConnectionState
import com.antigravity.blemonitor.ui.presentation.UiFormatters
import com.antigravity.blemonitor.ui.screens.ConfigureWatchFormLogic
import com.antigravity.blemonitor.ui.screens.ConfigureWatchInit
import com.antigravity.blemonitor.ui.screens.WatchFormValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class UiPresentationTest {
    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    @Test
    fun scanSnapshotReducerFiltersSortsAndCountsActiveDevices() {
        val records =
            listOf(
                BleDeviceRecord("AA:01", "Beta", 5L, 95_000L, 1_000L, -70),
                BleDeviceRecord("AA:02", "Alpha", 20L, 50_000L, 1_000L, -45)
            )
        val bySignal =
            ScanSnapshotReducer.buildSnapshot(
                records,
                searchQuery = "",
                sortOption = DeviceSortOption.STRONGEST_SIGNAL,
                nowEpochMs = 100_000L
            )
        assertEquals(listOf("AA:02", "AA:01"), bySignal.devices.map { it.address })
        assertEquals(25L, bySignal.totalBroadcasts)
        assertEquals(1, bySignal.activeRecentlyCount)

        val filtered =
            ScanSnapshotReducer.buildSnapshot(
                records,
                searchQuery = "beta",
                sortOption = DeviceSortOption.NAME,
                nowEpochMs = 100_000L
            )
        assertEquals(listOf("AA:01"), filtered.devices.map { it.address })
    }

    @Test
    fun formatsCombinedMonitorSummaryAndManufacturerIds() {
        val flic = WatchedDevice("f1", "Desk", "AA:BB", "Flic 2", DeviceProfile.FLIC_BUTTON, true)
        val status =
            Flic2ButtonStatus(
                "AA:BB",
                "Flic 2",
                null,
                null,
                Flic2ConnectionState.READY,
                90,
                null,
                null
            )
        val uiState =
            BleMonitorUiState(
                watchedDevices = listOf(flic),
                flic2Statuses = mapOf("AA:BB" to status),
                isBluetoothEnabled = true,
                hasScanPermission = true,
                hasConnectPermission = true
            )
        val (active, summary) = UiFormatters.formatCombinedMonitorSummary(uiState)
        assertTrue(active)
        assertEquals("Flic 2: 1/1 connected", summary)
        assertEquals(0x0BA9, UiFormatters.parseManufacturerId("0x0BA9"))
        assertEquals(2985, UiFormatters.parseManufacturerId("2985"))
        assertNull(UiFormatters.parseManufacturerId(""))
    }

    @Test
    fun formatsTogglStatusAndQueuedOpLabels() {
        val op =
            TogglQueuedOp(
                "1",
                TogglOpType.START_ENTRY,
                1L,
                "Code",
                startEpochMs = 0L,
                stopEpochMs = 65_000L
            )
        assertEquals("Completed Entry: Code (1m 5s)", UiFormatters.formatQueuedOpTitle(op))
        assertEquals("0 → 65000", UiFormatters.formatQueuedOpDetail(op) { it.toString() })

        val uiState =
            BleMonitorUiState(
                togglConfig = TogglAccountConfig(apiToken = "t", defaultWorkspaceId = 1L),
                togglQueue = listOf(op)
            )
        assertEquals("1 entry queued for sync", UiFormatters.formatTogglStatusSubtitle(uiState))
    }

    @Test
    fun configureWatchFormValidatesFiltersAndBuildsDevice() {
        val init = ConfigureWatchInit(null, "aa:bb:cc:dd:ee:ff", "SBBT-002C", null)
        val initial = ConfigureWatchFormLogic.createInitial(init)
        assertEquals(DeviceProfile.SHELLY_BLU_BUTTON_1, initial.selectedProfile)

        val invalid =
            ConfigureWatchFormLogic.validateAndBuild(
                init,
                initial.copy(matchAddress = false)
            )
        assertTrue(invalid is WatchFormValidation.Invalid)

        val withAction =
            ConfigureWatchFormLogic.updateEventAction(
                initial,
                "Single Press",
                ButtonActionConfig(ButtonActionType.TOGGL_START, togglDescription = " Focus ")
            )
        val valid =
            ConfigureWatchFormLogic.validateAndBuild(init, withAction, { 123L }, { "id-1" })
                as WatchFormValidation.Valid
        assertEquals("AA:BB:CC:DD:EE:FF", valid.device.address)
        assertEquals("Focus", valid.device.eventActions["Single Press"]?.togglDescription)
    }
}
