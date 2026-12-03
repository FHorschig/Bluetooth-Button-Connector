package com.antigravity.blemonitor.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.ui.BleMonitorUiState

data class EnvironmentBannerCallbacks(
    val onRequestPermissions: () -> Unit,
    val onRequestNotificationPermission: () -> Unit,
    val onRequestEnableBluetooth: () -> Unit
)

private data class BannerContent(
    val title: String,
    val message: String,
    val primaryAction: BannerAction? = null,
    val secondaryAction: BannerAction? = null
)

@Composable
fun EnvironmentBanners(
    state: BleMonitorUiState,
    callbacks: EnvironmentBannerCallbacks
) {
    val context = LocalContext.current
    val banner = resolveEnvironmentBanner(state, callbacks) { openAppSettings(context) } ?: return
    Spacer(modifier = Modifier.height(10.dp))
    StatusBanner(
        title = banner.title,
        message = banner.message,
        primaryAction = banner.primaryAction,
        secondaryAction = banner.secondaryAction
    )
}

private fun resolveEnvironmentBanner(
    state: BleMonitorUiState,
    callbacks: EnvironmentBannerCallbacks,
    openSettings: () -> Unit
): BannerContent? {
    val appSettings = BannerAction("App Settings", openSettings)
    return resolveBluetoothBanner(state, callbacks, appSettings)
        ?: resolveNotificationBanner(state, callbacks, appSettings)
}

private fun resolveBluetoothBanner(
    state: BleMonitorUiState,
    callbacks: EnvironmentBannerCallbacks,
    appSettings: BannerAction
): BannerContent? =
    resolveBluetoothAccessBanner(state, callbacks, appSettings)
        ?: resolveBluetoothRuntimeBanner(state, callbacks, appSettings)

private fun resolveBluetoothAccessBanner(
    state: BleMonitorUiState,
    callbacks: EnvironmentBannerCallbacks,
    appSettings: BannerAction
): BannerContent? =
    when {
        !state.isBleSupported ->
            BannerContent(
                title = "Bluetooth LE Unavailable",
                message = "This device does not report Bluetooth Low Energy hardware support."
            )
        !state.hasScanPermission || !state.hasConnectPermission ->
            BannerContent(
                title = "Bluetooth Permission Required",
                message =
                    "Grant Bluetooth scan & connect permissions to discover BLE devices " +
                        "and maintain paired Flic 2 links.",
                primaryAction = BannerAction("Grant Permission", callbacks.onRequestPermissions),
                secondaryAction = appSettings
            )
        else -> null
    }

private fun resolveBluetoothRuntimeBanner(
    state: BleMonitorUiState,
    callbacks: EnvironmentBannerCallbacks,
    appSettings: BannerAction
): BannerContent? =
    when {
        !state.hasBackgroundScanPermission ->
            BannerContent(
                title = "Background Location Needed (Android 10–11)",
                message =
                    "Allow 'All the time' location access in App Settings so Android " +
                        "delivers background BLE scans while the screen is off.",
                primaryAction = appSettings
            )
        !state.isBluetoothEnabled ->
            BannerContent(
                title = "Bluetooth Is Off",
                message =
                    "Turn on Bluetooth to scan and receive background events from watched " +
                        "devices and Flic 2 buttons.",
                primaryAction = BannerAction("Enable Bluetooth", callbacks.onRequestEnableBluetooth)
            )
        else -> null
    }

private fun resolveNotificationBanner(
    state: BleMonitorUiState,
    callbacks: EnvironmentBannerCallbacks,
    appSettings: BannerAction
): BannerContent? {
    val needsNotif =
        !state.hasNotificationPermission &&
            state.watchedDevices.any { it.enabled && it.notifyOnEvent }
    if (!needsNotif) return null
    return BannerContent(
        title = "Notification Permission Needed",
        message =
            "Allow notifications so watched devices with Brief Event Notification " +
                "enabled can show 5-second alerts.",
        primaryAction =
            BannerAction(
                "Allow Notifications",
                callbacks.onRequestNotificationPermission
            ),
        secondaryAction = appSettings
    )
}

private fun openAppSettings(context: Context) {
    val intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    context.startActivity(intent)
}
