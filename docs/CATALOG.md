# Plugin and label catalogs

OpenThermalPrint can download plugins and label templates from two separate catalogs:

| Repository | What it distributes | Index files |
|---|---|---|
| `OpenThermalPrint-plugins` | ZIP protocol packs and APK plugins | `index-official.json`, `index-community.json` |
| `OpenThermalPrint-labels` | `*.otptemplate.json` label templates | `index.json` |

Plugins are split into two trust tiers (official and community); labels have a single
flat catalog.

Each catalog can aggregate several repository sources. The official GitHub repositories
above are the default sources, and additional mirrors, forks or local test servers can be
added in **Settings → Catalog sources**. Every source is fetched and validated separately,
then entries are merged in source order; when two sources publish the same entry id, the
first configured source wins. Each entry remembers the base URL it came from, so its
artifact and preview are always downloaded from that repository.

The app never fetches catalogs in the background. A fetch happens only when the user
opens the **Labels** tab, opens the plugin catalog from the **Plugins** tab, taps
**Refresh catalog**, or changes the source list.

The label catalog lives on the **Labels** bottom navigation tab in the center of the
bar (styled like the other tabs). Label cards scale the preview to the label's dot
dimensions, support search by name and searchable dropdown filters by category, size,
shape and tags, and can install/update the template or append the whole label / a single
block to the label open in the Print editor. Plugin installation (Official and Community
tiers) lives under **Plugins → Open plugin catalog**.

## Client (`core:data`)

- `CatalogLinks.kt` — official GitHub repositories, raw catalog base URLs and the
  label/plugin issue-form URLs used by the community buttons.
- `CatalogModels.kt` — `PluginCatalogIndex`, `PluginCatalogEntry`, `LabelCatalogIndex`,
  `LabelCatalogSize`, `LabelCatalogFacets`, `LabelCatalogEntry`, `collectLabelFacets`,
  `resolvedShape`, source-aware installed/preview keys, and `CatalogFormat` (parsing,
  validation, SHA-256, version comparison, URL checks).
- `CatalogRepository.kt` — HTTP client (`HttpURLConnection`, timeouts, size limits),
  aggregation of multiple plugin/label sources, per-source index caching in
  `filesDir/catalog/`, source-list preferences (`openthermalprint_catalog`, JSON lists
  with migration from the legacy single-URL keys), artifact download with size and
  SHA-256 verification, optional preview image download (cached per source in
  `filesDir/catalog/previews/`), and tracking of installed catalog labels per source
  (cleared when the installed template is deleted).
- `CatalogApkInstaller.kt` — writes a verified APK to `cacheDir/catalog_apks/`, checks the
  package name and signing certificate SHA-256 against the index, and builds the
  `FileProvider` install intent.

`InkPluginRepository.installBytes(...)` and `TemplateRepository.importTemplateJson(...)`
reuse the exact validation and asset extraction used for files imported through SAF, so
downloaded content cannot take a weaker path.

## Catalog files

Both formats use `schema: 1`. Entry ids are unique per index, `sha256` is 64 lowercase hex
characters of the artifact, and `url` is relative to the repository root. Absolute URLs,
`..` segments and backslashes are rejected. Entries may also carry an optional `preview`
path (relative, validated like `url`) pointing to a preview image. Repository
`tools/build_index.py` scripts pick `preview.png` next to the artifact automatically,
and the plugins script also accepts an explicit `preview` path in `meta.json`.

Label entries may also carry `category`, `shape`, `tags` (list of strings), `widthDots`
and `heightDots`. The labels `tools/build_index.py` reads them from `meta.json` and
derives `shape` from the dot dimensions (`Landscape`, `Portrait`, `Square`) when it is
omitted. The app uses them for filters and for the preview aspect ratio (falling back to
the preview bitmap aspect or 384×224 when dimensions are absent).

A label index may additionally publish top-level filter declarations:
`categories` (strings), `shapes` (strings), `tags` (strings) and `sizes` (objects with
positive `widthDots`/`heightDots` and an optional display `label`). The app merges these
declared values with values used by the entries, so the labels repository
(`filters.json` → `tools/build_index.py` → `index.json`) can add or rename categories,
sizes, shapes and tags and the app picks them up on the next catalog refresh without
reinstalling the app. Declared values are limited to 100 items per list, 80 characters
each, and must not contain blanks or case-insensitive duplicates; declared sizes must be
positive and unique.

