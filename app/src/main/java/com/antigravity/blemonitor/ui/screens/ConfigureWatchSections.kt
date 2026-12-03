package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.ui.components.DetailSectionCard
import com.antigravity.blemonitor.ui.components.Flic2ConnectionBadge
import com.antigravity.blemonitor.ui.components.KeyValueRow
import com.antigravity.blemonitor.ui.components.ToggleSettingRow
import java.util.Locale

@Composable
internal fun SelectedDeviceSection(
    init: ConfigureWatchInit,
    isFlic2Paired: Boolean,
    label: String,
    onLabelChange: (String) -> Unit
) {
    val seenUuid = init.initialPayload?.serviceData?.keys?.firstOrNull()
    val seenMfr = init.initialPayload?.manufacturerData?.keys?.firstOrNull()
    DetailSectionCard(title = "Selected Device") {
        KeyValueRow("MAC Address", init.initialAddress, monospace = true)
        if (!init.initialName.isNullOrBlank()) KeyValueRow("Device Name", init.initialName)
        if (!isFlic2Paired && seenUuid != null) {
            KeyValueRow("Seen Service Data", seenUuid, monospace = true)
        }
        if (!isFlic2Paired && seenMfr != null) {
            KeyValueRow(
                "Seen Manufacturer ID",
                String.format(Locale.US, "0x%04X (%d)", seenMfr, seenMfr),
                monospace = true
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = label,
            onValueChange = onLabelChange,
            label = { Text("Display Label") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun Flic2StatusSection(
    status: Flic2ButtonStatus?,
    enabled: Boolean
) {
    DetailSectionCard(title = "Flic 2 Direct Connection (GATT)") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Link Status",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Flic2ConnectionBadge(status = status, enabled = enabled)
        }
        for ((k, v, mono) in buildFlic2StatusRows(status)) {
            KeyValueRow(k, v, monospace = mono)
        }
        status?.lastError?.takeIf { it.isNotBlank() }?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Text(
            text =
                "Delivers Single Click, Double Click, and Hold directly over Flic's encrypted " +
                    "GATT link—offline clicks queued on the button preserve exact timestamps.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun buildFlic2StatusRows(
    status: Flic2ButtonStatus?
): List<Triple<String, String, Boolean>> {
    if (status == null) return emptyList()
    return listOfNotNull(
        status.serialNumber?.takeIf { it.isNotBlank() }?.let { Triple("Serial Number", it, true) },
        status.firmwareVersion?.let { Triple("Firmware", "v$it", false) },
        formatFlic2BatteryRow(status),
        status.pressCount?.let { Triple("Total Presses", "#$it", false) }
    )
}

private fun formatFlic2BatteryRow(status: Flic2ButtonStatus): Triple<String, String, Boolean>? {
    val pct = status.batteryPercent ?: return null
    val volt = status.batteryVoltage?.let { String.format(Locale.US, " (%.2f V)", it) }.orEmpty()
    return Triple("Battery", "$pct%$volt", false)
}

@Composable
internal fun DeviceProfileSection(
    autoDetectedProfile: DeviceProfile?,
    selectedProfile: DeviceProfile,
    onSelectProfile: (DeviceProfile) -> Unit,
    onPairFlic2: () -> Unit
) {
    DetailSectionCard(title = "Device Type & Event Decoding") {
        if (autoDetectedProfile != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = "Auto-detected from broadcast: ${autoDetectedProfile.displayName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        } else {
            Text(
                text = "Select the device profile to classify captured payloads:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DeviceProfile.entries) { profile ->
                FilterChip(
                    selected = selectedProfile == profile,
                    onClick = { onSelectProfile(profile) },
                    label = { Text(profile.displayName) }
                )
            }
        }
        Text(
            text = selectedProfile.supportedEventsNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (selectedProfile == DeviceProfile.FLIC_BUTTON) {
            Button(onClick = onPairFlic2, modifier = Modifier.fillMaxWidth()) {
                Text("Pair Flic 2 for Single Click / Double Click / Hold")
            }
        }
    }
}

@Composable
internal fun HardwareFilterSection(
    initialAddress: String,
    form: ConfigureWatchForm,
    onFormChange: (ConfigureWatchForm) -> Unit
) {
    DetailSectionCard(title = "What to Watch For (Hardware Filter)") {
        ToggleSettingRow(
            title = "Match MAC Address",
            subtitle = initialAddress,
            checked = form.matchAddress,
            onCheckedChange = { onFormChange(form.copy(matchAddress = it)) }
        )
        ToggleSettingRow(
            title = "Match Device Name",
            subtitle = "Only match packets advertising this exact local name",
            checked = form.matchName,
            onCheckedChange = { onFormChange(form.copy(matchName = it)) }
        )
        if (form.matchName) {
            OutlinedTextField(
                value = form.nameFilter,
                onValueChange = { onFormChange(form.copy(nameFilter = it)) },
                label = { Text("Device Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        ToggleSettingRow(
            title = "Match Service Data UUID",
            subtitle = "e.g. 0000fcd2-... (BTHome v2 / Shelly BLU)",
            checked = form.matchServiceData,
            onCheckedChange = { onFormChange(form.copy(matchServiceData = it)) }
        )
        if (form.matchServiceData) {
            OutlinedTextField(
                value = form.serviceDataUuid,
                onValueChange = { onFormChange(form.copy(serviceDataUuid = it)) },
                label = { Text("Service Data UUID (full or 4-hex)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        ToggleSettingRow(
            title = "Match Manufacturer ID",
            subtitle = "Filter by BLE Company ID (decimal or 0x hex)",
            checked = form.matchManufacturer,
            onCheckedChange = { onFormChange(form.copy(matchManufacturer = it)) }
        )
        if (form.matchManufacturer) {
            OutlinedTextField(
                value = form.manufacturerIdText,
                onValueChange = { onFormChange(form.copy(manufacturerIdText = it)) },
                label = { Text("Manufacturer ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
