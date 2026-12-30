<p align="center">
  <img src="OpenThermalPrint-icon.png" alt="OpenThermalPrint icon" width="128" height="128">
</p>

<h1 align="center">OpenThermalPrint</h1>

<p align="center">
  <a href="https://github.com/OLEGator-Screb/OpenThermalPrint/releases">
    <img src="https://img.shields.io/badge/Releases-Download%20APK-2ea44f?style=for-the-badge&logo=github&logoColor=white" alt="Download OpenThermalPrint releases">
  </a>
  <a href="https://sqroot.tech/projects/OpenThermalPrint/">
    <img src="https://img.shields.io/badge/Website-OpenThermalPrint-4f8cff?style=for-the-badge&logo=googlechrome&logoColor=white" alt="OpenThermalPrint website">
  </a>
</p>

OpenThermalPrint is an Android app for printing labels, receipts, and images on thermal
printers. It uses Material 3, supports Bluetooth Classic (SPP), Bluetooth LE, and TCP,
includes a WYSIWYG label editor, and can be extended with printer protocol packs, APK
plugins, and custom translations.

- Website: [sqroot.tech/projects/OpenThermalPrint](https://sqroot.tech/projects/OpenThermalPrint/) ([English](https://sqroot.tech/projects/OpenThermalPrint/en/)) — [latest release and APK download](https://sqroot.tech/projects/OpenThermalPrint/#release)
- Application ID: `app.openthermalprint` (debug: `app.openthermalprint.debug`)
- [Developer guide](DEVELOPERS.md) — plugins, protocol packs, build and tests
- [Plugin and protocol-pack reference](docs/PLUGINS.md)
- [Architecture notes](docs/ARCHITECTURE.md)

## Why this app exists

OpenThermalPrint is an alternative to vendor and generic label-printing apps such as the
official **Niimbot** and **Phomemo** apps, community **Cat Printer / Meow Printer**
clients, and generic label/ESC-POS tools like **iLabel**, **Labelife**, or **RawBT**.

I built it because I got tired of ugly, cluttered interfaces and constant subscription
offers in Phomemo app.

## Screenshots

| **Supported printers** | **Label editor** |
|---|---|
| <img src="docs/screenshots/models.png" width="260" alt="Supported printers picker with Tested and Untested badges"> | <img src="docs/screenshots/editor.png" width="260" alt="Label editor with Add text, Codes and Photo or SVG buttons"> |
| **Add code** | **Labels catalog** |
| <img src="docs/screenshots/codes.png" width="260" alt="Add code sheet with QR code, CODE 128, EAN-13 and CODE 39"> | <img src="docs/screenshots/labels.png" width="260" alt="Labels catalog with Labels, Borders, Shapes and Icons tabs"> |
| **Borders** | **Icons** |
| <img src="docs/screenshots/borders.png" width="260" alt="Labels catalog Borders tab"> | <img src="docs/screenshots/icons.png" width="260" alt="Labels catalog Icons tab"> |

## Supported printers

### Tested on real hardware

- **Phomemo M220**
- **Niimbot B21S**
- **ToPrint P2 / P5 (HPRT ESC)**

### Built-in model catalog

The built-in catalog includes **195+ models across 12+ families**. Models verified on
real hardware are marked **Tested**; the rest are marked **Untested** and still need
device testing:

- **Phomemo** — M110 / M120, M200, M221, M02 / M02S / M02X, T02, A30, D30 / D35 / D50, Q30, M03, M04S, P12
- **Niimbot** — B1 / B21 / B2, D11 / D11S, D110, D101, B18, B3S, B21 Pro, B1 Pro, H1S, D110M
- **Cat / Meow** — GB01, GB02, GB03, GT01, MX05 / MX06, MX10, and similar models
- **V5** — V5G (MX05 / MX06 / MX10), V5X / MXW01, V5C
- **Luck** — Luck PPA2 / A2H, Qirui Q1 / Q2, Luck A4, DP-L1S / C&Co 3128
- **Marklife** — L11 / S8, X2 / M60, P50 / P50S / D50 / P80 / T3
- **PeriPage** — A6, A6+, A40, A40+
- **ToPrint / Eleph** — HPRT ESC, TSPL, P1 / P2 / P5 / P11 / YHK, Eleph ESC / TSPL
- **Funny LX / InstaPrint / YK Astra** — LX-D01–LX-D08, CorePrint CTP-500, P1, Orgstra S001, XEasyLabel HP6-C
- **ESC/POS, TSPL, CPCL** — 58 mm and 80 mm

If you have one of these printers, test reports and protocol dumps are very welcome.

Connection options:

- Bluetooth Classic (SPP)
- Bluetooth LE
- TCP

You can add a printer manually, pick it from the built-in model catalog, or scan for
nearby devices. When a device name matches a known model, the app selects the driver
automatically.

## Catalogs and plugins

- Plugin catalog with official and community sources: ZIP protocol packs and APK plugins
- Labels catalog with **Labels / Borders / Shapes / Icons** tabs, search, filters, and
  previews; install a whole label or individual blocks into the open label
- Settings → **Catalog sources** lets you add or replace HTTPS repositories

## Printing and printer status

- Print queue with progress, cancellation, and per-printer serialization
- Print history with reprint support
- Test print with a QR code and service information
- Export and import saved printer configurations as JSON
- Battery charge shown on the printer card and on the Print screen
- Firmware version, paper, lid, and RFID status for supported printers
- Niimbot roll detection: width, label height, gap, media type, and remaining labels
- **Apply roll size** button in printer settings
- Optional one-time anonymous feedback prompt after the first print on each new printer
  model, or via the Send feedback button in Settings (app version and printer model; a
  failed-print answer also attaches a diagnostic log with printer names, addresses, hosts
  and secrets redacted)
- Settings links to GitHub and the project website, plus a GitHub bug-report form

## Label editor

- Text, QR codes, barcodes (CODE 128, EAN-13, CODE 39), photos, and SVG — the **Codes**
  button opens one sheet for QR and all barcode formats
- Drag elements and resize them with handles or a two-finger pinch gesture
- Rotate elements to any angle from 0° to 359°
- 90° rotation button, fine-angle slider, and ±15° / ±45° steps
- Flip horizontally or vertically
- Bold, italic, monospace fonts, and text alignment
- Built-in fonts, TTF / OTF / TTC import, and Google Fonts download
- Crop photos directly in the editor
- Auto-size, snap to edges and center, and nudge by fixed increments
- Roll and fixed label-size modes
- Custom maximum width and height limits per printer
- Saved labels, templates, and folders for grouping
- Template import and export as `*.otptemplate.json`, including embedded photos (PNG/JPEG/WebP, rasterized SVG) and custom fonts
- Built-in templates: price tag, product label, address, discount, cup label, QR note

## Permissions

- `BLUETOOTH_CONNECT` — printing and reading printer status
- `BLUETOOTH_SCAN` — finding printers
- `ACCESS_FINE_LOCATION` — Bluetooth scanning on Android 11 and below
- `INTERNET` — Google Fonts, catalog downloads, update checks, and optional anonymous feedback (including a redacted diagnostic log on failure)
- `POST_NOTIFICATIONS` — print-job notifications

## Limitations

- Only **Phomemo M220**, **Niimbot B21S**, and **ToPrint P2 / P5 (HPRT ESC)** have been tested on real hardware. Other
  listed models and protocols are implemented from public protocol information and
  community reverse-engineering, so they still need testing on actual devices.
- Some older Niimbot models do not report roll dimensions over the protocol. RFID data
  and remaining-label count may still work, while the size has to be set manually.
- Printing requires a printer to be added in the app first.

## For developers

Want to create a protocol pack, write an APK plugin, add translations, or build the app
from source? See [DEVELOPERS.md](DEVELOPERS.md).