Plugin entry:

```json
{
  "id": "flashtoy_ypl",
  "kind": "apk_plugin",
  "name": "FlashToy YPL test plugin",
  "version": "1.0.0-test",
  "author": "OpenThermalPrint",
  "description": "…",
  "package": "app.openthermalprint.flashtoyyplplugin",
  "sdkVersion": 1,
  "minAppVersion": "1.0.2",
  "size": 832282,
  "sha256": "…",
  "url": "official/flashtoy_ypl/flashtoy_ypl-1.0.0-test.apk",
  "signerSha256": "…"
}
```

`kind` is `protocol_pack` (ZIP data) or `apk_plugin`. APK entries must provide `package`
and `signerSha256`.

Label index top-level filter declarations (all optional):

```json
{
  "schema": 1,
  "generatedAt": "2026-12-20T00:00:00Z",
  "categories": ["Drinks", "Retail"],
  "shapes": ["Landscape"],
  "sizes": [
    {"widthDots": 384, "heightDots": 224, "label": "48 × 28 mm"},
    {"widthDots": 384, "heightDots": 162, "label": "48 × 20 mm"}
  ],
  "tags": ["coffee", "cafe", "cup", "price", "retail", "sale"],
  "items": []
}
```

Label entry:

```json
{
  "id": "cafe_cup",
  "name": "Cup label · Latte",
  "version": "1.0.0",
  "author": "OpenThermalPrint",
  "description": "…",
  "minAppVersion": "1.0.2",
  "size": 849,
  "sha256": "…",
  "url": "labels/cafe_cup/cafe_cup-1.0.0.otptemplate.json",
  "preview": "labels/cafe_cup/preview.png",
  "category": "Drinks",
  "shape": "Landscape",
  "tags": ["coffee", "cafe", "cup"],
  "widthDots": 384,
  "heightDots": 224
}
```

Each repository contains `tools/build_index.py`, which reads metadata from the artifacts
(ZIP `manifest.json`, APK badging/signature, template JSON + `meta.json`) and writes the
index files. Publishing a new entry is: add the file, run the script, commit. Published
versions must not be overwritten.

## Contributing your own labels

