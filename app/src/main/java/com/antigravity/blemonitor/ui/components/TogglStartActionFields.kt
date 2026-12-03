package com.antigravity.blemonitor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.TogglAccountConfig

@Composable
internal fun TogglStartActionFields(
    eventName: String,
    config: ButtonActionConfig,
    togglConfig: TogglAccountConfig,
    onConfigChange: (ButtonActionConfig) -> Unit,
    onTestStart: () -> Unit
) {
    var tagsText by remember(eventName) { mutableStateOf(config.togglTags.joinToString(", ")) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text =
                "$eventName starts a new Toggl entry (if a timer is already running, a new " +
                    "entry starts).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = config.togglDescription,
            onValueChange = { onConfigChange(config.copy(togglDescription = it)) },
            label = { Text("Description") },
            placeholder = { Text("e.g. Teaching, Deep Work, Meeting") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        TogglProjectPickerRow(config, togglConfig, onConfigChange)
        OutlinedTextField(
            value = tagsText,
            onValueChange = { raw ->
                tagsText = raw
                val parsed = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                onConfigChange(config.copy(togglTags = parsed))
            },
            label = { Text("Tags (comma-separated, optional)") },
            placeholder = { Text("e.g. teaching, focus") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Billable",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Switch(
                checked = config.togglBillable,
                onCheckedChange = { onConfigChange(config.copy(togglBillable = it)) }
            )
        }
        if (togglConfig.isConfigured) {
            OutlinedButton(onClick = onTestStart, modifier = Modifier.fillMaxWidth()) {
                Text("Test Start Timer")
            }
        }
    }
}

@Composable
private fun TogglProjectPickerRow(
    config: ButtonActionConfig,
    togglConfig: TogglAccountConfig,
    onConfigChange: (ButtonActionConfig) -> Unit
) {
    if (togglConfig.projects.isEmpty()) {
        if (!togglConfig.isConfigured) {
            Text(
                text = "Connect your Toggl account above to pick from your projects.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    Text(
        text = "Project (optional)",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = config.togglProjectId == null,
                onClick = {
                    onConfigChange(config.copy(togglProjectId = null, togglProjectName = null))
                },
                label = { Text("No Project") }
            )
        }
        items(togglConfig.projects, key = { it.id }) { proj ->
            FilterChip(
                selected = config.togglProjectId == proj.id,
                onClick = {
                    onConfigChange(
                        config.copy(togglProjectId = proj.id, togglProjectName = proj.name)
                    )
                },
                label = { Text(proj.name) }
            )
        }
    }
}
