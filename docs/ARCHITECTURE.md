# OpenThermalPrint architecture

> Android app for thermal printers: Material 3, haptic feedback, a multi-module codebase,
> and hybrid plugins (APK + declarative ZIP protocol packs).

---

## 1. Name and identifiers

**OpenThermalPrint** means “printing without ink”: it describes thermal printing directly
and fits the tagline “Any thermal printer. No ink.” The community can add drivers,
templates, and plugins while the app remains a thin host.

| Field | Value |
|---|---|
| Name | OpenThermalPrint |
| Project directory | `OpenThermalPrint/` |
| `applicationId` / `:app` namespace | `app.openthermalprint` |
| Module packages | `app.openthermalprint.<module>` |
| Plugin SDK package | `app.openthermalprint.plugin` |
| Plugin service action | `app.openthermalprint.action.PRINTER_PLUGIN` |
| Plugin SDK module | `:sdk:plugin-api` |
| Protocol pack format | plain `.zip` archive with JSON |
| UI language | English base; bundled Russian, Spanish, and German packs |
| `applicationId` | fixed before the first store release |

Hardware used for testing:

- **Phomemo M220** — portable label printer; Bluetooth SPP/BLE. This is the reference
  device for the built-in Phomemo/ESC-POS path.
- **Niimbot B21S** — proprietary BLE protocol with custom frames, raster compression,
  heartbeat, and status packets. This is the reference device for the Niimbot driver.

Other supported models are implemented from public protocol information and community
reverse-engineering. They still need testing on real hardware.

---

## 2. Scope

**Implemented**

- Printer management: add, edit, delete, choose a driver, choose a transport, test print.
- Printing text, images, QR codes, barcodes, and label designs; 1-bit preview, dithering,
  brightness, contrast, density.
- Built-in protocols: ESC/POS, Phomemo, Niimbot, Cat/Meow, TSPL, CPCL.
- Transports: Bluetooth Classic SPP, BLE GATT, TCP raw (port 9100).
- Declarative ZIP protocol packs with import, validation, enable/disable.
- APK plugins through the public SDK (`sdk/plugin-api`) with an example in
  `samples/sample-plugin`.
- Official/community plugin catalog opened from the Plugins tab, and a label template
  catalog on the Labels tab.
- Material 3 UI, haptic feedback, print history, settings, onboarding, share target.
- Replaceable JSON translation packs.
- Optional anonymous post-print feedback once after the first print on each new printer model,
  or via Settings (app version and printer model; a failed-print answer also attaches a
  client-redacted diagnostic log) backed by a small stdlib Python endpoint in `server/`.

**Not planned**

- Cloud accounts; the only server-side component is the anonymous feedback endpoint.
- Cloud printing.
- USB transport.

---

## 3. Principles

1. **Multi-module Gradle, features do not depend on each other.** Navigation and wiring
   live in `:app`.
2. **The core stays UI-agnostic where possible.** `core:model` and `core:common` are plain
   Kotlin/JVM modules.
3. **Everything extensible goes through a contract:** transports, protocols, drivers,
   templates, and plugins use interfaces or declarative data.
4. **Secure by default:** templates and ZIP packs are data-only; APK plugins never get
   direct Bluetooth or network access and only return bytes to the host.
5. **Haptics are a first-class service**, not scattered `performHapticFeedback` calls.
6. **Offline-first, minimal permissions.** `INTERNET` is used only for Google Fonts,
   catalog downloads, update checks, and explicit anonymous feedback; editing and printing
   work offline.

---

## 4. Module structure

