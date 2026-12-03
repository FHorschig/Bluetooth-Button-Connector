package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.ui.components.DetailSectionCard
import com.antigravity.blemonitor.ui.components.KeyValueRow
import com.antigravity.blemonitor.util.PayloadParser
import java.util.Locale

private data class PayloadRow(
    val label: String,
    val value: String,
    val monospace: Boolean = true
)

@Composable
internal fun AdvertisementFieldsSection(payload: BlePayloadSnapshot) {
    val rows = buildAdvertisementRows(payload)
    DetailSectionCard(title = "Advertisement Fields") {
        for (row in rows) {
            KeyValueRow(row.label, row.value, monospace = row.monospace)
        }
    }
}

@Composable
internal fun RawHexSection(payload: BlePayloadSnapshot) {
    DetailSectionCard(title = "Raw Advertisement Payload (${payload.rawByteCount} bytes)") {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = PayloadParser.formatHexDump(payload.rawHex),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

private fun buildAdvertisementRows(payload: BlePayloadSnapshot): List<PayloadRow> {
    val serviceRows =
        payload.serviceData.map { (uuid, hex) ->
            PayloadRow("Service Data\n$uuid", hex.ifBlank { "(empty)" })
        }
    val mfrRows =
        payload.manufacturerData.map { (id, hex) ->
            PayloadRow(
                String.format(Locale.US, "Mfr 0x%04X (%d)", id, id),
                hex.ifBlank { "(empty)" }
            )
        }
    return buildAdvertisementHeaderRows(payload) + serviceRows + mfrRows
}

private fun buildAdvertisementHeaderRows(payload: BlePayloadSnapshot): List<PayloadRow> =
    listOfNotNull(
        payload.advertisedName?.takeIf { it.isNotBlank() }?.let {
            PayloadRow("Local Name", it, false)
        },
        payload.advertiseFlags.takeIf { it >= 0 }?.let {
            PayloadRow("Flags", String.format(Locale.US, "0x%02X", it))
        },
        payload.txPowerLevel.takeIf { it != Int.MIN_VALUE }?.let {
            PayloadRow("TX Power", "$it dBm", false)
        },
        payload.serviceUuids.takeIf { it.isNotEmpty() }?.let {
            PayloadRow("Service UUIDs", it.joinToString("\n"))
        }
    )
