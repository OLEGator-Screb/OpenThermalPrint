package app.openthermalprint.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSettingsCatalogTest {

    @Test
    fun `registered settings are looked up and filtered by enabled plugins`() {
        val speed = PluginSettingDefinition(
            id = "catalog_test_speed",
            pluginId = "catalog.test.plugin",
            kind = PluginSettingKind.NUMBER,
            defaultValue = "3",
        )
        val mode = PluginSettingDefinition(
            id = "catalog_test_mode",
            pluginId = "catalog.test.plugin",
            kind = PluginSettingKind.CHOICE,
            defaultValue = "normal",
            options = listOf("normal", "draft"),
        )
        val other = PluginSettingDefinition(
            id = "catalog_other_flag",
            pluginId = "catalog.other.plugin",
            kind = PluginSettingKind.BOOLEAN,
            defaultValue = "false",
        )
        try {
            PluginSettingsCatalog.register(speed)
            PluginSettingsCatalog.register(speed.copy(defaultValue = "99"))
            PluginSettingsCatalog.register(mode)
            PluginSettingsCatalog.register(other)

            assertSame(speed, PluginSettingsCatalog.ALL.first { it.id == speed.id })
            assertEquals("3", PluginSettingsCatalog.defaultFor(speed.id))
            assertEquals("normal", PluginSettingsCatalog.defaultFor(mode.id))
            assertEquals("", PluginSettingsCatalog.defaultFor("missing_setting"))
            assertEquals(
                listOf(speed, mode),
                PluginSettingsCatalog.forEnabledPlugins(setOf("catalog.test.plugin")),
            )
            assertTrue(
                PluginSettingsCatalog.forEnabledPlugins(emptySet()).isEmpty(),
            )
        } finally {
            PluginSettingsCatalog.unregister("catalog.test.plugin")
            PluginSettingsCatalog.unregister("catalog.other.plugin")
        }
    }

    @Test
    fun `unregister removes all settings of only that plugin`() {
        val first = PluginSettingDefinition(
            id = "unregister_first",
            pluginId = "unregister.plugin",
            kind = PluginSettingKind.TEXT,
            defaultValue = "a",
        )
        val second = PluginSettingDefinition(
            id = "unregister_second",
            pluginId = "unregister.plugin",
            kind = PluginSettingKind.TEXT,
            defaultValue = "b",
        )
        val keep = PluginSettingDefinition(
            id = "unregister_keep",
            pluginId = "keep.plugin",
            kind = PluginSettingKind.TEXT,
            defaultValue = "c",
        )
        try {
            PluginSettingsCatalog.register(first)
            PluginSettingsCatalog.register(second)
            PluginSettingsCatalog.register(keep)

            PluginSettingsCatalog.unregister("unregister.plugin")

            assertEquals("", PluginSettingsCatalog.defaultFor(first.id))
            assertEquals("", PluginSettingsCatalog.defaultFor(second.id))
            assertEquals("c", PluginSettingsCatalog.defaultFor(keep.id))
            assertTrue(PluginSettingsCatalog.ALL.none { it.pluginId == "unregister.plugin" })
            assertTrue(PluginSettingsCatalog.ALL.any { it.id == keep.id })
        } finally {
            PluginSettingsCatalog.unregister("unregister.plugin")
            PluginSettingsCatalog.unregister("keep.plugin")
        }
    }
}
