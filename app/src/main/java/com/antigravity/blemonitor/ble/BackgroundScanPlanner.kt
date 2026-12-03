package com.antigravity.blemonitor.ble

import com.antigravity.blemonitor.data.WatchedDevice
import java.util.Locale
import java.util.UUID

data class BackgroundScanStatus(
    val isActive: Boolean,
    val lowPowerRuleCount: Int,
    val balancedRuleCount: Int,
    val summary: String
)

data class PassiveScanPlan(
    val lowPowerDevices: List<WatchedDevice>,
    val balancedDevices: List<WatchedDevice>
)

/**
 * Pure planning helpers for passive hardware-filtered BLE scans.
 * Paired Flic 2 devices are intentionally excluded because they use direct GATT links.
 */
object BackgroundScanPlanner {
    fun planPassiveScans(watchedDevices: List<WatchedDevice>): PassiveScanPlan {
        val passive =
            watchedDevices.filter {
                it.enabled && !it.isFlic2Paired && it.hasValidFilter()
            }
        val (lowPower, balanced) = passive.partition { it.useLowPowerScan }
        return PassiveScanPlan(lowPowerDevices = lowPower, balancedDevices = balanced)
    }

    fun normalizeUuid(raw: String): String? {
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.isEmpty()) return null
        val expanded =
            when (trimmed.length) {
                4 -> "0000$trimmed-0000-1000-8000-00805f9b34fb"
                8 -> "$trimmed-0000-1000-8000-00805f9b34fb"
                else -> trimmed
            }
        return try {
            UUID.fromString(expanded).toString().lowercase(Locale.US)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun buildStatus(
        activeLow: Int,
        activeBalanced: Int,
        errors: List<String>
    ): BackgroundScanStatus {
        val isActive = activeLow > 0 || activeBalanced > 0
        val summary =
            if (!isActive) {
                formatInactiveSummary(errors)
            } else {
                formatActiveSummary(activeLow, activeBalanced)
            }
        return BackgroundScanStatus(isActive, activeLow, activeBalanced, summary)
    }

    private fun formatInactiveSummary(errors: List<String>): String =
        if (errors.isNotEmpty()) {
            "Background scan failed: ${errors.joinToString("; ")}"
        } else {
            "No active watched devices"
        }

    private fun formatActiveSummary(
        activeLow: Int,
        activeBalanced: Int
    ): String =
        when {
            activeLow > 0 && activeBalanced > 0 ->
                "Watching ${activeLow + activeBalanced} devices " +
                    "($activeLow Low Power, $activeBalanced Balanced)"
            activeLow > 0 -> "Watching $activeLow ${pluralDevice(activeLow)} • Low Power"
            else -> "Watching $activeBalanced ${pluralDevice(activeBalanced)} • Balanced"
        }

    private fun pluralDevice(count: Int): String = if (count == 1) "device" else "devices"
}
