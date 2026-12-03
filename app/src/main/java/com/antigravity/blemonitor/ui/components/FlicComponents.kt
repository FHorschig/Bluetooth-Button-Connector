package com.antigravity.blemonitor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.flic.Flic2ConnectionState
import com.antigravity.blemonitor.flic.Flic2ScanUiState

private data class BadgeStyle(
    val label: String,
    val containerColor: Color,
    val contentColor: Color
)

@Composable
fun Flic2ConnectionBadge(
    status: Flic2ButtonStatus?,
    enabled: Boolean
) {
    val style = resolveFlic2BadgeStyle(status, enabled, MaterialTheme.colorScheme)
    Surface(shape = RoundedCornerShape(6.dp), color = style.containerColor) {
        Text(
            text = style.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = style.contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun resolveFlic2BadgeStyle(
    status: Flic2ButtonStatus?,
    enabled: Boolean,
    scheme: ColorScheme
): BadgeStyle {
    if (!enabled) return neutralBadge("Flic 2 • Paused", scheme)
    if (status == null) return neutralBadge("Flic 2 • Idle", scheme)
    return badgeForConnectionState(status, scheme)
}

private fun badgeForConnectionState(
    status: Flic2ButtonStatus,
    scheme: ColorScheme
): BadgeStyle =
    when (status.connectionState) {
        Flic2ConnectionState.READY -> {
            val bat = status.batteryPercent?.let { " • $it%" }.orEmpty()
            BadgeStyle(
                "Flic 2 • Connected$bat",
                scheme.secondaryContainer,
                scheme.onSecondaryContainer
            )
        }
        Flic2ConnectionState.CONNECTING,
        Flic2ConnectionState.STARTING ->
            BadgeStyle(
                "Flic 2 • ${status.connectionState.label}",
                scheme.primaryContainer,
                scheme.onPrimaryContainer
            )
        Flic2ConnectionState.UNPAIRED ->
            BadgeStyle("Flic 2 • Unpaired", scheme.errorContainer, scheme.onErrorContainer)
        Flic2ConnectionState.DISCONNECTED -> neutralBadge("Flic 2 • Waiting", scheme)
    }

private fun neutralBadge(
    label: String,
    scheme: ColorScheme
): BadgeStyle = BadgeStyle(label, scheme.surfaceVariant, scheme.onSurfaceVariant)

@Composable
fun Flic2PairingDialog(
    scanState: Flic2ScanUiState,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(text = "Pair Flic 2 Button", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text =
                        "Pairs directly with BLE Monitor using Flic's encrypted protocol — " +
                            "no Flic app or account needed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Flic2PairingInstructionsBox()
                Flic2PairingStatusRow(scanState)
            }
        },
        confirmButton = {
            if (!scanState.isScanning && !scanState.errorMessage.isNullOrBlank()) {
                Button(onClick = onRetry) { Text("Try Again") }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(if (scanState.isScanning) "Cancel" else "Close")
            }
        }
    )
}

@Composable
private fun Flic2PairingInstructionsBox() {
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
                "1. Hold your Flic 2 button down for 6–7 seconds until its LED flashes.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "2. Keep the button close to your phone.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "3. Tap 'Pair & Connect' if Android shows a Bluetooth prompt.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun Flic2PairingStatusRow(scanState: Flic2ScanUiState) {
    when {
        scanState.isScanning ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = scanState.statusMessage.ifBlank { "Scanning for Flic 2…" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        !scanState.errorMessage.isNullOrBlank() ->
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
        scanState.statusMessage.isNotBlank() ->
            Text(
                text = scanState.statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
    }
}
