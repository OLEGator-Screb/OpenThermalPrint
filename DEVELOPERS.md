# OpenThermalPrint developer guide

This guide covers extension points and building the app. For end-user features, see
[README.md](README.md). Additional reference docs:

- [Plugin and protocol-pack reference](docs/PLUGINS.md)
- [Architecture notes](docs/ARCHITECTURE.md)

## Extension overview

There are three ways to extend the app:

| Extension | What it is | Executable code | Adds drivers | Install |
|---|---|---|---|---|
| ZIP protocol pack | ZIP with JSON protocol profiles | No | Yes | Plugins → Import .zip |
| APK plugin | Separate Android app with an AIDL service | Yes | Yes | Install APK, enable in Plugins |
| Translation pack | JSON file with UI strings | No | No | Settings → Languages |

Printer protocols built into the app (ESC/POS, Phomemo, Niimbot, Cat / Meow, TSPL,
CPCL) are Kotlin code in `core:printing`. Packs and APK plugins add extra drivers.

## ZIP protocol packs

A protocol pack is an ordinary `.zip` archive with JSON files. There is no custom file
extension; legacy `.inkplugin` files still import because they are ZIP archives too.

Example archive: [`samples/templates/sample-escpos.zip`](samples/templates/sample-escpos.zip).

### Pack structure

```text
your-pack.zip
├── manifest.json
└── templates/
    └── escpos58.json
```

`manifest.json` must be at the archive root:

```json
{
  "schema": 1,
  "id": "sample.escpos",
  "name": "Sample ESC/POS pack",
  "version": "1.0.0",
  "author": "OpenThermalPrint",
  "description": "Example declarative protocol pack."
}
```

`templates/<id>.json` describes one printer profile:

```json
{
  "schema": 1,
  "id": "escpos58",
  "name": "Sample ESC/POS 58 mm",
  "paperWidthDots": 384,
  "rasterStyle": "escpos_gsv0",
  "init": ["hex 1B 40"],
  "feed": ["op feed lines=3"],
  "chunkSize": 512,
  "chunkDelayMs": 20,
  "drainMs": 0
}
```

Profile fields:

- `schema` — must be `1`; `id` and `name` are required and `id` must be unique in the pack.
- `paperWidthDots` — print-head width in dots, `64..576`.
- `rasterStyle` — `escpos_gsv0`, `phomemo_raster`, `row_stream`, or `graphics_column`.
- `init`, `raster`, `feed`, `cut` — command lists. If `raster` is empty, the selected
  raster style is generated automatically.
- `chunkSize` (`16..16384`), `chunkDelayMs` (`0..5000`), `drainMs` (`0..60000`) — validated
  transfer/timing fields. `drainMs` is used as a pause after a page is sent.

Commands:

- `hex 1B 40` — raw bytes, with or without spaces between bytes
- `ascii text` — UTF-8 literal text
- `feed 3` — paper feed
- `repeat N <command>` — repeat a command up to 256 times
- `op feed lines=3` or `op init` — built-in operations

Validation and limits:

- Archive size: 2 MB; total uncompressed size: 8 MB
- At most 64 archive entries and 32 profiles per pack
- At most 200 commands across `init`, `raster`, `feed`, and `cut` per profile
- Unknown files in the archive are ignored
- Packs are data only: no code is executed and there is no network or Bluetooth access

Import: **Plugins → Import .zip**. After import the pack can be enabled, disabled, or
deleted; enabled profiles appear as **Protocol pack** drivers when adding a printer, with
driver ID `template.<packId>:<profileId>:<widthDots>`. Packs are stored in
`SharedPreferences` under `openthermalprint_inkplugins`.

## APK plugins

APK plugins are separate Android apps for protocols that need real code. A plugin
publishes a `Service` with the action:

```xml
<action android:name="app.openthermalprint.action.PRINTER_PLUGIN" />
```

and implements the AIDL interfaces from `sdk/plugin-api`:

- `IPrinterPlugin` — `getSdkVersion()`, `getDescriptorJson()`, `createDriver(profileId)`
- `IPrinterDriver` — `getProfileId()`, `encode(input, output, jobJson)`

Example service: [`samples/sample-plugin`](samples/sample-plugin). Build it with:

```bash
./gradlew :samples:sample-plugin:assembleDebug
```

How encoding works:

1. The app writes a 1-bit raster to a temporary file.
2. It passes input/output `ParcelFileDescriptor`s and a `jobJson` description to the plugin.
3. The plugin writes printer command bytes to the output file.
4. The app sends the bytes over Bluetooth or TCP itself.

Limits and rules:

- Service binding timeout: 5 seconds; encoding timeout: 15 seconds
- A plugin only encodes bytes; it has no direct Bluetooth or network access
- Plugins are discovered through `PackageManager`, disabled by default, and must be enabled
  in **Plugins**
