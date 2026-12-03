package com.antigravity.blemonitor.util

import com.antigravity.blemonitor.data.BTHomeDecoded
import com.antigravity.blemonitor.data.BlePayloadSnapshot

/**
 * Pure BTHome v2 (UUID 0xFCD2) binary frame decoder used by Shelly BLU Button & sensors.
 */
object BtHomeDecoder {
    fun decode(payload: BlePayloadSnapshot): BTHomeDecoded? {
        val hex =
            payload.serviceData.entries.firstOrNull { (uuid, _) ->
                uuid.equals(PayloadParser.BTHOME_V2_UUID, ignoreCase = true) ||
                    uuid.equals("fcd2", ignoreCase = true)
            }?.value ?: return null
        return decodeBytes(HexCodec.hexToBytes(hex))
    }

    fun decodeBytes(bytes: ByteArray): BTHomeDecoded? {
        if (bytes.isEmpty()) return null
        val header = bytes[0].toInt() and 0xFF
        if (((header shr 5) and 0x07) != 2) return null

        val triggerBased = (header and 0x04) != 0
        if ((header and 0x01) != 0) {
            return encryptedDecoded(triggerBased)
        }

        val state = BtHomeParseState(bytes)
        parseObjects(state)
        return BTHomeDecoded(
            encrypted = false,
            triggerBased = triggerBased,
            packetId = state.packetId,
            batteryPercent = state.battery,
            buttonEvents = state.buttonEvents,
            hasExplicitNoneButton = state.hasExplicitNoneButton,
            deviceTypeId = state.deviceTypeId,
            firmwareVersion = state.firmwareVersion,
            fields = state.fields
        )
    }

    private fun parseObjects(state: BtHomeParseState) {
        var keepParsing = true
        while (keepParsing && state.index < state.bytes.size) {
            val objId = state.readU8()
            val decoder = BtHomeObjectDecoders.registry[objId]
            if (decoder == null) {
                val remaining = state.bytes.copyOfRange(state.index - 1, state.bytes.size)
                state.fields.add("Unparsed Raw" to HexCodec.bytesToHex(remaining))
                keepParsing = false
            } else {
                keepParsing = decoder(state)
            }
        }
    }

    private fun encryptedDecoded(triggerBased: Boolean): BTHomeDecoded =
        BTHomeDecoded(
            encrypted = true,
            triggerBased = triggerBased,
            packetId = null,
            batteryPercent = null,
            buttonEvents = emptyList(),
            hasExplicitNoneButton = false,
            deviceTypeId = null,
            firmwareVersion = null,
            fields = listOf("Encryption" to "Encrypted (AES-CCM)")
        )
}
