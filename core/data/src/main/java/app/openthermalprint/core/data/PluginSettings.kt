package app.openthermalprint.core.data

/** Type of a setting contributed by a plugin to the print settings. */
enum class PluginSettingKind { BOOLEAN, CHOICE, TEXT, NUMBER }

/** One setting that a plugin adds to the print settings sheet. */
data class PluginSettingDefinition(
    val id: String,
    val pluginId: String,
    val kind: PluginSettingKind,
    val defaultValue: String,
    val options: List<String> = emptyList(),
)

object PluginSettingIds {
    const val TEMPLATES_SHOW_BUILTIN = "templates_show_builtin"
}

/** Built-in plugin settings. A plugin lists its own definitions here. */
object PluginSettingsCatalog {
    private val builtin: List<PluginSettingDefinition> = listOf(
        PluginSettingDefinition(
            id = PluginSettingIds.TEMPLATES_SHOW_BUILTIN,
            pluginId = PluginIds.TEMPLATE_PACK,
            kind = PluginSettingKind.BOOLEAN,
            defaultValue = "true",
        ),
    )

    /** Definitions registered by plugins at runtime. */
    private val registered = mutableListOf<PluginSettingDefinition>()

    /** All settings currently available, built-in plus registered. */
    val ALL: List<PluginSettingDefinition>
        get() = builtin + registered

    /** Lets a plugin contribute its own settings to the print settings sheet. */
    fun register(definition: PluginSettingDefinition) {
        if (registered.none { it.id == definition.id }) {
            registered.add(definition)
        }
    }

    /** Removes settings contributed by a plugin (for example when it is uninstalled). */
    fun unregister(pluginId: String) {
        registered.removeAll { it.pluginId == pluginId }
    }

    fun defaultFor(id: String): String =
        ALL.firstOrNull { it.id == id }?.defaultValue ?: ""

    fun forEnabledPlugins(enabled: Set<String>): List<PluginSettingDefinition> =
        ALL.filter { it.pluginId in enabled }
}