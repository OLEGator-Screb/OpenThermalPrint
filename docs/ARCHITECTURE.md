# OpenThermalPrint — архитектура приложения

> Android-приложение для управления термопринтерами: Material 3, тактильная отдача (вибро),
> модульная архитектура и гибридные плагины (APK + декларативные шаблоны).

---

## 1. Название и идентификаторы

**Название: OpenThermalPrint** — «печать без чернил»: буквально описывает термопечать и звучит как
обещание простоты; под него подходит слоган «Any thermal printer. No ink.» Сообщество добавляет
драйверы, шаблоны и плагины — приложение остаётся тонким «хостом».

| Поле | Значение |
|---|---|
| Название | OpenThermalPrint |
| Каталог проекта | `OpenThermalPrint/` |
| `applicationId` / namespace `:app` | `app.openthermalprint` |
| Пакеты модулей | `app.openthermalprint.<module>` |
| Пакет SDK плагинов | `app.openthermalprint.plugin` |
| Action сервиса плагина | `app.openthermalprint.action.PRINTER_PLUGIN` |
| Maven-координаты SDK | `app.openthermalprint:plugin-api:<version>` |
| Формат пакета шаблонов | обычный `.zip`-архив (JSON внутри) |
| Язык интерфейса | английский (строки в ресурсах, позже — ru) |
| `applicationId` | фиксируется до первой публикации в RuStore / Google Play |

Целевые устройства пользователя (проверка на реальном железе):
- **Phomemo M220** — портативный этикеточный принтер, ESC/POS-совместимые команды + растр;
  подключается по Bluetooth (SPP/BLE). Основной полигон для встроенного `PhomemoEncoder`/`EscPosEncoder`.
- **Niimbot** (ретро-корпус в стиле печатной машинки; точную модель нужно уточнить — B21 / B1 / B18 и т.п.) —
  проприетарный BLE-протокол: собственные пакеты кадров, сжатие растра (RLE), heartbeat и статус-пакеты.
  Закладываем его как отдельный драйвер: сначала — исследование дампов и **APK-плагин или встроенный
  `NiimbotEncoder`** (транспорт BLE + `row_stream`/`rle` стиль растра), после стабилизации протокола —
  шаблон для сообщества.

---

## 2. Цели и границы MVP

**Входит в MVP**
- Управление списком принтеров: добавление, выбор драйвера, транспорт, тестовая печать.
- Печать текста, изображений, QR/штрихкодов; предпросмотр в 1-бит; дизеринг, яркость/контраст, плотность.
- Встроенные протоколы: ESC/POS (растр GS v 0, текст, инициализация, feed) и Phomemo M220 (BLE/SPP);
  Niimbot — отдельный драйвер (BLE, проприетарные пакеты; сначала исследование и плагин/кодировщик).
- Транспорты: Bluetooth Classic SPP, BLE GATT, TCP raw (порт 9100).
- Плагины-шаблоны (ZIP: импорт, валидация, enable/disable, TemplateEngine).
- APK-плагины через публичный SDK (`sdk/plugin-api`) + образец плагина `samples/sample-plugin`.
- Material 3 (Material You + фирменная схема), вибро-отклик, история печати, настройки.

**Позже (заложено архитектурой, но не в MVP)**
- Печать из других приложений (share-target / Intent API) — реализовано: текст и изображения через `ACTION_SEND`.
- Онлайн-каталог плагинов пока не делаем. USB-транспорт в план не входит.
- Локализация en/ru (строки сразу выносим в ресурсы).

**Не-цели**: облачный аккаунт, серверная часть, печать через облако.

---

## 3. Принципы

1. **Multi-module Gradle, фичи не зависят от фич.** Навигация и склейка — в `:app`.
2. **Ядро не знает про UI и Android-фреймворк там, где это возможно** (`core:model`, `core:raster` — чистый Kotlin/JVM).
3. **Всё расширяемое — через контракт**: транспорт, протокол, драйвер, шаблон, плагин — интерфейсы в ядре.
4. **Безопасность по умолчанию**: шаблоны декларативны (без исполняемого кода), APK-плагины не получают
   прямой доступ к Bluetooth/сети принтера — только отдают байты, а отправляет их хост.
5. **Haptics — первоклассный гражданин**: единый сервис, а не разрозненные `performHapticFeedback`.
6. **Оффлайн-first**, минимум разрешений: `INTERNET` нужен только для загрузки шрифтов Google Fonts, печать и редактор работают оффлайн.

---

## 4. Модульная структура

