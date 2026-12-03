package com.antigravity.blemonitor.util

import java.util.Locale

/**
 * Pure binary/hex conversion and BLE TLV scan-record trimming helpers.
 */
object HexCodec {
    private const val TAG = "HexCodec"
    private const val BYTE_MASK = 0xFF
    private const val HEX_RADIX = 16

    fun bytesToHex(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.US, "%02X", b.toInt() and BYTE_MASK))
        }
        return sb.toString()
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace(":", "").trim()
        if (clean.length % 2 != 0) return ByteArray(0)
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(HEX_RADIX).toByte()
            }
        } catch (error: NumberFormatException) {
            AppLogger.w(TAG, "Invalid hex input", error)
            ByteArray(0)
        }
    }

    fun formatHexDump(
        hex: String,
        bytesPerLine: Int = 8
    ): String {
        if (hex.isBlank()) return "(empty)"
        val byteStrings = hex.trim().chunked(2)
        val lines = mutableListOf<String>()
        var offset = 0
        while (offset < byteStrings.size) {
            val end = minOf(offset + bytesPerLine, byteStrings.size)
            val offsetLabel = String.format(Locale.US, "%04X", offset)
            val hexPart = byteStrings.subList(offset, end).joinToString(" ")
            lines.add("$offsetLabel:  $hexPart")
            offset = end
        }
        return lines.joinToString("\n")
    }

    /**
     * Android pads legacy 31/62-byte scanRecord.bytes arrays with trailing 0x00 bytes
     * after the last AD structure. Walk TLV length prefixes to extract the actual payload.
     */
    fun trimTrailingZeros(raw: ByteArray?): ByteArray {
        if (raw == null || raw.isEmpty()) return ByteArray(0)
        val endIndex = findTlvEndIndex(raw)
        return if (endIndex in 1 until raw.size) raw.copyOf(endIndex) else raw
    }

    private fun findTlvEndIndex(raw: ByteArray): Int {
        var index = 0
        while (index < raw.size) {
            val length = raw[index].toInt() and BYTE_MASK
            if (length == 0) return index
            val next = index + 1 + length
            if (next > raw.size) return raw.size
            index = next
        }
        return index
    }
}
