package app.openthermalprint.core.data

import app.openthermalprint.core.model.PluginState
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginStateCodecTest {

    private val defaults = mapOf("first" to true, "second" to false)

    @Test
    fun `encode preserves defaults and unknown enabled ids`() {
        val states = PluginStateCodec.encode(
            enabled = setOf("second", "alpha", "custom"),
            defaults = defaults,
        )

        assertEquals(
            listOf(
                PluginState("first", false),
                PluginState("second", true),
                PluginState("alpha", true),
                PluginState("custom", true),
            ),
            states,
        )
        assertEquals(
            setOf("second", "alpha", "custom"),
            PluginStateCodec.decode(states, defaults),
        )
    }

    @Test
    fun `all defaults disabled round-trip to an empty enabled set`() {
        val states = PluginStateCodec.encode(enabled = emptySet(), defaults = defaults)

        assertEquals(
            listOf(PluginState("first", false), PluginState("second", false)),
            states,
        )
        assertTrue(PluginStateCodec.decode(states, defaults).isEmpty())
    }

    @Test
    fun `decode applies defaults for ids missing from stored state`() {
        val decoded = PluginStateCodec.decode(
            states = listOf(
                PluginState("second", true),
                PluginState("retired_unknown", false),
                PluginState("custom", true),
            ),
            defaults = defaults,
        )

        assertEquals(setOf("first", "second", "custom"), decoded)
    }

    @Test
    fun `state list survives JSON serialization`() {
        val json = Json
        val serializer = ListSerializer(PluginState.serializer())
        val encoded = json.encodeToString(
            serializer,
            PluginStateCodec.encode(setOf("first", "custom"), defaults),
        )
        val decoded = PluginStateCodec.decode(json.decodeFromString(serializer, encoded), defaults)

        assertEquals(setOf("first", "custom"), decoded)
    }

    @Test
    fun `unknown disabled ids are not enabled`() {
        val decoded = PluginStateCodec.decode(
            listOf(
                PluginState("custom", false),
                PluginState("first", true),
            ),
            defaults,
        )

        assertEquals(setOf("first"), decoded)
        assertFalse("custom" in decoded)
    }
}
