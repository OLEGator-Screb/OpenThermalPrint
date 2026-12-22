package app.openthermalprint.core.data

import android.content.Context
import app.openthermalprint.core.model.PluginState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Stores legacy enabled plugin ids and per-plugin setting values. */
class PluginRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(PluginState.serializer())
    private val settingsSerializer = MapSerializer(String.serializer(), String.serializer())

    private val _enabled = MutableStateFlow(load())
    /** Enabled plugin ids. */
    val enabled: StateFlow<Set<String>> = _enabled.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    /** Values of settings contributed by plugins (setting id to value). */
    val settings: StateFlow<Map<String, String>> = _settings.asStateFlow()

    fun isEnabled(id: String): Boolean = id in _enabled.value

    fun setEnabled(id: String, enabled: Boolean) {
        val next = if (enabled) _enabled.value + id else _enabled.value - id
        persist(next)
    }

    /** Current value of a plugin setting, or its default when the user has not changed it. */
    fun setting(id: String): String = _settings.value[id] ?: PluginSettingsCatalog.defaultFor(id)

    fun setSetting(id: String, value: String) {
        val next = _settings.value + (id to value)
        val raw = runCatching { json.encodeToString(settingsSerializer, next) }.getOrNull() ?: return
        prefs.edit().putString(KEY_SETTINGS, raw).apply()
        _settings.value = next
    }

    private fun loadSettings(): Map<String, String> {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return emptyMap()
        return runCatching { json.decodeFromString(settingsSerializer, raw) }
            .getOrDefault(emptyMap())
    }

    private fun persist(enabled: Set<String>) {
        val normalized = PluginStateCodec.encode(enabled, DEFAULTS)
        val raw = runCatching { json.encodeToString(serializer, normalized) }.getOrNull()
        if (raw != null) prefs.edit().putString(KEY_ENABLED, raw).apply()
        _enabled.value = enabled
    }

    private fun load(): Set<String> {
        val raw = prefs.getString(KEY_ENABLED, null) ?: return DEFAULT_ENABLED
        val states = runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
            ?: return DEFAULT_ENABLED
        return PluginStateCodec.decode(states, DEFAULTS)
    }

    private companion object {
        const val PREFS_NAME = "openthermalprint_plugins"
        const val KEY_ENABLED = "enabled_json"
        const val KEY_SETTINGS = "settings_json"
        val DEFAULTS: Map<String, Boolean> = emptyMap()
        val DEFAULT_ENABLED: Set<String> = DEFAULTS.filterValues { it }.keys
    }
}

/**
 * Serializes enabled plugin ids without dropping ids that are not in the defaults table.
 * Ids present in [defaults] keep their explicit on/off state; unknown enabled ids are stored
 * as enabled. Kept pure so persistence round-trips can be unit tested.
 */
internal object PluginStateCodec {
    fun encode(enabled: Set<String>, defaults: Map<String, Boolean>): List<PluginState> {
        val states = ArrayList<PluginState>(defaults.size + enabled.size)
        defaults.keys.sorted().forEach { id ->
            states += PluginState(id, id in enabled)
        }
        enabled.asSequence()
            .filterNot { it in defaults }
            .sorted()
            .forEach { id -> states += PluginState(id, true) }
        return states
    }

    fun decode(states: List<PluginState>, defaults: Map<String, Boolean>): Set<String> {
        val stored = states.associate { it.id to it.enabled }
        val enabled = linkedSetOf<String>()
        defaults.forEach { (id, default) ->
            if (stored[id] ?: default) enabled += id
        }
        stored.forEach { (id, on) ->
            if (on && id !in defaults) enabled += id
        }
        return enabled
    }
}
