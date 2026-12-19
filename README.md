<p align="center">
  <img src="OpenThermalPrint-icon.png" alt="OpenThermalPrint icon" width="128" height="128">
</p>

<h1 align="center">OpenThermalPrint</h1>

OpenThermalPrint is an Android app for printing labels, receipts, and images on thermal
printers. It uses Material 3, supports Bluetooth Classic (SPP), Bluetooth LE, and TCP,
includes a WYSIWYG label editor, and can be extended with printer protocol packs, APK
plugins, and custom translations.

- Application ID: `app.openthermalprint` (debug: `app.openthermalprint.debug`)
- [Developer guide](DEVELOPERS.md) — plugins, protocol packs, build and tests
- [Plugin and protocol-pack reference](docs/PLUGINS.md)
- [Architecture notes](docs/ARCHITECTURE.md)

## Why this app exists

OpenThermalPrint is an alternative to vendor and generic label-printing apps such as the
official **Niimbot** and **Phomemo** apps, community **Cat Printer / Meow Printer**
clients, and generic label/ESC-POS tools like **iLabel**, **Labelife**, or **RawBT**.

I built it because I got tired of ugly, cluttered interfaces and constant subscription
offers.

## Screenshots

Pictures go in [`docs/screenshots/`](docs/screenshots/). Use these filenames so the
Markdown below picks them up automatically:

| Screen | Screen |
|---|---|
| **Print**<br>![Print screen](docs/screenshots/print.png) | **Printers**<br>![Printers screen](docs/screenshots/printers.png) |
| **Label editor**<br>![Label editor](docs/screenshots/editor.png) | **Templates**<br>![Templates](docs/screenshots/templates.png) |
| **Plugins**<br>![Plugins screen](docs/screenshots/plugins.png) | **Settings**<br>![Settings screen](docs/screenshots/settings.png) |

## Supported printers

### Tested on real hardware

- **Phomemo M220**
- **Niimbot B21S**

### Implemented, but still needs hardware testing

- **Phomemo** M110 / M120 / M200, M221
- **Niimbot** B1 / B21 / B2, D11 / D11S, D110
- **Cat / Meow** GB01, GB02, MX06, and similar models
- **ESC/POS** 58 mm and 80 mm
- **TSPL** and **CPCL**

If you have one of these printers, test reports and protocol dumps are very welcome.

Connection options:

- Bluetooth Classic (SPP)
- Bluetooth LE
- TCP

You can add a printer manually, pick it from the built-in model catalog, or scan for
nearby devices. When a device name matches a known model, the app selects the driver
automatically.

## Printing and printer status

- Print queue with progress, cancellation, and per-printer serialization
- Print history with reprint support
- Test print with a QR code and service information
- Export and import saved printer configurations as JSON
- Battery charge shown on the printer card and on the Print screen
- Firmware version, paper, lid, and RFID status for supported printers
- Niimbot roll detection: width, label height, gap, media type, and remaining labels
- **Apply roll size** button in printer settings

## Label editor

- Text, QR codes, barcodes (CODE 128, EAN-13, CODE 39), photos, and SVG
- Drag elements and resize them with handles or a two-finger pinch gesture
- Rotate elements to any angle from 0° to 359°
- 90° rotation button, fine-angle slider, and ±15° / ±45° steps
- Flip horizontally or vertically
- Bold, italic, monospace fonts, and text alignment
- Built-in fonts, TTF / OTF / TTC import, and Google Fonts download
- Crop photos directly in the editor
- Auto-size, snap to edges and center, and nudge by fixed increments
- **Roll** and fixed label-size modes
- Custom maximum width and height limits per printer
- Saved labels, templates, and folders for grouping
- Template import and export as `*.otptemplate.json`
- Built-in templates: price tag, product label, address, discount, cup label, QR note

## Appearance and languages

- Tabs: **Printers**, **Print**, **Plugins**, **History**
- System, light, and dark themes; accent colors and Material You on Android 12+
- Vibration: off, subtle, full
- Animation speed: off, slow, normal, fast
- First-run setup wizard
- Share text or images to the app from other apps
- English base language
- Built-in Russian, Spanish, and German packs
- Install custom JSON translation packs or export a template

## Permissions

- `BLUETOOTH_CONNECT` — printing and reading printer status
- `BLUETOOTH_SCAN` — finding printers
- `ACCESS_FINE_LOCATION` — Bluetooth scanning on Android 11 and below
- `INTERNET` — downloading Google Fonts only
- `POST_NOTIFICATIONS` — print-job notifications

## Limitations

- Only **Phomemo M220** and **Niimbot B21S** have been tested on real hardware. Other
  listed models and protocols are implemented from public protocol information and
  community reverse-engineering, so they still need testing on actual devices.
- Some older Niimbot models do not report roll dimensions over the protocol. RFID data
  and remaining-label count may still work, while the size has to be set manually.
- Printing requires a printer to be added in the app first.

## For developers

Want to create a protocol pack, write an APK plugin, add translations, or build the app
from source? See [DEVELOPERS.md](DEVELOPERS.md).
