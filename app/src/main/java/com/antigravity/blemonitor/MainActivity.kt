package com.antigravity.blemonitor

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.data.BleDeviceRecord
import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.BleRecordedEvent
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.DetectedEventInfo
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.data.availableTriggerEvents
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.ui.AppScreen
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.BleMonitorViewModel
import com.antigravity.blemonitor.ui.ButtonActionsSection
import com.antigravity.blemonitor.ui.DeviceSortOption
import com.antigravity.blemonitor.ui.Flic2ConnectionBadge
import com.antigravity.blemonitor.ui.Flic2PairingDialog
import com.antigravity.blemonitor.ui.TogglSettingsScreen
import com.antigravity.blemonitor.ui.TogglStatusStrip
import com.antigravity.blemonitor.ui.formatCombinedMonitorSummary
import com.antigravity.blemonitor.ui.theme.BLEMonitorTheme
import com.antigravity.blemonitor.util.PayloadParser
import com.antigravity.blemonitor.util.RelativeTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {

    private val viewModel: BleMonitorViewModel by viewModels()
    private val pendingOpenEventId = MutableStateFlow<String?>(null)

    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                viewModel.refreshEnvironmentState()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
        enableEdgeToEdge()
        setContent {
            BLEMonitorTheme {
                BleMonitorApp(
                    viewModel = viewModel,
                    pendingOpenEventId = pendingOpenEventId
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val eventId = intent?.getStringExtra(EventNotifier.EXTRA_EVENT_ID)
        if (!eventId.isNullOrBlank()) {
            pendingOpenEventId.value = eventId
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        viewModel.setUiVisible(true)
        viewModel.refreshEnvironmentState()
    }

    override fun onStop() {
        super.onStop()
        runCatching { unregisterReceiver(bluetoothStateReceiver) }
        viewModel.stopForegroundScan()
        viewModel.setUiVisible(false)
    }
}

@Composable
private fun BleMonitorApp(
    viewModel: BleMonitorViewModel,
    pendingOpenEventId: MutableStateFlow<String?>
) {
    val state by viewModel.uiState.collectAsState()
    val openEventId by pendingOpenEventId.collectAsState()
    val backStack = remember { mutableStateListOf<AppScreen>(AppScreen.Events) }
    val currentScreen = backStack.last()
    var showFlicPairingDialog by remember { mutableStateOf(false) }

    LaunchedEffect(openEventId) {
        val targetId = openEventId
        if (!targetId.isNullOrBlank()) {
            viewModel.stopForegroundScan()
            backStack.clear()
            backStack.add(AppScreen.Events)
            backStack.add(AppScreen.EventDetail(targetId))
            pendingOpenEventId.value = null
        }
    }

    LaunchedEffect(state.flic2ScanState.pairedWatchId) {
        val pairedId = state.flic2ScanState.pairedWatchId
        if (!pairedId.isNullOrBlank()) {
            showFlicPairingDialog = false
            val watched = state.watchedDevices.firstOrNull { it.id == pairedId }
                ?: viewModel.storage.getWatchedById(pairedId)
            viewModel.clearFlic2ScanResult()
            if (watched != null) {
                backStack.clear()
                backStack.add(AppScreen.Events)
                backStack.add(AppScreen.WatchedDevices)
                backStack.add(
                    AppScreen.ConfigureWatch(
                        existingWatchId = watched.id,
                        initialAddress = watched.address,
                        initialName = watched.name,
                        initialPayload = null
                    )
                )
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshEnvironmentState()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshEnvironmentState()
    }

    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshEnvironmentState()
    }

    fun navigateTo(screen: AppScreen) {
        if (currentScreen is AppScreen.Scanner) {
            viewModel.stopForegroundScan()
        }
        backStack.add(screen)
    }

    fun navigateBack() {
        if (currentScreen is AppScreen.Scanner) {
            viewModel.stopForegroundScan()
        }
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    BackHandler(enabled = backStack.size > 1) {
        navigateBack()
    }

    val requestPermissions = {
        permissionLauncher.launch(viewModel.scannerManager.requiredPermissions())
    }
    val requestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.refreshEnvironmentState()
        }
    }
    val requestEnableBluetooth = {
        enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }
    val startFlic2PairingFlow = {
        if (!state.hasScanPermission || !state.hasConnectPermission) {
            requestPermissions()
        } else if (!state.isBluetoothEnabled) {
            requestEnableBluetooth()
        } else {
            showFlicPairingDialog = true
            viewModel.startFlic2Pairing()
        }
    }

    when (val screen = currentScreen) {
        is AppScreen.Events -> {
            EventsHomeScreen(
                state = state,
                onOpenScanner = { navigateTo(AppScreen.Scanner) },
                onOpenWatched = { navigateTo(AppScreen.WatchedDevices) },
                onPairFlic2 = startFlic2PairingFlow,
                onOpenTogglSettings = { navigateTo(AppScreen.TogglSettings) },
                onSyncTogglNow = viewModel::triggerTogglSyncNow,
                onEventClick = { event -> navigateTo(AppScreen.EventDetail(event.id)) },
                onClearEvents = { viewModel.clearRecordedEvents() },
                onRequestPermissions = requestPermissions,
                onRequestNotificationPermission = requestNotificationPermission,
                onRequestEnableBluetooth = requestEnableBluetooth
            )
        }

        is AppScreen.EventDetail -> {
            val event = state.events.firstOrNull { it.id == screen.eventId }
            val activeProfile = event?.let { ev ->
                state.watchedDevices.firstOrNull { it.id == ev.watchedDeviceId }?.deviceProfile
                    ?: ev.deviceProfile
            } ?: DeviceProfile.GENERIC
            EventPayloadDetailScreen(
                event = event,
                activeProfile = activeProfile,
                nowEpochMs = state.nowEpochMs,
                onBack = ::navigateBack
            )
        }

        is AppScreen.Scanner -> {
            DisposableEffect(Unit) {
                onDispose { viewModel.stopForegroundScan() }
            }
            ScannerScreen(
                state = state,
                onBack = ::navigateBack,
                onToggleScan = {
                    if (!state.hasScanPermission) {
                        requestPermissions()
                    } else if (!state.isBluetoothEnabled) {
                        requestEnableBluetooth()
                    } else {
                        viewModel.toggleForegroundScan()
                    }
                },
                onPairFlic2 = startFlic2PairingFlow,
                onClearScan = { viewModel.clearScanResults() },
                onSearchChanged = viewModel::onSearchQueryChanged,
                onSortSelected = viewModel::onSortOptionSelected,
                onDeviceSelected = { record ->
                    val existing = state.watchedDevices.firstOrNull {
                        it.address.equals(record.address, ignoreCase = true)
                    }
                    navigateTo(
                        AppScreen.ConfigureWatch(
                            existingWatchId = existing?.id,
                            initialAddress = record.address,
                            initialName = record.name,
                            initialPayload = record.lastPayload
                        )
                    )
                },
                onRequestPermissions = requestPermissions,
                onRequestNotificationPermission = requestNotificationPermission,
                onRequestEnableBluetooth = requestEnableBluetooth
            )
        }

        is AppScreen.ConfigureWatch -> {
            val existing = screen.existingWatchId?.let { id ->
                state.watchedDevices.firstOrNull { it.id == id }
            }
            val flic2Status = state.flic2Statuses[screen.initialAddress.trim().uppercase(Locale.US)]
            ConfigureWatchScreen(
                existing = existing,
                initialAddress = screen.initialAddress,
                initialName = screen.initialName,
                initialPayload = screen.initialPayload,
                flic2Status = flic2Status,
                togglConfig = state.togglConfig,
                hasNotificationPermission = state.hasNotificationPermission,
                onRequestNotificationPermission = requestNotificationPermission,
                onPairFlic2 = startFlic2PairingFlow,
                onOpenTogglSettings = { navigateTo(AppScreen.TogglSettings) },
                onTestTogglStart = viewModel::testTogglStart,
                onTestTogglStop = viewModel::testTogglStop,
                onBack = ::navigateBack,
                onSave = { watched ->
                    viewModel.saveWatchedDevice(watched)
                    backStack.clear()
                    backStack.add(AppScreen.Events)
                    backStack.add(AppScreen.WatchedDevices)
                },
                onDelete = { id ->
                    viewModel.deleteWatchedDevice(id)
                    navigateBack()
                }
            )
        }

        is AppScreen.WatchedDevices -> {
            WatchedDevicesScreen(
                state = state,
                onBack = ::navigateBack,
                onOpenScanner = { navigateTo(AppScreen.Scanner) },
                onPairFlic2 = startFlic2PairingFlow,
                onOpenTogglSettings = { navigateTo(AppScreen.TogglSettings) },
                onToggleEnabled = viewModel::toggleWatchedDeviceEnabled,
                onEditDevice = { watched ->
                    navigateTo(
                        AppScreen.ConfigureWatch(
                            existingWatchId = watched.id,
                            initialAddress = watched.address,
                            initialName = watched.name,
                            initialPayload = null
                        )
                    )
                },
                onDeleteDevice = viewModel::deleteWatchedDevice,
                onRearmScans = viewModel::syncBackgroundScans,
                onRequestPermissions = requestPermissions,
                onRequestNotificationPermission = requestNotificationPermission,
                onRequestEnableBluetooth = requestEnableBluetooth
            )
        }

        is AppScreen.TogglSettings -> {
            TogglSettingsScreen(
                state = state,
                onBack = ::navigateBack,
                onConnectAccount = viewModel::connectTogglAccount,
                onSelectWorkspace = viewModel::selectTogglWorkspace,
                onDisconnectAccount = viewModel::disconnectTogglAccount,
                onSyncNow = viewModel::triggerTogglSyncNow,
                onClearQueue = viewModel::clearTogglQueue
            )
        }
    }

    if (showFlicPairingDialog) {
        Flic2PairingDialog(
            scanState = state.flic2ScanState,
            onRetry = { viewModel.startFlic2Pairing() },
            onCancel = {
                showFlicPairingDialog = false
                viewModel.stopFlic2Pairing()
            }
        )
    }
}

// ---------------------------------------------------------------------------
// 1. Main Page: Recorded Events List
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventsHomeScreen(
    state: BleMonitorUiState,
    onOpenScanner: () -> Unit,
    onOpenWatched: () -> Unit,
    onPairFlic2: () -> Unit,
    onOpenTogglSettings: () -> Unit,
    onSyncTogglNow: () -> Unit,
    onEventClick: (BleRecordedEvent) -> Unit,
    onClearEvents: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestEnableBluetooth: () -> Unit
) {
    var showClearDialog by remember { mutableStateOf(false) }
    val profileByWatchId = remember(state.watchedDevices) {
        state.watchedDevices.associate { it.id to it.deviceProfile }
    }
    val (isMonitorActive, monitorSummary) = formatCombinedMonitorSummary(state)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "BLE Events",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isMonitorActive) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        }
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = monitorSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = onOpenWatched,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text("Watched (${state.watchedDevices.size})")
                    }
                    FilledTonalButton(
                        onClick = onOpenScanner,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Text("Scan")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            EnvironmentBanners(
                state = state,
                onRequestPermissions = onRequestPermissions,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onRequestEnableBluetooth = onRequestEnableBluetooth
            )

            TogglStatusStrip(
                state = state,
                onOpenTogglSettings = onOpenTogglSettings,
                onSyncNow = onSyncTogglNow
            )

            if (state.events.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.events.size} recorded ${if (state.events.size == 1) "event" else "events"} • Tap to inspect payload",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { showClearDialog = true }) {
                        Text("Clear")
                    }
                }
            }

            if (state.events.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (state.watchedDevices.isEmpty()) {
                                "No watched devices yet"
                            } else {
                                "Waiting for watched events"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (state.watchedDevices.isEmpty()) {
                                "Scan for BLE broadcast devices (like a Shelly BLU Button) or pair a Flic 2 button directly."
                            } else {
                                "Events from your watched devices and paired Flic 2 buttons will appear here automatically."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onOpenScanner) {
                                Text("Scan BLE")
                            }
                            if (state.watchedDevices.isEmpty()) {
                                FilledTonalButton(onClick = onPairFlic2) {
                                    Text("Pair Flic 2")
                                }
                            } else {
                                OutlinedButton(onClick = onOpenWatched) {
                                    Text("Watched Devices")
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
                ) {
                    items(
                        items = state.events,
                        key = { it.id }
                    ) { event ->
                        val activeProfile = profileByWatchId[event.watchedDeviceId] ?: event.deviceProfile
                        RecordedEventCard(
                            event = event,
                            activeProfile = activeProfile,
                            nowEpochMs = state.nowEpochMs,
                            onClick = { onEventClick(event) }
                        )
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear recorded events?") },
            text = { Text("This deletes all saved event timestamps and payloads. Your watched devices stay active.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearEvents()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Clear Events")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun resolveEventClassification(
    event: BleRecordedEvent,
    activeProfile: DeviceProfile
): DetectedEventInfo {
    if (event.source.startsWith("Flic 2", ignoreCase = true)) {
        return DetectedEventInfo(
            eventLabel = event.detectedEvent,
            detail = event.detectedEventDetail,
            protocolFields = event.payload.serviceData.entries.map { it.key to it.value },
            effectiveProfile = DeviceProfile.FLIC_BUTTON
        )
    }
    return PayloadParser.classifyEvent(activeProfile, event.deviceName, event.payload)
}

@Composable
private fun RecordedEventCard(
    event: BleRecordedEvent,
    activeProfile: DeviceProfile,
    nowEpochMs: Long,
    onClick: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }
    val formattedTimestamp = timeFormatter.format(Date(event.timestampEpochMs))
    val relativeAgo = RelativeTimeFormatter.formatAgo(event.timestampEpochMs, nowEpochMs)
    val isFlic2Gatt = event.source.startsWith("Flic 2", ignoreCase = true)
    val classified = remember(event.id, activeProfile, event.detectedEvent, event.detectedEventDetail) {
        resolveEventClassification(event, activeProfile)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = event.deviceName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = if (isFlic2Gatt) "Flic 2" else classified.effectiveProfile.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = if (isFlic2Gatt) "GATT" else "${event.payload.rawByteCount} B",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Prominent detected event badge
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text(
                        text = classified.eventLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    if (!classified.detail.isNullOrBlank()) {
                        Text(
                            text = classified.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!event.actionSummary.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = event.actionSummary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = event.deviceAddress,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (event.rssi != 0) {
                    Text(
                        text = "${event.rssi} dBm",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (event.duplicateCount > 1) {
                    Text(
                        text = "×${event.duplicateCount} burst",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedTimestamp,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = relativeAgo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Event Payload Detail Screen
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventPayloadDetailScreen(
    event: BleRecordedEvent?,
    activeProfile: DeviceProfile,
    nowEpochMs: Long,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event Payload") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
                actions = {
                    if (event != null && event.payload.rawHex.isNotBlank()) {
                        TextButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("BLE Payload Hex", event.payload.rawHex))
                                Toast.makeText(context, "Raw hex copied", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Copy Hex")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        if (event == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Event not found.")
            }
            return@Scaffold
        }

        val fullTimeFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS z", Locale.getDefault()) }
        val isFlic2Gatt = event.source.startsWith("Flic 2", ignoreCase = true)
        val classified = remember(event.id, activeProfile, event.detectedEvent, event.detectedEventDetail) {
            resolveEventClassification(event, activeProfile)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Highlighted Detected Event Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "DETECTED EVENT • ${classified.effectiveProfile.displayName.uppercase(Locale.US)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f)
                    )
                    Text(
                        text = classified.eventLabel,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    if (!classified.detail.isNullOrBlank()) {
                        Text(
                            text = classified.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            // Device & Timestamp Metadata
            DetailSectionCard(title = "Event Summary") {
                KeyValueRow("Device", event.deviceName)
                KeyValueRow("Device Profile", classified.effectiveProfile.displayName)
                KeyValueRow("MAC Address", event.deviceAddress, monospace = true)
                KeyValueRow("Timestamp", fullTimeFormat.format(Date(event.timestampEpochMs)))
                KeyValueRow(
                    "Relative",
                    RelativeTimeFormatter.formatAgo(event.timestampEpochMs, nowEpochMs)
                )
                if (event.rssi != 0) {
                    KeyValueRow("Signal (RSSI)", "${event.rssi} dBm")
                }
                KeyValueRow("Source", event.source)
                if (!event.actionSummary.isNullOrBlank()) {
                    KeyValueRow("Action Triggered", event.actionSummary)
                }
                if (event.duplicateCount > 1) {
                    KeyValueRow("Burst Packets", "${event.duplicateCount} identical packets merged")
                }
            }

            // Protocol-decoded fields (Shelly BLU BTHome v2 or Flic 2 GATT)
            if (classified.protocolFields.isNotEmpty()) {
                DetailSectionCard(title = "Decoded Protocol Details (${if (isFlic2Gatt) "Flic 2" else classified.effectiveProfile.shortLabel})") {
                    for ((label, value) in classified.protocolFields) {
                        KeyValueRow(label, value)
                    }
                }
            }

            // Structured Advertisement Fields (for passive BLE broadcasts)
            if (!isFlic2Gatt || event.payload.rawByteCount > 0) {
                DetailSectionCard(title = "Advertisement Fields") {
                    if (!event.payload.advertisedName.isNullOrBlank()) {
                        KeyValueRow("Local Name", event.payload.advertisedName)
                    }
                    if (event.payload.advertiseFlags >= 0) {
                        KeyValueRow(
                            "Flags",
                            String.format(Locale.US, "0x%02X", event.payload.advertiseFlags),
                            monospace = true
                        )
                    }
                    if (event.payload.txPowerLevel != Int.MIN_VALUE) {
                        KeyValueRow("TX Power", "${event.payload.txPowerLevel} dBm")
                    }
                    if (event.payload.serviceUuids.isNotEmpty()) {
                        KeyValueRow(
                            "Service UUIDs",
                            event.payload.serviceUuids.joinToString("\n"),
                            monospace = true
                        )
                    }
                    if (event.payload.serviceData.isNotEmpty()) {
                        event.payload.serviceData.forEach { (uuid, hex) ->
                            KeyValueRow("Service Data\n$uuid", hex.ifBlank { "(empty)" }, monospace = true)
                        }
                    }
                    if (event.payload.manufacturerData.isNotEmpty()) {
                        event.payload.manufacturerData.forEach { (id, hex) ->
                            val idLabel = String.format(Locale.US, "Mfr 0x%04X (%d)", id, id)
                            KeyValueRow(idLabel, hex.ifBlank { "(empty)" }, monospace = true)
                        }
                    }
                }

                // Raw Hex Dump
                DetailSectionCard(title = "Raw Advertisement Payload (${event.payload.rawByteCount} bytes)") {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = PayloadParser.formatHexDump(event.payload.rawHex),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            content()
        }
    }
}

@Composable
private fun KeyValueRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.58f)
        )
    }
}

// ---------------------------------------------------------------------------
// 3. Interactive Scanner Page (Manual Start/Stop, Tap Device to Watch)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScannerScreen(
    state: BleMonitorUiState,
    onBack: () -> Unit,
    onToggleScan: () -> Unit,
    onPairFlic2: () -> Unit,
    onClearScan: () -> Unit,
    onSearchChanged: (String) -> Unit,
    onSortSelected: (DeviceSortOption) -> Unit,
    onDeviceSelected: (BleDeviceRecord) -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestEnableBluetooth: () -> Unit
) {
    val watchedAddresses = remember(state.watchedDevices) {
        state.watchedDevices.map { it.address.uppercase(Locale.US) }.toSet()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScanStatusDot(isScanning = state.isScanning)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Scan BLE Devices",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (state.isScanning) "Scanning nearby..." else "Tap Start to scan",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
                actions = {
                    if (state.uniqueScanDevices > 0) {
                        TextButton(onClick = onClearScan) {
                            Text("Clear")
                        }
                    }
                    FilledTonalButton(
                        onClick = onToggleScan,
                        enabled = state.isBleSupported,
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Text(if (state.isScanning) "Stop" else "Start")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            SummaryStatsRow(state = state)

            Spacer(modifier = Modifier.height(10.dp))

            // Direct Flic 2 Pairing Banner
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Have a Flic 2 Button?",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "Pair directly for Single Click, Double Click & Hold (no Flic app needed).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    Button(
                        onClick = onPairFlic2,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Pair Flic 2")
                    }
                }
            }

            EnvironmentBanners(
                state = state,
                onRequestPermissions = onRequestPermissions,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onRequestEnableBluetooth = onRequestEnableBluetooth
            )

            if (state.scanErrorMessage != null && state.hasScanPermission && state.isBluetoothEnabled) {
                Spacer(modifier = Modifier.height(10.dp))
                StatusBanner(
                    title = "Scanner Notice",
                    message = state.scanErrorMessage,
                    primaryActionLabel = "Retry",
                    onPrimaryAction = onToggleScan
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChanged,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Filter by device name or MAC address") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                trailingIcon = if (state.searchQuery.isNotEmpty()) {
                    {
                        TextButton(onClick = { onSearchChanged("") }) {
                            Text("Clear")
                        }
                    }
                } else null
            )

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(DeviceSortOption.entries) { option ->
                    FilterChip(
                        selected = state.sortOption == option,
                        onClick = { onSortSelected(option) },
                        label = { Text(option.label) }
                    )
                }
            }

            Text(
                text = "Tap any device below to configure background watching",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp)
            )

            if (state.scannedDevices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when {
                                state.searchQuery.isNotBlank() -> "No matching devices"
                                state.isScanning -> "Listening for BLE broadcasts..."
                                else -> "Scanner is idle"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when {
                                state.searchQuery.isNotBlank() -> "Try clearing your search filter."
                                state.isScanning -> "Press your Shelly BLU Button or Flic Button, or wait for nearby advertisements."
                                else -> "Tap Start in the top right to discover nearby BLE devices."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(
                        items = state.scannedDevices,
                        key = { it.address }
                    ) { record ->
                        BleDeviceCard(
                            record = record,
                            nowEpochMs = state.nowEpochMs,
                            isWatched = watchedAddresses.contains(record.address.uppercase(Locale.US)),
                            onClick = { onDeviceSelected(record) }
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Configure Watch Screen (Device Type + What to Watch For + Low Power Toggle)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureWatchScreen(
    existing: WatchedDevice?,
    initialAddress: String,
    initialName: String?,
    initialPayload: BlePayloadSnapshot?,
    flic2Status: Flic2ButtonStatus?,
    togglConfig: TogglAccountConfig,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onPairFlic2: () -> Unit,
    onOpenTogglSettings: () -> Unit,
    onTestTogglStart: (String, Long?, List<String>, Boolean) -> Unit,
    onTestTogglStop: () -> Unit,
    onBack: () -> Unit,
    onSave: (WatchedDevice) -> Unit,
    onDelete: (String) -> Unit
) {
    val context = LocalContext.current
    val isFlic2Paired = existing?.isFlic2Paired == true
    val autoDetectedProfile = remember(initialName, initialPayload) {
        PayloadParser.detectDeviceProfile(initialName, initialPayload)
    }
    val discoveredServiceUuid = remember(initialPayload) {
        initialPayload?.serviceData?.keys?.firstOrNull()
    }
    val discoveredMfrId = remember(initialPayload) {
        initialPayload?.manufacturerData?.keys?.firstOrNull()
    }

    var label by remember(existing, initialName, initialAddress) {
        mutableStateOf(existing?.label ?: initialName?.takeIf { it.isNotBlank() } ?: initialAddress)
    }
    var selectedProfile by remember(existing, autoDetectedProfile) {
        mutableStateOf(existing?.deviceProfile ?: autoDetectedProfile ?: DeviceProfile.GENERIC)
    }
    var matchAddress by remember(existing) { mutableStateOf(existing?.matchAddress ?: true) }
    var matchName by remember(existing) {
        mutableStateOf(existing?.matchName ?: false)
    }
    var nameFilter by remember(existing, initialName) {
        mutableStateOf(existing?.name ?: initialName ?: "")
    }
    var matchServiceData by remember(existing) {
        mutableStateOf(existing?.matchServiceDataUuid ?: false)
    }
    var serviceDataUuid by remember(existing, discoveredServiceUuid) {
        mutableStateOf(existing?.serviceDataUuid ?: discoveredServiceUuid ?: PayloadParser.BTHOME_V2_UUID)
    }
    var matchManufacturer by remember(existing) {
        mutableStateOf(existing?.matchManufacturerId ?: false)
    }
    var manufacturerIdText by remember(existing, discoveredMfrId) {
        mutableStateOf(
            (existing?.manufacturerId ?: discoveredMfrId)?.toString() ?: ""
        )
    }
    var useLowPowerScan by remember(existing) {
        mutableStateOf(existing?.useLowPowerScan ?: true)
    }
    var deduplicateBursts by remember(existing) {
        mutableStateOf(existing?.deduplicateBursts ?: true)
    }
    var notifyOnEvent by remember(existing) {
        mutableStateOf(existing?.notifyOnEvent ?: false)
    }
    var notifyIgnoreBeacons by remember(existing) {
        mutableStateOf(existing?.notifyIgnoreBeacons ?: true)
    }
    var eventActions by remember(existing) {
        mutableStateOf(existing?.eventActions ?: emptyMap())
    }
    var enabled by remember(existing) {
        mutableStateOf(existing?.enabled ?: true)
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    val parsedMfrId = manufacturerIdText.trim().let { text ->
        when {
            text.isEmpty() -> null
            text.startsWith("0x", ignoreCase = true) -> text.drop(2).toIntOrNull(16)
            else -> text.toIntOrNull()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            isFlic2Paired -> "Configure Flic 2 Button"
                            existing == null -> "Watch Device"
                            else -> "Edit Watch Rule"
                        }
                    )
                },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Selected device header
            DetailSectionCard(title = "Selected Device") {
                KeyValueRow("MAC Address", initialAddress, monospace = true)
                if (!initialName.isNullOrBlank()) {
                    KeyValueRow("Device Name", initialName)
                }
                if (!isFlic2Paired && discoveredServiceUuid != null) {
                    KeyValueRow("Seen Service Data", discoveredServiceUuid, monospace = true)
                }
                if (!isFlic2Paired && discoveredMfrId != null) {
                    KeyValueRow(
                        "Seen Manufacturer ID",
                        String.format(Locale.US, "0x%04X (%d)", discoveredMfrId, discoveredMfrId),
                        monospace = true
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Display Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (isFlic2Paired) {
                // Dedicated Flic 2 direct GATT status card
                DetailSectionCard(title = "Flic 2 Direct Connection (GATT)") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Link Status",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Flic2ConnectionBadge(status = flic2Status, enabled = enabled)
                    }
                    if (!flic2Status?.serialNumber.isNullOrBlank()) {
                        KeyValueRow("Serial Number", flic2Status!!.serialNumber!!, monospace = true)
                    }
                    if (flic2Status?.firmwareVersion != null) {
                        KeyValueRow("Firmware", "v${flic2Status.firmwareVersion}")
                    }
                    if (flic2Status?.batteryPercent != null) {
                        val volt = flic2Status.batteryVoltage?.let {
                            String.format(Locale.US, " (%.2f V)", it)
                        } ?: ""
                        KeyValueRow("Battery", "${flic2Status.batteryPercent}%$volt")
                    }
                    if (flic2Status?.pressCount != null) {
                        KeyValueRow("Total Presses", "#${flic2Status.pressCount}")
                    }
                    if (!flic2Status?.lastError.isNullOrBlank()) {
                        Text(
                            text = flic2Status!!.lastError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = "Delivers Single Click, Double Click, and Hold directly over Flic's encrypted GATT connection—even offline clicks queued on the button preserve exact timestamps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // Device Profile Selection (with auto-detection indicator)
                DetailSectionCard(title = "Device Type & Event Decoding") {
                    if (autoDetectedProfile != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Auto-detected from broadcast: ${autoDetectedProfile.displayName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    } else {
                        Text(
                            text = "Select the device profile to classify captured payloads:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DeviceProfile.entries) { profile ->
                            FilterChip(
                                selected = selectedProfile == profile,
                                onClick = { selectedProfile = profile },
                                label = { Text(profile.displayName) }
                            )
                        }
                    }

                    Text(
                        text = selectedProfile.supportedEventsNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (selectedProfile == DeviceProfile.FLIC_BUTTON) {
                        Button(
                            onClick = onPairFlic2,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Pair Flic 2 for Single Click / Double Click / Hold")
                        }
                    }
                }

                // What to watch for
                DetailSectionCard(title = "What to Watch For (Hardware Filter)") {
                    ToggleSettingRow(
                        title = "Match MAC Address",
                        subtitle = initialAddress,
                        checked = matchAddress,
                        onCheckedChange = { matchAddress = it }
                    )

                    ToggleSettingRow(
                        title = "Match Device Name",
                        subtitle = "Only match packets advertising this exact local name",
                        checked = matchName,
                        onCheckedChange = { matchName = it }
                    )
                    if (matchName) {
                        OutlinedTextField(
                            value = nameFilter,
                            onValueChange = { nameFilter = it },
                            label = { Text("Device Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ToggleSettingRow(
                        title = "Match Service Data UUID",
                        subtitle = "e.g. 0000fcd2-... (BTHome v2 / Shelly BLU)",
                        checked = matchServiceData,
                        onCheckedChange = { matchServiceData = it }
                    )
                    if (matchServiceData) {
                        OutlinedTextField(
                            value = serviceDataUuid,
                            onValueChange = { serviceDataUuid = it },
                            label = { Text("Service Data UUID (full or 4-hex)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ToggleSettingRow(
                        title = "Match Manufacturer ID",
                        subtitle = "Filter by BLE Company ID (decimal or 0x hex)",
                        checked = matchManufacturer,
                        onCheckedChange = { matchManufacturer = it }
                    )
                    if (matchManufacturer) {
                        OutlinedTextField(
                            value = manufacturerIdText,
                            onValueChange = { manufacturerIdText = it },
                            label = { Text("Manufacturer ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Optional brief system notification (5s)
            DetailSectionCard(title = "System Notification") {
                val previewName = label.trim().ifBlank { initialName ?: initialAddress }
                val sampleAction = if (isFlic2Paired) "Single Click" else "Single Press"
                ToggleSettingRow(
                    title = "Brief Event Notification (5s)",
                    subtitle = "Shows a 5-second alert like \"$sampleAction on $previewName\" when an action is detected",
                    checked = notifyOnEvent,
                    onCheckedChange = { checked ->
                        notifyOnEvent = checked
                        if (checked && !hasNotificationPermission) {
                            onRequestNotificationPermission()
                        }
                    }
                )

                if (notifyOnEvent) {
                    if (!isFlic2Paired) {
                        ToggleSettingRow(
                            title = "Ignore Periodic Beacons",
                            subtitle = "Skip battery/status heartbeats so only button presses notify",
                            checked = notifyIgnoreBeacons,
                            onCheckedChange = { notifyIgnoreBeacons = it }
                        )
                    }

                    if (!hasNotificationPermission) {
                        OutlinedButton(
                            onClick = onRequestNotificationPermission,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant Notification Permission")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { EventNotifier.showTestNotification(context, previewName) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Send Test Notification (5s)")
                        }
                    }
                }
            }

            // Per-button-press Toggl Track actions
            val effectiveProfile = if (isFlic2Paired) DeviceProfile.FLIC_BUTTON else selectedProfile
            val triggerEvents = remember(effectiveProfile, isFlic2Paired) {
                availableTriggerEvents(effectiveProfile, isFlic2Paired)
            }
            ButtonActionsSection(
                availableEvents = triggerEvents,
                eventActions = eventActions,
                onEventActionChanged = { eventKey, updatedConfig ->
                    eventActions = eventActions.toMutableMap().apply {
                        if (updatedConfig.actionType == ButtonActionType.NONE) {
                            remove(eventKey)
                        } else {
                            put(eventKey, updatedConfig)
                        }
                    }
                },
                togglConfig = togglConfig,
                onOpenTogglSettings = onOpenTogglSettings,
                onTestStart = { desc, projId, tags, billable ->
                    onTestTogglStart(desc, projId, tags, billable)
                    Toast.makeText(context, "Toggl start queued", Toast.LENGTH_SHORT).show()
                },
                onTestStop = {
                    onTestTogglStop()
                    Toast.makeText(context, "Toggl stop queued", Toast.LENGTH_SHORT).show()
                }
            )

            // Power & Recording options
            DetailSectionCard(title = if (isFlic2Paired) "Background Connection" else "Background Scan & Recording") {
                if (!isFlic2Paired) {
                    ToggleSettingRow(
                        title = "Use Low Power Scan",
                        subtitle = if (useLowPowerScan) {
                            "ON: Lowest battery (~1–3%/day, ~5s scan interval). Brief ~1.5s button presses may occasionally need a second press."
                        } else {
                            "OFF (Balanced): Faster catch rate (~3–7%/day) — recommended for brief button presses like Shelly BLU Button."
                        },
                        checked = useLowPowerScan,
                        onCheckedChange = { useLowPowerScan = it }
                    )

                    ToggleSettingRow(
                        title = "Merge Burst Duplicates (5s)",
                        subtitle = "Combine identical re-transmitted packets from a single button press into one event",
                        checked = deduplicateBursts,
                        onCheckedChange = { deduplicateBursts = it }
                    )
                }

                ToggleSettingRow(
                    title = if (isFlic2Paired) {
                        "Active (Keep Connected + Auto-start on Boot)"
                    } else {
                        "Active (Background + Auto-start on Boot)"
                    },
                    subtitle = if (isFlic2Paired) {
                        "Keeps a lightweight connectedDevice service running while enabled so clicks fire immediately in the background"
                    } else {
                        "Registers hardware-filtered PendingIntent scan and re-arms automatically on reboot"
                    },
                    checked = enabled,
                    onCheckedChange = { enabled = it }
                )
            }

            if (validationError != null) {
                Text(
                    text = validationError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Button(
                onClick = {
                    val cleanedActions = eventActions
                        .filterValues { it.actionType != ButtonActionType.NONE }
                        .mapValues { (_, cfg) ->
                            cfg.copy(togglDescription = cfg.togglDescription.trim())
                        }
                    val candidate = WatchedDevice(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        label = label.trim().ifBlank { initialName ?: initialAddress },
                        address = initialAddress.trim().uppercase(Locale.US),
                        name = nameFilter.trim().ifBlank { null },
                        deviceProfile = if (isFlic2Paired) DeviceProfile.FLIC_BUTTON else selectedProfile,
                        isFlic2Paired = isFlic2Paired,
                        matchAddress = if (isFlic2Paired) true else matchAddress,
                        matchName = if (isFlic2Paired) false else matchName,
                        matchServiceDataUuid = if (isFlic2Paired) false else matchServiceData,
                        serviceDataUuid = if (!isFlic2Paired && matchServiceData) serviceDataUuid.trim().ifBlank { null } else null,
                        matchManufacturerId = if (isFlic2Paired) false else matchManufacturer,
                        manufacturerId = if (!isFlic2Paired && matchManufacturer) parsedMfrId else null,
                        useLowPowerScan = useLowPowerScan,
                        deduplicateBursts = if (isFlic2Paired) false else deduplicateBursts,
                        notifyOnEvent = notifyOnEvent,
                        notifyIgnoreBeacons = notifyIgnoreBeacons,
                        eventActions = cleanedActions,
                        enabled = enabled,
                        createdAtEpochMs = existing?.createdAtEpochMs ?: System.currentTimeMillis()
                    )
                    if (!candidate.hasValidFilter()) {
                        validationError = "Enable at least one valid filter criterion (Android requires a hardware filter for screen-off scanning)."
                    } else {
                        validationError = null
                        onSave(candidate)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (existing == null) "Save & Start Watching" else "Save Changes")
            }

            if (existing != null) {
                OutlinedButton(
                    onClick = { onDelete(existing.id) },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isFlic2Paired) "Unpair & Remove Flic 2" else "Remove Watched Device")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// ---------------------------------------------------------------------------
// 5. Registered Watched Devices Page
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchedDevicesScreen(
    state: BleMonitorUiState,
    onBack: () -> Unit,
    onOpenScanner: () -> Unit,
    onPairFlic2: () -> Unit,
    onOpenTogglSettings: () -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onEditDevice: (WatchedDevice) -> Unit,
    onDeleteDevice: (String) -> Unit,
    onRearmScans: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestEnableBluetooth: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<WatchedDevice?>(null) }
    val (isMonitorActive, monitorSummary) = formatCombinedMonitorSummary(state)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Watched Devices") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = onOpenTogglSettings,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Text("Toggl")
                    }
                    FilledTonalButton(
                        onClick = onOpenScanner,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        Text("+ Scan")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Background service status card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isMonitorActive) {
                                "Background Monitor Armed"
                            } else {
                                "Background Monitor Inactive"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$monitorSummary • Auto-rearms on boot",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onRearmScans) {
                        Text("Re-arm")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onPairFlic2,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+ Pair Flic 2")
                }
                OutlinedButton(
                    onClick = onOpenScanner,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+ Scan BLE")
                }
            }

            EnvironmentBanners(
                state = state,
                onRequestPermissions = onRequestPermissions,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onRequestEnableBluetooth = onRequestEnableBluetooth
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (state.watchedDevices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No registered watched devices",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Scan for BLE broadcast devices (like Shelly BLU) or pair a Flic 2 button directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(
                        items = state.watchedDevices,
                        key = { it.id }
                    ) { watched ->
                        val deviceEvents = state.events.filter { it.watchedDeviceId == watched.id }
                        val lastEvent = deviceEvents.firstOrNull()
                        val flic2Status = if (watched.isFlic2Paired) {
                            state.flic2Statuses[watched.address.trim().uppercase(Locale.US)]
                        } else null
                        WatchedDeviceCard(
                            device = watched,
                            flic2Status = flic2Status,
                            eventCount = deviceEvents.size,
                            lastEventEpochMs = lastEvent?.timestampEpochMs,
                            nowEpochMs = state.nowEpochMs,
                            onToggleEnabled = { onToggleEnabled(watched.id, it) },
                            onEdit = { onEditDevice(watched) },
                            onDelete = { pendingDelete = watched }
                        )
                    }
                }
            }
        }
    }

    if (pendingDelete != null) {
        val isFlic = pendingDelete!!.isFlic2Paired
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(if (isFlic) "Unpair ${pendingDelete!!.displayName}?" else "Remove ${pendingDelete!!.displayName}?") },
            text = {
                Text(
                    if (isFlic) {
                        "This will disconnect and forget this Flic 2 button from BLE Monitor. Existing recorded events remain in your log."
                    } else {
                        "Background monitoring for this device will stop. Existing recorded events remain in your log."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDevice(pendingDelete!!.id)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(if (isFlic) "Unpair & Remove" else "Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun WatchedDeviceCard(
    device: WatchedDevice,
    flic2Status: Flic2ButtonStatus?,
    eventCount: Int,
    lastEventEpochMs: Long?,
    nowEpochMs: Long,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val activeBindings = remember(device.eventActions) {
        device.eventActions.entries.filter { it.value.actionType != ButtonActionType.NONE }
    }
    val togglChipLabel = when (activeBindings.size) {
        0 -> null
        1 -> "Toggl (1)"
        else -> "Toggl (${activeBindings.size})"
    }
    val chips = buildList {
        if (!device.isFlic2Paired) {
            add(device.deviceProfile.shortLabel)
        }
        if (togglChipLabel != null) add(togglChipLabel)
        if (device.notifyOnEvent) add("Notify 5s")
        if (!device.isFlic2Paired) {
            if (device.matchAddress) add("MAC")
            if (device.matchName && !device.name.isNullOrBlank()) add("Name")
            if (device.matchServiceDataUuid && !device.serviceDataUuid.isNullOrBlank()) add("Service Data")
            if (device.matchManufacturerId && device.manufacturerId != null) add("Mfr")
            add(if (device.useLowPowerScan) "Low Power" else "Balanced")
            if (device.deduplicateBursts) add("Dedup")
        } else {
            add("GATT Direct")
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = device.address,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = device.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (device.isFlic2Paired) {
                    item {
                        Flic2ConnectionBadge(status = flic2Status, enabled = device.enabled)
                    }
                }
                items(chips) { label ->
                    val isProfileChip = label == device.deviceProfile.shortLabel
                    val isHighlightChip = label == "Notify 5s" || label.startsWith("Toggl")
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when {
                            isProfileChip -> MaterialTheme.colorScheme.primaryContainer
                            isHighlightChip -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isProfileChip -> MaterialTheme.colorScheme.onPrimaryContainer
                                isHighlightChip -> MaterialTheme.colorScheme.onSecondaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (activeBindings.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for ((eventKey, cfg) in activeBindings) {
                        Text(
                            text = "$eventKey → ${cfg.summaryLabel()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val statsText = if (lastEventEpochMs != null) {
                    "$eventCount events • Last: ${RelativeTimeFormatter.formatAgo(lastEventEpochMs, nowEpochMs)}"
                } else {
                    "No events recorded yet"
                }
                Text(
                    text = statsText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row {
                    TextButton(onClick = onEdit) {
                        Text("Edit")
                    }
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Shared UI Components
// ---------------------------------------------------------------------------

@Composable
private fun EnvironmentBanners(
    state: BleMonitorUiState,
    onRequestPermissions: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestEnableBluetooth: () -> Unit
) {
    val context = LocalContext.current
    val needsNotificationPermission = !state.hasNotificationPermission &&
        state.watchedDevices.any { it.enabled && it.notifyOnEvent }

    if (!state.isBleSupported) {
        Spacer(modifier = Modifier.height(10.dp))
        StatusBanner(
            title = "Bluetooth LE Unavailable",
            message = "This device does not report Bluetooth Low Energy hardware support."
        )
    } else if (!state.hasScanPermission || !state.hasConnectPermission) {
        Spacer(modifier = Modifier.height(10.dp))
        StatusBanner(
            title = "Bluetooth Permission Required",
            message = "Grant Bluetooth scan & connect permissions to discover BLE devices and maintain paired Flic 2 links.",
            primaryActionLabel = "Grant Permission",
            onPrimaryAction = onRequestPermissions,
            secondaryActionLabel = "App Settings",
            onSecondaryAction = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        )
    } else if (!state.hasBackgroundScanPermission) {
        Spacer(modifier = Modifier.height(10.dp))
        StatusBanner(
            title = "Background Location Needed (Android 10–11)",
            message = "Allow 'All the time' location access in App Settings so Android delivers background BLE scans while the screen is off.",
            primaryActionLabel = "App Settings",
            onPrimaryAction = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        )
    } else if (!state.isBluetoothEnabled) {
        Spacer(modifier = Modifier.height(10.dp))
        StatusBanner(
            title = "Bluetooth Is Off",
            message = "Turn on Bluetooth to scan and receive background events from watched devices and Flic 2 buttons.",
            primaryActionLabel = "Enable Bluetooth",
            onPrimaryAction = onRequestEnableBluetooth
        )
    } else if (needsNotificationPermission) {
        Spacer(modifier = Modifier.height(10.dp))
        StatusBanner(
            title = "Notification Permission Needed",
            message = "Allow notifications so watched devices with Brief Event Notification enabled can show 5-second alerts.",
            primaryActionLabel = "Allow Notifications",
            onPrimaryAction = onRequestNotificationPermission,
            secondaryActionLabel = "App Settings",
            onSecondaryAction = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        )
    }
}

@Composable
private fun ScanStatusDot(isScanning: Boolean) {
    val color = if (isScanning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
    val alpha = if (isScanning) {
        val transition = rememberInfiniteTransition(label = "scanPulse")
        val animated by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 800),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dotAlpha"
        )
        animated
    } else {
        1f
    }

    Box(
        modifier = Modifier
            .size(11.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun SummaryStatsRow(state: BleMonitorUiState) {
    val formatter = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatTile(
            label = "Broadcasts",
            value = formatter.format(state.totalScanBroadcasts),
            modifier = Modifier.weight(1f)
        )
        StatTile(
            label = "Devices",
            value = formatter.format(state.uniqueScanDevices),
            modifier = Modifier.weight(1f)
        )
        StatTile(
            label = "Active (<10s)",
            value = formatter.format(state.activeRecentlyCount),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BleDeviceCard(
    record: BleDeviceRecord,
    nowEpochMs: Long,
    isWatched: Boolean,
    onClick: () -> Unit
) {
    val numberFormat = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }
    val relativeAgo = RelativeTimeFormatter.formatAgo(record.lastSeenEpochMs, nowEpochMs)
    val isLive = (nowEpochMs - record.lastSeenEpochMs) <= 10_000L
    val detectedProfile = remember(record.name, record.lastPayload) {
        PayloadParser.detectDeviceProfile(record.name, record.lastPayload)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (isLive) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.outline
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = record.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (detectedProfile != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = detectedProfile.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (isWatched) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Watched",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = record.address,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "${record.lastRssi} dBm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Last event: $relativeAgo",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = if (isLive) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = numberFormat.format(record.broadcastCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = if (record.broadcastCount == 1L) "request" else "requests",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(
    title: String,
    message: String,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            if (primaryActionLabel != null && onPrimaryAction != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPrimaryAction) {
                        Text(primaryActionLabel)
                    }
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        OutlinedButton(onClick = onSecondaryAction) {
                            Text(secondaryActionLabel)
                        }
                    }
                }
            }
        }
    }
}