- If a plugin is disabled or removed, printers using its driver are marked unavailable
- The current SDK supports job encoding only; status/battery queries through APK plugins
  are not implemented yet

## Translation packs

Translations are plain JSON files mapping resource keys to localized strings:

```json
{
  "schema": 1,
  "name": "Українська",
  "languageTag": "uk",
  "base": "en",
  "strings": {
    "tab_printers": "Принтери",
    "printers_add": "Додати принтер"
  }
}
```

Built-in packs live in `app/src/main/assets/translations/`. After editing any
`strings.xml`, regenerate them:

```bash
python3 tools/gen_translations.py
```

Missing keys fall back to English.

## Building from source

Requirements:

- JDK 17
- Android SDK with platform 35
- Gradle Wrapper 8.11.1

Create `local.properties`:

```properties
sdk.dir=/path/to/Android/Sdk
```

Build commands:

```bash
export JAVA_HOME=/path/to/jdk-17

# Debug APK
./gradlew :app:assembleDebug
# app/build/outputs/apk/debug/app-debug.apk

# Release APK
./gradlew :app:assembleRelease
# app/build/outputs/apk/release/app-release.apk

# Profile build for on-device testing
./gradlew :app:assembleProfile
# app/build/outputs/apk/profile/app-profile.apk
```

Install the debug build with ADB debugging enabled:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Build types

| | `debug` | `profile` | `release` |
|---|---|---|---|
| Debuggable | yes | no | no |
| Application ID | `app.openthermalprint.debug` | `app.openthermalprint.debug` | `app.openthermalprint` |
| Signing | debug key | debug key | release key if `OTP_KEYSTORE*` is set, otherwise debug key |
| Minification / resource shrinking | no | no | yes (R8) |
| Purpose | development and debugging | on-device testing without debug overhead | distribution |

`profile` uses the same application ID and signing key as `debug`, so it installs over the
debug build while preserving app data. `release` installs separately from both.

### Release signing

Public release APKs must be signed with the production release key. Set these environment
variables before running `:app:assembleRelease`:

```bash
export OTP_KEYSTORE=/path/outside/repo/release.jks
export OTP_KEYSTORE_PASSWORD='...'
export OTP_KEY_ALIAS='...'
export OTP_KEY_PASSWORD='...'
./gradlew :app:assembleRelease --offline
```

Without `OTP_KEYSTORE*`, the Gradle script falls back to the debug key for the `release`
build type. That is convenient for local builds, but a debug-signed APK must **never** be
published as a release.

Rules for maintainers and AI agents:

- Never commit or publish keystores, `.jks` / `.keystore` files, passwords, or signing
  environment files. They are gitignored and must stay outside the repository.
- Keep an encrypted backup of the keystore and passwords: losing the key means future
  releases cannot update installed apps.
- Verify every release APK before uploading:

```bash
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

- On the maintainer's machine, local signing credentials are stored outside the repo at
  `~/.config/openthermalprint/release-signing.env` (load it with `source`, never copy it
  into the repository).
- The current production certificate is `CN=OpenThermalPrint, O=OpenThermalPrint, C=RU`
  with certificate SHA-256
  `859967087067619308aa9def98746b945853074e87056873ffbd06f48c7909c4`.
- The legacy keystore `~/.android/release.keystore` (now retired/renamed) must not be
  used for releases.
- See [`AGENTS.md`](AGENTS.md) for the agent release checklist.

### Tests

```bash
./gradlew :core:model:test
./gradlew :core:printing:testDebugUnitTest
```

## Project structure

```text
:app                 Entry point, navigation, DI (Hilt)
:core:model          Domain models
:core:common         Shared errors and utilities
:core:data           Settings, repositories, translations, plugin storage
:core:designsystem   Material 3 theme, colors, typography, animations
:core:haptics        Vibration
:core:i18n           Strings and replaceable translation packs
:core:printing       Rendering, raster pipeline, protocols, transports, pack interpreter
:feature:printers    Printer list and settings
:feature:print       Label editor and print screen
:feature:plugins     Plugins screen
:feature:history     Print history
:feature:settings    Settings and languages
:sdk:plugin-api      SDK for APK plugins
:samples             Example APK plugin and ZIP protocol pack
:tools               Translation generator
```

## How it works

```text
LabelRenderer → GrayImage → Floyd–Steinberg dithering → RasterImage
    → driver (ESC/POS, Phomemo, Niimbot, Cat/Meow, TSPL, CPCL)
    → transport (SPP / BLE / TCP) → printer
```

- The editor and print pipeline share the same renderer.
- For roll labels, height grows with the content.
- For fixed labels, the raster matches the configured media size.
- Maximum width and height are set by the user in printer settings.
- Millimetres are converted to dots at 8 dots/mm (203 dpi).
