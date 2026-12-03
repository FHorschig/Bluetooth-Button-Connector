package com.antigravity.blemonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.flic.Flic2ConnectionState
import com.antigravity.blemonitor.flic.Flic2ScanUiState
import java.util.Locale

/**
 * Returns (isAnyMonitorActive, conciseSummary) combining hardware-filtered passive BLE scans
 * and directly paired Flic 2 GATT connections.
 */
fun formatCombinedMonitorSummary(state: BleMonitorUiState): Pair<Boolean, String> {
    val enabledFlics = state.watchedDevices.filter { it.enabled && it.isFlic2Paired }
    val passiveCount = state.backgroundScanStatus.lowPowerRuleCount + state.backgroundScanStatus.balancedRuleCount

    if (enabledFlics.isEmpty()) {
        return state.backgroundScanStatus.isActive to state.backgroundScanStatus.summary
    }

    val connectedFlics = enabledFlics.count { rule ->
        val status = state.flic2Statuses[rule.address.trim().uppercase(Locale.US)]
        status?.connectionState == Flic2ConnectionState.READY
    }
    val flicLabel = if (connectedFlics > 0) {
        "Flic 2: $connectedFlics/${enabledFlics.size} connected"
    } else {
        "Flic 2: listening (${enabledFlics.size})"
    }

    val summary = when {
        passiveCount > 0 ->
            "$passiveCount BLE • $flicLabel"
        !state.isBluetoothEnabled ->
            "Bluetooth off — will reconnect when enabled"
        !state.hasScanPermission || !state.hasConnectPermission ->
            "Bluetooth permissions needed"
        else ->
            flicLabel
    }

    val isActive = state.backgroundScanStatus.isActive ||
        (state.isBluetoothEnabled && state.hasConnectPermission && enabledFlics.isNotEmpty())
    return isActive to summary
}

@Composable
fun Flic2ConnectionBadge(
    status: Flic2ButtonStatus?,
    enabled: Boolean
) {
    val (label, containerColor, contentColor) = when {
        !enabled -> Triple(
            "Flic 2 • Paused",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        status == null -> Triple(
            "Flic 2 • Idle",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        status.connectionState == Flic2ConnectionState.READY -> {
            val bat = status.batteryPercent?.let { " • $it%" } ?: ""
            Triple(
                "Flic 2 • Connected$bat",
                MaterialTheme.colorScheme.secondaryContainer,
                MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
        status.connectionState == Flic2ConnectionState.CONNECTING ||
            status.connectionState == Flic2ConnectionState.STARTING -> Triple(
            "Flic 2 • ${status.connectionState.label}",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        status.connectionState == Flic2ConnectionState.UNPAIRED -> Triple(
            "Flic 2 • Unpaired",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        else -> Triple(
            "Flic 2 • Waiting",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun Flic2PairingDialog(
    scanState: Flic2ScanUiState,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                text = "Pair Flic 2 Button",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Pairs directly with BLE Monitor using Flic's encrypted protocol — no Flic app or account needed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "How to pair:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "1. Hold your Flic 2 button down for 6–7 seconds until its LED flashes.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "2. Keep the button close to your phone.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "3. Tap 'Pair & Connect' if Android shows a Bluetooth prompt.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (scanState.isScanning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = scanState.statusMessage.ifBlank { "Scanning for Flic 2…" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (!scanState.errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = scanState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else if (scanState.statusMessage.isNotBlank()) {
                    Text(
                        text = scanState.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        },
        confirmButton = {
            if (!scanState.isScanning && !scanState.errorMessage.isNullOrBlank()) {
                Button(onClick = onRetry) {
                    Text("Try Again")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(if (scanState.isScanning) "Cancel" else "Close")
            }
        }
    )
}
