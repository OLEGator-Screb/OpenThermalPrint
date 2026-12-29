package app.openthermalprint.core.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackPayloadTest {

    @Test
    fun payloadContainsOnlyVersionSettingsAndPrinterModel() {
        val payload = buildFeedbackPayload(
            worked = true,
            appVersion = "1.2.0",
            appBuild = 13,
            printerModel = "Phomemo M220",
            settings = RawSettings(
                theme = "DARK",
                dynamicColor = false,
                haptics = "SUBTLE",
                animation = "FAST",
                language = "custom:private-file-name.json",
                accent = "BLUE",
                batteryDisplay = "BAR",
                autoUpdateCheck = false,
            ),
        )
        val json = Json { encodeDefaults = true }.encodeToString(payload)
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals(
            setOf(
                "answer",
                "app_version",
                "app_build",
                "printer_model",
                "settings",
            ),
            root.keys,
        )
        assertEquals("yes", root["answer"]?.jsonPrimitive?.content)
        assertEquals("1.2.0", root["app_version"]?.jsonPrimitive?.content)
        assertEquals("13", root["app_build"]?.jsonPrimitive?.content)
        assertEquals("Phomemo M220", root["printer_model"]?.jsonPrimitive?.content)

        val settings = root["settings"]!!.jsonObject
        assertEquals(
            setOf(
                "theme",
                "dynamic_color",
                "haptics",
                "animation",
                "language",
                "accent",
                "battery_display",
                "auto_update_check",
            ),
            settings.keys,
        )
        assertEquals("custom", settings["language"]?.jsonPrimitive?.content)
        assertFalse(json.contains("private-file-name"))
        assertFalse(json.contains("address"))
        assertFalse(json.contains("label"))
    }

    @Test
    fun negativeAnswerAndSystemLanguageAreEncoded() {
        val payload = buildFeedbackPayload(
            worked = false,
            appVersion = "1.2.0",
            appBuild = 13,
            printerModel = "Niimbot B21S",
            settings = RawSettings(language = LANGUAGE_SYSTEM),
        )
        assertEquals("no", payload.answer)
        assertEquals("system", payload.settings.language)
        assertTrue(payload.settings.autoUpdateCheck)
    }
}
