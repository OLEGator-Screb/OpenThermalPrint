# OpenThermalPrint plugins

This document describes how plugins work, what is implemented now, and what is planned.
For the general app architecture, see [`ARCHITECTURE.md`](ARCHITECTURE.md), section 6.

---

## 1. What works now

Installed plugins are enabled and disabled on the **Plugins** tab. State is stored in
`SharedPreferences` (`openthermalprint_plugins`) by `PluginRepository`. New plugins are
disabled by default. New ZIP protocol packs and APK plugins are installed from
**Plugins → Open plugin catalog**.

All printer protocols (ESC/POS, Phomemo, Niimbot, Cat/Meow, TSPL, CPCL) are built into
the app core. Plugins add new profiles through a plain ZIP pack or an APK plugin.

Label templates are part of the core app and are always available from the **Templates**
button in the print editor; there is no template-pack plugin to disable.

### 1.0 Plugin settings

Plugins add their settings to the **Plugin settings** sheet on the **Print** tab. Setting
descriptions live in `core/data/.../PluginSettings.kt` (`PluginSettingsCatalog`), and
values are stored in `PluginRepository.settings` (`SharedPreferences`, `settings_json`).
Supported types are `BOOLEAN`, `CHOICE`, `TEXT`, and `NUMBER`. Plugins register their
definitions at runtime; the built-in catalog is currently empty. Values are read through
`pluginSetting(...)` / `pluginSettings` in `PrintViewModel`.

### 1.1 Label templates

Built-in templates: price tag, product label, address, discount, cup label, and QR note.
Each template is a set of editable blocks (text, QR), so text, font, size, and position
can be changed after applying it. The center **Labels** tab can also add a catalog label
or an individual catalog label block to the label currently open in the editor.

Creating your own templates:

1. Build a label in the editor.
2. Tap **Templates → Save current as template** and enter a name.
3. To share a template, tap **Export**; the app saves a `*.otptemplate.json` file.
4. To install someone else's template, tap **Import template** and pick the file.
5. In **My templates**, a template can be applied, exported, or deleted.

File format:

```json
{
  "schema": 2,
  "name": "Price tag",
  "design": {
    "elements": [
      {
        "id": "…",
        "kind": "TEXT",
        "text": "199 ₽",
        "xDots": 0,
        "yDots": 12,
        "widthDots": 340,
        "fontSizeDots": 84,
        "bold": true,
        "align": "CENTER",
        "font": "CONDENSED"
      }
    ]
  },
  "assets": []
}
```

Import and export rules:

- The file is plain JSON; no code from it is executed.
- Photos, PNG/JPEG/WebP images, rasterized SVGs, and custom font files used by the label
  are embedded as base64 entries in `assets`. On import they are extracted back into app
  storage and re-linked to the blocks automatically.
- Images are referenced as `asset:<id>` and custom fonts as `font:<id>` inside the JSON;
  the original absolute paths are never stored.
- Unknown fields are ignored, and a template without supported blocks is rejected.
- Files are stored in `SharedPreferences` (`openthermalprint_templates`), not in the
  installed package directory.

### 1.2 Built-in protocols

All protocols are built into `core:printing`: ESC/POS, Phomemo, Niimbot (B1/B21, B21S,
D11/D11S, D110), Cat/Meow (GB01…MX10), TSPL, and CPCL. The website-template plugin and
the separate Niimbot protocol plugin were removed; Niimbot is always available in the
driver list.

Niimbot drivers were ported from the open-source `hass-niimbot` / `niimprint` projects
(based on `niimbluelib` / NiimBlue):

- **Niimbot B1 / B21 / B2** (`niimbot_b1`, protocol V4, 384 dots);
- **Niimbot B21S** (`niimbot_b21s`, protocol B1/V4, 384 dots);
- **Niimbot D11 / D11S** (`niimbot_d11`, legacy D11 protocol, 96 dots);
- **Niimbot D110** (`niimbot_d110`, D110 protocol, 96 dots).

Frames: `55 55 cmd len data… bcc AA AA`. BLE service
`e7810a71-73ae-499d-8c15-faa9aef0c3f2`, characteristic
`bef8d6c9-9c21-4c9e-b632-bd58c1009f9f` (write and notifications). The driver connects to
the printer, enables notifications, sends commands, and waits for responses: density,
label type, start print, page size, raster rows (`0x84` empty rows, `0x85` bitmap,
`0x83` indexed when there are ≤6 black dots), end page, status wait (`0xA3`) / page
notifications (`0xE0`), and end job (`0xF3`).