```
OpenThermalPrint/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/libs.versions.toml
├── build-logic/                 # convention-плагины (android-app, android-library, compose, feature)
├── sdk/
│   └── plugin-api/              # ПУБЛИЧНЫЙ SDK: AIDL/Parcelable-контракт, ноль UI-зависимостей
├── core/
│   ├── model/                   # доменные модели (pure Kotlin)
│   ├── common/                  # Result/AppError, Dispatchers, логгер, общие утилиты
│   ├── designsystem/            # тема Material 3, токены, общие компоненты, иконки
│   ├── haptics/                 # абстракция вибро + Android-реализация
│   ├── raster/                  # 1-bit растеризация, дизеринг, масштабирование (перенос Raster.kt)
│   ├── transport/               # SPI транспорта + BT SPP, BLE, TCP
│   ├── protocol/                # SPI кодировщика + ESC/POS, Phomemo, TemplateEngine, реестр
│   ├── plugins/                 # PluginHost (APK), TemplateRepository, импорт ZIP
│   ├── data/                    # Room, DataStore, репозитории
│   └── printing/                # движок печати: очередь, конвейер, состояние задания
├── feature/
│   ├── printers/                # список/добавление/карточка принтера
│   ├── print/                   # конструктор задания, предпросмотр, отправка
│   ├── plugins/                 # установленные плагины и шаблоны, импорт, детали
│   ├── history/                 # история печати
│   └── settings/                # настройки (тема, вибро, язык, о приложении)
├── app/                         # Application, MainActivity, NavHost, DI-связывание, PrintService
├── samples/
│   ├── sample-plugin/           # отдельное приложение-плагин (не входит в основной билд)
│   └── templates/               # примеры JSON-шаблонов
└── docs/
```

### Правила зависимостей

```
            ┌──────────────────────────── app ───────────────────────────┐
            │      │            │            │            │               │
        feature:printers  feature:print  feature:plugins  feature:history  feature:settings
            │      │            │            │            │               │
            └──────┴─────► core:designsystem, core:model, core:common, core:haptics
                                     │
   core:printing ──► core:protocol, core:transport, core:plugins, core:raster, core:data, core:model
   core:plugins  ──► sdk:plugin-api, core:model, core:protocol
   core:protocol ──► core:raster, core:model
   core:transport ─► core:model
   core:data     ──► core:model
```

- `feature:*` **не зависят** от других `feature:*` и от `core:data`/`core:printing` напрямую —
  только от своих `*Repository`/`*UseCase`-интерфейсов (DI подставляет реализации из `core:data` / `core:printing`).
- `core:model`, `core:raster`, `sdk:plugin-api` — максимально «тонкие» по зависимостям (JVM/Android-library
  без Compose), чтобы их можно было тестировать как обычные JUnit-модули и публиковать.
- `samples/sample-plugin` подключается к основному билду только как отдельный included build или
  отдельный проект — чтобы не тянуть его в APK.

### Convention-плагины (`build-logic`)

`openthermalprint.android.library`, `openthermalprint.android.library.compose`, `openthermalprint.android.feature`,
`openthermalprint.jvm.library`, `openthermalprint.android.application` — единые `compileSdk`, `minSdk`, Kotlin/Compose-опции.

---

## 5. Ключевые абстракции ядра

### 5.1 Доменные модели (`core:model`)

```kotlin
@JvmInline value class PrinterId(val value: String)

enum class TransportKind { SPP, BLE, TCP }

sealed interface TransportConfig {
    data class Spp(val mac: String) : TransportConfig
    data class Ble(val mac: String, val serviceUuid: String? = null, val writeUuid: String? = null, val notifyUuid: String? = null) : TransportConfig
    data class Tcp(val host: String, val port: Int = 9100) : TransportConfig
}

enum class DriverSource { BUILTIN, TEMPLATE, PLUGIN }

data class DriverProfile(              // драйвер/профиль принтера
    val id: String,
    val name: String,
    val vendor: String?,
    val source: DriverSource,
    val paperWidthDots: Int,          // 384 (58 мм) / 576 (80 мм)
    val capabilities: Capabilities,
)

data class SavedPrinter(
    val id: PrinterId,
    val name: String,
    val profileId: String,
    val transport: TransportConfig,
    val params: PrinterParams = PrinterParams(),
)

data class PrinterParams(
    val density: Int = 8,
    val speed: Int? = null,
    val dither: DitherMode = DitherMode.FLOYD_STEINBERG,
    val brightness: Int = 0,
    val contrast: Float = 1f,
    val feedLines: Int = 3,
)

sealed interface PrintContent {
    data class Text(val text: String, val fontSizeSp: Int = 24, val bold: Boolean = false, val align: Align = Align.START) : PrintContent
    data class Image(val uri: String, val crop: CropRect? = null) : PrintContent
    data class Qr(val data: String, val moduleSizeDots: Int = 4) : PrintContent
    data class Barcode(val data: String, val symbology: Symbology = Symbology.CODE128) : PrintContent
    data class Composite(val blocks: List<PrintContent>) : PrintContent
    data class Raw(val bytes: ByteArray) : PrintContent      // только для «продвинутых»/плагинов
}

data class PrintJobRequest(
    val printerId: PrinterId,
    val content: PrintContent,
    val copies: Int = 1,
)
```

