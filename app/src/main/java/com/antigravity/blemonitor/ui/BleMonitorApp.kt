package com.antigravity.blemonitor.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.antigravity.blemonitor.ui.components.EnvironmentBannerCallbacks
import com.antigravity.blemonitor.ui.components.Flic2PairingDialog
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun BleMonitorApp(
    viewModel: BleMonitorViewModel,
    pendingOpenEventId: MutableStateFlow<String?>
) {
    val state by viewModel.uiState.collectAsState()
    val backStack = remember { mutableStateListOf<AppScreen>(AppScreen.Events) }
    var showFlicPairingDialog by remember { mutableStateOf(false) }

    AppSideEffects(viewModel, state, pendingOpenEventId, backStack) {
        showFlicPairingDialog = false
    }
    val envCallbacks = rememberEnvironmentLaunchers(viewModel)
    val nav =
        rememberNavActions(
            viewModel = viewModel,
            state = state,
            backStack = backStack,
            envCallbacks = envCallbacks,
            onShowPairing = { showFlicPairingDialog = true }
        )
    BackHandler(enabled = backStack.size > 1) { nav.navigateBack() }

    AppScreenHost(currentScreen = backStack.last(), state = state, viewModel = viewModel, nav = nav)

    if (showFlicPairingDialog) {
        Flic2PairingDialog(
            scanState = state.flic2ScanState,
            onRetry = { viewModel.flic.startPairing() },
            onCancel = {
                showFlicPairingDialog = false
                viewModel.flic.stopPairing()
            }
        )
    }
}

@Composable
private fun AppSideEffects(
    viewModel: BleMonitorViewModel,
    state: BleMonitorUiState,
    pendingOpenEventId: MutableStateFlow<String?>,
    backStack: SnapshotStateList<AppScreen>,
    onDismissPairing: () -> Unit
) {
    val openEventId by pendingOpenEventId.collectAsState()
    LaunchedEffect(openEventId) {
        val targetId = openEventId
        if (!targetId.isNullOrBlank()) {
            viewModel.scan.stop()
            backStack.clear()
            backStack.add(AppScreen.Events)
            backStack.add(AppScreen.EventDetail(targetId))
            pendingOpenEventId.value = null
        }
    }
    LaunchedEffect(state.flic2ScanState.pairedWatchId) {
        val pairedId = state.flic2ScanState.pairedWatchId
        if (pairedId.isNullOrBlank()) return@LaunchedEffect
        onDismissPairing()
        val watched =
            state.watchedDevices.firstOrNull { it.id == pairedId }
                ?: viewModel.storage.getWatchedById(pairedId)
        viewModel.flic.clearScanResult()
        if (watched != null) {
            backStack.clear()
            backStack.add(AppScreen.Events)
            backStack.add(AppScreen.WatchedDevices)
            backStack.add(AppScreen.ConfigureWatch(watched.id, watched.address, watched.name))
        }
    }
}

@Composable
private fun rememberEnvironmentLaunchers(
    viewModel: BleMonitorViewModel
): EnvironmentBannerCallbacks {
    val permLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { viewModel.refreshEnvironmentState() }
    val notifLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { viewModel.refreshEnvironmentState() }
    val btLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { viewModel.refreshEnvironmentState() }

    return EnvironmentBannerCallbacks(
        onRequestPermissions = {
            permLauncher.launch(viewModel.scannerManager.requiredPermissions())
        },
        onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.refreshEnvironmentState()
            }
        },
        onRequestEnableBluetooth = {
            btLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
    )
}

@Composable
private fun rememberNavActions(
    viewModel: BleMonitorViewModel,
    state: BleMonitorUiState,
    backStack: SnapshotStateList<AppScreen>,
    envCallbacks: EnvironmentBannerCallbacks,
    onShowPairing: () -> Unit
): AppNavActions =
    AppNavActions(
        navigateTo = { screen ->
            stopScannerIfActive(backStack, viewModel)
            backStack.add(screen)
        },
        navigateBack = {
            stopScannerIfActive(backStack, viewModel)
            if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        },
        resetToWatched = {
            backStack.clear()
            backStack.add(AppScreen.Events)
            backStack.add(AppScreen.WatchedDevices)
        },
        startFlic2Pairing = { launchFlicPairing(state, envCallbacks, viewModel, onShowPairing) },
        envCallbacks = envCallbacks
    )

private fun stopScannerIfActive(
    backStack: SnapshotStateList<AppScreen>,
    viewModel: BleMonitorViewModel
) {
    if (backStack.lastOrNull() is AppScreen.Scanner) viewModel.scan.stop()
}

private fun launchFlicPairing(
    state: BleMonitorUiState,
    envCallbacks: EnvironmentBannerCallbacks,
    viewModel: BleMonitorViewModel,
    onShowPairing: () -> Unit
) {
    when {
        !state.hasScanPermission || !state.hasConnectPermission ->
            envCallbacks.onRequestPermissions()
        !state.isBluetoothEnabled -> envCallbacks.onRequestEnableBluetooth()
        else -> {
            onShowPairing()
            viewModel.flic.startPairing()
        }
    }
}

@Composable
private fun AppScreenHost(
    currentScreen: AppScreen,
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    when (currentScreen) {
        is AppScreen.Events -> EventsRoute(state, viewModel, nav)
        is AppScreen.EventDetail -> EventDetailRoute(currentScreen, state, nav)
        is AppScreen.Scanner -> ScannerRoute(state, viewModel, nav)
        else -> SecondaryScreenHost(currentScreen, state, viewModel, nav)
    }
}

@Composable
private fun SecondaryScreenHost(
    currentScreen: AppScreen,
    state: BleMonitorUiState,
    viewModel: BleMonitorViewModel,
    nav: AppNavActions
) {
    when (currentScreen) {
        is AppScreen.ConfigureWatch -> ConfigureWatchRoute(currentScreen, state, viewModel, nav)
        is AppScreen.WatchedDevices -> WatchedDevicesRoute(state, viewModel, nav)
        is AppScreen.TogglSettings -> TogglSettingsRoute(state, viewModel, nav)
        else -> EventsRoute(state, viewModel, nav)
    }
}
