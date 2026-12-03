package com.antigravity.blemonitor.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanFilter
import android.os.ParcelUuid
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.util.AppLogger
import java.util.Locale

/**
 * Builds Android hardware [ScanFilter] instances from a [WatchedDevice] rule.
 */
internal object ScanFilterBuilder {
    private const val TAG = "ScanFilterBuilder"

    fun build(device: WatchedDevice): ScanFilter? {
        val builder = ScanFilter.Builder()
        val matched =
            listOf(
                applyAddress(builder, device),
                applyName(builder, device),
                applyServiceData(builder, device),
                applyManufacturer(builder, device)
            ).any { it }
        return if (matched) builder.build() else null
    }

    private fun applyAddress(
        builder: ScanFilter.Builder,
        device: WatchedDevice
    ): Boolean {
        if (!device.matchAddress) return false
        val upper = device.address.trim().uppercase(Locale.US)
        if (!BluetoothAdapter.checkBluetoothAddress(upper)) return false
        builder.setDeviceAddress(upper)
        return true
    }

    private fun applyName(
        builder: ScanFilter.Builder,
        device: WatchedDevice
    ): Boolean {
        val name = device.name?.trim()
        if (!device.matchName || name.isNullOrEmpty()) return false
        builder.setDeviceName(name)
        return true
    }

    private fun applyServiceData(
        builder: ScanFilter.Builder,
        device: WatchedDevice
    ): Boolean {
        val raw = device.serviceDataUuid
        if (!device.matchServiceDataUuid || raw.isNullOrBlank()) return false
        val normalized = BackgroundScanPlanner.normalizeUuid(raw) ?: return false
        return try {
            builder.setServiceData(ParcelUuid.fromString(normalized), byteArrayOf(), byteArrayOf())
            true
        } catch (error: IllegalArgumentException) {
            AppLogger.w(TAG, "Invalid service data UUID: $normalized", error)
            false
        }
    }

    private fun applyManufacturer(
        builder: ScanFilter.Builder,
        device: WatchedDevice
    ): Boolean {
        val mfrId = device.manufacturerId
        if (!device.matchManufacturerId || mfrId == null || mfrId < 0) return false
        return try {
            builder.setManufacturerData(mfrId, byteArrayOf(), byteArrayOf())
            true
        } catch (error: IllegalArgumentException) {
            AppLogger.w(TAG, "Invalid manufacturer ID: $mfrId", error)
            false
        }
    }
}
