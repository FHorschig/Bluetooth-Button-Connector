package com.antigravity.blemonitor.util

import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import com.antigravity.blemonitor.data.BTHomeDecoded
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.DetectedEventInfo
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.WatchedDevice
import java.util.Locale

/**
 * Facade for BLE payload parsing, delegating pure logic to [HexCodec],
 * [BtHomeDecoder], and [PayloadClassifier] while adapting Android [ScanResult].
 */
object PayloadParser {
    const val BTHOME_V2_UUID = "0000fcd2-0000-1000-8000-00805f9b34fb"
    const val FLIC_2_SERVICE_UUID = "00420000-8f59-4420-870d-84f3b617e493"
    const val FLIC_COMPANY_ID = 0x030F // Shortcut Labs
    const val SHELLY_COMPANY_ID = 0x0BA9 // Allterco Robotics / Shelly

    fun bytesToHex(bytes: ByteArray?): String = HexCodec.bytesToHex(bytes)

    fun hexToBytes(hex: String): ByteArray = HexCodec.hexToBytes(hex)

    fun formatHexDump(
        hex: String,
        bytesPerLine: Int = 8
    ): String = HexCodec.formatHexDump(hex, bytesPerLine)

    internal fun trimTrailingZeros(raw: ByteArray?): ByteArray = HexCodec.trimTrailingZeros(raw)

    fun decodeBTHome(payload: BlePayloadSnapshot): BTHomeDecoded? = BtHomeDecoder.decode(payload)

    fun decodeBTHomeBytes(bytes: ByteArray): BTHomeDecoded? = BtHomeDecoder.decodeBytes(bytes)

    fun detectDeviceProfile(
        name: String?,
        payload: BlePayloadSnapshot?
    ): DeviceProfile? = PayloadClassifier.detectDeviceProfile(name, payload)

    fun classifyEvent(
        selectedProfile: DeviceProfile,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): DetectedEventInfo = PayloadClassifier.classifyEvent(selectedProfile, deviceName, payload)

    fun matchesRule(
        rule: WatchedDevice,
        address: String,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): Boolean = RuleMatcher.matchesRule(rule, address, deviceName, payload)

    fun fromScanResult(result: ScanResult): BlePayloadSnapshot {
        val record = result.scanRecord
        val rawBytes = HexCodec.trimTrailingZeros(record?.bytes)
        val serviceUuids =
            record?.serviceUuids
                ?.map { it.uuid.toString().lowercase(Locale.US) }
                ?: emptyList()
        return BlePayloadSnapshot(
            rawHex = HexCodec.bytesToHex(rawBytes),
            rawByteCount = rawBytes.size,
            advertisedName = record?.deviceName?.takeIf { it.isNotBlank() },
            advertiseFlags = record?.advertiseFlags ?: -1,
            txPowerLevel = record?.txPowerLevel ?: Int.MIN_VALUE,
            serviceUuids = serviceUuids,
            serviceData = extractServiceData(record),
            manufacturerData = extractManufacturerData(record)
        )
    }

    private fun extractServiceData(record: ScanRecord?): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        record?.serviceData?.forEach { (parcelUuid, data) ->
            map[parcelUuid.uuid.toString().lowercase(Locale.US)] = HexCodec.bytesToHex(data)
        }
        return map
    }

    private fun extractManufacturerData(record: ScanRecord?): Map<Int, String> {
        val map = LinkedHashMap<Int, String>()
        val sparse = record?.manufacturerSpecificData ?: return map
        for (i in 0 until sparse.size()) {
            map[sparse.keyAt(i)] = HexCodec.bytesToHex(sparse.valueAt(i))
        }
        return map
    }
}