### 5.2 Транспорт (`core:transport`)

```kotlin
interface Transport {
    suspend fun connect(config: TransportConfig, timeoutMs: Long = 8_000)
    suspend fun write(bytes: ByteArray)
    suspend fun writeChunked(bytes: ByteArray, chunkSize: Int, delayMs: Long)
    suspend fun read(timeoutMs: Long): ByteArray?     // статус-ответ, если поддерживается
    suspend fun close()
}

interface TransportFactory {
    val kind: TransportKind
    fun supports(config: TransportConfig): Boolean
    fun create(): Transport
}
```

- `SppTransport` — RFCOMM (`UUID 00001101-0000-1000-8000-00805F9B34FB`).
- `BleTransport` — GATT: discovery сервисов/характеристик, requestMtu (по умолчанию пишем чанками по 20 байт),
  запись с response/without response, подписка на notify, ожидание завершения записи.
- `TcpTransport` — `Socket(host, 9100)`, таймауты, keepalive не нужен.
- Разрешения (запрашиваются в `:app` через `PermissionCoordinator`): Android 12+ — `BLUETOOTH_SCAN`
  (`neverForLocation`), `BLUETOOTH_CONNECT`; Android ≤ 11 — `BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION`.
- Все операции — `suspend`, внутри `Dispatchers.IO`, ошибки маппятся в `AppError.Transport.*`.

### 5.3 Растеризация (`core:raster`)

Переносим `Raster.kt` из `phomemo-print`: `GrayImage` (crop, scaleBilinear, adjust, toRaster),
`RasterImage` (sliceVertical, centeredOn, stride, `isBlack`), `DitherMode` (THRESHOLD, FLOYD_STEINBERG,
ATKINSON, BAYER). Добавляем:
- `DocumentRenderer` (Android-модуль или `core:printing`): текст на `android.graphics.Canvas` (Typeface,
  переносы строк, выравнивание), QR/штрихкоды через ZXing → `Bitmap` → `GrayImage`.
- `RasterPipeline`: fit-to-width (384/576), поворот, поля, `adjust`, `toRaster` → `RasterImage` (ширина кратна 8).
- Предпросмотр 1-бит в UI: тот же `RasterImage` → `Bitmap` (чёрные/белые пиксели) — WYSIWYG.

### 5.4 Протоколы (`core:protocol`)

```kotlin
interface ProtocolEncoder {
    val profileId: String
    suspend fun encode(job: PreparedJob, sink: CommandSink)     // пишет команды в поток
    suspend fun statusQuery(): ByteArray? = null
    suspend fun parseStatus(raw: ByteArray): PrinterStatus? = null
}
```

`PreparedJob` содержит готовые `pages: List<RasterImage>`, `params: PrinterParams`, `copies`.

- `EscPosEncoder` — `ESC @`, `GS v 0` (растр по строкам/полосам), `ESC d n` (feed), `GS V` (обрезка, если есть),
  `ESC a`, плотность/скорость `DC2 # n` / `GS ( E` (где применимо), кодировка текста (CP866/CP1251).
- `PhomemoEncoder` — BLE/SPP-последовательность инициализации, постраничная/построчная передача растра,
  feed; точные байты протокола уточняются по дампам с реальных M02/M110/M220 и выносятся в константы.
- `TemplateEncoder` — интерпретатор декларативного шаблона (см. 6.1); результат — тот же `CommandSink`.
- `ProtocolRegistry` — выбирает энкодер по `profileId` (`builtin.escpos`, `builtin.phomemo`, `template.<id>`, `plugin.<pkg>.<driver>`).

### 5.5 Конвейер печати (`core:printing`)