```text
OpenThermalPrint/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/libs.versions.toml
├── app/                         # Application, MainActivity, NavHost, DI, PrintService
├── core/
│   ├── model/                   # Domain models (pure Kotlin/JVM)
│   ├── common/                  # Shared errors and utilities (pure Kotlin/JVM)
│   ├── designsystem/            # Material 3 theme, tokens, shared components
│   ├── haptics/                 # Haptics abstraction and Android implementation
│   ├── i18n/                    # Strings, tr(), replaceable translation packs
│   ├── data/                    # Repositories, settings, storage, translations
│   ├── logging/                 # Persistent diagnostic log and export helpers
│   └── printing/                # Rendering, raster pipeline, protocols, transports
├── feature/
│   ├── printers/                # Printer list, setup, status, test print
│   ├── print/                   # Label editor, print screen, templates
│   ├── plugins/                 # Protocol packs and APK plugins
│   ├── history/                 # Print history
│   └── settings/                # Settings, languages, onboarding
├── sdk/
│   └── plugin-api/              # Public AIDL/Parcelable SDK for APK plugins
├── samples/
│   ├── sample-plugin/           # Example APK plugin (not part of the main APK)
│   └── templates/               # Example ZIP protocol pack
├── server/                      # Anonymous feedback endpoint (stdlib Python)
├── tools/                       # Translation generator
└── docs/
```

### Dependency rules

```text
:app
 ├── feature:printers, feature:print, feature:plugins,
 │   feature:history, feature:settings
 └── core:model, core:common, core:data, core:designsystem,
     core:haptics, core:i18n, core:printing

feature:*  -> core:model, core:common, core:designsystem,
              core:haptics, core:i18n, and the core modules it needs

core:printing -> core:model, core:data, core:logging, sdk:plugin-api
core:logging  -> Android context/files only
core:data     -> core:model, core:logging
core:model    -> kotlinx.serialization only
core:common   -> no Android dependencies
```

- `feature:*` modules must not depend on each other. Shared navigation routes and the
  `NavHost` live in `:app`.
- `core:model` and `core:common` are JVM modules and can be tested with plain JUnit.
- `core:printing` owns Android-specific rendering and transports, and depends on
  `core:data` for repositories.
- `samples/sample-plugin` is a separate application project and is not packaged into the
  main APK.

---

## 5. Key abstractions

### 5.1 Domain models (`core:model`)

The main models are:

- `PrinterConfig` — saved printer: id, name, driver, transport, address, label size,
  alignment, offsets, user limits, and last known battery level.
- `LabelSize` — roll or fixed label dimensions with user limits.
- `LabelDesign` and element models — text, QR, barcode, image, SVG, rotation, fonts, and
  layout.
- `PrintJob` / `PrintJobContent` — persisted queue and history entries.
- `InkPluginManifest`, `InkProfile`, `InkPluginPack` — declarative protocol packs.
- `ApkPluginDescriptor`, `ApkPluginDriver`, `ApkPluginInfo` — APK plugin metadata.

Models use `kotlinx.serialization` where they need to be persisted or exported.

### 5.2 Transports (`core:printing`)

```kotlin
interface PrinterTransport {
    suspend fun connect()
    suspend fun write(bytes: ByteArray, onProgress: (Int) -> Unit = {})
    suspend fun writePackets(packets: List<ByteArray>, onProgress: (Int) -> Unit = {})
    suspend fun read(timeoutMs: Long): ByteArray
    suspend fun close()
}
```

- `SppTransport` — RFCOMM with the standard SPP UUID; tries secure, insecure, and
  channel-1 sockets.
- `BleTransport` — GATT service/characteristic discovery, MTU negotiation, notification
  subscriptions, write callbacks, and chunked writes.
- `TcpTransport` — raw TCP socket, default port 9100.
- All operations run on `Dispatchers.IO` and expose suspend functions.
- Bluetooth permissions are requested by the UI before transport work starts.

### 5.3 Raster pipeline (`core:printing`)

- `LabelRenderer` renders label designs to a grayscale image.
- `GrayImage` supports crop, scaling, brightness/contrast adjustment, and conversion to a
  1-bit raster.
- Dithering modes include threshold, Floyd–Steinberg, Atkinson, and Bayer.
- `RasterImage` stores 1-bit rows with a stride that is a multiple of 8, supports vertical
  slicing, centering, placement, and top offsets.
- Millimetres are converted to dots at 8 dots/mm (203 dpi).
- The editor preview and the printer output use the same raster pipeline, so the preview
  is WYSIWYG.

