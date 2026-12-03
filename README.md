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
- **Code Quality Tooling:** `ktlint` (`org.jlleitschuh.gradle.ktlint:12.1.1` + `.editorconfig`), `detekt` (`1.23.6` + `config/detekt/detekt.yml`), Kotlin `-Werror` (`allWarningsAsErrors = true`), Android Lint, and `CodeLimitsTest` (zero baselines; see [AGENTS.md](AGENTS.md))
- **JDK:** Java 17+ (`sourceCompatibility` / `targetCompatibility` = `JavaVersion.VERSION_17`)
- **Android SDK:** `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`
- **Repositories:** `google()`, `mavenCentral()`, and `maven("https://jitpack.io")` (required for `com.github.50ButtonsEach:flic2lib-android:2.1.1`)
- **SDK configuration:** Create a local `local.properties` (git-ignored) pointing to your Android SDK, e.g.:
  ```properties
  sdk.dir=/opt/android-sdk
  ```

### 2. Build, Quality Gate & Verification Commands

All contributions must satisfy the mechanically enforced maintainability guidelines in [AGENTS.md](AGENTS.md) (`≤ 250` lines/file, `≤ 100` chars/line, complexity `≤ 6`, nesting `≤ 3`, `≤ 5` parameters, offline `< 1 s` unit tests, zero baselines):

```bash
# Mandatory Definition-of-Done Gate (ktlint + detekt + JVM unit tests + Android lint + debug APK)
gradle qualityGate --no-daemon

# Auto-format Kotlin files with ktlint
gradle ktlintFormat --no-daemon

# Output APK path:
# app/build/outputs/apk/debug/app-debug.apk

# Verify APK signature and manifest/version metadata
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs app/build/outputs/apk/debug/app-debug.apk
$ANDROID_HOME/build-tools/35.0.0/aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk
```

> **In-place upgrade rule:** Always increment `versionCode` (and `versionName`) in `app/build.gradle.kts` and keep signing with the same keystore so existing users can install updates directly over previous builds without uninstalling or losing stored watched devices, event history, or Toggl credentials.

---

### 3. Architecture & File Map (Pure Core / Imperative Shell)

```text
config/detekt/detekt.yml              # Zero-baseline static analysis rules
.editorconfig                         # ktlint formatting & 100-char line width
AGENTS.md                             # Mandatory engineering & code quality guidelines

app/src/main/java/com/antigravity/blemonitor/
├── BleMonitorApplication.kt          # Initializes Flic2Controller on process start
├── MainActivity.kt                   # Thin ComponentActivity lifecycle host (~80 lines)
├── data/
│   ├── DeviceModels.kt               # DeviceProfile, ButtonActionConfig, WatchedDevice, BleRecordedEvent
│   ├── TogglModels.kt                # Toggl models, BTHomeDecoded, typed event input records
│   ├── WatchedDeviceCodec.kt         # Pure JSON codec + v1.4/v1.5 -> v1.6 eventActions migration
│   ├── RecordedEventCodec.kt         # Pure JSON codec for recorded events & payload snapshots
│   ├── EventRecordFactory.kt         # Pure burst deduplication & event record construction
│   └── MonitorStorage.kt             # Thread-safe persistence shell (injectable filesDir/clock)
├── ble/
│   ├── BackgroundScanPlanner.kt      # Pure passive scan filtering, UUID normalization & summaries
│   ├── ScanFilterBuilder.kt          # Android hardware ScanFilter builder
│   ├── BackgroundScanController.kt   # PendingIntent BLE scan registration shell
│   ├── BleBackgroundScanReceiver.kt  # BroadcastReceiver for PendingIntent BLE scan results
│   ├── BootAndBluetoothReceiver.kt   # Re-arms passive scans & Flic 2 links on boot/update/BT on
│   ├── BleScannerManager.kt          # Manual foreground BLE scanner + permission/BT checks
│   └── EventNotifier.kt              # 5-second auto-dismissing heads-up notifications
├── flic/
│   ├── Flic2Models.kt                # Flic 2 state models & pure scan error formatter
│   ├── Flic2TimeUtil.kt              # Pure queued timestamp math & click/edge label formatters
│   ├── Flic2EventDispatcher.kt       # Authenticated Flic 2 click/edge event routing
│   ├── Flic2PairingManager.kt        # Interactive pairing scan wizard & auto-registration
│   ├── Flic2StatusHelper.kt          # Status mapping, FGS sync & listener factory
│   ├── Flic2Controller.kt            # Thin Flic2Manager GATT coordinator
│   └── Flic2ForegroundService.kt     # On-demand connectedDevice FGS (only when Flic 2 active)
├── toggl/
│   ├── TogglQueueReducer.kt          # Pure offline queue state transitions & duration formatting
│   ├── TogglJsonCodec.kt             # Pure JSON codec for Toggl config & offline queue
│   ├── TogglQueueStore.kt            # Persistent offline queue store (injectable filesDir)
│   ├── TogglHttpTransport.kt         # Injectable HTTP transport boundary + URLConnection adapter
│   ├── TogglApiParser.kt             # Pure ISO-8601 UTC & JSON request/response parsers
│   ├── TogglApiClient.kt             # Injectable TogglApiService + default singleton facade
│   ├── TogglActionHandler.kt         # Pure press-to-action resolution & enqueue shell
│   ├── TogglSyncEngine.kt            # Injectable FIFO queue drain engine (100% offline-testable)
│   └── TogglSyncWorker.kt            # Thin WorkManager CoroutineWorker shell
├── ui/
│   ├── BleMonitorState.kt            # BleMonitorUiState, AppScreen & pure ScanSnapshotReducer
│   ├── BleMonitorViewModel.kt        # Shared StateFlow VM + foreground ticker
│   ├── ForegroundScanCoordinator.kt  # Foreground scan coalescing, search & sorting coordinator
│   ├── TogglAccountCoordinator.kt    # Toggl account connection, workspace & sync coordinator
│   ├── FlicPairingCoordinator.kt     # Flic 2 pairing UI coordinator
│   ├── BleMonitorApp.kt              # Compose navigation host & permission launchers
│   ├── AppRoutes.kt                  # Scanner, ConfigureWatch & WatchedDevices route bindings
│   ├── presentation/UiFormatters.kt  # Pure UI summary, chip, queue & event formatters
│   ├── components/                   # Reusable stateless Compose widgets & cards
│   ├── screens/                      # Modular Compose screens + ConfigureWatchFormLogic
│   └── theme/Theme.kt                # Material 3 color schemes
└── util/
    ├── AppLogger.kt                  # JVM-test-safe wrapper over android.util.Log
    ├── AtomicFileStore.kt            # Shared atomic temp-file UTF-8 persistence
    ├── HexCodec.kt                   # Pure hex conversion, dump formatting & TLV trimming
    ├── BtHomeDecoder.kt              # Pure BTHome v2 frame decoder
    ├── BtHomeObjectDecoders.kt       # Pure BTHome v2 object decoder registry
    ├── PayloadClassifier.kt          # Pure profile auto-detection & event classification
    ├── RuleMatcher.kt                # Pure watched-rule filter matcher
    ├── PayloadParser.kt              # Slim facade + ScanResult adapter
    └── RelativeTimeFormatter.kt      # Pure relative time formatting (seconds through years)

app/src/test/java/com/antigravity/blemonitor/
├── CodeLimitsTest.kt                 # Enforces <= 250 lines/file, <= 100 chars/line, function limits
├── ble/BackgroundScanPlannerTest.kt  # Passive scan planner, UUID normalization & EventNotifier tests
├── data/MonitorStorageTest.kt        # TemporaryFolder persistence, migration & dedup tests
├── flic/Flic2TimeUtilTest.kt         # Queued timestamp math, labels & Flic error/status tests
├── toggl/
│   ├── TogglApiClientTest.kt         # 100% offline TogglApiService tests via fake HTTP transport
│   ├── TogglQueueLogicTest.kt        # Pure reducer & per-press action binding tests
│   └── TogglSyncEngineTest.kt        # 100% offline FIFO queue drain & race-condition tests
├── ui/UiPresentationTest.kt          # ScanSnapshotReducer, UiFormatters & form validation tests
└── util/
    ├── PayloadParserTest.kt          # BTHome v2, Shelly, Flic, TLV & rule-matching tests
    └── RelativeTimeFormatterTest.kt  # Relative time formatting tests
```