```
PrintJobRequest
   │
   ▼
DocumentRenderer ──► GrayImage (на страницу/блок)
   │
   ▼
RasterPipeline (fit width → brightness/contrast → dither → 1-bit) ──► List<RasterImage>
   │
   ▼
ProtocolRegistry.encoder(profileId)  ──►  CommandSink (байты)
   │            ▲
   │            └── TemplateEncoder / PluginEncoder (через PluginHost)
   ▼
Transport (SPP / BLE / TCP): writeChunked(...)
   │
   ▼
PrintJob state: QUEUED → RENDERING → SENDING(progress 0..1) → DONE | FAILED | CANCELLED
```

- `PrintQueue` — на каждый принтер свой `Channel`/`Mutex`, задания выполняются строго последовательно;
  UI получает `Flow<PrintJob>`.
- Прогресс: количество отправленных байт / всего (для шаблонов/плагинов — по мере чтения потока команд).
- Отмена: `Job.cancel()` → закрытие `Transport`, состояние `CANCELLED`, вибро-сигнал.
- Повторы: только на этапе подключения (1–2 попытки с backoff), не на этапе отправки данных.

---

## 6. Плагины: гибридная модель

### 6.1 Плагины-шаблоны (ZIP, данные без кода)

Пакет протокола — обычный `.zip`-архив с JSON-файлами; отдельного расширения нет.
Старые `.inkplugin` тоже работают, потому что это тот же ZIP.

```
manifest.json          # schema, id, name, version, author, description
templates/<id>.json    # профили принтера: команды init, raster, feed, cut и параметры
```

Импорт через SAF (`OpenDocument`), проверка лимитов (2 МБ архив, 8 МБ распакованный,
64 файла, 32 профиля, 200 команд на профиль), хранение в `SharedPreferences`
(`openthermalprint_inkplugins`), включение/выключение/удаление. Профиль описывает только
байты и параметры: код не выполняется, сеть недоступна. Подробный формат и пример —
в [`PLUGINS.md`](PLUGINS.md), раздел 3.

Стили растра: `escpos_gsv0`, `phomemo_raster`, `row_stream`, `graphics_column`.
Команды: `hex`, `ascii`, `feed`, `repeat`, `op`. Включённые пакеты добавляют драйверы
`template.<packId>:<profileId>:<widthDots>` в список выбора принтера.
Встроенные драйверы ESC/POS, Phomemo и Niimbot остаются Kotlin-кодом.

### 6.2 APK-плагины (код в отдельном процессе)

Плагин — отдельное приложение, публикующее `Service` с action `app.openthermalprint.action.PRINTER_PLUGIN`.

**Публичный SDK** (`sdk/plugin-api`, отдельный артефакт, semver):

```kotlin
package app.openthermalprint.plugin

interface PrinterPlugin {
    val sdkVersion: Int              // версия контракта, которую реализует плагин
    val descriptor: PluginDescriptor // id, name, version, author, supported profiles/drivers
    fun createDriver(profileId: String): PrinterDriver?
}

interface PrinterDriver {
    val capabilities: Capabilities
    fun encode(job: PrintJobPayload, out: CommandSink)     // байты команд; job = файл с JSON + страницы растра
    fun statusQuery(): ByteArray? = null
    fun parseStatus(raw: ByteArray): PrinterStatus? = null
}
```

Под капотом — AIDL-интерфейс и `Parcelable`-DTO; **бинарные данные (страницы растра, поток команд)
передаются через `ParcelFileDescriptor`/pipe, а не через Binder-транзакцию** (лимит ~1 МБ на транзакцию,
большие картинки его превышают). Плагин получает:

- `PrintJobPayload`: `job.json` (параметры, копии, ширина бумаги) + сырые 1-битные страницы (read-only fd);
- `CommandSink`: write-only fd (pipe) или временный файл, который хост читает чанками и сам отправляет в транспорт.

**Хост (`core:plugins`)**
- `PluginDiscovery` — `PackageManager.queryIntentServices` (в манифесте `:app` — `<queries>` с action),
  исключение собственного пакета, список установленных плагинов + версия/описание.
- `PluginConnection` — bind с таймаутом, handshake `sdkVersion` (поддерживаем диапазон, например 1.x),
  watchdog на вызовы (таймаут → `RemoteException`/`DeadObjectException` → задание `FAILED`, плагин помечается
  «сломан», остальные принтеры работают).
- `PluginEncoder` реализует `ProtocolEncoder`: дергает `PrinterDriver.encode`, читает поток команд и отдаёт в `CommandSink`.
- Для интерактивных протоколов (запрос статуса/ручная подача): хост делает round-trip
  `driver.statusQuery() → transport.write/read → driver.parseStatus()`; плагин **не** получает прямого доступа к Bluetooth/сети.
- Пользователь включает плагин осознанно: на экране «Плагины» показываем автора, версию, пакет, запрашиваемые
  разрешения самого APK-плагина; по умолчанию новый плагин выключен.
