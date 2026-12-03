package com.antigravity.blemonitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.toggl.TogglQueueReducer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TogglStatusStrip(
    state: BleMonitorUiState,
    onOpenTogglSettings: () -> Unit,
    onSyncNow: () -> Unit
) {
    val hasTogglDevice = state.watchedDevices.any { it.hasTogglActions }
    val showStrip = state.togglConfig.isConfigured || state.togglQueue.isNotEmpty() || hasTogglDevice
    if (!showStrip) return

    val pendingCount = state.togglQueue.size
    val activeStart = state.togglSyncState.activeLocalStartEpochMs
    val activeDesc = state.togglSyncState.activeLocalDescription
    val runningText = if (activeStart != null) {
        val elapsedSec = ((state.nowEpochMs - activeStart) / 1_000L).coerceAtLeast(0L)
        "Running '${activeDesc ?: "timer"}' (${TogglQueueReducer.formatDurationBrief(elapsedSec)})"
    } else null

    val subtitle = when {
        !state.togglConfig.isConfigured -> "Tap to add Toggl API token"
        state.togglSyncState.isSyncing -> "Syncing with Toggl Track..."
        pendingCount > 0 -> "$pendingCount ${if (pendingCount == 1) "entry" else "entries"} queued for sync" +
            (runningText?.let { " • $it" } ?: "")
        state.togglSyncState.lastError != null -> state.togglSyncState.lastError
        runningText != null -> runningText
        state.togglSyncState.lastMessage != null -> state.togglSyncState.lastMessage
        else -> "Connected • Offline sync ready"
    }

    Spacer(modifier = Modifier.height(8.dp))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenTogglSettings),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (state.togglSyncState.lastError != null && pendingCount == 0) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Row(
            modifier = Modifier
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
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (pendingCount > 0 && state.togglConfig.isConfigured) {
                OutlinedButton(onClick = onSyncNow) {
                    Text("Sync")
                }
            } else {
                TextButton(onClick = onOpenTogglSettings) {
                    Text("Setup")
                }
            }
        }
    }
}

@Composable
fun ButtonActionsSection(
    availableEvents: List<String>,
    eventActions: Map<String, ButtonActionConfig>,
    onEventActionChanged: (String, ButtonActionConfig) -> Unit,
    togglConfig: TogglAccountConfig,
    onOpenTogglSettings: () -> Unit,
    onTestStart: (description: String, projectId: Long?, tags: List<String>, billable: Boolean) -> Unit,
    onTestStop: () -> Unit
) {
    var expandedEvent by remember(availableEvents) { mutableStateOf<String?>(null) }
    val hasAnyTogglAction = eventActions.values.any { it.actionType != ButtonActionType.NONE }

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
                text = "Tap any press below to assign a Toggl action (start a new timer with its own description, project & tags, or stop the running timer). Offline presses queue and sync automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!togglConfig.isConfigured) {
                if (hasAnyTogglAction) {
                    Button(
                        onClick = onOpenTogglSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Connect Toggl Account (API Token)")
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenTogglSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Connect Toggl Account (API Token)")
                    }
                }
            } else {
                val wsName = togglConfig.workspaces
                    .firstOrNull { it.id == togglConfig.defaultWorkspaceId }?.name
                    ?: "Workspace ${togglConfig.defaultWorkspaceId}"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Toggl: ${togglConfig.accountName ?: togglConfig.accountEmail ?: "Connected"} ($wsName)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenTogglSettings) {
                        Text("Account")
                    }
                }
            }

            for (eventName in availableEvents) {
                val currentConfig = eventActions[eventName] ?: ButtonActionConfig()
                val isExpanded = expandedEvent == eventName
                ButtonEventActionEditorCard(
                    eventName = eventName,
                    config = currentConfig,
                    isExpanded = isExpanded,
                    togglConfig = togglConfig,
                    onToggleExpand = {
                        expandedEvent = if (isExpanded) null else eventName
                    },
                    onConfigChange = { updated ->
                        onEventActionChanged(eventName, updated)
                    },
                    onTestStart = {
                        onTestStart(
                            currentConfig.togglDescription,
                            currentConfig.togglProjectId,
                            currentConfig.togglTags,
                            currentConfig.togglBillable
                        )
                    },
                    onTestStop = onTestStop
                )
            }
        }
    }
}

