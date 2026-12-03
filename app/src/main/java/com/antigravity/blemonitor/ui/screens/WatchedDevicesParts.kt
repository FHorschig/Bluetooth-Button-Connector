package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.WatchedDevice

@Composable
internal fun MonitorStatusCard(
    isMonitorActive: Boolean,
    monitorSummary: String,
    onRearmScans: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            )
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text =
                        if (isMonitorActive) {
                            "Background Monitor Armed"
                        } else {
                            "Background Monitor Inactive"
                        },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$monitorSummary • Auto-rearms on boot",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(onClick = onRearmScans) { Text("Re-arm") }
        }
    }
}

@Composable
internal fun DeleteWatchedDialog(
    device: WatchedDevice,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isFlic = device.isFlic2Paired
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isFlic) "Unpair ${device.displayName}?" else "Remove ${device.displayName}?")
        },
        text = {
            Text(
                if (isFlic) {
                    "This will disconnect and forget this Flic 2 button from BLE Monitor. " +
                        "Existing recorded events remain in your log."
                } else {
                    "Background monitoring for this device will stop. Existing recorded events " +
                        "remain in your log."
                }
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
            ) { Text(if (isFlic) "Unpair & Remove" else "Remove") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
