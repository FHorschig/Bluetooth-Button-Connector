package com.antigravity.blemonitor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglStartRequest

data class ButtonActionsCallbacks(
    val onEventActionChanged: (String, ButtonActionConfig) -> Unit,
    val onOpenTogglSettings: () -> Unit,
    val onTestStart: (TogglStartRequest) -> Unit,
    val onTestStop: () -> Unit
)

@Composable
fun ButtonActionsSection(
    availableEvents: List<String>,
    eventActions: Map<String, ButtonActionConfig>,
    togglConfig: TogglAccountConfig,
    callbacks: ButtonActionsCallbacks
) {
    var expandedEvent by remember(availableEvents) { mutableStateOf<String?>(null) }
    val hasAnyAction = eventActions.values.any { it.actionType != ButtonActionType.NONE }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Button Press Actions (Toggl Track)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Text(
                text =
                    "Tap any press below to assign a Toggl action (start a timer with " +
                        "description, project & tags, or stop the running timer). Offline " +
                        "presses queue and sync automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TogglAccountHeaderRow(togglConfig, hasAnyAction, callbacks.onOpenTogglSettings)
            for (eventName in availableEvents) {
                val cfg = eventActions[eventName] ?: ButtonActionConfig()
                val isExpanded = expandedEvent == eventName
                ButtonEventActionEditorCard(
                    eventName = eventName,
                    config = cfg,
                    isExpanded = isExpanded,
                    togglConfig = togglConfig,
                    callbacks =
                        EventActionEditorCallbacks(
                            onToggleExpand = {
                                expandedEvent = if (isExpanded) null else eventName
                            },
                            onConfigChange = { callbacks.onEventActionChanged(eventName, it) },
                            onTestStart = { callbacks.onTestStart(buildTestStartRequest(cfg)) },
                            onTestStop = callbacks.onTestStop
                        )
                )
            }
        }
    }
}

@Composable
private fun TogglAccountHeaderRow(
    togglConfig: TogglAccountConfig,
    hasAnyAction: Boolean,
    onOpenSettings: () -> Unit
) {
    if (!togglConfig.isConfigured) {
        if (hasAnyAction) {
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text("Connect Toggl Account (API Token)")
            }
        } else {
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text("Connect Toggl Account (API Token)")
            }
        }
        return
    }
    val wsName =
        togglConfig.workspaces
            .firstOrNull { it.id == togglConfig.defaultWorkspaceId }?.name
            ?: "Workspace ${togglConfig.defaultWorkspaceId}"
    val who = togglConfig.accountName ?: togglConfig.accountEmail ?: "Connected"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Toggl: $who ($wsName)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onOpenSettings) { Text("Account") }
    }
}

private fun buildTestStartRequest(cfg: ButtonActionConfig): TogglStartRequest =
    TogglStartRequest(
        workspaceId = 0L,
        description = cfg.togglDescription,
        projectId = cfg.togglProjectId,
        tags = cfg.togglTags,
        billable = cfg.togglBillable,
        startEpochMs = System.currentTimeMillis()
    )
