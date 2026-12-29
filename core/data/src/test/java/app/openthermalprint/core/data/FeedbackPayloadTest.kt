package app.openthermalprint.core.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FeedbackPayloadTest {

    @Test
    fun payloadContainsOnlyAnswerVersionAndPrinterModel() {
        val payload = buildFeedbackPayload(
            worked = true,
            appVersion = "1.2.0",
            appBuild = 13,
            printerModel = "Phomemo M220",
        )
        val json = Json { encodeDefaults = true }.encodeToString(payload)
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals(
            setOf(
                "answer",
                "app_version",
                "app_build",
                "printer_model",
            ),
            root.keys,
        )
        assertEquals("yes", root["answer"]?.jsonPrimitive?.content)
        assertEquals("1.2.0", root["app_version"]?.jsonPrimitive?.content)
        assertEquals("13", root["app_build"]?.jsonPrimitive?.content)
        assertEquals("Phomemo M220", root["printer_model"]?.jsonPrimitive?.content)
        assertFalse(json.contains("settings"))
        assertFalse(json.contains("theme"))
        assertFalse(json.contains("language"))
        assertFalse(json.contains("address"))
        assertFalse(json.contains("label"))
    }

    @Test
    fun negativeAnswerIsEncoded() {
        val payload = buildFeedbackPayload(
            worked = false,
            appVersion = "1.2.0",
            appBuild = 13,
            printerModel = "Niimbot B21S",
        )
        assertEquals(
            FeedbackPayload(
                answer = "no",
                appVersion = "1.2.0",
                appBuild = 13,
                printerModel = "Niimbot B21S",
            ),
            payload,
        )
    }
}
