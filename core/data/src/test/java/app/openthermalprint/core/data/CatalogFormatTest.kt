package app.openthermalprint.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogFormatTest {

    private val validSha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val signerSha = "fbdbc0d2e3f026db561f1322a86c97459096f368a80ecaf71a3e11dbed677482"

    @Test
    fun parsesAndValidatesPluginIndex() {
        val text = """
            {
              "schema": 1,
              "tier": "official",
              "generatedAt": "2026-12-20T10:00:00Z",
              "items": [
                {
                  "id": "flashtoy_ypl",
                  "kind": "apk_plugin",
                  "name": "FlashToy YPL",
                  "version": "1.0.0-test",
                  "author": "OpenThermalPrint",
                  "description": "YPL encoder",
                  "package": "app.openthermalprint.flashtoyyplplugin",
                  "sdkVersion": 1,
                  "minAppVersion": "1.0.2",
                  "size": 123,
                  "sha256": "$validSha",
                  "url": "official/flashtoy_ypl/flashtoy_ypl-1.0.0-test.apk",
                  "signerSha256": "$signerSha",
                  "preview": "official/flashtoy_ypl/preview.png"
                },
                {
                  "id": "demo_pack",
                  "kind": "protocol_pack",
                  "name": "Demo pack",
                  "version": "1.0.0",
                  "sha256": "$validSha",
                  "url": "community/demo_pack/demo_pack-1.0.0.zip"
                }
              ]
            }
        """.trimIndent()

        val index = CatalogFormat.validatePluginIndex(
            CatalogFormat.parsePluginIndex(text),
            expectedTier = CatalogTier.OFFICIAL.id,
        )
        assertEquals(2, index.items.size)
        val apk = index.items[0]
        assertTrue(apk.isApk)
        assertEquals("app.openthermalprint.flashtoyyplplugin", apk.packageName)
        assertEquals(signerSha, apk.signerSha256)
        assertEquals("official/flashtoy_ypl/preview.png", apk.preview)
        assertEquals(123L, apk.size)
        val pack = index.items[1]
        assertTrue(pack.isProtocolPack)
        assertFalse(pack.isApk)
    }

    @Test
    fun rejectsUnsafeOrIncompleteCatalogEntries() {
        fun indexWith(item: String) = """{"schema":1,"tier":"community","items":[$item]}"""
        fun entry(
            id: String = "a",
            kind: String = "protocol_pack",
            sha: String = validSha,
            url: String = "community/a/a-1.0.0.zip",
            extra: String = "",
        ) = """{"id":"$id","kind":"$kind","name":"A","version":"1.0.0","sha256":"$sha","url":"$url"$extra}"""

        fun checkRejected(json: String) {
            assertThrows(IllegalArgumentException::class.java) {
                CatalogFormat.validatePluginIndex(CatalogFormat.parsePluginIndex(json))
            }
        }

        // Absolute URLs would let a catalog point at another host.
        checkRejected(indexWith(entry(url = "https://evil.example/a.zip")))
        // Path traversal outside the repository base URL.
        checkRejected(indexWith(entry(url = "../secret.zip")))
        checkRejected(indexWith(entry(url = "/absolute/a.zip")))
        // Bad checksums and unknown kinds.
        checkRejected(indexWith(entry(sha = "abc")))
        checkRejected(indexWith(entry(sha = validSha.uppercase())))
        checkRejected(indexWith(entry(kind = "shell_script")))
        // Duplicate ids.
        checkRejected(indexWith(entry(id = "a") + "," + entry(id = "a", url = "community/a/b.zip")))
        // APK entries must pin package name and signer certificate.
        checkRejected(indexWith(entry(kind = "apk_plugin", extra = ",\"signerSha256\":\"$signerSha\"")))
        checkRejected(indexWith(entry(kind = "apk_plugin", extra = ",\"package\":\"app.x\"")))
        // Preview images must also stay inside the repository.
        checkRejected(indexWith(entry(extra = ",\"preview\":\"../preview.png\"")))
        checkRejected(indexWith(entry(extra = ",\"preview\":\"https://evil.example/p.png\"")))
        // Wrong tier in the index file.
        assertThrows(IllegalArgumentException::class.java) {
            CatalogFormat.validatePluginIndex(
                CatalogFormat.parsePluginIndex(indexWith(entry())),
                expectedTier = CatalogTier.OFFICIAL.id,
            )
        }
    }

    @Test
    fun parsesAndValidatesLabelIndex() {
        val text = """
            {
              "schema": 1,
              "items": [{
                "id": "cafe_cup",
                "name": "Cup label",
                "version": "1.0.0",
                "author": "OpenThermalPrint",
                "description": "Coffee cup",
                "minAppVersion": "1.0.2",
                "size": 849,
                "sha256": "$validSha",
                "url": "labels/cafe_cup/cafe_cup-1.0.0.otptemplate.json",
                "preview": "labels/cafe_cup/preview.png",
                "category": "Drinks",
                "shape": "Landscape",
                "tags": ["coffee", "cafe"],
                "widthDots": 384,
                "heightDots": 224
              }]
            }
        """.trimIndent()
        val index = CatalogFormat.validateLabelIndex(CatalogFormat.parseLabelIndex(text))
        assertEquals(1, index.items.size)
        val entry = index.items[0]
        assertEquals("cafe_cup", entry.id)
        assertEquals("Cup label", entry.name)
        assertEquals("labels/cafe_cup/preview.png", entry.preview)
        assertEquals("Drinks", entry.category)
        assertEquals("Landscape", entry.shape)
        assertEquals(listOf("coffee", "cafe"), entry.tags)
        assertEquals(384, entry.widthDots)
        assertEquals(224, entry.heightDots)
        assertThrows(IllegalArgumentException::class.java) {
            CatalogFormat.validateLabelIndex(
                CatalogFormat.parseLabelIndex(
                    """{"schema":1,"items":[{"id":"a","name":"A","version":"1","sha256":"$validSha","url":"labels/a/a.json","widthDots":-1}]}""",
                ),
            )
        }
    }

    @Test
    fun parsesDeclaredLabelFiltersAndCollectsFacets() {
        val text = """
            {
              "schema": 1,
              "categories": ["Drinks", "Retail"],
              "shapes": ["Landscape", "Square"],
              "sizes": [
                {"widthDots": 384, "heightDots": 224, "label": "48 × 28 mm"},
                {"widthDots": 384, "heightDots": 162}
              ],
              "tags": ["coffee", "sale"],
              "items": [
                {
                  "id": "cup",
                  "name": "Cup",
                  "version": "1.0.0",
                  "sha256": "$validSha",
                  "url": "labels/cup/cup.json",
                  "category": "drinks",
                  "shape": "Landscape",
                  "tags": ["coffee", "cafe"],
                  "widthDots": 384,
                  "heightDots": 224
                },
                {
                  "id": "square",
                  "name": "Square",
                  "version": "1.0.0",
                  "sha256": "$validSha",
                  "url": "labels/square/square.json",
                  "tags": ["new"],
                  "widthDots": 200,
                  "heightDots": 200
                },
                {
                  "id": "tall",
                  "name": "Tall",
                  "version": "1.0.0",
                  "sha256": "$validSha",
                  "url": "labels/tall/tall.json",
                  "shape": "Badge",
                  "widthDots": 100,
                  "heightDots": 200
                }
              ]
            }
        """.trimIndent()
        val index = CatalogFormat.validateLabelIndex(CatalogFormat.parseLabelIndex(text))
        assertEquals(listOf("Drinks", "Retail"), index.categories)
        assertEquals(listOf("Landscape", "Square"), index.shapes)
        assertEquals(listOf("coffee", "sale"), index.tags)
        assertEquals(2, index.sizes.size)
        assertEquals("48 × 28 mm", index.sizes[0].label)

        val facets = collectLabelFacets(index)
        assertEquals(listOf("Drinks", "Retail"), facets.categories)
        assertEquals(listOf("Landscape", "Square", "Badge"), facets.shapes)
        assertEquals(listOf("coffee", "sale", "cafe", "new"), facets.tags)
        assertEquals(
            listOf("384:224", "384:162", "100:200", "200:200"),
            facets.sizes.map { "${it.widthDots}:${it.heightDots}" },
        )
        assertEquals("Landscape", index.items[0].resolvedShape())
        assertEquals("Square", index.items[1].resolvedShape())
        assertEquals("Badge", index.items[2].resolvedShape())
    }

    @Test
    fun rejectsInvalidDeclaredLabelFilters() {
        fun checkRejected(fields: String, itemExtra: String = "") {
            val json = """{"schema":1,$fields"items":[{"id":"a","name":"A","version":"1","sha256":"$validSha","url":"labels/a/a.json"$itemExtra}]}"""
            assertThrows(IllegalArgumentException::class.java) {
                CatalogFormat.validateLabelIndex(CatalogFormat.parseLabelIndex(json))
            }
        }

        checkRejected(""""categories":["Drinks","drinks"],""")
        checkRejected(""""categories":[""],""")
        checkRejected(""""tags":["  "],""")
        checkRejected(""""shapes":["${"x".repeat(81)}"],""")
        checkRejected(""""sizes":[{"widthDots":0,"heightDots":100}],""")
        checkRejected(
            """"sizes":[{"widthDots":384,"heightDots":224},{"widthDots":384,"heightDots":224}],""",
        )
        checkRejected(
            """"sizes":[{"widthDots":384,"heightDots":224,"label":"${"x".repeat(81)}"}],""",
        )
        checkRejected("""", ",\"shape\":\"${"x".repeat(81)}\"""")
    }

    @Test
    fun comparesVersionsLikeSemver() {
        assertTrue(CatalogFormat.compareVersions("1.0.1", "1.0.0") > 0)
        assertTrue(CatalogFormat.compareVersions("1.10.0", "1.9.0") > 0)
        assertTrue(CatalogFormat.compareVersions("2.0", "1.99.99") > 0)
        assertEquals(0, CatalogFormat.compareVersions("1.0.0", "1.0"))
        assertEquals(0, CatalogFormat.compareVersions("1.0.0", "1.0.0+abc"))
        assertTrue(CatalogFormat.compareVersions("1.0.0", "1.0.0-test") > 0)
        assertTrue(CatalogFormat.compareVersions("1.0.0-test", "1.0.0") < 0)
        assertTrue(CatalogFormat.compareVersions("1.0.0-test2", "1.0.0-test1") > 0)
        assertEquals(0, CatalogFormat.compareVersions("1.0.0-test", "1.0.0-test"))
    }

    @Test
    fun ignoresBuildSuffixWhenCheckingMinimumAppVersion() {
        assertTrue(CatalogFormat.isAppVersionSupported("1.0.2-debug", "1.0.2"))
        assertTrue(CatalogFormat.isAppVersionSupported("1.0.2-profile", "1.0.2"))
        assertTrue(CatalogFormat.isAppVersionSupported("1.0.2", "1.0.2"))
        assertTrue(CatalogFormat.isAppVersionSupported("1.0.2", ""))
        assertFalse(CatalogFormat.isAppVersionSupported("1.0.1", "1.0.2"))
        assertFalse(CatalogFormat.isAppVersionSupported("1.0.2-debug", "1.0.3"))
    }

    @Test
    fun hashesAndVerifiesBytes() {
        val bytes = "abc".toByteArray()
        assertEquals(validSha, CatalogFormat.sha256Hex(bytes))
        assertTrue(CatalogFormat.verifySha256(bytes, validSha))
        assertTrue(CatalogFormat.verifySha256(bytes, validSha.uppercase()))
        assertFalse(CatalogFormat.verifySha256(bytes, "0".repeat(64)))
    }

    @Test
    fun validatesBaseUrlsAndRelativePaths() {
        assertTrue(CatalogFormat.isValidBaseUrl("http://192.0.2.10:8000/"))
        assertTrue(CatalogFormat.isValidBaseUrl("https://example.github.io/repo"))
        assertFalse(CatalogFormat.isValidBaseUrl(""))
        assertFalse(CatalogFormat.isValidBaseUrl("ftp://example.com"))
        assertFalse(CatalogFormat.isValidBaseUrl("file:///sdcard/index.json"))
        assertFalse(CatalogFormat.isValidBaseUrl("not a url"))
        assertFalse(CatalogFormat.isValidBaseUrl("https://example.com/repo?mirror=1"))
        assertFalse(CatalogFormat.isValidBaseUrl("https://example.com/repo#section"))
        assertFalse(CatalogFormat.isValidBaseUrl("https://user:pass@example.com/repo"))
        assertFalse(CatalogFormat.isValidBaseUrl("https://example.com:0/repo"))
        assertFalse(CatalogFormat.isValidBaseUrl("https://example.com:99999/repo"))

        assertTrue(CatalogFormat.isSafeRelativeUrl("official/a/a-1.0.0.apk"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("../a.apk"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("official/../a.apk"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("https://example.com/a.apk"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("/a.apk"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("a\\b.apk"))
        assertFalse(CatalogFormat.isSafeRelativeUrl(""))
        assertFalse(CatalogFormat.isSafeRelativeUrl("a.zip?download=1"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("a.zip#frag"))
        assertFalse(CatalogFormat.isSafeRelativeUrl("a\u0000b.zip"))

        assertEquals(
            "http://192.0.2.10:8000/index-official.json",
            CatalogFormat.resolveCatalogUrl("http://192.0.2.10:8000", "index-official.json"),
        )
        assertEquals(
            "https://example.github.io/repo/official/a/a.zip",
            CatalogFormat.resolveCatalogUrl("https://example.github.io/repo/", "official/a/a.zip"),
        )
    }

    @Test
    fun normalizesAndDeduplicatesCatalogSourcesInOrder() {
        val sources = CatalogFormat.normalizeCatalogSources(
            listOf(
                " https://example.com/catalog ",
                "https://EXAMPLE.com/catalog/",
                "http://192.0.2.10:8000",
                "https://mirror.example.org/labels/",
            ),
        )
        assertEquals(
            listOf(
                "https://example.com/catalog/",
                "http://192.0.2.10:8000/",
                "https://mirror.example.org/labels/",
            ),
            sources,
        )
        assertTrue(CatalogFormat.normalizeCatalogSources(emptyList()).isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            CatalogFormat.normalizeCatalogSources(listOf("https://ok.example/", "ftp://bad.example/"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CatalogFormat.normalizeCatalogSources(
                List(CatalogFormat.MAX_CATALOG_SOURCES + 1) { "https://example.com/$it/" },
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CatalogFormat.normalizeCatalogSources(listOf("https://example.com/repo?mirror=1"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CatalogFormat.resolveCatalogUrl("https://example.com/repo?mirror=1", "index.json")
        }
    }

    @Test
    fun installedAndPreviewKeysAreScopedBySource() {
        val first = LabelCatalogEntry(
            id = "cafe_cup",
            name = "Cafe cup",
            version = "1.0.0",
            sha256 = validSha,
            url = "labels/cafe_cup/cafe_cup-1.0.0.otptemplate.json",
            preview = "labels/cafe_cup/preview.png",
            sourceBaseUrl = "https://example.com/first/",
        )
        val second = first.copy(sourceBaseUrl = "https://example.com/second/")
        val installed = mapOf(first.installedKey() to InstalledCatalogLabel("1.0.0", "tpl-1"))
        assertEquals("tpl-1", installed.installedFor(first)?.templateId)
        assertNull(installed.installedFor(second))
        assertEquals(
            "tpl-legacy",
            mapOf("cafe_cup" to InstalledCatalogLabel("1.0.0", "tpl-legacy"))
                .installedFor(second)?.templateId,
        )
        assertNotEquals(first.previewKey(), second.previewKey())

        val plugin = PluginCatalogEntry(
            id = "pack",
            kind = CATALOG_KIND_PROTOCOL_PACK,
            name = "Pack",
            version = "1.0.0",
            sha256 = validSha,
            url = "official/pack/pack-1.0.0.zip",
            sourceBaseUrl = "https://example.com/first/",
        )
        assertNotEquals(
            plugin.previewKey(CatalogTier.OFFICIAL),
            plugin.copy(sourceBaseUrl = "https://example.com/second/").previewKey(CatalogTier.OFFICIAL),
        )
        assertEquals(plugin.previewKey(CatalogTier.OFFICIAL), plugin.copy().previewKey(CatalogTier.OFFICIAL))
    }
}
