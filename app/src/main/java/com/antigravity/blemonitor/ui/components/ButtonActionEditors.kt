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
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.ui.presentation.UiFormatters

internal data class EventActionEditorCallbacks(
    val onToggleExpand: () -> Unit,
    val onConfigChange: (ButtonActionConfig) -> Unit,
    val onTestStart: () -> Unit,
    val onTestStop: () -> Unit
)

@Composable
internal fun ButtonEventActionEditorCard(
    eventName: String,
    config: ButtonActionConfig,
    isExpanded: Boolean,
    togglConfig: TogglAccountConfig,
    callbacks: EventActionEditorCallbacks
) {
    val containerColor =
        when {
            isExpanded -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
            config.actionType != ButtonActionType.NONE ->
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            EventActionHeaderRow(eventName, config, isExpanded, callbacks.onToggleExpand)
            if (isExpanded) {
                EventActionExpandedBody(eventName, config, togglConfig, callbacks)
            }
        }
    }
}

@Composable
private fun EventActionHeaderRow(
    eventName: String,
    config: ButtonActionConfig,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val (pillBg, pillFg) = resolveActionPillColors(isExpanded, config.actionType, scheme)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = eventName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = config.summaryLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = resolveActionSummaryColor(config.actionType, scheme),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(shape = RoundedCornerShape(8.dp), color = pillBg) {
            Text(
                text = if (isExpanded) "Done" else "Configure",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = pillFg,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

private fun resolveActionSummaryColor(
    type: ButtonActionType,
    scheme: ColorScheme
): Color =
    when (type) {
        ButtonActionType.TOGGL_START -> scheme.primary
        ButtonActionType.TOGGL_STOP -> scheme.secondary
        ButtonActionType.NONE -> scheme.onSurfaceVariant
    }

private fun resolveActionPillColors(
    isExpanded: Boolean,
    type: ButtonActionType,
    scheme: ColorScheme
): Pair<Color, Color> =
    when {
        isExpanded -> scheme.primary to scheme.onPrimary
        type != ButtonActionType.NONE -> scheme.primaryContainer to scheme.onPrimaryContainer
        else -> scheme.surface to scheme.onSurfaceVariant
    }

@Composable
private fun EventActionExpandedBody(
    eventName: String,
    config: ButtonActionConfig,
    togglConfig: TogglAccountConfig,
    callbacks: EventActionEditorCallbacks
) {
    Spacer(modifier = Modifier.height(10.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
    Spacer(modifier = Modifier.height(10.dp))
    UiFormatters.formatTriggerNote(eventName)?.let { note ->
        Text(
            text = note,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ButtonActionType.entries) { type ->
            FilterChip(
                selected = config.actionType == type,
                onClick = { callbacks.onConfigChange(config.copy(actionType = type)) },
                label = { Text(type.shortLabel) }
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    ActionTypeDetailSection(eventName, config, togglConfig, callbacks)
}

@Composable
private fun ActionTypeDetailSection(
    eventName: String,
    config: ButtonActionConfig,
    togglConfig: TogglAccountConfig,
    callbacks: EventActionEditorCallbacks
) {
    when (config.actionType) {
        ButtonActionType.NONE ->
            Text(
                text = "$eventName will be recorded in your log without triggering a Toggl action.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        ButtonActionType.TOGGL_STOP -> {
            Text(
                text = "$eventName stops the currently running Toggl timer at the press timestamp.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (togglConfig.isConfigured) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = callbacks.onTestStop, modifier = Modifier.fillMaxWidth()) {
                    Text("Test Stop Timer")
                }
            }
        }
        ButtonActionType.TOGGL_START ->
            TogglStartActionFields(
                eventName = eventName,
                config = config,
                togglConfig = togglConfig,
                onConfigChange = callbacks.onConfigChange,
                onTestStart = callbacks.onTestStart
            )
    }
}
