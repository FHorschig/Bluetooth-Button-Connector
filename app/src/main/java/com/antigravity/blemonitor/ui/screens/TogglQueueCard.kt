package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglSyncState
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.components.DetailSectionCard
import com.antigravity.blemonitor.ui.presentation.UiFormatters
import java.text.SimpleDateFormat
import java.util.Date

@Composable
internal fun TogglOfflineQueueCard(
    state: BleMonitorUiState,
    timeFormatter: SimpleDateFormat,
    onSyncNow: () -> Unit,
    onClearQueue: () -> Unit
) {
    DetailSectionCard(title = "Offline Sync Queue (${state.togglQueue.size} pending)") {
        TogglSyncMetadataBlock(state.togglSyncState, timeFormatter)
        if (state.togglQueue.isEmpty()) {
            Text(
                text = "All Toggl actions are synced.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            for (op in state.togglQueue) QueuedOpRow(op, timeFormatter)
        }
        TogglQueueActionRow(
            canSync = state.togglConfig.isConfigured && state.togglQueue.isNotEmpty(),
            hasItems = state.togglQueue.isNotEmpty(),
            onSyncNow = onSyncNow,
            onClearQueue = onClearQueue
        )
    }
}

@Composable
private fun TogglSyncMetadataBlock(
    syncState: TogglSyncState,
    timeFormatter: SimpleDateFormat
) {
    syncState.lastSyncEpochMs?.let { ts ->
        Text(
            text = "Last sync: ${timeFormatter.format(Date(ts))}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    syncState.lastMessage?.takeIf { it.isNotBlank() }?.let { msg ->
        Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
    syncState.lastError?.takeIf { it.isNotBlank() }?.let { err ->
        Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun TogglQueueActionRow(
    canSync: Boolean,
    hasItems: Boolean,
    onSyncNow: () -> Unit,
    onClearQueue: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSyncNow, enabled = canSync, modifier = Modifier.weight(1f)) {
            Text("Sync Now")
        }
        if (hasItems) {
            OutlinedButton(
                onClick = onClearQueue,
                colors =
                    ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
            ) { Text("Clear Queue") }
        }
    }
}

@Composable
private fun QueuedOpRow(
    op: TogglQueuedOp,
    timeFormatter: SimpleDateFormat
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = UiFormatters.formatQueuedOpTitle(op),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text =
                    UiFormatters.formatQueuedOpDetail(op) { ts ->
                        timeFormatter.format(Date(ts))
                    },
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
