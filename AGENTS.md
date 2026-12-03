# Engineering & Code Quality Guidelines (Mandatory for All Contributors & Agents)

Every Kotlin file, class, composable, and function in this repository MUST follow these
mechanically enforced maintainability rules (with **zero baselines**).

---

## 1. Size, Complexity & Single-Purpose Rules

- **Single purpose:** Every class, object, composable, and function has one clear responsibility —
  split instead of adding mode flags or multi-stage blocks.
- **Line width:** `≤ 100` characters across all `.kt` and `.kts` files (mechanically enforced via
  `ktlint` in `.editorconfig`, Detekt `MaxLineLength`, and `CodeLimitsTest`).
- **File size:** `≤ 250` lines per `.kt` file across both `app/src/main/java/` and
  `app/src/test/java/` (mechanically enforced by `CodeLimitsTest` and Detekt `LargeClass`).
- **Function / method length:**
  - Non-`@Composable` production functions: `≤ 25` lines (enforced via Detekt `LongMethod`).
  - `@Composable` UI functions: `≤ 65` lines (enforced via `CodeLimitsTest`).
  - Unit tests (`app/src/test/`): `≤ 30` lines (enforced via `CodeLimitsTest`).
- **Complexity & signatures:**
  - Cyclomatic complexity `≤ 6` (Detekt `CyclomaticComplexMethod`). Prefer lookup `Map`s and small
    focused helpers over large `when` chains.
  - Max `5` parameters per function/constructor (Detekt `LongParameterList`; group related inputs
    or Compose screen callbacks into immutable `data class` holders).
  - Max nesting depth `≤ 3` (Detekt `NestedBlockDepth`; prefer early returns / guard clauses).
  - Max `12` functions per file, class, or object (Detekt `TooManyFunctions`).
- **Typed contracts everywhere:**
  - Pass immutable Kotlin `data class`, `sealed class`, and `enum class` models across module
    boundaries — never pass raw `JSONObject` or untyped `Map<String, Any>` between packages.
  - All Kotlin compiler warnings are treated as errors (`allWarningsAsErrors = true`).
- **Error handling & logging:**
  - Never write silent `catch (_: Exception) {}` or swallow failures silently (enforced via Detekt
    `SwallowedException` and `TooGenericExceptionCaught`).
  - Catch specific exception types (`IOException`, `JSONException`, `SecurityException`,
    `IllegalArgumentException`, `IllegalStateException`, `NumberFormatException`) and log via
    `AppLogger` (`util/AppLogger.kt`).
  - Never call `println()` or `print()` (enforced via Detekt `ForbiddenMethodCall` and
    `CodeLimitsTest`).

---

## 2. Module Boundaries (Pure Core / Imperative Shell)

Keep pure business logic isolated from Android APIs, disk I/O, BLE hardware, and HTTP so it is
trivial to read and test in milliseconds on the JVM:

- **`util/` (Pure Core — zero Android UI, zero HTTP, zero BLE hardware):**
  - `HexCodec.kt` — hex encoding/decoding, hex dump formatting, TLV trailing-zero trimming.
  - `BtHomeDecoder.kt` — pure BTHome v2 (`0xFCD2`) binary frame parser.
  - `PayloadClassifier.kt` — pure device profile auto-detection, event classification, rule matching.
  - `PayloadParser.kt` — slim facade + `ScanResult` → `BlePayloadSnapshot` adapter.
  - `RelativeTimeFormatter.kt` — pure relative-age formatting (`Just now` through years).
  - `AtomicFileStore.kt` — atomic temp-file-and-rename text persistence helper.
  - `AppLogger.kt` — thin logger wrapping `android.util.Log` with JVM-test-safe fallback.
- **`data/` (Immutable Contracts & Local JSON Persistence — zero HTTP, zero BLE/UI):**
  - `DeviceModels.kt`, `TogglModels.kt` — immutable typed contracts (`WatchedDevice`,
    `BleRecordedEvent`, `ButtonActionConfig`, `TogglQueuedOp`, etc.).
  - `WatchedDeviceCodec.kt`, `RecordedEventCodec.kt` — pure JSON codecs + backward-compatible
    migrations (`v1.4/v1.5 → v1.6 eventActions`).
  - `EventRecordFactory.kt` — pure burst-deduplication merging and event record construction.
  - `MonitorStorage.kt` — thin thread-safe persistence shell with injectable `filesDir` and `clock`.
- **`ble/` (BLE Hardware Shell + Pure Scan Planning):**
  - `BackgroundScanPlanner.kt` — pure UUID normalization, passive filter partitioning (excluding
    paired Flic 2), and status summary formatting.
  - `BackgroundScanController.kt` — thin `BluetoothLeScanner` `PendingIntent` registration shell.
  - `BleBackgroundScanReceiver.kt` — thin `BroadcastReceiver` for background scan results.
  - `BootAndBluetoothReceiver.kt` — thin `BroadcastReceiver` re-arming passive scans & Flic 2 links.
  - `BleScannerManager.kt` — manual foreground BLE scanner & permission/Bluetooth adapter checks.
  - `EventNotifier.kt` — 5-second heads-up notifications + pure filtering/formatting helpers.
