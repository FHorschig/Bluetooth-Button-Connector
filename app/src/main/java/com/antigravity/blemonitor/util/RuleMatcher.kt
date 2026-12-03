package com.antigravity.blemonitor.util

import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.WatchedDevice
import java.util.Locale

/**
 * Pure matching logic evaluating whether a captured BLE advertisement satisfies a [WatchedDevice].
 */
object RuleMatcher {
    fun matchesRule(
        rule: WatchedDevice,
        address: String,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): Boolean {
        if (!rule.enabled || !rule.hasValidFilter()) return false
        if (!matchesAddress(rule, address)) return false
        if (!matchesName(rule, deviceName, payload)) return false
        if (!matchesServiceUuid(rule, payload)) return false
        return matchesManufacturer(rule, payload)
    }

    private fun matchesAddress(
        rule: WatchedDevice,
        address: String
    ): Boolean = !rule.matchAddress || rule.address.equals(address, ignoreCase = true)

    private fun matchesName(
        rule: WatchedDevice,
        deviceName: String?,
        payload: BlePayloadSnapshot
    ): Boolean {
        if (!rule.matchName || rule.name.isNullOrBlank()) return true
        val candidate = payload.advertisedName ?: deviceName
        return rule.name.equals(candidate, ignoreCase = true)
    }

    private fun matchesServiceUuid(
        rule: WatchedDevice,
        payload: BlePayloadSnapshot
    ): Boolean {
        if (!rule.matchServiceDataUuid || rule.serviceDataUuid.isNullOrBlank()) return true
        val target = rule.serviceDataUuid.trim().lowercase(Locale.US)
        return payload.serviceData.keys.any { it.lowercase(Locale.US) == target }
    }

    private fun matchesManufacturer(
        rule: WatchedDevice,
        payload: BlePayloadSnapshot
    ): Boolean {
        val mfrId = rule.manufacturerId
        if (!rule.matchManufacturerId || mfrId == null) return true
        return payload.manufacturerData.containsKey(mfrId)
    }
}