Community contributions are the heart of OpenThermalPrint: every shared label, template
and idea helps the project grow. The easiest way to add a label is the
[Submit a label](https://github.com/OLEGator-Screb/OpenThermalPrint-labels/issues/new?template=submit-label.yml)
issue form, also linked from the **Propose a label** button on the **Labels** tab. Fill in
the metadata, attach the exported `*.otptemplate.json` and an optional preview; a
maintainer reviews the issue and publishes the label through a pull request.

Prefer to open the pull request yourself? Anyone can add a label to the official labels
catalog through a pull request against
[OpenThermalPrint-labels](https://github.com/OLEGator-Screb/OpenThermalPrint-labels).
No app change or new APK is needed: the catalog is plain JSON data.

1. Fork the labels repository and create `labels/<id>/`.
2. Export a design from the app (**Templates → Export**) or write the
   `*.otptemplate.json` file by hand. Put exactly one template file in the directory.
3. Add `meta.json` with `version`, `author`, `description`, optional `minAppVersion`,
   `category`, `shape`, `tags`, `widthDots` and `heightDots`. Add a `preview.png` if you
   want a preview card.
4. Optionally add new categories, shapes, sizes or tags to `filters.json` so they appear
   in the app's filter menus.
5. Run `python3 tools/build_index.py`, commit the generated `index.json`, and open a pull
   request.
6. A maintainer reviews the template, preview and metadata. After the pull request is
   merged, the label appears for everyone after **Labels → Refresh catalog** — without
   reinstalling or updating the app.

Labels are data only: text, QR, barcode, image and font blocks. They cannot execute code.

## Contributing your own plugins

New protocol packs and APK plugins are very welcome: they extend printer support and
workflows for everyone. The easiest way to share one is the
[Submit a plugin](https://github.com/OLEGator-Screb/OpenThermalPrint-plugins/issues/new?template=submit-plugin.yml)
issue form, also linked from the **Propose a plugin** button on the **Plugins** tab.
Describe the plugin and attach the `.zip` protocol pack or `.apk` plugin (never attach a
keystore, private key or password). A maintainer reviews it and updates the plugin index
through a pull request. You can also open the pull request directly following the
instructions in the `OpenThermalPrint-plugins` README.

## Trust model

- **Data** (protocol packs, label templates) is validated by the existing importers. It
  cannot execute code.
- **APK plugins** are code. The app downloads the APK, verifies its size and SHA-256, then
  checks the archive's package name and signing certificate SHA-256 against the index
  **before** opening Android's package installer. The installer dialog is always shown by
  the system, and the user must allow installing unknown apps for OpenThermalPrint.
- **No shared community signing key.** Each community author signs with their own key and
  the community index pins the certificate fingerprint. A shared key would let any
  contributor sign any plugin and could not be revoked per author.
- Official APK plugins are built and signed by the maintainer with the production release
  key if they are published as production builds.

## Builds and settings

Both debug and release builds start with the official HTTPS GitHub repositories as
sources:

- plugins: `https://raw.githubusercontent.com/OLEGator-Screb/OpenThermalPrint-plugins/main/`
- labels: `https://raw.githubusercontent.com/OLEGator-Screb/OpenThermalPrint-labels/main/`

**Settings → Catalog sources** edits both lists independently: add a new source URL,
remove or edit existing entries, and save or reset to the default GitHub sources. Earlier
sources take priority for duplicate ids. Empty lists are allowed but produce empty
catalogs.

Local test servers can be added as additional sources:

- emulator → host plugins server: `http://10.0.2.2:8000/`
- emulator → host labels server: `http://10.0.2.2:8001/`

Debug builds allow cleartext HTTP (`app/src/debug/AndroidManifest.xml`) so they can talk
to `python3 -m http.server` on the development machine. Release builds do not allow
cleartext HTTP; use HTTPS sources there. Physical devices can use the computer's LAN
address, or `adb reverse tcp:8000 tcp:8000` / `tcp:8001` with
`http://127.0.0.1:8000/` and `http://127.0.0.1:8001/`.

Local run:

```bash
# terminal 1
python3 -m http.server 8000 --bind 0.0.0.0   # in OpenThermalPrint-plugins
# terminal 2
python3 -m http.server 8001 --bind 0.0.0.0   # in OpenThermalPrint-labels
```

## UI

- `LabelsScreen` / `LabelsViewModel` (`feature:plugins`) — the **Labels** tab in the center
  of the bottom navigation bar. Community card with **Propose a label** and **GitHub**
  links, search by name, searchable dropdown filters for category/size/shape/tag (options
  come from all catalog sources merged), previews scaled to the label dimensions,
  Install / Update (replaces the previous local template copy), Add label and Add block
  into the editor open in the Print tab, and two-/one-column layout toggle.
- `PluginCatalogScreen` / `PluginCatalogViewModel` (`feature:plugins`) — opened from
  **Plugins → Open plugin catalog**. Community card with **Propose a plugin** and
  **GitHub** links lives on the Plugins tab. Official/Community filter chips, preview
  images, Install / Update, APK permission and install intents, and re-scan on resume
  after the system installer closes.
- `SettingsScreen` / `CatalogSourcesViewModel` (`feature:settings`) — **Catalog sources**
  section with independent add/edit/remove lists for plugin and label repository URLs,
  validation feedback and reset to the default GitHub sources.
- `CatalogCommon.kt` (`feature:plugins`) — shared preview scaling, refresh button and
  community banner/open-link helpers.
- `EditorInsertBridge` (`core:data`) — queues whole-label or single-block insert requests
  from the Labels tab; `PrintViewModel` consumes them, assigns fresh ids, clamps blocks to
  the active label and appends them without replacing the current design.
- `PluginsScreen` / `PluginsViewModel` (`feature:plugins`) — installed ZIP protocol packs
  and APK plugins with app icon, toggle, delete/uninstall (`ACTION_DELETE`), and ZIP
  import. Stale enabled flags are dropped on the next APK plugin scan.
- `LabelTemplates` and `PrintViewModel` (`feature:print`) — the library sheet shows the
  installed templates and built-in layouts; deleting a catalog template also clears its
  installed marker so it can be installed again from Labels.
