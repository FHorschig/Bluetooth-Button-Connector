# Bluetooth Button Connector (BLE Monitor)

An Android app (Kotlin + Jetpack Compose + Material 3) that turns physical Bluetooth Low Energy buttons—such as **Shelly BLU Button 1 (`SBBT-002C`)** and **Flic 2**—into reliable, offline-first triggers for logging events, showing brief notifications, and controlling **Toggl Track** timers directly from your phone with no hub, cloud bridge, or companion vendor app required.

---

## Part A: User Guide (For Humans)

### 1. Supported Devices & Button Presses

| Device | Connection Mode | Assignable Button Presses |
| :--- | :--- | :--- |
| **Shelly BLU Button 1 (`SBBT-002C`)** | Passive BLE broadcast (BTHome v2 `0xFCD2`, hardware-filtered `PendingIntent` scan — zero foreground service) | `Single Press` (`0x01`), `Double Press` (`0x02`), `Triple Press` (`0x03`), `Long Press` (`0x04`), `Hold Press` (`0x80` / legacy `0xFE`) |
| **Flic 2** | Direct encrypted BLE GATT via embedded official Flic 2 SDK (no Flic app or account needed) | `Single Click`, `Double Click`, `Hold`, `Button Down`, `Button Up` |
| **Generic BLE** | Passive BLE broadcast (auto-decodes BTHome v2 if present) | `Single Press`, `Double Press`, `Triple Press`, `Long Press`, `Hold Press`, `Any Event` |

> **Device-specific tips:**
> - **Shelly `SBBT-002C`:** Holding the button emits `Hold Press (0x80)` while held and then `Long Press (0x04)` on release. Assign an action to *either* `Hold Press` (faster, triggers while holding) *or* `Long Press` (triggers on release) to avoid double-triggering.
> - **Flic 2:** `Button Down` and `Button Up` are zero-latency raw press/release edges. They are only logged and triggered when you explicitly assign an action to them, so your Events log stays clean when using `Single Click`, `Double Click`, or `Hold`.
> - **Flic 2 pairing:** If your Flic 2 was previously paired with the official Flic app on the same phone, disconnect or forget it there first (or hold the button for 7 seconds to enter public pairing mode).

---

### 2. Installing & Granting Permissions

1. Sideload the APK (`ble-monitor-vX.Y-debug.apk`) on Android 8.0+ (API 26–35).
2. Grant the requested permissions when prompted:
   - **Android 12+ (API 31+):** Nearby Devices (`BLUETOOTH_SCAN` with `neverForLocation` and `BLUETOOTH_CONNECT`).
   - **Android 8–11 (API 26–30):** Location (`ACCESS_FINE_LOCATION` and, on Android 10–11, *Allow all the time* background location for screen-off scanning).
   - **Android 13+ (API 33+):** Notifications (`POST_NOTIFICATIONS`), needed only if you enable 5-second event notifications or pair a Flic 2 button.

---

### 3. Adding a Shelly BLU Button (or Generic BLE Device)

1. From the **BLE Events** home screen, tap **Scan**.
2. Tap **Start** in the top right and press your Shelly BLU Button so it broadcasts.
3. Tap your device in the scan list to open **Watch Device**.
4. Configure:
   - **Display Label:** Friendly name shown in the Events log and notifications.
   - **Device Type:** Auto-detected for Shelly BLU (`SBBT-*` / BTHome v2 `0xFCD2`) and Flic, or pick manually.
   - **Hardware Filter:** MAC address is enabled by default (Android requires at least one hardware filter for screen-off background delivery).
   - **Brief Event Notification (5s):** Optional heads-up notification (e.g., `"Single Press on Desk Button"`) that auto-dismisses after 5 seconds. Enable **Ignore Periodic Beacons** to skip battery heartbeats.
   - **Button Press Actions:** Assign Toggl timer actions per press (see Section 5).
   - **Use Low Power Scan:**
     - **ON (Low Power):** Lowest battery (~1–3%/day, ~5s scan interval); occasional short ~1.5s presses may be missed.
     - **OFF (Balanced):** Faster catch rate (~3–7%/day) — recommended for brief button presses like Shelly BLU Button.
   - **Active (Background + Auto-start on Boot):** Keeps monitoring active across app restarts, Bluetooth toggles, and phone reboots.
