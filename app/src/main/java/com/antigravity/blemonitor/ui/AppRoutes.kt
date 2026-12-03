package com.antigravity.blemonitor.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.ui.components.EnvironmentBannerCallbacks
import com.antigravity.blemonitor.ui.screens.ConfigureWatchCallbacks
import com.antigravity.blemonitor.ui.screens.ConfigureWatchEnvironment
import com.antigravity.blemonitor.ui.screens.ConfigureWatchInit
import com.antigravity.blemonitor.ui.screens.ConfigureWatchScreen
import com.antigravity.blemonitor.ui.screens.EventPayloadDetailScreen
import com.antigravity.blemonitor.ui.screens.EventsHomeCallbacks
import com.antigravity.blemonitor.ui.screens.EventsHomeScreen
import com.antigravity.blemonitor.ui.screens.ScannerCallbacks
import com.antigravity.blemonitor.ui.screens.ScannerScreen
import com.antigravity.blemonitor.ui.screens.TogglSettingsCallbacks
import com.antigravity.blemonitor.ui.screens.TogglSettingsScreen
import com.antigravity.blemonitor.ui.screens.WatchedDevicesCallbacks
import com.antigravity.blemonitor.ui.screens.WatchedDevicesScreen
import java.util.Locale

internal data class AppNavActions(
    val navigateTo: (AppScreen) -> Unit,
    val navigateBack: () -> Unit,
    val resetToWatched: () -> Unit,
    val startFlic2Pairing: () -> Unit,
    val envCallbacks: EnvironmentBannerCallbacks
)

@Composable
internal fun EventsRoute(
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    EventsHomeScreen(
        state = state,
        callbacks =
            EventsHomeCallbacks(
                onOpenScanner = { nav.navigateTo(AppScreen.Scanner) },
                onOpenWatched = { nav.navigateTo(AppScreen.WatchedDevices) },
                onPairFlic2 = nav.startFlic2Pairing,
                onOpenTogglSettings = { nav.navigateTo(AppScreen.TogglSettings) },
                onSyncTogglNow = viewModel.toggl::triggerSyncNow,
                onEventClick = { nav.navigateTo(AppScreen.EventDetail(it.id)) },
                onClearEvents = viewModel::clearRecordedEvents,
                envCallbacks = nav.envCallbacks
            )
    )
}

@Composable
internal fun EventDetailRoute(
    screen: AppScreen.EventDetail,
    state: BleMonitorUiState,
    nav: AppNavActions
) {
    val event = state.events.firstOrNull { it.id == screen.eventId }
    val profile =
        event?.let { ev ->
            state.watchedDevices.firstOrNull { it.id == ev.watchedDeviceId }?.deviceProfile
                ?: ev.deviceProfile
        } ?: DeviceProfile.GENERIC
    EventPayloadDetailScreen(event, profile, state.nowEpochMs, nav.navigateBack)
}

@Composable
internal fun TogglSettingsRoute(
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    TogglSettingsScreen(
        state = state,
        callbacks =
            TogglSettingsCallbacks(
                onBack = nav.navigateBack,
                onConnectAccount = viewModel.toggl::connectAccount,
                onSelectWorkspace = viewModel.toggl::selectWorkspace,
                onDisconnectAccount = viewModel.toggl::disconnectAccount,
                onSyncNow = viewModel.toggl::triggerSyncNow,
                onClearQueue = viewModel.toggl::clearQueue
            )
    )
}

@Composable
internal fun ScannerRoute(
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    DisposableEffect(Unit) { onDispose { viewModel.scan.stop() } }
    ScannerScreen(
        state = state,
        callbacks =
            ScannerCallbacks(
                onBack = nav.navigateBack,
                onToggleScan = {
                    when {
                        !state.hasScanPermission -> nav.envCallbacks.onRequestPermissions()
                        !state.isBluetoothEnabled -> nav.envCallbacks.onRequestEnableBluetooth()
                        else -> viewModel.scan.toggle()
                    }
                },
                onPairFlic2 = nav.startFlic2Pairing,
                onClearScan = viewModel.scan::clearResults,
                onSearchChanged = viewModel.scan::onSearchQueryChanged,
                onSortSelected = viewModel.scan::onSortOptionSelected,
                onDeviceSelected = { record ->
                    val existing =
                        state.watchedDevices.firstOrNull {
                            it.address.equals(record.address, ignoreCase = true)
                        }
                    nav.navigateTo(
                        AppScreen.ConfigureWatch(
                            existing?.id,
                            record.address,
                            record.name,
                            record.lastPayload
                        )
                    )
                },
                envCallbacks = nav.envCallbacks
            )
    )
}

@Composable
internal fun ConfigureWatchRoute(
    screen: AppScreen.ConfigureWatch,
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    val existing =
        screen.existingWatchId?.let { id ->
            state.watchedDevices.firstOrNull { it.id == id }
        }
    val flicStatus = state.flic2Statuses[screen.initialAddress.trim().uppercase(Locale.US)]
    ConfigureWatchScreen(
        init =
            ConfigureWatchInit(
                existing = existing,
                initialAddress = screen.initialAddress,
                initialName = screen.initialName,
                initialPayload = screen.initialPayload
            ),
        env =
            ConfigureWatchEnvironment(
                flicStatus,
                state.togglConfig,
                state.hasNotificationPermission
            ),
        callbacks =
            ConfigureWatchCallbacks(
                onRequestNotificationPermission = nav.envCallbacks.onRequestNotificationPermission,
                onPairFlic2 = nav.startFlic2Pairing,
                onOpenTogglSettings = { nav.navigateTo(AppScreen.TogglSettings) },
                onTestTogglStart = viewModel.toggl::testStart,
                onTestTogglStop = viewModel.toggl::testStop,
                onBack = nav.navigateBack,
                onSave = { watched ->
                    viewModel.saveWatchedDevice(watched)
                    nav.resetToWatched()
                },
                onDelete = { id ->
                    viewModel.deleteWatchedDevice(id)
                    nav.navigateBack()
                }
            )
    )
}

@Composable
internal fun WatchedDevicesRoute(
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    WatchedDevicesScreen(
        state = state,
        callbacks =
            WatchedDevicesCallbacks(
                onBack = nav.navigateBack,
                onOpenScanner = { nav.navigateTo(AppScreen.Scanner) },
                onPairFlic2 = nav.startFlic2Pairing,
                onOpenTogglSettings = { nav.navigateTo(AppScreen.TogglSettings) },
                onToggleEnabled = viewModel::toggleWatchedDeviceEnabled,
                onEditDevice = { watched ->
                    nav.navigateTo(
                        AppScreen.ConfigureWatch(watched.id, watched.address, watched.name)
                    )
                },
                onDeleteDevice = viewModel::deleteWatchedDevice,
                onRearmScans = viewModel::syncBackgroundScans,
                envCallbacks = nav.envCallbacks
            )
    )
}