V5 models (D11_H, D110_M, B2 Pro) require heartbeat support and are not supported in this
version. **Niimbot B21S** has been tested on real hardware; other Niimbot models still
need testing on actual devices. **Phomemo M220** has also been tested; other Phomemo
models still need hardware verification.

### 1.3 Cat / Meow printers

Support for Cat / Meow printers (GB01, GB02, GB03, GT01, MX05, MX06, MX10) is built into
the `cat_meow` driver (384 dots) and was ported from
`at-point-of-sale/MeowPrinterEncoder` (based on NaitLee Cat-Printer and
`rbaron/catprinter`). Frame: `51 78 cmd 00 lenL lenH payload… crc8 FF`, CRC8 polynomial
`0x07`. Rows are sent with RLE compression (`0xBF`) or raw raster (`0xA2`, byte bits
reversed), with commands `A3/A4/BD/AF/BE/A9/A6/A1`. BLE service `0000ae30-…`, write
characteristic `0000ae01-…`. MXW01 is not supported because it uses a different protocol.
These printers have only been verified by building and UI testing; real-hardware testing
is still needed.

---

## 2. How plugins are implemented in code

- `PluginRepository` (`core:data`) stores which legacy plugin IDs are enabled and their
  setting values; `PluginSettings.kt` (`PluginSettingsCatalog`) holds the empty built-in
  settings catalog and runtime-registered plugin settings.
- `PluginSettingsSheet` (`feature:print`) shows enabled plugin settings in the
  **Plugin settings** sheet.
- `PluginsViewModel` (`feature:plugins`) and `PluginsScreen` show installed ZIP pack and
  APK plugin cards with toggles and delete/uninstall actions.
- `PluginCatalogViewModel` and `PluginCatalogScreen` (`feature:plugins`) download and
  install catalog plugins, opened from **Plugins → Open plugin catalog**.
- `LabelsViewModel` and `LabelsScreen` (`feature:plugins`) show the **Labels** tab, install
  catalog label templates, and append a whole label or one block to the editor through
  `EditorInsertBridge`.
- `PrintViewModel` and `PrintScreen` (`feature:print`) read `enabledPlugins`, consume
  editor insert requests and read `*.otptemplate.json` templates.
- `TemplateRepository` (`core:data`) stores user templates and handles
  `*.otptemplate.json` import/export.

There are no template-pack built-in plugins; label templates are always available. New
plugins are distributed as ZIP protocol packs or APK plugins and installed from the
plugin catalog.

---

## 3. ZIP protocol packs

Implemented in `InkPluginRepository` (`core:data`) and `InkTemplateEngine`
(`core:printing`). A pack is an ordinary `.zip` archive with JSON files; there is no
custom extension. Legacy `.inkplugin` files also work because they are the same ZIP
format: the app validates the contents, not the filename.

Archive structure:

```
manifest.json          # schema, id, name, version, author, description
templates/<id>.json    # one or more printer profiles
```

Example `manifest.json`:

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

Example profile `templates/escpos58.json`:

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

- `schema` — `1`; `id` and `name` are required;
- `paperWidthDots` — print-head width, `64..576` dots;
- `rasterStyle` — `escpos_gsv0`, `phomemo_raster`, `row_stream`, or `graphics_column`;
- `init`, `raster`, `feed`, `cut` — commands: `hex 1B 40`, `ascii text`, `feed 3`,
  `repeat N <command>`, `op feed lines=3` (also `op init`);
- `drainMs` — pause after a page is sent (`0..60000` ms);
  `chunkSize` (`16..16384`) and `chunkDelayMs` (`0..5000`) are accepted and validated.

Processing:

- import through SAF (`OpenDocument`) on **Plugins → Import .zip**;
- limits: 2 MB archive, 8 MB uncompressed, 64 files, 32 profiles, 200 commands per
  profile;
- profile IDs must be unique within a pack;
- storage in `SharedPreferences` (`openthermalprint_inkplugins`), with enable, disable,
  and delete actions;
- enabled profiles appear in the driver list as **Protocol pack** with driver ID
  `template.<packId>:<profileId>:<widthDots>`;
- packs contain data only: no code is executed and there is no network or Bluetooth
  access.

Ready-to-use example: [`samples/templates/sample-escpos.zip`](../samples/templates/sample-escpos.zip).
To build your own pack, create a normal ZIP with `manifest.json` and `templates/*.json`.

---

## 4. APK plugins (code in a separate process)

Implemented: `sdk/plugin-api` (AIDL), `ApkPluginHost` in `core:printing`, and an example
in `samples/sample-plugin`. A plugin is a separate app that publishes a `Service` with
the action `app.openthermalprint.action.PRINTER_PLUGIN`. Build the example with:
`:samples:sample-plugin:assembleDebug`.