- `samples/sample-plugin` — минимальный плагин-образец + README «как написать свой» (он же — приёмочный тест контракта).

### 6.3 Жизненный цикл плагина/драйвера

`обнаружен → совместим по SDK → включён пользователем → привязан (bind) → используется`.
Отключение/удаление APK → принтеры, ссылающиеся на его профиль, помечаются «драйвер недоступен»,
история печати сохраняется.

---

## 7. Хранение данных (`core:data`)

**Room** (KSP, схемы экспортируются):
- `printers` — сохранённые принтеры (id, name, profileId, transportType, transportJson, paramsJson, createdAt).
- `print_jobs` — история (id, printerId, printerNameSnapshot, contentType, previewPath?, status, errorCode,
  bytesTotal, bytesSent, createdAt, finishedAt).
- `templates` — импортированные/встроенные шаблоны (id, name, version, author, source, enabled, json, updatedAt).
- `plugin_state` — включённые APK-плагины (packageName, driverIds, enabled, lastSeenVersion).

**DataStore (Preferences)**: тема (system/light/dark, dynamic color), режим вибро (off/subtle/full),
язык, ширина бумаги по умолчанию, показывать ли расширенные настройки.

**Файлы**: `filesDir/previews/` (превью последних заданий, очистка по LRU), `filesDir/templates/`.

Репозитории (`PrinterRepository`, `JobHistoryRepository`, `TemplateRepository`, `SettingsRepository`,
`PluginRepository`) объявляются интерфейсами в `core:model`/`core:common` (или в самих `core:data`-модулях)
и внедряются через DI.

---

## 8. UI/UX: Material 3

### 8.1 Тема и визуальный язык
- **Material 3** c `dynamicColor = true` на Android 12+ (Material You), фирменная fallback-схема —
  seed-цвет «термический янтарь» (`#FF7A00`), нейтральные поверхности цвета термобумаги, тёмная тема.
- `OpenThermalPrintTheme`: colorScheme (light/dark), typography (Roboto Flex по умолчанию, monospace для
  hex-превью команд), shapes, `LocalHaptics`, `LocalSpacing`.
- Компоненты M3: `NavigationBar`, `TopAppBar` (Medium/Large на корневых экранах), `Card`/`ElevatedCard`,
  `FilledTonalButton`, `SegmentedButton` (режимы дизеринга, выбор транспорта), `FilterChip`, `ModalBottomSheet`
  (опции печати), `Snackbar` с action «Отменить», `LinearProgressIndicator` для отправки.
- Edge-to-edge (`enableEdgeToEdge`), `WindowInsets`, адаптивность под планшеты (лandшафт: список + деталь).

### 8.2 Экраны и навигация

| Маршрут | Экран | Содержимое |
|---|---|---|
| `printers` (старт) | Принтеры | Список сохранённых принтеров (статус-чип, последняя печать, быстрое «Печать»), FAB «Добавить», пустое состояние |
| `printers/add` | Добавление | Шаг 1: драйвер (встроенный/шаблон/плагин); шаг 2: транспорт (BT-сканирование / BLE / IP:port); шаг 3: имя, ширина бумаги, тестовая печать |
| `printers/{id}` | Карточка принтера | Параметры, тестовая печать, переименование, удаление, диагностика (статус, ответ на запрос) |
| `print/{printerId}` | Печать | Конструктор: Текст / Изображение / QR / Штрихкод (+ композит), живой 1-бит предпросмотр, панель опций (дизеринг, яркость, контраст, плотность, ширина, копии, feed), большая кнопка «Печать» |
| `plugins` | Плагины | Сегменты «Шаблоны» / «APK-плагины»; импорт ZIP, включение/выключение, детали, «Как написать плагин» |
| `history` | История | Список заданий со статусами, повтор, очистка |
| `settings` | Настройки | Тема, вибро, язык, о приложении, версия SDK |

Навигация — Navigation-Compose, типобезопасные маршруты; `:app` собирает `NavHost` из маршрутов фич;
переходы между фичами — через колбэки/общий `Navigator`-контракт в `core:common` (без зависимости фич друг от друга).

### 8.3 Вибро (`core:haptics`)

Единый сервис, а не разрозненные вызовы:

```kotlin
enum class HapticEvent { Tap, Pick, Toggle, Confirm, Success, Warning, Error, LongPress, PrintDone, PrintFailed }

interface Haptics {
    fun perform(event: HapticEvent)
}
```