5. Tap **Save & Start Watching**.

---

### 4. Pairing a Flic 2 Button

1. Tap **+ Pair Flic 2** from **Watched Devices**, **Scan**, or the empty **BLE Events** screen.
2. Hold your Flic 2 button down for **6–7 seconds** until its LED flashes.
3. Keep the button near your phone and tap **Pair & Connect** if Android displays a Bluetooth pairing prompt.
4. Once paired, BLE Monitor opens **Configure Flic 2 Button** automatically so you can name it, enable 5-second notifications, and assign press actions.
5. To unpair later, open the button in **Watched Devices** and tap **Unpair & Remove Flic 2**.

> **Background & battery behavior:** A lightweight `connectedDevice` Foreground Service (**Flic 2 Background Link**) runs *only* while at least one paired Flic 2 button is enabled. If you only use passive BLE buttons (like Shelly BLU) or disable all Flic 2 buttons, no foreground service runs. Clicks made while out of range are queued inside the Flic 2 button and delivered with their original timestamps upon reconnect.

---

### 5. Connecting Toggl Track & Assigning Press Actions

1. Open **Watched Devices → Toggl** (or tap **Connect Toggl Account** inside any device's action section).
2. Paste your Toggl Track API token (found at `track.toggl.com → Profile settings`, bottom of page) and tap **Verify & Load Workspaces / Projects**.
3. Select your workspace; projects are cached locally so you can configure buttons offline.
4. On any watched device's configuration screen, under **Button Press Actions (Toggl Track)**:
   - Tap **Configure** on any available press (e.g., `Single Click`, `Double Click`, `Hold`).
   - Pick **None**, **Start Timer**, or **Stop Timer**.
   - For **Start Timer**, set a per-press **Description**, optional **Project**, comma-separated **Tags**, and **Billable** toggle. Starting a timer while one is already running starts a new entry.
   - Use **Test Start Timer** / **Test Stop Timer** to verify your setup immediately.
5. **Offline-first sync:** Every press records the exact timestamp locally in a persistent queue and schedules a `WorkManager` sync. If you start and stop while offline (or switch tasks offline), entries are collapsed locally with exact start/stop durations and uploaded automatically as soon as connectivity returns.

---

### 6. Inspecting Logged Events

- The main **BLE Events** screen shows every captured event with device name, profile badge, detected press/event, triggered Toggl action summary, timestamp, and live relative time (`Just now`, seconds, minutes, hours, days, weeks, months).
- Tap any event to inspect full metadata, decoded BTHome v2 or Flic 2 GATT details (battery, firmware, packet ID / press count, serial number), advertisement fields, and a copyable raw hex dump.

---

## Part B: Developer & Agent Guide (Building & Extending)

### 1. Toolchain & Build Requirements

- **Language / UI:** Kotlin `1.9.24`, Jetpack Compose (`compose-bom:2024.06.00`), Material 3, Android Gradle Plugin `8.5.2`, Gradle `8.8`
- **JDK:** Java 17+ (`sourceCompatibility` / `targetCompatibility` = `JavaVersion.VERSION_17`)
- **Android SDK:** `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`
- **Repositories:** `google()`, `mavenCentral()`, and `maven("https://jitpack.io")` (required for `com.github.50ButtonsEach:flic2lib-android:2.1.1`)
- **SDK configuration:** Create a local `local.properties` (git-ignored) pointing to your Android SDK, e.g.:
  ```properties
  sdk.dir=/opt/android-sdk
  ```

### 2. Build, Test & Verification Commands

```bash
# Run all JVM unit tests and build the debug APK
gradle testDebugUnitTest assembleDebug --no-daemon

# Output APK path:
# app/build/outputs/apk/debug/app-debug.apk

# Verify APK signature and manifest/version metadata
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs app/build/outputs/apk/debug/app-debug.apk
$ANDROID_HOME/build-tools/35.0.0/aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk
```

> **In-place upgrade rule:** Always increment `versionCode` (and `versionName`) in `app/build.gradle.kts` and keep signing with the same keystore so existing users can install updates directly over previous builds without uninstalling or losing stored watched devices, event history, or Toggl credentials.

---

### 3. Architecture & File Map

```text
app/src/main/java/com/antigravity/blemonitor/
├── BleMonitorApplication.kt          # Initializes Flic2Controller on process start
├── MainActivity.kt                   # Compose navigation host & core screens:
│                                     #   EventsHomeScreen, EventPayloadDetailScreen,
│                                     #   ScannerScreen, ConfigureWatchScreen, WatchedDevicesScreen
├── data/
│   ├── Models.kt                     # DeviceProfile, ButtonActionType, ButtonActionConfig,
│   │                                 #   availableTriggerEvents(), WatchedDevice, BleRecordedEvent,
│   │                                 #   BTHomeDecoded, Toggl models
│   └── MonitorStorage.kt             # Thread-safe atomic JSON persistence:
│                                     #   watched_devices_v1.json, recorded_events_v1.json
├── ble/
│   ├── BleScannerManager.kt          # Manual foreground BLE scanner + permission/BT checks
│   ├── BackgroundScanController.kt   # Hardware-filtered PendingIntent scan registration
│   │                                 #   (SCAN_MODE_LOW_POWER & SCAN_MODE_BALANCED)
│   ├── BleBackgroundScanReceiver.kt  # BroadcastReceiver for PendingIntent BLE scan results
│   ├── BootAndBluetoothReceiver.kt   # Re-arms passive scans & Flic 2 links on BOOT_COMPLETED,
│   │                                 #   MY_PACKAGE_REPLACED, and BluetoothAdapter.STATE_ON
│   └── EventNotifier.kt              # 5-second auto-dismissing heads-up notifications
├── flic/
│   ├── Flic2Controller.kt            # Embedded flic2lib-android manager: pairing wizard, GATT
│   │                                 #   connection lifecycle, click & down/up event routing
│   ├── Flic2ForegroundService.kt     # On-demand connectedDevice FGS (runs only when Flic 2 active)
│   └── Flic2TimeUtil.kt              # Pure-Kotlin queued timestamp math & click/edge formatters
├── toggl/
│   ├── TogglActionHandler.kt         # Resolves per-press ButtonActionConfig & enqueues ops
│   ├── TogglApiClient.kt             # Zero-dependency HTTPS client for Toggl Track API v9
│   ├── TogglQueueStore.kt            # Persistent offline queue + TogglQueueReducer
│   └── TogglSyncWorker.kt            # WorkManager CoroutineWorker (NetworkType.CONNECTED)
├── ui/
│   ├── BleMonitorViewModel.kt        # Shared StateFlow VM + 250ms scan coalescing / 1s clock tick
│   ├── FlicUi.kt                     # Flic2PairingDialog, Flic2ConnectionBadge, combined status
│   ├── TogglUi.kt                    # TogglStatusStrip, ButtonActionsSection, TogglSettingsScreen
│   └── theme/Theme.kt                # Material 3 color schemes & typography
└── util/
    ├── PayloadParser.kt              # TLV zero-trimming, BTHome v2 decoder, profile classifier
    └── RelativeTimeFormatter.kt      # Relative time formatting (seconds through years)

app/src/test/java/com/antigravity/blemonitor/
├── flic/Flic2TimeUtilTest.kt
├── toggl/TogglQueueLogicTest.kt
└── util/
    ├── PayloadParserTest.kt
    └── RelativeTimeFormatterTest.kt
```

---

### 4. Extending the App

#### Adding a New BLE Button or Sensor Profile
1. Add a new enum entry to `DeviceProfile` in `data/Models.kt` and return its assignable event labels in `availableTriggerEvents(...)`.
2. Add auto-detection heuristics in `PayloadParser.detectDeviceProfile(...)` and payload decoding/classification in `PayloadParser.classifyEvent(...)`.
3. Add unit tests in `util/PayloadParserTest.kt` using synthetic `BlePayloadSnapshot` fixtures.

#### Adding a New Action Target (e.g., Webhook, Home Assistant, Android Intent)
1. Add a new value to `ButtonActionType` and optional configuration fields to `ButtonActionConfig` in `data/Models.kt` (keep default values for backward compatibility).
2. Serialize/deserialize the new fields inside `MonitorStorage.kt` (`eventActions` JSON object).
3. Add editor controls for the new `ButtonActionType` in `ButtonEventActionEditorCard` (`ui/TogglUi.kt`).
4. Dispatch the new action from `TogglActionHandler.handleEvent(...)` (or generalize it into an `ActionDispatcher` invoked by both `BleBackgroundScanReceiver` and `Flic2Controller`).
5. Return a short status string so it is automatically saved to `BleRecordedEvent.actionSummary` and shown in both the Events log and the 5-second notification.

#### Persistence & Migration Rules
- All persisted files live in `context.filesDir` and use atomic temp-file writes (`atomicWrite`):
  - `watched_devices_v1.json`
  - `recorded_events_v1.json` (capped at `2,000` events)
  - `toggl_config_v1.json`
  - `toggl_queue_v1.json`
- Always keep JSON schema changes additive with sensible defaults and migration fallbacks on load (see `MonitorStorage.loadWatchedDevicesLocked` for the v1.4/v1.5 → v1.6 `eventActions` migration pattern).

#### Important Platform & SDK Constraints for Agents
- **Kotlin 1.9.24:** Do **not** use `continue` or `break` inside inline lambdas (e.g., `optString(...).ifBlank { continue }` fails compilation). Use explicit `val x = ...; if (x.isBlank()) continue`.
- **Android 14/15 `connectedDevice` Foreground Service:** `Flic2ForegroundService` requires `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` and `android:foregroundServiceType="connectedDevice"`. Always wrap `ContextCompat.startForegroundService(...)` in `runCatching { ... }` because Android 12+/14+/15 can throw `ForegroundServiceStartNotAllowedException` or `SecurityException` if launched from background without `BLUETOOTH_CONNECT`.
- **System BroadcastReceivers (API 34+):** Register dynamic receivers like `BluetoothAdapter.ACTION_STATE_CHANGED` with `ContextCompat.registerReceiver(..., ContextCompat.RECEIVER_EXPORTED)`.
- **`flic2lib-android` threading & signatures:**
  - Initialize `Flic2Manager.initAndGetInstance(appContext, Handler(Looper.getMainLooper()))` on the main looper.
  - Note parameter order in `Flic2ButtonListener.onButtonUpOrDown(btn, wasQueued, lastQueued, timestamp, isUp, isDown)` — `isUp` precedes `isDown`.
  - Queued Flic 2 event timestamps are monotonic relative to `button.readyTimestamp`; compute wall-clock time via `Flic2TimeUtil.resolveEventEpochMs(...)`.
- **No duplicate passive scans for paired Flic 2:** Both `BackgroundScanController.syncScans` and `BleBackgroundScanReceiver.onReceive` intentionally filter out `it.isFlic2Paired` so GATT-connected Flic 2 buttons never produce spurious passive wake-advertisement entries.

---

## Part C: Recorded Requirements & Design Decisions

These requirements capture the explicit product and engineering decisions made while designing and iterating on this app (v1.0 → v1.7):

1. **APK Sideload Delivery & Upgrade Continuity**
   - Build self-contained debug APKs installable directly on Android devices, preserving local user data across versions via consistent signing, incrementing `versionCode`, and backward-compatible JSON migrations.
2. **Events-First Home Screen & Manual Scanner**
   - The main screen is a chronological **BLE Events** list (device name, MAC, detected event, timestamp, relative age in seconds/minutes/hours/days/weeks/months) where tapping an event opens its full payload inspection view.
   - Foreground scanning is **not** auto-started on launch; top-bar actions navigate to the manual **Scan** screen (counting broadcasts & relative last-seen age per nearby device) and the **Watched Devices** management screen.
3. **Low-Battery Background Monitoring & Boot Persistence**
   - Passive BLE devices (such as Shelly BLU Button 1) are watched using Android's hardware-filtered `PendingIntent` BLE scans with no persistent foreground service.
   - Users choose per device what hardware filters to match (MAC, Name, Service Data UUID, Manufacturer ID), whether to use **Low Power** vs. **Balanced** scan mode, and burst deduplication (5s window).
   - Background monitoring automatically re-arms after device reboot (`BOOT_COMPLETED`), app update (`MY_PACKAGE_REPLACED`), and Bluetooth turning back on.
4. **Device Profiles & Protocol Decoding**
   - Support explicit device profiles (**Shelly BLU Button 1**, **Flic Button**, **Generic BLE**) with automatic detection when advertisements self-identify, while allowing manual selection.
   - Decode BTHome v2 (`0xFCD2`) payloads into human-readable button events, battery %, packet ID, device type ID, and firmware version.
5. **Optional 5-Second Per-Device Notifications**
   - Each watched device can independently enable brief heads-up system notifications (`"<Detected Event> on <Display Name>"`) that auto-dismiss after 5 seconds (`setTimeoutAfter(5_000L)`), with an option to ignore periodic battery/status beacons and tap-to-open Event Detail.
6. **Offline-First Toggl Track API v9 Integration**
   - Chosen over Android intents (since Toggl Track's Android app does not expose reliable offline start/stop intents) in favor of direct **Toggl Track API v9** HTTPS calls backed by a persistent local queue (`TogglQueueStore`) and `WorkManager` (`NetworkType.CONNECTED`).
   - Preserves exact button-press timestamps offline, collapses offline start→start and start→stop sequences cleanly, and starts a new time entry even if another entry is already running.
7. **Native Flic 2 Support via Embedded SDK**
   - Because Flic 2 buttons only advertise connectable wake packets passively and send click types over an encrypted GATT session, embed Shortcut Labs' official `flic2lib-android` SDK directly (no Flic app, account, or cloud required).
   - Maintain background GATT connectivity via an on-demand `connectedDevice` Foreground Service that runs **only** while at least one paired Flic 2 button is enabled, and preserve exact timestamps for clicks queued on the button while out of range.
8. **Per-Press Action Assignment**
   - Each trigger supported by a device can independently be assigned `No Action`, `Toggl: Start Timer` (with its own Description, Project, Tags, and Billable settings), or `Toggl: Stop Timer`.
9. **Exact Supported Triggers & Edge-Case Isolation**
   - **Shelly BLU Button 1 (`SBBT-002C`):** `Single Press`, `Double Press`, `Triple Press`, `Long Press`, and `Hold Press` (`0x80` / legacy `0xFE`). Keep `Hold Press` distinct from `Long Press` so holding an `SBBT-002C` does not fire a `Long Press` action twice.
   - **Flic 2:** `Single Click`, `Double Click`, `Hold`, `Button Down`, and `Button Up`. Raw `Button Down` / `Button Up` edge events are logged and dispatched **only** when explicitly bound to an action so unconfigured users experience zero event-log clutter.
