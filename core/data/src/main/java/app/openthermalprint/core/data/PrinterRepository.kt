package app.openthermalprint.core.data

import android.content.Context
import android.net.Uri
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterModels
import app.openthermalprint.core.model.TransportType
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Persists saved printers as a JSON list in SharedPreferences (swap for Room later if needed). */
class PrinterRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(PrinterConfig.serializer())

    private val _printers = MutableStateFlow(load())
    val printers: StateFlow<List<PrinterConfig>> = _printers.asStateFlow()

    fun add(
        name: String,
        driverId: String = Drivers.ESC_POS_58,
        transport: TransportType,
        address: String,
        port: Int = 9100,
        serviceUuid: String? = null,
        writeUuid: String? = null,
        labelSize: LabelSize = LabelSize.ROLL,
        labelAlign: Align = Align.CENTER,
        offsetXMm: Int = 0,
        offsetYMm: Int = 0,
        labelMaxWidthMm: Int = 0,
        labelMaxHeightMm: Int = LabelSize.MAX_HEIGHT_MM,
    ): PrinterConfig {
        val printer = PrinterConfig(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            driverId = driverId,
            transport = transport,
            address = address.trim(),
            port = port,
            serviceUuid = serviceUuid,
            writeUuid = writeUuid,
            labelSize = labelSize,
            labelAlign = labelAlign,
            offsetXMm = offsetXMm,
            offsetYMm = offsetYMm,
            labelMaxWidthMm = labelMaxWidthMm,
            labelMaxHeightMm = labelMaxHeightMm,
            createdAt = System.currentTimeMillis(),
        )
        persist(_printers.value + printer)
        return printer
    }

    fun update(printer: PrinterConfig) {
        val list = _printers.value.map { if (it.id == printer.id) printer else it }
        persist(list)
    }

    fun remove(id: String) {
        persist(_printers.value.filterNot { it.id == id })
    }

    /** Writes every saved printer (including label settings) to a JSON file. Returns the count. */
    fun exportConfig(uri: Uri): Int {
        val list = _printers.value
        val raw = json.encodeToString(serializer, list)
        appContext.contentResolver.openOutputStream(uri)?.use { output ->
            output.write(raw.toByteArray())
        } ?: throw IOException("Cannot open the destination file")
        return list.size
    }

    /**
     * Merges printers from a JSON config file. Printers pointing at an already saved endpoint
     * (transport + address, plus port for TCP) are skipped, as are entries without an address;
     * colliding ids are regenerated. Returns how many were added.
     */
    fun importConfig(uri: Uri): Int {
        val raw = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
            it.readText()
        } ?: throw IOException("Cannot read the selected file")
        val incoming = decodePrinters(raw)
        val merged = _printers.value.toMutableList()
        val endpoints = merged.mapTo(HashSet()) { PrinterRules.endpointKey(it) }
        var added = 0
        incoming.forEach { rawPrinter ->
            val printer = PrinterRules.sanitizeImported(rawPrinter) ?: return@forEach
            if (!endpoints.add(PrinterRules.endpointKey(printer))) {
                return@forEach
            }
            val id = if (merged.any { it.id == printer.id }) {
                UUID.randomUUID().toString()
            } else {
                printer.id
            }
            merged += printer.copy(id = id)
            added++
        }
        if (added > 0) persist(merged)
        return added
    }

    private fun persist(printers: List<PrinterConfig>) {
        val raw = runCatching { json.encodeToString(serializer, printers) }.getOrNull() ?: return
        prefs.edit().putString(KEY_PRINTERS, raw).apply()
        _printers.value = printers
    }

    private fun load(): List<PrinterConfig> {
        val raw = prefs.getString(KEY_PRINTERS, null) ?: return emptyList()
        return decodePrinters(raw)
    }

    /** Decodes saved printers and drops legacy Demo entries that are no longer supported. */
    private fun decodePrinters(raw: String): List<PrinterConfig> = runCatching {
        val element = json.parseToJsonElement(raw)
        val array = element.jsonArray.filterIsInstance<JsonObject>().filter { item ->
            val transport = (item["transport"] as? JsonPrimitive)?.contentOrNull
            transport != "DEMO"
        }
        json.decodeFromString(serializer, JsonArray(array).toString()).map { printer ->
            val migrated = PrinterModels.migrateLegacyDriver(printer.driverId, printer.name)
            if (migrated != printer.driverId) printer.copy(driverId = migrated) else printer
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val PREFS_NAME = "openthermalprint_printers"
        const val KEY_PRINTERS = "printers_json"
    }
}
