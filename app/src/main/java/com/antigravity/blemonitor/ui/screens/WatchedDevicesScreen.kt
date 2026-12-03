package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.components.EnvironmentBannerCallbacks
import com.antigravity.blemonitor.ui.components.EnvironmentBanners
import com.antigravity.blemonitor.ui.components.WatchedDeviceCard
import com.antigravity.blemonitor.ui.components.WatchedDeviceCardCallbacks
import com.antigravity.blemonitor.ui.components.WatchedDeviceCardModel
import com.antigravity.blemonitor.ui.presentation.UiFormatters
import java.util.Locale

data class WatchedDevicesCallbacks(
    val onBack: () -> Unit,
    val onOpenScanner: () -> Unit,
    val onPairFlic2: () -> Unit,
    val onOpenTogglSettings: () -> Unit,
    val onToggleEnabled: (String, Boolean) -> Unit,
    val onEditDevice: (WatchedDevice) -> Unit,
    val onDeleteDevice: (String) -> Unit,
    val onRearmScans: () -> Unit,
    val envCallbacks: EnvironmentBannerCallbacks
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchedDevicesScreen(
    state: BleMonitorUiState,
    callbacks: WatchedDevicesCallbacks
) {
    var pendingDelete by remember { mutableStateOf<WatchedDevice?>(null) }
    val (isMonitorActive, monitorSummary) = UiFormatters.formatCombinedMonitorSummary(state)

    Scaffold(
        topBar = { WatchedDevicesTopBar(callbacks) }
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            MonitorStatusCard(isMonitorActive, monitorSummary, callbacks.onRearmScans)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(onClick = callbacks.onPairFlic2, modifier = Modifier.weight(1f)) {
                    Text("+ Pair Flic 2")
                }
                OutlinedButton(onClick = callbacks.onOpenScanner, modifier = Modifier.weight(1f)) {
                    Text("+ Scan BLE")
                }
            }
            EnvironmentBanners(state = state, callbacks = callbacks.envCallbacks)
            Spacer(modifier = Modifier.height(12.dp))
            WatchedDevicesList(state, callbacks) { pendingDelete = it }
        }
    }

    pendingDelete?.let { target ->
        DeleteWatchedDialog(
            device = target,
            onConfirm = {
                callbacks.onDeleteDevice(target.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchedDevicesTopBar(callbacks: WatchedDevicesCallbacks) {
    TopAppBar(
        title = { Text("Watched Devices") },
        navigationIcon = { TextButton(onClick = callbacks.onBack) { Text("Back") } },
        actions = {
            OutlinedButton(
                onClick = callbacks.onOpenTogglSettings,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.padding(end = 6.dp)
            ) { Text("Toggl") }
            FilledTonalButton(
                onClick = callbacks.onOpenScanner,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.padding(end = 10.dp)
            ) { Text("+ Scan") }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
    )
}

@Composable
private fun WatchedDevicesList(
    state: BleMonitorUiState,
    callbacks: WatchedDevicesCallbacks,
    onRequestDelete: (WatchedDevice) -> Unit
) {
    if (state.watchedDevices.isEmpty()) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "No registered watched devices",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Scan for BLE broadcast devices (like Shelly BLU) or pair a Flic 2.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(items = state.watchedDevices, key = { it.id }) { watched ->
            val deviceEvents = state.events.filter { it.watchedDeviceId == watched.id }
            val flic2Status =
                if (watched.isFlic2Paired) {
                    state.flic2Statuses[watched.address.trim().uppercase(Locale.US)]
                } else {
                    null
                }
            WatchedDeviceCard(
                model =
                    WatchedDeviceCardModel(
                        device = watched,
                        flic2Status = flic2Status,
                        eventCount = deviceEvents.size,
                        lastEventEpochMs = deviceEvents.firstOrNull()?.timestampEpochMs,
                        nowEpochMs = state.nowEpochMs
                    ),
                callbacks =
                    WatchedDeviceCardCallbacks(
                        onToggleEnabled = { callbacks.onToggleEnabled(watched.id, it) },
                        onEdit = { callbacks.onEditDevice(watched) },
                        onDelete = { onRequestDelete(watched) }
                    )
            )
        }
    }
}
