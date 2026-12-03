package com.antigravity.blemonitor.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.presentation.UiFormatters

@Composable
fun TogglStatusStrip(
    state: BleMonitorUiState,
    onOpenTogglSettings: () -> Unit,
    onSyncNow: () -> Unit
) {
    if (!shouldShowTogglStrip(state)) return
    val isErrorCard = state.togglSyncState.lastError != null && state.togglQueue.isEmpty()
    val canSyncNow = state.togglQueue.isNotEmpty() && state.togglConfig.isConfigured
    val containerColor =
        if (isErrorCard) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        }

    Spacer(modifier = Modifier.height(8.dp))
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenTogglSettings),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Toggl Track",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = UiFormatters.formatTogglStatusSubtitle(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (canSyncNow) {
                OutlinedButton(onClick = onSyncNow) { Text("Sync") }
            } else {
                TextButton(onClick = onOpenTogglSettings) { Text("Setup") }
            }
        }
    }
}

private fun shouldShowTogglStrip(state: BleMonitorUiState): Boolean =
    state.togglConfig.isConfigured ||
        state.togglQueue.isNotEmpty() ||
        state.watchedDevices.any { it.hasTogglActions }