---

### 4. Extending the App

#### Adding a New BLE Button or Sensor Profile
1. Add a new enum entry to `DeviceProfile` in `data/DeviceModels.kt` and return its assignable event labels in `availableTriggerEvents(...)`.
2. Add auto-detection heuristics and payload decoding/classification in `util/PayloadClassifier.kt` (and `util/BtHomeObjectDecoders.kt` if BTHome v2).
3. Add unit tests in `util/PayloadParserTest.kt` using synthetic `BlePayloadSnapshot` fixtures.

#### Adding a New Action Target (e.g., Webhook, Home Assistant, Android Intent)
1. Add a new value to `ButtonActionType` and optional configuration fields to `ButtonActionConfig` in `data/DeviceModels.kt` (keep default values for backward compatibility).
2. Serialize/deserialize the new fields inside `data/WatchedDeviceCodec.kt` (`eventActions` JSON object).
3. Add editor controls for the new `ButtonActionType` in `ui/components/ButtonActionEditors.kt`.
4. Dispatch the new action from `toggl/TogglActionHandler.kt` (or generalize it into an `ActionDispatcher` invoked by both `BleBackgroundScanReceiver` and `Flic2EventDispatcher`).
5. Return a short status string so it is automatically saved to `BleRecordedEvent.actionSummary` and shown in both the Events log and the 5-second notification.

#### Persistence & Migration Rules
- All persisted files live in `context.filesDir` and use atomic temp-file writes (`util/AtomicFileStore.kt`):
  - `watched_devices_v1.json`
  - `recorded_events_v1.json` (capped at `2,000` events)
  - `toggl_config_v1.json`
  - `toggl_queue_v1.json`
- Always keep JSON schema changes additive with sensible defaults and migration fallbacks on load (see `WatchedDeviceCodec` for the v1.4/v1.5 → v1.6 `eventActions` migration pattern).

#### Important Platform & SDK Constraints for Agents
- **Kotlin 1.9.24:** Do **not** use `continue` or `break` inside inline lambdas (e.g., `optString(...).ifBlank { continue }` fails compilation). Use explicit `val x = ...; if (x.isBlank()) continue`.
- **Android 14/15 `connectedDevice` Foreground Service:** `Flic2ForegroundService` requires `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` and `android:foregroundServiceType="connectedDevice"`. Always handle `SecurityException` and `IllegalStateException` around `ContextCompat.startForegroundService(...)` and log via `AppLogger`.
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
