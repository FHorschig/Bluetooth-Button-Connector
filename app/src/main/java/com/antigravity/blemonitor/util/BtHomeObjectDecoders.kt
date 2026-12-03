package com.antigravity.blemonitor.util

import java.util.Locale

internal class BtHomeParseState(val bytes: ByteArray) {
    var index: Int = 1
    var packetId: Int? = null
    var battery: Int? = null
    var hasExplicitNoneButton: Boolean = false
    var deviceTypeId: Int? = null
    var firmwareVersion: String? = null
    val buttonEvents: MutableList<String> = mutableListOf()
    val fields: MutableList<Pair<String, String>> = mutableListOf()

    fun hasBytes(count: Int): Boolean = index + count <= bytes.size

    fun readU8(): Int = bytes[index++].toInt() and 0xFF

    fun readU16Le(): Int {
        val lo = bytes[index].toInt() and 0xFF
        val hi = bytes[index + 1].toInt() and 0xFF
        index += 2
        return (hi shl 8) or lo
    }

    fun readS16Le(): Int {
        val lo = bytes[index].toInt() and 0xFF
        val hi = bytes[index + 1].toInt()
        index += 2
        return (hi shl 8) or lo
    }

    fun readU24Le(): Int {
        val b0 = bytes[index].toInt() and 0xFF
        val b1 = bytes[index + 1].toInt() and 0xFF
        val b2 = bytes[index + 2].toInt() and 0xFF
        index += 3
        return (b2 shl 16) or (b1 shl 8) or b0
    }
}

internal object BtHomeObjectDecoders {
    private val BUTTON_LABELS =
        mapOf(
            0x00 to "None",
            0x01 to "Single Press",
            0x02 to "Double Press",
            0x03 to "Triple Press",
            0x04 to "Long Press",
            0x05 to "Long Double Press",
            0x06 to "Long Triple Press",
            0x80 to "Hold Press",
            0x81 to "Hold Release",
            0xFE to "Hold Press (Legacy)"
        )

    private val COMMAND_NAMES =
        mapOf(
            0x00 to "Off",
            0x01 to "On",
            0x02 to "Toggle",
            0x03 to "Step Up",
            0x04 to "Step Down"
        )

    private val MODEL_HINTS =
        mapOf(
            0x0001 to "Shelly BLU Button1",
            0x0017 to "Shelly BLU Button Tough 1 ZB"
        )

    val registry: Map<Int, (BtHomeParseState) -> Boolean> =
        mapOf(
            0x00 to ::decodePacketId,
            0x01 to ::decodeBattery,
            0x02 to { s -> decodeScaledS16(s, "Temperature", 0.01, "%.2f °C") },
            0x03 to { s -> decodeScaledU16(s, "Humidity", 0.01, "%.2f%%") },
            0x05 to ::decodeIlluminance,
            0x21 to { s -> decodeBinaryFlag(s, "Motion", "Clear", "Detected") },
            0x2D to { s -> decodeBinaryFlag(s, "Window/Door", "Closed", "Open") },
            0x3A to ::decodeButtonEvent,
            0x3B to ::decodeCommand,
            0x3C to ::decodeDimmer,
            0x3F to { s -> decodeScaledS16(s, "Rotation", 0.1, "%.1f°") },
            0xF0 to ::decodeDeviceType,
            0xF1 to { s -> decodeFirmware(s, byteCount = 4) },
            0xF2 to { s -> decodeFirmware(s, byteCount = 3) }
        )

    private fun decodePacketId(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(1)) return false
        val value = state.readU8()
        state.packetId = value
        state.fields.add("Packet ID" to "#$value")
        return true
    }

    private fun decodeBattery(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(1)) return false
        val value = state.readU8()
        state.battery = value
        state.fields.add("Battery" to "$value%")
        return true
    }

    private fun decodeScaledS16(
        state: BtHomeParseState,
        name: String,
        scale: Double,
        pattern: String
    ): Boolean {
        if (!state.hasBytes(2)) return false
        state.fields.add(name to String.format(Locale.US, pattern, state.readS16Le() * scale))
        return true
    }

    private fun decodeScaledU16(
        state: BtHomeParseState,
        name: String,
        scale: Double,
        pattern: String
    ): Boolean {
        if (!state.hasBytes(2)) return false
        state.fields.add(name to String.format(Locale.US, pattern, state.readU16Le() * scale))
        return true
    }

    private fun decodeIlluminance(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(3)) return false
        val value = String.format(Locale.US, "%.2f lx", state.readU24Le() * 0.01)
        state.fields.add("Illuminance" to value)
        return true
    }

    private fun decodeBinaryFlag(
        state: BtHomeParseState,
        name: String,
        zeroLabel: String,
        nonZeroLabel: String
    ): Boolean {
        if (!state.hasBytes(1)) return false
        state.fields.add(name to if (state.readU8() == 0) zeroLabel else nonZeroLabel)
        return true
    }

    private fun decodeButtonEvent(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(1)) return false
        val code = state.readU8()
        val label = BUTTON_LABELS[code] ?: String.format(Locale.US, "Button 0x%02X", code)
        if (code == 0x00) state.hasExplicitNoneButton = true else state.buttonEvents.add(label)
        val hexCode = String.format(Locale.US, "%02X", code)
        state.fields.add("Button (0x3A)" to "$label (0x$hexCode)")
        return true
    }

    private fun decodeCommand(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(2)) return false
        val argLen = state.bytes[state.index].toInt() and 0x1F
        val opcode = state.bytes[state.index + 1].toInt() and 0xFF
        if (!state.hasBytes(2 + argLen)) return false
        val cmdName = COMMAND_NAMES[opcode] ?: String.format(Locale.US, "Opcode 0x%02X", opcode)
        state.fields.add("Command (0x3B)" to cmdName)
        state.index += 2 + argLen
        return true
    }

    private fun decodeDimmer(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(2)) return false
        val event = state.readU8()
        val steps = state.readU8()
        val dir =
            when (event) {
                0x01 -> "Rotate Left ($steps)"
                0x02 -> "Rotate Right ($steps)"
                else -> "None"
            }
        state.fields.add("Dimmer (0x3C)" to dir)
        return true
    }

    private fun decodeDeviceType(state: BtHomeParseState): Boolean {
        if (!state.hasBytes(2)) return false
        val value = state.readU16Le()
        state.deviceTypeId = value
        val hint = MODEL_HINTS[value]
        val formatted =
            if (hint != null) {
                String.format(Locale.US, "0x%04X (%s)", value, hint)
            } else {
                String.format(Locale.US, "0x%04X", value)
            }
        state.fields.add("Device Type ID" to formatted)
        return true
    }

    private fun decodeFirmware(
        state: BtHomeParseState,
        byteCount: Int
    ): Boolean {
        if (!state.hasBytes(byteCount)) return false
        val parts = List(byteCount) { state.readU8() }.asReversed()
        val fw = parts.joinToString(".")
        state.firmwareVersion = fw
        state.fields.add("Firmware" to fw)
        return true
    }
}
