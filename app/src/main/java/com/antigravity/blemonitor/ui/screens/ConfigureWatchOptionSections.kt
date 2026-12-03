package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.ui.components.DetailSectionCard
import com.antigravity.blemonitor.ui.components.ToggleSettingRow

internal sealed class NotificationSectionAction {
    data class ToggleNotify(val checked: Boolean) : NotificationSectionAction()

    data class ToggleIgnoreBeacons(val checked: Boolean) : NotificationSectionAction()

    data object RequestPermission : NotificationSectionAction()

    data class SendTest(val previewName: String) : NotificationSectionAction()
}

@Composable
internal fun NotificationSection(
    previewName: String,
    isFlic2Paired: Boolean,
    form: ConfigureWatchForm,
    hasNotificationPermission: Boolean,
    onAction: (NotificationSectionAction) -> Unit
) {
    val sampleAction = if (isFlic2Paired) "Single Click" else "Single Press"
    val notifySubtitle =
        "Shows a 5-second alert like \"$sampleAction on $previewName\" when detected"
    DetailSectionCard(title = "System Notification") {
        ToggleSettingRow(
            title = "Brief Event Notification (5s)",
            subtitle = notifySubtitle,
            checked = form.notifyOnEvent,
            onCheckedChange = { onAction(NotificationSectionAction.ToggleNotify(it)) }
        )
        if (form.notifyOnEvent) {
            if (!isFlic2Paired) {
                ToggleSettingRow(
                    title = "Ignore Periodic Beacons",
                    subtitle = "Skip battery/status heartbeats so only button presses notify",
                    checked = form.notifyIgnoreBeacons,
                    onCheckedChange = {
                        onAction(NotificationSectionAction.ToggleIgnoreBeacons(it))
                    }
                )
            }
            if (!hasNotificationPermission) {
                OutlinedButton(
                    onClick = { onAction(NotificationSectionAction.RequestPermission) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Grant Notification Permission") }
            } else {
                OutlinedButton(
                    onClick = { onAction(NotificationSectionAction.SendTest(previewName)) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Send Test Notification (5s)") }
            }
        }
    }
}

@Composable
internal fun PowerRecordingSection(
    isFlic2Paired: Boolean,
    form: ConfigureWatchForm,
    onFormChange: (ConfigureWatchForm) -> Unit
) {
    val title = if (isFlic2Paired) "Background Connection" else "Background Scan & Recording"
    val activeTitle =
        if (isFlic2Paired) {
            "Active (Keep Connected + Auto-start on Boot)"
        } else {
            "Active (Background + Auto-start on Boot)"
        }
    val activeSubtitle =
        if (isFlic2Paired) {
            "Keeps a connectedDevice service running while enabled for instant clicks"
        } else {
            "Registers a hardware-filtered PendingIntent scan and re-arms on reboot"
        }
    DetailSectionCard(title = title) {
        if (!isFlic2Paired) {
            ToggleSettingRow(
                title = "Use Low Power Scan",
                subtitle =
                    if (form.useLowPowerScan) {
                        "ON: Lowest battery (~1–3%/day, ~5s scan interval). Brief ~1.5s button " +
                            "presses may occasionally need a second press."
                    } else {
                        "OFF (Balanced): Faster catch rate (~3–7%/day) — recommended for brief " +
                            "button presses like Shelly BLU Button."
                    },
                checked = form.useLowPowerScan,
                onCheckedChange = { onFormChange(form.copy(useLowPowerScan = it)) }
            )
            ToggleSettingRow(
                title = "Merge Burst Duplicates (5s)",
                subtitle = "Combine identical re-transmitted packets from a single press into one",
                checked = form.deduplicateBursts,
                onCheckedChange = { onFormChange(form.copy(deduplicateBursts = it)) }
            )
        }
        ToggleSettingRow(
            title = activeTitle,
            subtitle = activeSubtitle,
            checked = form.enabled,
            onCheckedChange = { onFormChange(form.copy(enabled = it)) }
        )
    }
}

@Composable
internal fun ConfigureWatchFooterButtons(
    init: ConfigureWatchInit,
    isFlic2Paired: Boolean,
    validationError: String?,
    onSaveClick: () -> Unit,
    onDelete: (String) -> Unit
) {
    if (validationError != null) {
        Text(
            text = validationError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
    }
    Button(onClick = onSaveClick, modifier = Modifier.fillMaxWidth()) {
        Text(if (init.existing == null) "Save & Start Watching" else "Save Changes")
    }
    init.existing?.let { existing ->
        OutlinedButton(
            onClick = { onDelete(existing.id) },
            colors =
                ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isFlic2Paired) "Unpair & Remove Flic 2" else "Remove Watched Device")
        }
    }
    Spacer(modifier = Modifier.height(16.dp))
}
