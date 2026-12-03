package com.antigravity.blemonitor.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.DetectedEventInfo
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.ui.components.DetailSectionCard
import com.antigravity.blemonitor.ui.components.KeyValueRow
import com.antigravity.blemonitor.ui.presentation.UiFormatters
import com.antigravity.blemonitor.util.RelativeTimeFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventPayloadDetailScreen(
    event: BleRecordedEvent?,
    activeProfile: DeviceProfile,
    nowEpochMs: Long,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event Payload") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
                actions = {
                    if (event != null && event.payload.rawHex.isNotBlank()) {
                        TextButton(
                            onClick = { copyHexToClipboard(context, event.payload.rawHex) }
                        ) { Text("Copy Hex") }
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
            )
        }
    ) { innerPadding ->
        if (event == null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) { Text("Event not found.") }
            return@Scaffold
        }
        EventPayloadDetailBody(
            event = event,
            activeProfile = activeProfile,
            nowEpochMs = nowEpochMs,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
        )
    }
}

@Composable
private fun EventPayloadDetailBody(
    event: BleRecordedEvent,
    activeProfile: DeviceProfile,
    nowEpochMs: Long,
    modifier: Modifier = Modifier
) {
    val fullTimeFormat =
        remember {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS z", Locale.getDefault())
        }
    val isFlic2Gatt = event.source.startsWith("Flic 2", ignoreCase = true)
    val classified =
        remember(event.id, activeProfile, event.detectedEvent) {
            UiFormatters.resolveEventClassification(event, activeProfile)
        }

    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DetectedEventHighlightCard(classified)
        EventSummarySection(event, classified, fullTimeFormat, nowEpochMs)
        if (classified.protocolFields.isNotEmpty()) {
            val protoTag = if (isFlic2Gatt) "Flic 2" else classified.effectiveProfile.shortLabel
            DetailSectionCard(title = "Decoded Protocol Details ($protoTag)") {
                for ((label, value) in classified.protocolFields) KeyValueRow(label, value)
            }
        }
        if (!isFlic2Gatt || event.payload.rawByteCount > 0) {
            AdvertisementFieldsSection(event.payload)
            RawHexSection(event.payload)
        }
    }
}

@Composable
private fun DetectedEventHighlightCard(classified: DetectedEventInfo) {
    val scheme = MaterialTheme.colorScheme
    val profileTitle = classified.effectiveProfile.displayName.uppercase(Locale.US)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = scheme.secondaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "DETECTED EVENT • $profileTitle",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSecondaryContainer.copy(alpha = 0.75f)
            )
            Text(
                text = classified.eventLabel,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSecondaryContainer
            )
            if (!classified.detail.isNullOrBlank()) {
                Text(
                    text = classified.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSecondaryContainer.copy(alpha = 0.9f)
                )
            }
        }
    }
}

@Composable
private fun EventSummarySection(
    event: BleRecordedEvent,
    classified: DetectedEventInfo,
    fullTimeFormat: SimpleDateFormat,
    nowEpochMs: Long
) {
    DetailSectionCard(title = "Event Summary") {
        KeyValueRow("Device", event.deviceName)
        KeyValueRow("Device Profile", classified.effectiveProfile.displayName)
        KeyValueRow("MAC Address", event.deviceAddress, monospace = true)
        KeyValueRow("Timestamp", fullTimeFormat.format(Date(event.timestampEpochMs)))
        KeyValueRow("Relative", RelativeTimeFormatter.formatAgo(event.timestampEpochMs, nowEpochMs))
        if (event.rssi != 0) KeyValueRow("Signal (RSSI)", "${event.rssi} dBm")
        KeyValueRow("Source", event.source)
        event.actionSummary?.takeIf { it.isNotBlank() }?.let {
            KeyValueRow("Action Triggered", it)
        }
        if (event.duplicateCount > 1) {
            KeyValueRow("Burst Packets", "${event.duplicateCount} identical packets merged")
        }
    }
}

private fun copyHexToClipboard(
    context: Context,
    rawHex: String
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("BLE Payload Hex", rawHex))
    Toast.makeText(context, "Raw hex copied", Toast.LENGTH_SHORT).show()
}
