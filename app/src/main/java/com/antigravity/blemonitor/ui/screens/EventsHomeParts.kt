package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun EventsEmptyState(
    hasWatchedDevices: Boolean,
    onOpenScanner: () -> Unit,
    onPairFlic2: () -> Unit,
    onOpenWatched: () -> Unit
) {
    val body =
        if (hasWatchedDevices) {
            "Events from your watched devices and paired Flic 2 buttons appear here."
        } else {
            "Scan for BLE broadcast devices (like Shelly BLU) or pair a Flic 2."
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
                text =
                    if (hasWatchedDevices) {
                        "Waiting for watched events"
                    } else {
                        "No watched devices yet"
                    },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onOpenScanner) { Text("Scan BLE") }
                if (hasWatchedDevices) {
                    OutlinedButton(onClick = onOpenWatched) { Text("Watched Devices") }
                } else {
                    FilledTonalButton(onClick = onPairFlic2) { Text("Pair Flic 2") }
                }
            }
        }
    }
}

@Composable
internal fun ClearEventsDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear recorded events?") },
        text = {
            Text(
                "This deletes all saved event timestamps and payloads. " +
                    "Your watched devices stay active."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
            ) { Text("Clear Events") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