- `AndroidHaptics` (реализация): API 29+ — `VibrationEffect.createPredefined(EFFECT_TICK / EFFECT_CLICK /
  EFFECT_HEAVY_CLICK / EFFECT_DOUBLE_CLICK)` или `View.performHapticFeedback(HapticFeedbackConstants.*)`
  (уважает системную настройку «Вибрация при касании»); API 26–28 — `VibrationEffect.createWaveform(...)`;
  проверка `vibrator.hasVibrator()`.
- Настройка пользователя в `SettingsRepository`: `Off / Subtle / Full` (амплитуда/длительность).
  Системные «не беспокоить»/беззвучный режим не ломаем: вибро не критично для работы.
- Карта событий: выбор в списке/чипе — `Pick`; переключение — `Toggle`; успешная отправка — `Success`
  (короткий двойной), ошибка — `Error` (более тяжёлый), долгое нажатие — `LongPress`, завершение печати — `PrintDone`.
- В Compose: `Modifier.hapticClick(event)` и `LocalHaptics.current` (в Compose-превью — no-op).

### 8.4 Доступность
- Контент-описания для иконок, минимальная зона нажатия 48 dp, поддержка масштаба шрифта, контрастные
  статусы (не только цветом, но и иконкой/текстом), `LiveRegion` для прогресса печати.

---

## 9. Фоновая печать

- `PrintService : LifecycleService` (foreground, тип `connectedDevice`; для TCP добавляем `dataSync` в manifest)
  запускается на время активного задания — печать продолжается при свёрнутом приложении.
- Уведомление с прогрессом (`setForegroundServiceBehavior`, `POST_NOTIFICATIONS` запрашиваем на 13+)
  и кнопкой «Отменить»; по завершении — короткое уведомление «Напечатано» (вибро, если включено).
- `PrintQueue` живёт в `core:printing` как синглтон-скоуп приложения; `PrintService` лишь держит процесс
  «живым» и показывает статус. Если задание короткое (< ~3 c) и приложение на переднем плане — сервис не стартуем.

---

## 10. Технологический стек

| Слой | Выбор |
|---|---|
| Язык | Kotlin 2.0.x, JVM target 17 |
| Сборка | AGP 8.7.x, Gradle 8.11 (wrapper уже есть в `phomemo-print`), version catalog `libs.versions.toml` |
| UI | Jetpack Compose (BOM), Material 3, Navigation-Compose, Activity-Compose |
| DI | Hilt (KSP) + `hilt-navigation-compose` |
| Асинхронность | Coroutines + Flow |
| Хранение | Room (KSP), DataStore Preferences |
| Сериализация | kotlinx.serialization (JSON-шаблоны, история транспорта) |
| QR/штрихкоды | ZXing core (`com.google.zxing:core`) |
| Изображения | Coil (превью в списке истории) или `ImageDecoder` + собственный рендер |
| SDK | `compileSdk 35`, `targetSdk 35`, `minSdk 26` |
| Тесты | JUnit4 + kotlinx-coroutines-test + Turbine, Robolectric для рендера, Compose UI Test, скриншоты (Roborazzi — опционально) |

---

## 11. Тестирование

- **Юнит-тесты**: `core:raster` (эталонные растры для каждого дизеринга), `core:protocol` (golden-байты
  ESC/POS/Phomemo/шаблонов на фиксированных входах), `TemplateEngine` (валидация схемы, негативные кейсы,
  лимиты), `PluginHost` (фейковый AIDL-сервис: handshake, таймаут, падение, большой поток команд).
- **Robolectric/инструментальные**: `DocumentRenderer` (текст/QR в растр), Room-миграции, `AndroidHaptics`
  (через `ShadowVibrator`).
- **UI-тесты**: сценарии «добавить принтер → тестовая печать → конструктор → отправить» на фейковом транспорте.
- **E2E на железе**: ручной чек-лист на Phomemo M220 (SPP/BLE) и Niimbot (BLE), сохранение дампов
  команд для регрессий.

---

## 12. Роадмап

| Этап | Содержание | Результат |
|---|---|---|
| **M0. Каркас** | Multi-module Gradle, `build-logic`, тема M3, `core:haptics`, навигационный shell, CI-сборка | Собирается и запускается пустое приложение с темой и вкладками |
| **M1. Печать** | `core:raster` (перенос из `phomemo-print`), `core:transport` (SPP, BLE, TCP), `core:protocol` (ESC/POS, Phomemo), `core:printing`, фичи `printers` + `print`, предпросмотр | Можно добавить принтер и напечатать текст/картинку/QR/штрихкод |
| **M2. Шаблоны** | Схема профиля, `TemplateEngine`, ZIP импорт/валидация, отключение/удаление | ✅ реализовано |
| **M3. APK-плагины** | `sdk:plugin-api` (AIDL), `ApkPluginHost` (discovery, bind, файлы вместо Binder-лимита, таймауты), `samples/sample-plugin` | ✅ реализовано |
| **M4. Полировка** | `PrintService`, очередь/история, share-target, TCP в UI, TSPL/CPCL, release-подпись | ✅ реализовано |

