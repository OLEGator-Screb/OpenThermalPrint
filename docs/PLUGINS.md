# Плагины OpenThermalPrint

Документ описывает, как устроены плагины, что уже работает и что запланировано.
Общая архитектура приложения — в [`ARCHITECTURE.md`](ARCHITECTURE.md), раздел 6.

---

## 1. Что работает сейчас

Плагины включаются и выключаются на вкладке **Plugins**. Состояние хранится в
`SharedPreferences` (`openthermalprint_plugins`) через `PluginRepository`.
Новые плагины по умолчанию выключены, кроме встроенных плагинов шаблонов и
протокола Niimbot.

| Плагин | Id | По умолчанию | Что делает |
|---|---|---|---|
| **Пакет шаблонов** | `template_pack` | включён | Добавляет шаблоны наклеек на вкладку «Печать»: 6 встроенных макетов, сохранение текущей наклейки как шаблона, импорт и экспорт шаблонов. Добавляет настройку «Показывать встроенные шаблоны». |

Все протоколы принтеров (ESC/POS, Phomemo, Niimbot, Cat/Meow, TSPL, CPCL) встроены в
ядро приложения. Плагины добавляют к ним новые профили: через обычный ZIP-пакет или APK-плагин.

Выключение пакета шаблонов убирает кнопку **Templates** из редактора печати. Сами
пользовательские шаблоны при этом не удаляются — они снова появятся после включения.

### 1.0. Настройки плагинов

Плагины добавляют свои настройки в лист **Plugin settings** на вкладке «Печать».
Описания настроек лежат в `core/data/.../PluginSettings.kt` (`PluginSettingsCatalog`),
значения хранятся в `PluginRepository.settings` (`SharedPreferences`,
`settings_json`). Поддерживаются типы `BOOLEAN`, `CHOICE`, `TEXT` и `NUMBER`.
Новый встроенный плагин добавляет запись в каталог и читает значение через
`pluginSetting(...)` / `pluginSettings` в `PrintViewModel`.
Сейчас доступна настройка **Показывать встроенные шаблоны** (`templates_show_builtin`).

### 1.1. Пакет шаблонов

Встроенные шаблоны: ценник, этикетка товара, адрес, скидка, этикетка для стакана,
заметка с QR. Каждый шаблон — это набор редактируемых блоков (текст, QR), поэтому
после применения можно менять текст, шрифт, размер и положение.

Свои шаблоны:

1. Соберите наклейку в редакторе.
2. Нажмите **Templates → Save current as template** и введите название.
3. Чтобы поделиться шаблоном, нажмите **Export** — приложение сохранит файл
   `*.otptemplate.json`.
4. Чтобы установить чужой шаблон, нажмите **Import template** и выберите файл.
5. В разделе **My templates** шаблон можно применить, экспортировать или удалить.

Формат файла:

```json
{
  "schema": 1,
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
  }
}
```

Правила импорта и экспорта:

- Файл — обычный JSON, код из него не выполняется.
- Блоки-картинки не переносятся: фото хранятся только на устройстве. При экспорте и
  импорте они пропускаются.
- Абсолютные пути к файлам шрифтов очищаются; текст вернётся к встроенному шрифту.
- Неизвестные поля игнорируются, шаблон без поддерживаемых блоков отклоняется.
- Файлы хранятся в `SharedPreferences` (`openthermalprint_templates`), а не в папке
  установленного пакета.

### 1.2. Протоколы в основе

Все протоколы зашиты в `core:printing`: ESC/POS, Phomemo, Niimbot (B1/B21, B21S,
D11/D11S, D110), Cat/Meow (GB01…MX10), TSPL и CPCL. Плагин шаблонов сайтов и отдельный плагин
протокола Niimbot удалены — Niimbot теперь всегда доступен в списке драйверов.

Драйверы Niimbot портированы из открытого проекта `hass-niimbot` / `niimprint`
(на основе `niimbluelib` / NiimBlue):

- **Niimbot B1 / B21 / B2** (`niimbot_b1`, протокол V4, 384 точки);
- **Niimbot B21S** (`niimbot_b21s`, протокол B1/V4, 384 точки);
- **Niimbot D11 / D11S** (`niimbot_d11`, старый протокол D11, 96 точек);
- **Niimbot D110** (`niimbot_d110`, протокол D110, 96 точек).

Кадры: `55 55 cmd len data… bcc AA AA`. BLE-сервис
`e7810a71-73ae-499d-8c15-faa9aef0c3f2`, характеристика
`bef8d6c9-9c21-4c9e-b632-bd58c1009f9f` (запись и уведомления). Драйвер сам
подключается к принтеру, включает уведомления, отправляет команды и ждёт ответы:
плотность, тип этикетки, старт печати, размер страницы, строки растра
(`0x84` пустые строки, `0x85` bitmap, `0x83` indexed при ≤6 чёрных точках),
конец страницы, ожидание статуса (`0xA3`) / уведомлений о странице (`0xE0`) и
конец задания (`0xF3`).

Модели V5 (D11_H, D110_M, B2 Pro) требуют heartbeat и в этой версии не
поддержаны. Проверка выполнена только сборкой и UI: на реальных принтерах
протокол не тестировался.

### 1.4. Принтеры Cat / Meow

