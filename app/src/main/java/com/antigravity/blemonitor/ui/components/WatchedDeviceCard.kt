package com.antigravity.blemonitor.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.ui.presentation.UiFormatters
import com.antigravity.blemonitor.util.RelativeTimeFormatter

data class WatchedDeviceCardModel(
    val device: WatchedDevice,
    val flic2Status: Flic2ButtonStatus?,
    val eventCount: Int,
    val lastEventEpochMs: Long?,
    val nowEpochMs: Long
)

data class WatchedDeviceCardCallbacks(
    val onToggleEnabled: (Boolean) -> Unit,
    val onEdit: () -> Unit,
    val onDelete: () -> Unit
)

@Composable
fun WatchedDeviceCard(
    model: WatchedDeviceCardModel,
    callbacks: WatchedDeviceCardCallbacks
) {
    val device = model.device
    val activeBindings =
        remember(device.eventActions) {
            device.eventActions.entries.filter { it.value.actionType != ButtonActionType.NONE }
        }
    val chips = remember(device) { UiFormatters.buildWatchedDeviceChips(device) }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = callbacks.onEdit),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            WatchedHeaderRow(device, callbacks.onToggleEnabled)
            Spacer(modifier = Modifier.height(8.dp))
            WatchedChipRow(device, model.flic2Status, chips)
            if (activeBindings.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                WatchedBindingsList(activeBindings)
            }
            Spacer(modifier = Modifier.height(8.dp))
            WatchedFooterRow(model, callbacks)
        }
    }
}

@Composable
private fun WatchedHeaderRow(
    device: WatchedDevice,
    onToggleEnabled: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = device.address,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = device.enabled, onCheckedChange = onToggleEnabled)
    }
}

@Composable
private fun WatchedChipRow(
    device: WatchedDevice,
    flic2Status: Flic2ButtonStatus?,
    chips: List<String>
) {
    val scheme = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (device.isFlic2Paired) {
            item { Flic2ConnectionBadge(status = flic2Status, enabled = device.enabled) }
        }
        items(chips) { label ->
            val (bg, fg) = resolveChipColors(label, device.deviceProfile.shortLabel, scheme)
            Surface(shape = RoundedCornerShape(6.dp), color = bg) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

private fun resolveChipColors(
    label: String,
    profileLabel: String,
    scheme: ColorScheme
): Pair<Color, Color> =
    when {
        label == profileLabel -> scheme.primaryContainer to scheme.onPrimaryContainer
        label == "Notify 5s" || label.startsWith("Toggl") ->
            scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }

@Composable
private fun WatchedBindingsList(activeBindings: List<Map.Entry<String, ButtonActionConfig>>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((eventKey, cfg) in activeBindings) {
            Text(
                text = "$eventKey → ${cfg.summaryLabel()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WatchedFooterRow(
    model: WatchedDeviceCardModel,
    callbacks: WatchedDeviceCardCallbacks
) {
    val statsText =
        if (model.lastEventEpochMs != null) {
            val ago = RelativeTimeFormatter.formatAgo(model.lastEventEpochMs, model.nowEpochMs)
            "${model.eventCount} events • Last: $ago"
        } else {
            "No events recorded yet"
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = statsText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row {
            TextButton(onClick = callbacks.onEdit) { Text("Edit") }
            TextButton(onClick = callbacks.onDelete) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