---

## 13. Принятые решения и что осталось уточнить

**Решено**
1. Название — **OpenThermalPrint**, `applicationId = app.openthermalprint` (переименован вместе с брендом).
2. Язык интерфейса — **английский** (все строки сразу в `res/values/strings.xml`, без хардкода).
3. Устройства для проверки — **Phomemo M220** и **Niimbot** (ретро-корпус).
4. DI — **Hilt** (стандарт Google для Android; KSP уже нужен для Room).
5. `minSdk 26` — приложение работает на Android 8.0 и новее (покрывает практически все актуальные
   телефоны; BLE API и `VibrationEffect` там уже есть). При необходимости снизим до 24.

**Осталось уточнить**
1. Точная модель Niimbot (B21 / B1 / B18 / D11 / …) — от неё зависит таблица команд и ширина бумаги;
   нужны ли дампы BLE-обмена или можно опираться на открытые reverse-engineering описания протокола.
2. Какой транспорт у Phomemo M220 на вашем экземпляре: только BLE или также Bluetooth Classic SPP
   (в разных ревизиях бывает по-разному; поддержим оба).
3. ~~`.inkplugin` — оставляем такое расширение пакетов шаблонов?~~ Решено: используем обычный `.zip`.

---

## 14. Что реализовано в M1/M1.5 (фактическая структура)

Проектные `core:transport`, `core:raster`, `core:protocol` объединены в **`core:printing`** —
так меньше модулей и нет циклических зависимостей; разделение осталось внутри пакета
(`Transport.kt`, `Raster.kt`, `EscPos.kt`, `LabelRenderer.kt`, `PrintEngine.kt`).

```
:core:data      OpenThermalPrintSettings (SharedPreferences), PrinterRepository (JSON в prefs),
                TranslationRepository (файлы в filesDir/translations)
:core:i18n      Strings + LocalStrings, tr(), UiText (текст из ViewModel)
:core:printing  RasterImage/GrayImage, ESC/POS, SPP/BLE transports, PrintEngine
:feature:printers  PrintersViewModel (поиск, добавление, тестовая печать)
:feature:print     PrintViewModel (композер + тестовая этикетка)
:feature:settings  SettingsScreen, LanguagesScreen/LanguagesViewModel
```

### 14.1 Настройки и анимация
- Все настройки сохраняются сразу (`SharedPreferences`), состояние отдаётся через `StateFlow`.
- Скорость анимации: `AnimationSpeed` (`OFF/SLOW/NORMAL/FAST`) → `Motion.duration(baseMs)`.
  `LocalMotion` провайдится в `MainActivity` и применяется к переходам `NavHost`; в настройках
  есть живой предпросмотр, который ускоряется/замедляется вместе с настройкой.
- Отдельная настройка языка; «System default» подхватывает установленный пакет, совпадающий
  с языком устройства (`ru/es/de` идут в комплекте).

### 14.2 Переводы без пересборки
- Строки ищутся через `tr(R.string.…, args)`. `Strings` резолвит имя ресурса
  (`getResourceEntryName`) и подменяет значение из активного JSON-пакета; отсутствующие ключи
  берутся из английских ресурсов.
- Пакет: `{ schema, name, languageTag, base, strings: { resource_name: "текст" } }`.
- Встроенные паки лежат в `assets/translations`, копируются в `filesDir/translations` один раз
  и дальше неотличимы от пользовательских: их можно выбрать, удалить, заменить.
- Импорт/экспорт — через SAF (`OpenDocument` / `CreateDocument`), без `INTERNET`.
- `tools/gen_translations.py` собирает `en.json` из всех `strings.xml` и накладывает
  переводы ru/es/de, чтобы ключи не расходились с ресурсами.

### 14.3 Принтеры для теста
- Добавление: скан BLE + список сопряжённых Classic-устройств + ручной ввод адреса/порта (SPP, BLE, TCP).
- Драйверы: ESC/POS 58/80 мм и семейство Phomemo M110/M220/M221 (собственный raster-протокол:
  заголовок speed/density/media, `GS v 0`, финальные команды `1F F0 05/03`). Драйвер угадывается
  по имени Bluetooth-устройства.