@Composable
private fun ButtonEventActionEditorCard(
    eventName: String,
    config: ButtonActionConfig,
    isExpanded: Boolean,
    togglConfig: TogglAccountConfig,
    onToggleExpand: () -> Unit,
    onConfigChange: (ButtonActionConfig) -> Unit,
    onTestStart: () -> Unit,
    onTestStop: () -> Unit
) {
    var tagsText by remember(eventName) {
        mutableStateOf(config.togglTags.joinToString(", "))
    }

    val containerColor = when {
        isExpanded -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        config.actionType != ButtonActionType.NONE -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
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
                        color = when (config.actionType) {
                            ButtonActionType.TOGGL_START -> MaterialTheme.colorScheme.primary
                            ButtonActionType.TOGGL_STOP -> MaterialTheme.colorScheme.secondary
                            ButtonActionType.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = when {
                        isExpanded -> MaterialTheme.colorScheme.primary
                        config.actionType != ButtonActionType.NONE -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surface
                    }
                ) {
                    Text(
                        text = if (isExpanded) "Done" else "Configure",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isExpanded -> MaterialTheme.colorScheme.onPrimary
                            config.actionType != ButtonActionType.NONE -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (isExpanded) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                Spacer(modifier = Modifier.height(10.dp))

                val triggerNote = when {
                    eventName.equals("Hold Press", ignoreCase = true) ->
                        "Fires while holding (0x80). On SBBT-002C, releasing a hold also emits Long Press—assign one or the other to avoid double-triggering."
                    eventName.equals("Button Down", ignoreCase = true) ||
                        eventName.equals("Button Up", ignoreCase = true) ->
                        "Raw Flic 2 press/release edge (zero latency, fires alongside Click/Hold). Only logged while an action is assigned."
                    else -> null
                }
                if (triggerNote != null) {
                    Text(
                        text = triggerNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ButtonActionType.entries) { type ->
                        FilterChip(
                            selected = config.actionType == type,
                            onClick = { onConfigChange(config.copy(actionType = type)) },
                            label = { Text(type.shortLabel) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                when (config.actionType) {
                    ButtonActionType.NONE -> {
                        Text(
                            text = "$eventName will be recorded in your log without triggering a Toggl timer action.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    ButtonActionType.TOGGL_STOP -> {
                        Text(
                            text = "$eventName stops the currently running Toggl timer at the exact press timestamp.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (togglConfig.isConfigured) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onTestStop,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Test Stop Timer")
                            }
                        }
                    }

                    ButtonActionType.TOGGL_START -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "$eventName starts a new Toggl entry (if a timer is already running, a new entry starts).",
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

                            if (togglConfig.projects.isNotEmpty()) {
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
                                                onConfigChange(
                                                    config.copy(
                                                        togglProjectId = null,
                                                        togglProjectName = null
                                                    )
                                                )
                                            },
                                            label = { Text("No Project") }
                                        )
                                    }
                                    items(togglConfig.projects, key = { it.id }) { proj ->
                                        FilterChip(
                                            selected = config.togglProjectId == proj.id,
                                            onClick = {
                                                onConfigChange(
                                                    config.copy(
                                                        togglProjectId = proj.id,
                                                        togglProjectName = proj.name
                                                    )
                                                )
                                            },
                                            label = { Text(proj.name) }
                                        )
                                    }
                                }
                            } else if (!togglConfig.isConfigured) {
                                Text(
                                    text = "Connect your Toggl account above to pick from your projects.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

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
                                OutlinedButton(
                                    onClick = onTestStart,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Test Start Timer")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TogglSettingsScreen(
    state: BleMonitorUiState,
    onBack: () -> Unit,
    onConnectAccount: (String) -> Unit,
    onSelectWorkspace: (Long) -> Unit,
    onDisconnectAccount: () -> Unit,
    onSyncNow: () -> Unit,
    onClearQueue: () -> Unit
) {
    var apiToken by remember(state.togglConfig.apiToken) {
        mutableStateOf(state.togglConfig.apiToken)
    }
    var showToken by remember { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Toggl Track Settings") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // API Token Card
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
                        text = "Toggl Track API Token",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    Text(
                        text = "Find your API Token at track.toggl.com → Profile settings (bottom of page). Stored locally on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = apiToken,
                        onValueChange = { apiToken = it },
                        label = { Text("API Token") },
                        singleLine = true,
                        visualTransformation = if (showToken) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            TextButton(onClick = { showToken = !showToken }) {
                                Text(if (showToken) "Hide" else "Show")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = { onConnectAccount(apiToken) },
                        enabled = !state.isFetchingTogglAccount && apiToken.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isFetchingTogglAccount) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Connecting...")
                        } else {
                            Text("Verify & Load Workspaces / Projects")
                        }
                    }

                    if (!state.togglSetupMessage.isNullOrBlank()) {
                        Text(
                            text = state.togglSetupMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (!state.togglSetupError.isNullOrBlank()) {
                        Text(
                            text = state.togglSetupError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (state.togglConfig.isConfigured) {
                        Text(
                            text = "Connected: ${state.togglConfig.accountName ?: "User"} (${state.togglConfig.accountEmail ?: ""}) • ${state.togglConfig.projects.size} cached projects",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onDisconnectAccount,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Disconnect Account")
                        }
                    }
                }
            }

            // Workspace Picker
            if (state.togglConfig.workspaces.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Workspace",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.togglConfig.workspaces, key = { it.id }) { ws ->
                                FilterChip(
                                    selected = state.togglConfig.defaultWorkspaceId == ws.id,
                                    onClick = { onSelectWorkspace(ws.id) },
                                    label = { Text(ws.name) }
                                )
                            }
                        }
                    }
                }
            }

            // Offline Sync Queue Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Offline Sync Queue (${state.togglQueue.size} pending)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    if (state.togglSyncState.lastSyncEpochMs != null) {
                        Text(
                            text = "Last sync: ${timeFormatter.format(Date(state.togglSyncState.lastSyncEpochMs))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!state.togglSyncState.lastMessage.isNullOrBlank()) {
                        Text(
                            text = state.togglSyncState.lastMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (!state.togglSyncState.lastError.isNullOrBlank()) {
                        Text(
                            text = state.togglSyncState.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (state.togglQueue.isEmpty()) {
                        Text(
                            text = "All Toggl actions are synced.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        for (op in state.togglQueue) {
                            QueuedOpRow(op = op, timeFormatter = timeFormatter)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onSyncNow,
                            enabled = state.togglConfig.isConfigured && state.togglQueue.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Sync Now")
                        }
                        if (state.togglQueue.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onClearQueue,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text("Clear Queue")
                            }
                        }
                    }
                }
            }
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
            val title = when (op.type) {
                TogglOpType.START_ENTRY -> {
                    val desc = op.description.ifBlank { "(no description)" }
                    if (op.stopEpochMs != null) {
                        val dur = TogglQueueReducer.formatDurationBrief((op.stopEpochMs - op.startEpochMs) / 1000L)
                        "Completed Entry: $desc ($dur)"
                    } else {
                        "Start Running Entry: $desc"
                    }
                }
                TogglOpType.STOP_CURRENT -> "Stop Current Running Entry"
            }
            val detail = when (op.type) {
                TogglOpType.START_ENTRY -> {
                    val startStr = timeFormatter.format(Date(op.startEpochMs))
                    val stopStr = op.stopEpochMs?.let { " → ${timeFormatter.format(Date(it))}" } ?: " → running"
                    "$startStr$stopStr"
                }
                TogglOpType.STOP_CURRENT -> {
                    val stopStr = op.stopEpochMs?.let { timeFormatter.format(Date(it)) } ?: "now"
                    "Stop at $stopStr"
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
