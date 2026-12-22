package app.openthermalprint.core.data

import app.openthermalprint.core.model.InkPluginManifest
import app.openthermalprint.core.model.InkPluginPack
import app.openthermalprint.core.model.InkProfile
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InkPackArchiveTest {

    @Test
    fun `valid archive parses profiles and starts disabled`() {
        val pack = InkPackArchive.parse(
            zip(
                "manifest.json" to manifestJson(id = "testpack"),
                "templates/test.json" to profileJson(id = "test", widthDots = 384),
            ),
        )

        assertEquals("testpack", pack.manifest.id)
        assertEquals(1, pack.profiles.size)
        assertEquals("test", pack.profiles.single().id)
        assertEquals(384, pack.profiles.single().paperWidthDots)
        assertEquals("template.testpack:test:384", pack.driverId(pack.profiles.single()))
        assertFalse(pack.enabled)
    }

    @Test
    fun `missing manifest is rejected`() {
        val error = assertThrows(IllegalStateException::class.java) {
            InkPackArchive.parse(zip("templates/test.json" to profileJson()))
        }
        assertTrue(error.message!!.contains("manifest"))
    }

    @Test
    fun `archive without profiles is rejected`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(zip("manifest.json" to manifestJson()))
        }
        assertTrue(error.message!!.contains("profiles"))
    }

    @Test
    fun `unknown raster style and invalid width are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(),
                    "templates/test.json" to profileJson(rasterStyle = "unknown"),
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(),
                    "templates/test.json" to profileJson(widthDots = 1000),
                ),
            )
        }
    }

    @Test
    fun `schema and colon ids are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(schema = 2),
                    "templates/test.json" to profileJson(),
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(id = "bad:id"),
                    "templates/test.json" to profileJson(),
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(),
                    "templates/test.json" to profileJson(id = "bad:id"),
                ),
            )
        }
    }

    @Test
    fun `duplicate profile ids and too many commands are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(),
                    "templates/a.json" to profileJson(id = "same"),
                    "templates/b.json" to profileJson(id = "same"),
                ),
            )
        }
        val tooManyCommands = (0..InkPackArchive.MAX_STEPS).joinToString(",") { "\"hex 40\"" }
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to manifestJson(),
                    "templates/test.json" to profileJson(init = "[$tooManyCommands]"),
                ),
            )
        }
    }

    @Test
    fun `malformed json is rejected`() {
        assertThrows(Exception::class.java) {
            InkPackArchive.parse(
                zip(
                    "manifest.json" to "{not json",
                    "templates/test.json" to profileJson(),
                ),
            )
        }
    }

    @Test
    fun `archive size and entry limits are enforced`() {
        assertThrows(IllegalArgumentException::class.java) {
            InkPackArchive.parse(ByteArray(InkPackArchive.MAX_ARCHIVE_BYTES + 1))
        }

        val entries = (0..InkPackArchive.MAX_ENTRIES).associate { index ->
            "file$index.txt" to "x"
        }
        val error = assertThrows(IllegalStateException::class.java) {
            InkPackArchive.parse(zip(*entries.toList().toTypedArray()))
        }
        assertTrue(error.message!!.contains("too many files"))
    }

    @Test
    fun `uncompressed size limit is enforced`() {
        val huge = ByteArray(InkPackArchive.MAX_UNCOMPRESSED_BYTES + 1)
        val error = assertThrows(IllegalStateException::class.java) {
            InkPackArchive.parse(zip("manifest.json" to manifestJson(), "huge.bin" to huge))
        }
        assertTrue(error.message!!.contains("unpacked"))
    }

    @Test
    fun `too many profiles are rejected`() {
        val entries = mutableListOf(
            "manifest.json" to manifestJson(),
        )
        repeat(InkPackArchive.MAX_PROFILES + 1) { index ->
            entries += "templates/p$index.json" to profileJson(id = "p$index")
        }

        val error = assertThrows(IllegalStateException::class.java) {
            InkPackArchive.parse(zip(*entries.toTypedArray()))
        }
        assertTrue(error.message!!.contains("too many profiles"))
    }

    @Test
    fun `new packs merge disabled and reinstalls keep the previous enabled choice`() {
        val incoming = pack(enabled = true)
        val (newInstalled, newPack) = InkPackArchive.mergeInstalled(emptyList(), incoming)
        assertEquals(listOf(newPack), newInstalled)
        assertFalse(newPack.enabled)

        val existing = listOf(
            pack(id = "other", enabled = true),
            pack(enabled = true),
        )
        val (reinstalled, keptEnabled) = InkPackArchive.mergeInstalled(
            existing,
            pack(enabled = false, version = "2.0.0"),
        )
        assertTrue(keptEnabled.enabled)
        assertEquals("2.0.0", keptEnabled.manifest.version)
        assertEquals(listOf("testpack", "other"), reinstalled.map { it.manifest.id })
        assertTrue(reinstalled.first().enabled)

        val (_, keptDisabled) = InkPackArchive.mergeInstalled(
            listOf(pack(enabled = false)),
            pack(enabled = true),
        )
        assertFalse(keptDisabled.enabled)
    }

    @Test
    fun `installed packs survive JSON persistence`() {
        val packs = listOf(
            pack(id = "one", enabled = true),
            pack(id = "two", enabled = false),
        )
        val raw = InkPackArchive.JSON.encodeToString(InkPackArchive.PACKS_SERIALIZER, packs)
        val decoded = InkPackArchive.JSON.decodeFromString(InkPackArchive.PACKS_SERIALIZER, raw)

        assertEquals(packs, decoded)
    }

    private fun pack(
        id: String = "testpack",
        enabled: Boolean = false,
        version: String = "1.0.0",
    ) = InkPluginPack(
        manifest = InkPluginManifest(id = id, name = "Test Pack", version = version),
        profiles = listOf(InkProfile(id = "test", name = "Test profile")),
        enabled = enabled,
    )

    private fun manifestJson(
        schema: Int = 1,
        id: String = "testpack",
        name: String = "Test Pack",
        version: String = "1.0.0",
    ) = """
        {
          "schema": $schema,
          "id": "$id",
          "name": "$name",
          "version": "$version",
          "author": "Test",
          "description": "Test pack"
        }
    """.trimIndent()

    private fun profileJson(
        schema: Int = 1,
        id: String = "test",
        name: String = "Test profile",
        widthDots: Int = 384,
        rasterStyle: String = "escpos_gsv0",
        init: String = "[\"hex 1B 40\"]",
    ) = """
        {
          "schema": $schema,
          "id": "$id",
          "name": "$name",
          "paperWidthDots": $widthDots,
          "rasterStyle": "$rasterStyle",
          "init": $init,
          "feed": ["op feed lines=3"]
        }
    """.trimIndent()

    private fun zip(vararg entries: Pair<String, *>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                when (content) {
                    is ByteArray -> zos.write(content)
                    else -> zos.write(content.toString().toByteArray())
                }
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
