package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.BleDeviceRecord
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.DeviceSortOption
import com.antigravity.blemonitor.ui.components.BannerAction
import com.antigravity.blemonitor.ui.components.EnvironmentBannerCallbacks
import com.antigravity.blemonitor.ui.components.EnvironmentBanners
import com.antigravity.blemonitor.ui.components.ScanStatusDot
import com.antigravity.blemonitor.ui.components.StatusBanner
import com.antigravity.blemonitor.ui.components.SummaryStatsRow
import java.util.Locale

data class ScannerCallbacks(
    val onBack: () -> Unit,
    val onToggleScan: () -> Unit,
    val onPairFlic2: () -> Unit,
    val onClearScan: () -> Unit,
    val onSearchChanged: (String) -> Unit,
    val onSortSelected: (DeviceSortOption) -> Unit,
    val onDeviceSelected: (BleDeviceRecord) -> Unit,
    val envCallbacks: EnvironmentBannerCallbacks
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    state: BleMonitorUiState,
    callbacks: ScannerCallbacks
) {
    val watchedAddresses =
        remember(state.watchedDevices) {
            state.watchedDevices.map { it.address.uppercase(Locale.US) }.toSet()
        }
    Scaffold(
        topBar = { ScannerTopBar(state, callbacks) }
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            SummaryStatsRow(state = state)
            Spacer(modifier = Modifier.height(10.dp))
            Flic2PairingBanner(callbacks.onPairFlic2)
            EnvironmentBanners(state = state, callbacks = callbacks.envCallbacks)
            ScannerErrorNotice(state, callbacks.onToggleScan)
            Spacer(modifier = Modifier.height(10.dp))
            ScannerFilterBar(state, callbacks.onSearchChanged, callbacks.onSortSelected)
            Text(
                text = "Tap any device below to configure background watching",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp)
            )
            ScannerResultsContent(state, watchedAddresses, callbacks.onDeviceSelected)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScannerTopBar(
    state: BleMonitorUiState,
    callbacks: ScannerCallbacks
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScanStatusDot(isScanning = state.isScanning)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Scan BLE Devices",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (state.isScanning) "Scanning nearby..." else "Tap Start to scan",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        navigationIcon = { TextButton(onClick = callbacks.onBack) { Text("Back") } },
        actions = {
            if (state.uniqueScanDevices > 0) {
                TextButton(onClick = callbacks.onClearScan) { Text("Clear") }
            }
            FilledTonalButton(
                onClick = callbacks.onToggleScan,
                enabled = state.isBleSupported,
                modifier = Modifier.padding(end = 10.dp)
            ) { Text(if (state.isScanning) "Stop" else "Start") }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
    )
}

@Composable
private fun ScannerErrorNotice(
    state: BleMonitorUiState,
    onToggleScan: () -> Unit
) {
    if (state.scanErrorMessage == null || !state.hasScanPermission || !state.isBluetoothEnabled) {
        return
    }
    Spacer(modifier = Modifier.height(10.dp))
    StatusBanner(
        title = "Scanner Notice",
        message = state.scanErrorMessage,
        primaryAction = BannerAction("Retry", onToggleScan)
    )
}

@Composable
private fun ScannerFilterBar(
    state: BleMonitorUiState,
    onSearchChanged: (String) -> Unit,
    onSortSelected: (DeviceSortOption) -> Unit
) {
    OutlinedTextField(
        value = state.searchQuery,
        onValueChange = onSearchChanged,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Filter by device name or MAC address") },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        trailingIcon =
            if (state.searchQuery.isNotEmpty()) {
                { TextButton(onClick = { onSearchChanged("") }) { Text("Clear") } }
            } else {
                null
            }
    )
    Spacer(modifier = Modifier.height(8.dp))
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(DeviceSortOption.entries) { option ->
            FilterChip(
                selected = state.sortOption == option,
                onClick = { onSortSelected(option) },
                label = { Text(option.label) }
            )
        }
    }
}