Поддержка принтеров Cat / Meow (GB01, GB02, GB03, GT01, MX05, MX06, MX10)
встроена в драйвер `cat_meow` (384 точки) и портирована из
`at-point-of-sale/MeowPrinterEncoder` (на основе NaitLee Cat-Printer и
`rbaron/catprinter`). Кадр: `51 78 cmd 00 lenL lenH payload… crc8 FF`, CRC8 по
полиному `0x07`. Строки передаются с RLE-сжатием (`0xBF`) или сырым растр-ом
(`0xA2`, биты байта реверснуты), с командами `A3/A4/BD/AF/BE/A9/A6/A1`.
BLE-сервис `0000ae30-…`, запись `0000ae01-…`. Поддержка MXW01 не входит:
у него другой протокол. Проверка также только сборкой и UI.

---

## 2. Как устроены плагины в коде

- `PluginRepository` (`core:data`) хранит, какие плагины включены, и значения
  настроек плагинов. Идентификаторы — в `PluginIds`, каталог настроек — в
  `PluginSettings.kt` (`PluginSettingsCatalog`).
- `PluginSettingsSheet` (`feature:print`) показывает настройки включённых плагинов
  в листе **Plugin settings**.
- `PluginsViewModel` (`feature:plugins`) и `PluginsScreen` показывают карточки
  плагинов с переключателями.
- `PrintViewModel` и `PrintScreen` (`feature:print`) читают `enabledPlugins` и
  включают функции только при включённом плагине.
- `TemplateRepository` (`core:data`) хранит пользовательские шаблоны и отвечает за
  импорт/экспорт `*.otptemplate.json`.

Чтобы добавить новый встроенный плагин:

1. Добавьте id в `PluginIds` и значение по умолчанию в `PluginRepository.DEFAULTS`.
2. Добавьте карточку в `PluginsScreen` (иконка, тексты, переключатель).
3. Подключите `enabledPlugins` в экран, который использует функцию плагина.

---

## 3. Пакеты протоколов принтеров (ZIP)

Реализовано в `InkPluginRepository` (`core:data`) и `InkTemplateEngine` (`core:printing`).
Пакет — это обычный `.zip`-архив с JSON-файлами, отдельное расширение не используется.
Старые файлы `.inkplugin` тоже подходят: это тот же ZIP, приложение проверяет содержимое,
а не имя файла.

Структура архива:

```
manifest.json          # schema, id, name, version, author, description
templates/<id>.json    # один или несколько профилей принтера
```

Пример `manifest.json`:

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

Пример профиля `templates/escpos58.json`:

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

Поля профиля:

- `schema` — `1`; `id` и `name` обязательны;
- `paperWidthDots` — ширина головки, `64..576` точек;
- `rasterStyle` — `escpos_gsv0`, `phomemo_raster`, `row_stream` или `graphics_column`;
- `init`, `raster`, `feed`, `cut` — команды: `hex 1B 40`, `ascii text`, `feed 3`,
  `repeat N <команда>`, `op feed lines=3` (также `op init`);
- `drainMs` — пауза после отправки страницы (`0..60000` мс);
  `chunkSize` (`16..16384`) и `chunkDelayMs` (`0..5000`) принимаются и проверяются.

Обработка:

- импорт через SAF (`OpenDocument`) на вкладке **Plugins → Import .zip**;
- лимиты: архив 2 МБ, распакованный 8 МБ, 64 файла, 32 профиля, 200 команд на профиль;
- `id` профилей внутри пакета должны быть уникальны;
- хранение в `SharedPreferences` (`openthermalprint_inkplugins`), включение, выключение и удаление;
- включённые профили появляются в списке драйверов как **Protocol pack** и получают
  драйвер `template.<packId>:<profileId>:<widthDots>`;
- пакет содержит только данные: код не выполняется, доступа к сети и Bluetooth нет.

Готовый пример: [`samples/templates/sample-escpos.zip`](../samples/templates/sample-escpos.zip).
Чтобы сделать свой пакет, достаточно собрать обычный ZIP с `manifest.json` и `templates/*.json`.

---

## 4. APK-плагины (код в отдельном процессе)

Реализовано: `sdk/plugin-api` (AIDL), `ApkPluginHost` в `core:printing`, образец в
`samples/sample-plugin`. Плагин — отдельное приложение, публикующее `Service` с action
`app.openthermalprint.action.PRINTER_PLUGIN`. Пример сборки: `:samples:sample-plugin:assembleDebug`.

Контракт (SDK `sdk/plugin-api`, semver):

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

- Данные (растр, поток команд) передаются через `ParcelFileDescriptor` и временные файлы,
  а не через Binder-транзакцию (нет лимита ~1 МБ).
- Хост ищет плагины через `PackageManager.queryIntentServices`, проверяет `sdkVersion`,
  привязывается с таймаутом 5 с и ограничивает кодирование 15 с.
- Плагин только кодирует байты. Bluetooth и сеть остаются у основного приложения.
- Пользователь видит автора, версию, пакет и разрешения APK-плагина; новый плагин
  выключен, пока пользователь его не включит.
- При отключении или удалении плагина принтеры с его профилем помечаются
  «драйвер недоступен», история печати сохраняется.

---

## 5. Безопасность

- ZIP-пакеты протоколов и шаблоны — только данные, без исполняемого кода.
- Импортированные файлы проверяются до сохранения; неподдерживаемое содержимое
  отклоняется с сообщением.
- Сеть используется для загрузки шрифтов Google Fonts и для сайтов шаблонов,
  которые открываются во встроенном просмотрщике внутри приложения.
- Плагины можно выключить в любой момент, это не удаляет сохранённые наклейки.