Contract (SDK `sdk/plugin-api`, semver):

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

- Data (raster, command stream) is passed through `ParcelFileDescriptor` and temporary
  files, not through a Binder transaction, avoiding the ~1 MB Binder limit.
- The host discovers plugins through `PackageManager.queryIntentServices`, checks
  `sdkVersion`, binds with a 5-second timeout, and limits encoding to 15 seconds.
- A plugin only encodes bytes. Bluetooth and network access remain in the host app.
- The user sees the APK plugin's author, version, package, and permissions; a new plugin
  stays disabled until the user enables it.
- When a plugin is disabled or removed, printers using its profile are marked
  “driver unavailable”; print history is preserved.

### 4.1 Diagnostic logs

The host writes a persistent text log to `filesDir/logs/app.log` (rotated, with a small
in-memory tail). The log covers printer detection, the selected driver, rendered raster
size, encoder branch, encoded byte counts, transport connection/discovery, BLE
notifications, write progress and failures. **Settings → Diagnostic logs** can show the
recent tail, save the report through the system file picker, or share it as a text
attachment.

APK plugins can add their own lines to the same report through the optional
`IPluginLogSink` AIDL callback:

```java
package app.openthermalprint.plugin;

oneway interface IPluginLogSink {
    void log(int level, String tag, String message); // 0=debug, 1=info, 2=warn, 3=error
}
```

`IPrinterPlugin` exposes `setLogSink(IPluginLogSink sink)`. New hosts call it before
binding a driver; old plugins can ignore the unknown transaction and keep working. The
example in `samples/flashtoy-ypl-plugin` forwards its YPL profile, raster dimensions,
output size, timing and error details through this sink. Plugin logs appear as
`Plugin/<package>/<tag>` in the exported report.

The report includes app version/build, package name, device model, Android version,
locale and timezone. It never includes keystores, signing passwords or label text.

### 4.2 Catalog repositories

Plugins are installed from **Plugins → Open plugin catalog**. The catalog lives in
a separate static repository (`OpenThermalPrint-plugins`) with two indexes:
`index-official.json` and `index-community.json`. Label templates are distributed through
a second repository (`OpenThermalPrint-labels`) with a single `index.json` and shown on
the **Labels** bottom navigation tab. Catalog entries can include a preview image shown
on each card; label previews are scaled to the label's dot dimensions. Label filters are
searchable dropdowns, and the labels repository can declare available categories, sizes,
shapes and tags in its index so the app refreshes them on catalog refresh without an app
update.

The official GitHub repositories are the default sources, and **Settings → Catalog
sources** can add, edit or remove multiple sources for both catalogs. Sources are merged
in order, the first source wins duplicate entry ids, and every artifact/preview is
downloaded from the repository that provided its index entry. The **Labels** and
**Plugins** tabs also show community contribution cards with issue-form links for
proposing new labels or plugins:
[Submit a label](https://github.com/OLEGator-Screb/OpenThermalPrint-labels/issues/new?template=submit-label.yml)
and
[Submit a plugin](https://github.com/OLEGator-Screb/OpenThermalPrint-plugins/issues/new?template=submit-plugin.yml).

- Every entry carries `version`, `minAppVersion`, `size`, `sha256` and a relative artifact
  URL. Downloads are rejected unless size and SHA-256 match the index.
- Protocol packs are installed through the same validation as an imported ZIP file.
- APK plugins must list `package` and `signerSha256`; after download the app verifies the
  APK's package name and signing certificate SHA-256 before opening the system installer.
- Community plugin authors sign with their own keys; there is no shared community signing
  key. The community index pins each certificate fingerprint.
- Labels are installed into the user templates through `TemplateRepository`, reusing the
  `*.otptemplate.json` import path. The Labels tab can also append a whole label or one
  of its blocks to the design open in the Print editor without replacing it.
- See [`CATALOG.md`](CATALOG.md) for formats, URLs, local testing and the code layout.

---

## 5. Security

- ZIP protocol packs and templates are data only, with no executable code.
- Imported files are validated before saving; unsupported content is rejected with a
  message.
- Network access is used for downloading Google Fonts, template websites opened in the
  in-app viewer, and user-requested catalog downloads (no background catalog traffic).
- Catalog indexes and artifacts are constrained to the configured base URL; every artifact
  is verified against the index size and SHA-256, and APK plugins additionally against
  their package name and pinned signing certificate fingerprint before the system installer
  is opened.
- Plugins can be disabled or removed at any time. ZIP packs are deleted inside the app;
  APK plugins are uninstalled through Android's confirmation dialog (`ACTION_UNINSTALL_PACKAGE`), and the list refreshes when the package is removed.
  Saved labels are not deleted.
