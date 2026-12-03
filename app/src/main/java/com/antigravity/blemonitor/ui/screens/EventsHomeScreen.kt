package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.components.EnvironmentBannerCallbacks
import com.antigravity.blemonitor.ui.components.EnvironmentBanners
import com.antigravity.blemonitor.ui.components.RecordedEventCard
import com.antigravity.blemonitor.ui.components.TogglStatusStrip
import com.antigravity.blemonitor.ui.presentation.UiFormatters

data class EventsHomeCallbacks(
    val onOpenScanner: () -> Unit,
    val onOpenWatched: () -> Unit,
    val onPairFlic2: () -> Unit,
    val onOpenTogglSettings: () -> Unit,
    val onSyncTogglNow: () -> Unit,
    val onEventClick: (BleRecordedEvent) -> Unit,
    val onClearEvents: () -> Unit,
    val envCallbacks: EnvironmentBannerCallbacks
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsHomeScreen(
    state: BleMonitorUiState,
    callbacks: EventsHomeCallbacks
) {
    var showClearDialog by remember { mutableStateOf(false) }
    val profileByWatchId =
        remember(state.watchedDevices) {
            state.watchedDevices.associate { it.id to it.deviceProfile }
        }
    val (isMonitorActive, monitorSummary) = UiFormatters.formatCombinedMonitorSummary(state)

    Scaffold(
        topBar = {
            EventsHomeTopBar(
                isMonitorActive = isMonitorActive,
                monitorSummary = monitorSummary,
                watchedCount = state.watchedDevices.size,
                onOpenWatched = callbacks.onOpenWatched,
                onOpenScanner = callbacks.onOpenScanner
            )
        }
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
        ) {
            EnvironmentBanners(state = state, callbacks = callbacks.envCallbacks)
            TogglStatusStrip(state, callbacks.onOpenTogglSettings, callbacks.onSyncTogglNow)
            EventsBodyContent(state, profileByWatchId, callbacks) { showClearDialog = true }
        }
    }

    if (showClearDialog) {
        ClearEventsDialog(
            onConfirm = {
                callbacks.onClearEvents()
                showClearDialog = false
            },
            onDismiss = { showClearDialog = false }
        )
    }
}

@Composable
private fun EventsBodyContent(
    state: BleMonitorUiState,
    profileByWatchId: Map<String, DeviceProfile>,
    callbacks: EventsHomeCallbacks,
    onRequestClear: () -> Unit
) {
    if (state.events.isEmpty()) {
        EventsEmptyState(
            hasWatchedDevices = state.watchedDevices.isNotEmpty(),
            onOpenScanner = callbacks.onOpenScanner,
            onPairFlic2 = callbacks.onPairFlic2,
            onOpenWatched = callbacks.onOpenWatched
        )
        return
    }
    EventsCountBar(state.events.size, onRequestClear)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
    ) {
        items(items = state.events, key = { it.id }) { event ->
            val profile = profileByWatchId[event.watchedDeviceId] ?: event.deviceProfile
            RecordedEventCard(event, profile, state.nowEpochMs) { callbacks.onEventClick(event) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventsHomeTopBar(
    isMonitorActive: Boolean,
    monitorSummary: String,
    watchedCount: Int,
    onOpenWatched: () -> Unit,
    onOpenScanner: () -> Unit
) {
    val dotColor =
        if (isMonitorActive) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.outline
        }
    TopAppBar(
        title = {
            Column {
                Text(
                    text = "BLE Events",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = monitorSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        actions = {
            OutlinedButton(
                onClick = onOpenWatched,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.padding(end = 6.dp)
            ) { Text("Watched ($watchedCount)") }
            FilledTonalButton(
                onClick = onOpenScanner,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.padding(end = 10.dp)
            ) { Text("Scan") }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
    )
}

@Composable
private fun EventsCountBar(
    count: Int,
    onRequestClear: () -> Unit
) {
    Spacer(modifier = Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val unit = if (count == 1) "event" else "events"
        Text(
            text = "$count recorded $unit • Tap to inspect payload",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = onRequestClear) { Text("Clear") }
    }
}