### 5.4 Protocols (`core:printing`)

Built-in encoders:

- `EscPos` — initialization, `GS v 0` raster, feed, and cut commands.
- `Phomemo` — Phomemo raster protocol with page splitting and drain timing.
- `NiimbotPrinter` — BLE connection, frames, raster rows, status, RFID, and paper info.
- `CatPrinter` — Cat/Meow packet framing with CRC8.
- `Tspl` and `Cpcl` — label-printer command encoders.
- `InkTemplateEngine` — interpreter for declarative ZIP pack profiles.

`PrintEngine` selects the encoder from the printer's `driverId`:

- built-in driver IDs (`escpos_58`, `phomemo_m220`, `niimbot_b21s`, …);
- `template.<packId>:<profileId>:<widthDots>` for ZIP packs;
- `plugin.<package>:<driver>:<widthDots>` for APK plugins.

### 5.5 Print pipeline

```text
LabelDesign / PrintContent
    │
    ▼
LabelRenderer ──► GrayImage
    │
    ▼
Raster pipeline (fit width → brightness/contrast → dither → 1-bit) ──► RasterImage
    │
    ▼
PrintEngine encoder (built-in / ZIP pack / APK plugin) ──► command bytes
    │
    ▼
PrinterTransport (SPP / BLE / TCP) ──► printer
    │
    ▼
PrintJob: QUEUED → RENDERING → SENDING(progress) → DONE | FAILED | CANCELLED
```

- Jobs are persisted by `PrintJobRepository` before printing starts.
- `PrintDispatcher` is implemented in `:app` by `ServicePrintDispatcher`.
- `PrintService` is a foreground service with a connected-device type, progress
  notification, and a Cancel action.
- Cancellation marks the job as `CANCELLED` and closes the transport.
- Interrupted jobs are marked as failed when the service restarts.
- Retries are limited to the connection phase; data sending is not retried automatically.

---

## 6. Plugins: hybrid model

### 6.1 ZIP protocol packs (data only)

A protocol pack is a plain `.zip` archive with JSON files. There is no custom extension;
legacy `.inkplugin` files work because they are the same ZIP format.

```text
manifest.json          # schema, id, name, version, author, description
templates/<id>.json    # printer profiles: init, raster, feed, cut, timing
```

Import uses SAF (`OpenDocument`) and validates size limits (2 MB archive, 8 MB
uncompressed, 64 entries, 32 profiles, 200 commands per profile). Packs are stored in
`SharedPreferences` (`openthermalprint_inkplugins`) and can be enabled, disabled, or
deleted. Profiles describe bytes and parameters only: no code runs and there is no
network access. See [`PLUGINS.md`](PLUGINS.md), section 3, for the full format.

Raster styles: `escpos_gsv0`, `phomemo_raster`, `row_stream`, `graphics_column`.
Commands: `hex`, `ascii`, `feed`, `repeat`, `op`. Enabled packs add
`template.<packId>:<profileId>:<widthDots>` drivers to printer setup.

### 6.2 APK plugins (code in a separate process)

A plugin is a separate app that publishes a `Service` with the action
`app.openthermalprint.action.PRINTER_PLUGIN`.

**Public SDK** (`sdk/plugin-api`):

```kotlin
package app.openthermalprint.plugin

interface PrinterPlugin {
    val sdkVersion: Int
    val descriptor: PluginDescriptor
    fun createDriver(profileId: String): PrinterDriver?
}

interface PrinterDriver {
    val capabilities: Capabilities
    fun encode(job: PrintJobPayload, out: CommandSink)
    fun statusQuery(): ByteArray? = null
    fun parseStatus(raw: ByteArray): PrinterStatus? = null
}
```

Under the hood, AIDL interfaces and Parcelable DTOs are used. Binary data (raster pages
and the command stream) is passed through `ParcelFileDescriptor` or temporary files, not
through Binder transactions, avoiding the ~1 MB transaction limit.

The plugin receives:

- `PrintJobPayload`: `job.json` (parameters, copies, paper width) plus raw 1-bit pages
  through a read-only file descriptor.
- `CommandSink`: a write-only file descriptor or temporary file that the host reads in
  chunks and sends through the transport itself.

Host behavior:

- `ApkPluginHost` discovers services through `PackageManager`, filters the host package,
  checks `sdkVersion`, and lists installed plugins with version and description.
- Binding has a 5-second timeout; encoding has a 15-second timeout.
- A failed plugin marks the job as failed and the plugin as broken; other printers keep
  working.
- Plugins are disabled by default. The Plugins screen shows author, version, package, and
  requested APK permissions.
- Plugins never get direct Bluetooth or network access.
- If a plugin is disabled or removed, printers using its driver are marked “driver
  unavailable”; print history is preserved.

### 6.3 Plugin diagnostics

The optional `IPluginLogSink` callback in `sdk/plugin-api` lets APK plugins forward
diagnostic lines to the host log. `ApkPluginHost` installs the sink before calling a
driver and maps plugin messages to `Plugin/<package>/<tag>` entries. Older plugins that
do not implement the extra transaction are unaffected.

`AppLog` (`core:logging`) appends to `filesDir/logs/app.log`, rotates at 512 KB, keeps
two archives and mirrors lines to Logcat under `OTP/*`. `PrintEngine`, `TransportFactory`,
SPP/BLE/TCP transports, `PrintService`, printer setup and `ApkPluginHost` record the
printer configuration, raster/encoded sizes, transport discovery and failures. The
**Settings → Diagnostic logs** section shows the recent tail, saves the report through
SAF, or shares it via `FileProvider`; `LogExporter` adds app, device and Android metadata.
No credentials or label text are written.

When the user reports a failed print through feedback, `FeedbackLog` (`core:logging`)
builds a separate upload tail of at most 96 KiB. It redacts printer names, Bluetooth
addresses, hosts/IP addresses, URLs and secret-like values before sending; positive
answers never include the log. The server accepts `log` only with `answer == "no"` and
stores it in the feedback JSONL export.

### 6.4 Plugin lifecycle

```text
discovered → SDK compatible → enabled by user → bound → used
```

Disabling or uninstalling an APK plugin does not delete saved printers or print history;
affected printers are marked unavailable until the plugin returns.

---

## 7. Data storage (`core:data`)

The app uses `SharedPreferences` with JSON payloads and small files. There is no Room or
DataStore dependency in the current implementation.

| Store | Preferences name | Contents |
|---|---|---|
| Settings | `openthermalprint_settings` | theme, dynamic color, haptics, animation speed, language, accent, battery display, onboarding flag |
| Printers | `openthermalprint_printers` | saved `PrinterConfig` list as JSON |
| Print jobs | `openthermalprint_jobs` | queue and history as JSON, capped at 100 entries |
| Labels | `openthermalprint_labels` | saved labels and folders |
| Templates | `openthermalprint_templates` | user templates as JSON |
| Fonts | `openthermalprint_fonts` | imported font metadata |
| Plugins | `openthermalprint_plugins` | enabled plugin IDs and settings |
| Protocol packs | `openthermalprint_inkplugins` | installed ZIP packs and profiles |
| Translations | `openthermalprint_translations` + `filesDir/translations` | active language and installed JSON packs |
| Diagnostic logs | `filesDir/logs/app.log` (+ `.1`, `.2`) | rotated text log for support and plugin diagnostics |
| Catalogs | `openthermalprint_catalog` + `filesDir/catalog` | plugin/label repository base URLs, cached indexes, installed catalog label versions |

Repositories (`PrinterRepository`, `PrintJobRepository`, `TemplateRepository`,
`LabelRepository`, `FontRepository`, `PluginRepository`, `InkPluginRepository`,
`TranslationRepository`, `CatalogRepository`, `OpenThermalPrintSettings`) expose
`StateFlow` state and are provided through Hilt in `:app`.

Import and export use SAF (`OpenDocument` / `CreateDocument`). Exported data is plain JSON
or a plain ZIP archive; no executable content is imported.