- Длинные задания Phomemo режутся на страницы (M220/M221 — до 1200 строк), отправка идёт
  порциями 512 байт с паузой 20 мс; после последнего байта сокет держится открытым, пока головка
  не допечатает страницу.
- Транспорты: SPP (secure → insecure → RFCOMM-канал 1) и BLE (поиск writable-характеристики,
  предпочтение vendor-сервису `…ff02`, MTU 247, чанки по `mtu-3`).
- Автоопределение модели: `PrinterModels.detect(name)` ищет M221 / M220 / M110-M120-M200 в имени
  Bluetooth-устройства и подставляет драйвер; в диалоге это видно как «Определено: …», а ручной
  выбор драйвера отключает автоподстановку.
- Размер этикетки (`LabelSize`, мм): `0` по ширине — вся головка, `0` по высоте — рулон без
  фиксированной длины. Максимальные ширина и высота задаются в настройках принтера вручную и не
  ограничены шириной печатающей головки; свой размер ограничен только этими лимитами (минимум
  10×5 мм). Этикетка шире головки рендерится и отправляется в своей ширине без горизонтального
  выравнивания. Для фиксированного размера битмап рендерится ровно такой высоты, поэтому
  вырубленные этикетки печатаются без сдвига.
- Размер этикетки выбирается на вкладке **Печать**, а положение (слева / по центру / справа),
  оффсеты по краям (X/Y в мм), имя принтера и тестовая печать — в настройках принтера. Всё это
  хранится в `PrinterConfig` (`labelSize`, `labelAlign`, `offsetXMm`, `offsetYMm`) и применяется
  в `PrintEngine.render` через `RasterImage.placedOn` / `withTopOffset`.
- Меню **Добавить**: автоопределение (скан + драйвер по имени), каталог моделей (группировка по
  производителям, иллюстрации, выбор модели), выбор производителя и модели с поиском по
  Bluetooth, ручное добавление и Demo-принтер. Список найденных устройств живёт в диалоге.
- Каталог и менеджер принтеров используют общий `PrinterThumbnail` (векторная «фотография»
  устройства) и единые `MaterialTheme.shapes`.
- Конфигурация принтеров экспортируется в JSON и импортируется обратно через SAF; при импорте
  дубликаты по Bluetooth-адресу пропускаются, конфликтующие id перегенерируются.
- Печать: текст или тестовая этикетка (заголовок, имя принтера, драйвер, время, QR),
  дизеринг Флойда–Стейнберга, ESC/POS `GS v 0`, прогресс по байтам, вибро по результату.
- Превью: `PrintEngine.render()`/`preview()` отдают тот же 1-битный растр, что уходит в драйвер
  (с центрированием на бумаге), а композер показывает его над полем ввода и обновляет при вводе,
  смене принтера и изменении размера этикетки.
- Печать требует только `BLUETOOTH_CONNECT`; скан — `BLUETOOTH_SCAN` (+ геолокация до Android 12).
- TCP-транспорт доступен в добавлении и настройках принтера (хост и порт, по умолчанию 9100).

### 14.4 Оформление и первый запуск
- Акцентный цвет (`AccentColor`) хранится в настройках; `ColorScheme.withAccent` выводит роли
  primary/secondary/tertiary из seed-цвета, сохраняя нейтральную основу. При выборе акцента
  динамический цвет отключается, чтобы выбор был виден.
- Общие радиусы заданы в `OpenThermalPrintShapes`; экраны больше не используют локальные `RoundedCornerShape`.
- Мастер первого запуска (`OnboardingScreen` в `:feature:settings`) ведёт по шагам: принтер,
  скорость анимаций, цвет, вибрация. Флаг `wizard_completed` хранится в `OpenThermalPrintSettings`, мастер
  можно перезапустить из настроек.

### 14.5 Производительность
- `OpenThermalPrintTheme` кэширует `ColorScheme` через `remember(dark, dynamicColor, context)`: раньше
  `dynamicLightColorScheme`/`dynamicDarkColorScheme` пересобирали палитру на каждой рекомпозиции
  темы (а это происходит при каждом переходе и изменении состояния) — главный источник «15 fps».
- `ProvideMotion` запоминает `Motion(speed)`, чтобы CompositionLocal не менялся на каждом кадре.
- Превью этикетки рендерится в фоне с дебаунсом 180 мс; в APK добавлен `profileinstaller`,
  который устанавливает baseline-профили Compose.
- Для тестов на телефоне собирайте `assembleProfile`: тот же applicationId и ключ, что у debug,
  но `isDebuggable = false` (без отладочных проверок Compose).