- **`flic/` (Flic 2 GATT Shell + Pure Time/Error Helpers):**
  - `Flic2Models.kt`, `Flic2TimeUtil.kt` — pure state models, queued-event timestamp math, click &
    edge label formatters, and scan error descriptions.
  - `Flic2EventDispatcher.kt`, `Flic2PairingManager.kt`, `Flic2Controller.kt` — focused Flic 2 SDK
    coordinators (pairing wizard, GATT links, event routing).
  - `Flic2ForegroundService.kt` — on-demand `connectedDevice` Foreground Service (runs only when
    at least one paired Flic 2 button is enabled).
- **`toggl/` (Pure Queue Reducer & Sync Engine + Thin HTTP/WorkManager Shells):**
  - `TogglQueueReducer.kt` — pure offline queue state transitions & duration formatting.
  - `TogglJsonCodec.kt`, `TogglQueueStore.kt` — JSON persistence with injectable `filesDir`.
  - `TogglHttpTransport.kt` — injectable HTTP transport interface + `HttpURLConnection` adapter.
  - `TogglApiParser.kt`, `TogglApiClient.kt` — pure JSON/ISO-8601 parsing + thin REST v9 client.
  - `TogglActionHandler.kt` — pure press-to-action resolution + thin action enqueue shell.
  - `TogglSyncEngine.kt`, `TogglSyncWorker.kt` — injectable FIFO queue drain engine + thin
    WorkManager `CoroutineWorker` shell.
- **`ui/` & `MainActivity.kt` (Unidirectional StateFlow + Modular Compose UI):**
  - Keep all UI state in one immutable `BleMonitorUiState` exposed via `StateFlow` from
    `BleMonitorViewModel.kt`, with pure filtering/sorting in `BleMonitorState.kt`
    (`ScanSnapshotReducer`) and pure text formatting in `ui/presentation/UiFormatters.kt`.
  - Keep screens (`ui/screens/`) and reusable widgets (`ui/components/`) stateless where possible;
    group screen callbacks into typed callback holders (`≤ 5` parameters per composable).
  - Never perform disk I/O, HTTP calls, or BLE operations directly inside `@Composable` functions.
  - Keep `MainActivity.kt` as a thin lifecycle/navigation host shell (`≤ 100` lines).

---

## 3. Offline, Sub-Second Testing & Dependency Injection

- Every pure/core and testable module (`util`, `data`, `ble`, `flic`, `toggl`, `ui`) MUST have
  unit tests in `app/src/test/java/com/antigravity/blemonitor/`.
- **100% offline & `< 1 s` per test** (mechanically enforced via JUnit `@Rule Timeout.millis(1_000)`
  in test suites and zero real network/socket calls):
  - Inject external boundaries: `clock: () -> Long`, `TogglHttpTransport` fakes (in-memory HTTP
    responses/errors), and `TemporaryFolder` directories for `MonitorStorage` and `TogglQueueStore`.
  - Never open real sockets, hit Toggl's live API, or depend on real wall-clock sleeps in tests.
- Maintain `app/src/test/java/com/antigravity/blemonitor/CodeLimitsTest.kt` asserting:
  - Every `.kt` file under `app/src/main/java/` and `app/src/test/java/` is `≤ 250` lines.
  - Every non-package/import line is `≤ 100` characters.
  - Every `@Composable` function is `≤ 65` lines and every `@Test` function is `≤ 30` lines.
  - Zero `println(` / `print(` calls in production source.

---

## 4. Platform & SDK Constraints

- **Kotlin `1.9.24`:** Do **not** use `continue` or `break` inside inline lambdas.
- **Manifest component compatibility:** Keep exact class names and packages for
  `BleMonitorApplication`, `MainActivity`, `ble.BleBackgroundScanReceiver`,
  `ble.BootAndBluetoothReceiver`, and `flic.Flic2ForegroundService` so in-place APK upgrades and
  system `PendingIntent` / boot broadcasts never break.
- **Persistence compatibility:** Keep `watched_devices_v1.json`, `recorded_events_v1.json`,
  `toggl_config_v1.json`, and `toggl_queue_v1.json` schemas backward-compatible with additive
  defaults and atomic writes.
- **Android 14/15 FGS & BroadcastReceivers:** Wrap `ContextCompat.startForegroundService(...)` in
  specific exception handling (`SecurityException`, `IllegalStateException`) and register dynamic
  system receivers with `ContextCompat.RECEIVER_EXPORTED`.
- **No duplicate passive scans for paired Flic 2:** Passive scan planning and background scan
  dispatch must filter out `it.isFlic2Paired`.

---

## 5. Mandatory "Definition of Done" Gate

Before declaring work complete, run and pass the full quality gate with **0 errors and 0 baselines**:

```bash
gradle ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug --no-daemon
```

Or run the equivalent umbrella Gradle task:

```bash
gradle qualityGate --no-daemon
```