---

## 8. UI/UX: Material 3

### 8.1 Theme and visual language

- **Material 3** with `dynamicColor = true` on Android 12+ (Material You). The fallback
  palette uses a warm “thermal amber” seed color, neutral paper-like surfaces, and a dark
  theme.
- `OpenThermalPrintTheme` provides the color scheme, typography, shapes, `LocalHaptics`,
  and motion settings.
- Components include `NavigationBar`, `TopAppBar`, cards, filled tonal buttons, segmented
  buttons, filter chips, modal bottom sheets, snackbars, and progress indicators.
- Edge-to-edge layout with `WindowInsets` and adaptive behavior for larger screens.

### 8.2 Screens and navigation

| Route | Screen | Contents |
|---|---|---|
| `printers` (start) | Printers | Saved printers, status, last print, quick print, Add FAB, empty state |
| `print` | Print | Label editor, element inspector, templates, live 1-bit preview, print button |
| `labels` | Labels | Searchable/filterable label catalog, previews, install, add label/block to editor |
| `plugins` | Plugins | Installed ZIP protocol packs and APK plugins, import/enable/disable, catalog entry |
| `history` | History | Print jobs with statuses, reprint, cancel, clear |
| `settings` | Settings | Theme, accent, haptics, animation speed, battery display, onboarding restart, about |
| `languages` | Languages | Built-in and custom translation packs |
| `plugin-catalog` | Plugin catalog | Official/Community plugin catalog opened from the Plugins tab |

Navigation uses Navigation Compose with type-safe serializable routes. `:app` owns the
`NavHost`; feature modules expose screens and callbacks without depending on each other.

### 8.3 Haptics (`core:haptics`)

```kotlin
enum class HapticEvent {
    Tap, Pick, Toggle, Confirm, Success, Warning, Error,
    LongPress, PrintDone, PrintFailed,
}

interface Haptics {
    fun perform(event: HapticEvent)
}
```

- `AndroidHaptics` uses predefined vibration effects on API 29+ and waveform effects on
  API 26–28, respecting the system touch-vibration setting.
- The user setting is `Off / Subtle / Full`.
- Compose exposes `LocalHaptics.current`; previews use a no-op implementation.

### 8.4 Accessibility

- Content descriptions for icons.
- Minimum touch target of 48 dp.
- Font-scale support.
- Status is conveyed by icon/text, not color alone.
- Print progress is exposed as a live region where possible.

---

## 9. Background printing

- `PrintService` is a foreground service with the `connectedDevice` type. It keeps
  printing alive while the app is in the background.
- The notification shows progress and has a **Cancel** action. Completion and failure
  notifications are separate.
- The queue lives in `PrintJobRepository`; `ServicePrintDispatcher` in `:app` submits jobs
  and starts the service.
- If the process dies mid-print, `PrintService` marks interrupted jobs as failed on the
  next start.
- Short jobs still go through the same queue, so behavior is consistent.

---

## 10. Technology stack

| Layer | Choice |
|---|---|
| Language | Kotlin 2.0.21, JVM target 17 |
| Build | AGP 8.7.3, Gradle 8.11.1 wrapper, version catalog `libs.versions.toml` |
| UI | Jetpack Compose (BOM 2024.10.01), Material 3, Navigation Compose |
| DI | Hilt 2.52 with KSP and `hilt-navigation-compose` |
| Async | Coroutines 1.9.0 and Flow |
| Serialization | kotlinx.serialization JSON 1.7.3 |
| QR/barcodes | ZXing core 3.5.3 |
| SVG | AndroidSVG 1.4 |
| Storage | SharedPreferences + JSON, app files directory |
| SDK | `compileSdk 35`, `targetSdk 35`, `minSdk 26` |
| Tests | JUnit 4 unit tests |

---

## 11. Testing

Current automated tests:

- `core:model` — label-size and model behavior.
- `core:printing` — ESC/POS, Phomemo, Cat/Meow, Niimbot status/roll parsing, discovered
  printer sorting, and raster alignment.

