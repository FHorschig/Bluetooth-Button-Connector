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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.BleDeviceRecord
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.components.BleDeviceCard
import java.util.Locale

@Composable
internal fun Flic2PairingBanner(onPairFlic2: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            )
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Have a Flic 2 Button?",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "Pair directly for Single Click, Double Click & Hold (no Flic app).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            Button(
                onClick = onPairFlic2,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) { Text("Pair Flic 2") }
        }
    }
}

@Composable
internal fun ScannerResultsContent(
    state: BleMonitorUiState,
    watchedAddresses: Set<String>,
    onDeviceSelected: (BleDeviceRecord) -> Unit
) {
    if (state.scannedDevices.isEmpty()) {
        ScannerEmptyState(state.searchQuery.isNotBlank(), state.isScanning)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(items = state.scannedDevices, key = { it.address }) { record ->
            BleDeviceCard(
                record = record,
                nowEpochMs = state.nowEpochMs,
                isWatched = watchedAddresses.contains(record.address.uppercase(Locale.US)),
                onClick = { onDeviceSelected(record) }
            )
        }
    }
}

@Composable
private fun ScannerEmptyState(
    hasQuery: Boolean,
    isScanning: Boolean
) {
    val (title, subtitle) =
        when {
            hasQuery -> "No matching devices" to "Try clearing your search filter."
            isScanning ->
                "Listening for BLE broadcasts..." to
                    "Press your Shelly BLU or Flic Button, or wait for nearby broadcasts."
            else ->
                "Scanner is idle" to "Tap Start in the top right to discover nearby BLE devices."
        }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