Build verification:

```bash
./gradlew test
./gradlew :app:assembleDebug
./gradlew :app:assembleProfile
./gradlew :app:assembleRelease
```

Hardware testing status:

- **Phomemo M220** — tested.
- **Niimbot B21S** — tested.
- **ToPrint P2 / P5 (HPRT ESC)** — tested.
- All other listed printer models and protocols still need real-device testing.
- Test reports and protocol dumps are welcome.

---

## 12. Implementation notes

### 12.1 Settings and animation

- Settings are saved immediately to `SharedPreferences` and exposed as `StateFlow`.
- Animation speed is an enum (`OFF`, `SLOW`, `NORMAL`, `FAST`) mapped to
  `Motion.duration(baseMs)`.
- `LocalMotion` is provided in `MainActivity` and applied to `NavHost` transitions.
- The language setting supports “System default”, which picks a bundled pack matching the
  device language (`ru`, `es`, `de`).

### 12.2 Translations without rebuilding

- Strings are resolved through `tr(R.string.…)`. `Strings` looks up the resource entry
  name and replaces it with the value from the active JSON pack; missing keys fall back to
  English resources.
- Pack format:
  `{ schema, name, languageTag, base, strings: { resource_name: "text" } }`.
- Bundled packs live in `assets/translations`, are copied to `filesDir/translations` once,
  and then behave like user packs: they can be selected, deleted, or replaced.
- Import and export use SAF (`OpenDocument` / `CreateDocument`).
- `tools/gen_translations.py` builds `en.json` from all `strings.xml` files and overlays
  Russian, Spanish, and German translations.

### 12.3 Printer setup

- Add flow: BLE scan, paired Classic devices, or manual address/port entry (SPP, BLE,
  TCP).
- Drivers: ESC/POS 58/80 mm, Phomemo M110/M220/M221, Niimbot B1/B21/B21S/D11/D11S/D110,
  Cat/Meow, TSPL, CPCL, ZIP packs, and APK plugins.
- Model detection uses the Bluetooth device name; manual driver selection disables
  auto-detection.
- Label size (`LabelSize`, mm): width `0` means the full print head; height `0` means a
  continuous roll. User limits are stored in `PrinterConfig` and applied during
  rendering.
- Fixed-size labels render a bitmap with exactly that height, so die-cut labels print
  without shifting.
- Printer configurations can be exported to JSON and imported back through SAF.
  Duplicates by Bluetooth address are skipped, and conflicting IDs are regenerated.
- TCP is available in printer setup and settings (host and port, default 9100).

### 12.4 Preview and rendering

- `PrintEngine.render()` and `preview()` return the same 1-bit raster that is sent to the
  driver, including paper alignment.
- The print screen shows this preview and updates it when the text, printer, or label size
  changes.
- Roll labels grow in height with their content; fixed labels match the configured media
  size.

### 12.5 Visual design and onboarding

- Accent color is stored in settings. `ColorScheme.withAccent` derives
  primary/secondary/tertiary roles from the seed color while keeping neutral surfaces.
  Selecting an accent disables dynamic color so the choice is visible.
- Shared corner radii live in `OpenThermalPrintShapes`; screens do not define local
  `RoundedCornerShape` values.
- `OnboardingScreen` walks through printer setup, animation speed, accent color, and
  haptics. The `wizard_completed` flag is stored in `OpenThermalPrintSettings`, and the
  wizard can be restarted from settings.

### 12.6 Performance

- `OpenThermalPrintTheme` caches `ColorScheme` with
  `remember(dark, dynamicColor, context)` to avoid rebuilding the palette on every theme
  recomposition.
- `ProvideMotion` remembers `Motion(speed)` so the CompositionLocal does not change on
  every frame.
- The label preview renders in the background with a 180 ms debounce.
- The APK includes `profileinstaller`, which installs Compose baseline profiles.
- Use `assembleProfile` for on-device performance checks: it has the same application ID
  and signing key as debug but `isDebuggable = false`.
