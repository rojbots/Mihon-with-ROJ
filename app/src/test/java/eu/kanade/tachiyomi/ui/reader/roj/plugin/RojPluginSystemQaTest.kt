package eu.kanade.tachiyomi.ui.reader.roj.plugin

import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.more.stats.data.StatsData
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * ROJ Plugin Platform — Comprehensive 30-Case Pure-JVM QA & Security Verification Suite.
 */
class RojPluginSystemQaTest {

    private lateinit var tempSandbox: File

    @BeforeEach
    fun setUp() {
        RojPluginManager.resetForTests()
        tempSandbox = Files.createTempDirectory("roj_plugin_qa_").toFile()
        RojPluginManager.initWithDirectory(tempSandbox)
    }

    @AfterEach
    fun tearDown() {
        RojPluginManager.resetForTests()
        tempSandbox.deleteRecursively()
    }

    private fun buildZip(files: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, content) in files) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private val pinkBlossomManifestJson = """
        {
          "id": "com.roj.plugin.pinkblossom",
          "name": "Pink Blossom",
          "version": "1.0.0",
          "versionCode": 100,
          "author": "ROJ Studio",
          "description": "هوية بصرية أنثوية راقية مستوحاة من أزهار الكرز",
          "category": "THEME",
          "type": "INTERNAL_PACKAGE",
          "minHostVersionCode": 1000,
          "iconEmoji": "🌸",
          "capabilities": ["THEME_ENGINE", "BOTANICAL_OVERLAY", "SETTINGS_SECTION", "UI_SLOTS"],
          "requiresRestart": false,
          "settingsSchema": [
            {
              "key": "petal_intensity",
              "label": "كثافة لمسات البتلات الزهرية",
              "type": "CHOICE",
              "default": "subtle",
              "options": ["off:بدون بتلات", "subtle:رقيقة وخفيفة", "medium:متوسطة"]
            },
            {
              "key": "soft_corners",
              "label": "حواف ناعمة إضافية",
              "type": "BOOLEAN",
              "default": true
            },
            {
              "key": "ambient_gradient",
              "label": "تدرج خلفي وردي كريمي",
              "type": "BOOLEAN",
              "default": true
            }
          ],
          "uiContributions": [
            {
              "slot": "SETTINGS_MAIN",
              "id": "pink_blossom_quick_tune",
              "title": "تخصيص مظهر Pink Blossom",
              "subtitle": "تعديل لمسات أزهار الكرز",
              "action": "OPEN_PLUGIN_SETTINGS",
              "order": 10
            }
          ],
          "themeSpec": {
            "styleId": "pink_blossom",
            "cornerRadiusDp": 18,
            "cardElevationDp": 2,
            "fontScale": 1.02,
            "botanicalAccent": "CHERRY_BLOSSOM",
            "petalColorHex": "#F48FB1",
            "petalAlphaLight": 0.14,
            "petalAlphaDark": 0.12,
            "light": {
              "primary": "#C94A7C",
              "onPrimary": "#FFFFFF",
              "background": "#FFFDFB",
              "surface": "#FFF9FA",
              "surfaceContainer": "#FCEBF1",
              "gradientTop": "#FFF4F8",
              "gradientBottom": "#FFFDFB"
            },
            "dark": {
              "primary": "#F48FB1",
              "onPrimary": "#4A0E28",
              "background": "#181014",
              "surface": "#1E1419",
              "surfaceContainer": "#281B22",
              "gradientTop": "#24161E",
              "gradientBottom": "#181014"
            }
          }
        }
    """.trimIndent()

    private val secondThemeManifestJson = """
        {
          "id": "com.roj.plugin.oceanmist",
          "name": "Ocean Mist",
          "version": "1.0.0",
          "versionCode": 100,
          "category": "THEME",
          "type": "INTERNAL_PACKAGE",
          "minHostVersionCode": 1000,
          "iconEmoji": "🌊",
          "capabilities": ["THEME_ENGINE"],
          "themeSpec": {
            "styleId": "ocean_mist",
            "cornerRadiusDp": 14,
            "light": { "primary": "#00668B", "background": "#F7FBFF" },
            "dark": { "primary": "#7CD0FF", "background": "#0E1418" }
          }
        }
    """.trimIndent()

    @Test
    fun qa01_jsonCodecParsesNestedObjectsArraysAndArabicUnicode() {
        val raw = """{"title":"أزهار الكرز","nums":[1,2.5,-3],"ok":true,"nil":null,"nested":{"a":"b"}}"""
        val obj = RojJsonCodec.parseObject(raw)
        assertNotNull(obj)
        assertEquals("أزهار الكرز", obj!!["title"])
        assertEquals(true, obj["ok"])
        assertNull(obj["nil"])
        assertEquals(3, (obj["nums"] as List<*>).size)
    }

    @Test
    fun qa02_jsonCodecRoundTripEncodingPreservesEscapes() {
        val input = mapOf("msg" to "Line1\n\"Quoted\"\\Slash", "flag" to false, "count" to 42)
        val encoded = RojJsonCodec.encode(input)
        val decoded = RojJsonCodec.parseObject(encoded)
        assertEquals("Line1\n\"Quoted\"\\Slash", decoded?.get("msg"))
        assertEquals(false, decoded?.get("flag"))
        assertEquals(42L, (decoded?.get("count") as Number).toLong())
    }

    @Test
    fun qa03_jsonCodecRejectsMalformedJsonGracefully() {
        assertNull(RojJsonCodec.parseObject("{broken"))
        assertNull(RojJsonCodec.parseArray("[1, 2,"))
        assertNull(RojJsonCodec.parseObject("not json at all"))
    }

    @Test
    fun qa04_pinkBlossomManifestParsesCompleteThemeAndCapabilities() {
        val m = RojPluginManifest.fromJsonString(pinkBlossomManifestJson)
        assertNotNull(m)
        assertEquals("com.roj.plugin.pinkblossom", m!!.id)
        assertEquals("Pink Blossom", m.name)
        assertEquals(RojPluginCategory.THEME, m.category)
        assertEquals(RojPluginType.INTERNAL_PACKAGE, m.type)
        assertEquals(4, m.capabilities.size)
        assertNotNull(m.themeSpec)
        assertEquals("#C94A7C", m.themeSpec!!.light.primary)
        assertEquals("#F48FB1", m.themeSpec!!.dark.primary)
        assertEquals("CHERRY_BLOSSOM", m.themeSpec!!.botanicalAccent)
        assertEquals(18, m.themeSpec!!.cornerRadiusDp)
    }

    @Test
    fun qa05_manifestSettingsSchemaParsesChoiceAndBooleanOptions() {
        val m = RojPluginManifest.fromJsonString(pinkBlossomManifestJson)!!
        assertEquals(3, m.settingsSchema.size)
        val petalField = m.settingsSchema.first { it.key == "petal_intensity" }
        assertEquals(RojSettingType.CHOICE, petalField.type)
        assertEquals("subtle", petalField.defaultValue)
        assertEquals(3, petalField.options.size)
        assertEquals("off" to "بدون بتلات", petalField.options[0])
    }

    @Test
    fun qa06_manifestRejectsMissingIdOrName() {
        assertNull(RojPluginManifest.fromJsonString("""{"name":"No ID"}"""))
        assertNull(RojPluginManifest.fromJsonString("""{"id":"com.test.noname"}"""))
    }

    @Test
    fun qa07_repoIndexParsesOfficialCatalogFormat() {
        val indexJson = """
            {
              "schemaVersion": 1,
              "repoName": "ROJ with Mihon Official Plugins",
              "repoUrl": "https://github.com/rojbots/roj-mihon-plugins",
              "updatedAt": "2026-11-30T00:00:00Z",
              "plugins": [
                {
                  "id": "com.roj.plugin.pinkblossom",
                  "name": "Pink Blossom",
                  "version": "1.0.0",
                  "versionCode": 100,
                  "author": "ROJ Studio",
                  "description": "Theme",
                  "category": "THEME",
                  "type": "INTERNAL_PACKAGE",
                  "minHostVersionCode": 1000,
                  "iconEmoji": "🌸",
                  "capabilities": ["THEME_ENGINE"],
                  "requiresRestart": false,
                  "sizeBytes": 1785,
                  "sha256": "abc123",
                  "manifestUrl": "https://example.com/plugin.json",
                  "downloadUrl": "https://example.com/pink.rojplugin"
                }
              ]
            }
        """.trimIndent()
        val idx = RojPluginRepoIndex.fromJsonString(indexJson)
        assertNotNull(idx)
        assertEquals(1, idx!!.plugins.size)
        assertEquals("com.roj.plugin.pinkblossom", idx.plugins[0].id)
        assertEquals(1785L, idx.plugins[0].sizeBytes)
    }

    @Test
    fun qa08_sha256IntegrityVerificationMatchesAndDetectsTampering() {
        val payload = "roj-plugin-payload".toByteArray()
        val digest = RojPluginIntegrity.sha256Hex(payload)
        assertEquals(64, digest.length)
        assertTrue(RojPluginIntegrity.verifySha256(payload, digest))
        assertTrue(RojPluginIntegrity.verifySha256(payload, digest.uppercase()))
        assertFalse(RojPluginIntegrity.verifySha256(payload, "0".repeat(64)))
    }

    @Test
    fun qa09_hostCompatibilityCheckEnforcesMinHostVersionCode() {
        assertTrue(RojPluginIntegrity.isHostCompatible(1000, 1000))
        assertTrue(RojPluginIntegrity.isHostCompatible(900, 1000))
        assertFalse(RojPluginIntegrity.isHostCompatible(1100, 1000))
    }

    @Test
    fun qa10_hexColorParsingHandles6And8DigitAndInvalidFallbacks() {
        assertEquals(0xFFC94A7CL, RojPluginIntegrity.parseHexColorArgb("#C94A7C", 0L))
        assertEquals(0x80F48FB1L, RojPluginIntegrity.parseHexColorArgb("#80F48FB1", 0L))
        assertEquals(0xFF112233L, RojPluginIntegrity.parseHexColorArgb("bad", 0xFF112233L))
    }

    @Test
    fun qa11_formatByteSizeFormatsBytesKbAndMbCleanly() {
        assertEquals("—", RojPluginIntegrity.formatByteSize(0))
        assertEquals("512 B", RojPluginIntegrity.formatByteSize(512))
        assertTrue(RojPluginIntegrity.formatByteSize(2048).contains("KB"))
        assertTrue(RojPluginIntegrity.formatByteSize(2_500_000).contains("MB"))
    }

    @Test
    fun qa12_installPinkBlossomZipActivatesThemeImmediately() {
        assertNull(RojPluginManager.activeThemePlugin.value)
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        val res = RojPluginManager.installFromZipBytes(zip, RojPluginIntegrity.sha256Hex(zip))
        assertTrue(res.success)
        assertFalse(res.requiresRestart)
        assertEquals("com.roj.plugin.pinkblossom", RojPluginManager.activeThemePlugin.value?.id)
    }

    @Test
    fun qa13_installPopulatesSettingsMainUiContributions() {
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        RojPluginManager.installFromZipBytes(zip)
        val slots = RojPluginManager.activeUiContributions.value[RojUiSlot.SETTINGS_MAIN]
        assertNotNull(slots)
        assertEquals(1, slots!!.size)
        assertEquals("pink_blossom_quick_tune", slots[0].second.id)
    }

    @Test
    fun qa14_disablePluginRevertsThemeAndUiSlotsCleanly() {
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        RojPluginManager.installFromZipBytes(zip)
        assertNotNull(RojPluginManager.activeThemePlugin.value)

        RojPluginManager.setPluginEnabled("com.roj.plugin.pinkblossom", false)
        assertNull(RojPluginManager.activeThemePlugin.value)
        assertTrue(RojPluginManager.activeUiContributions.value[RojUiSlot.SETTINGS_MAIN].isNullOrEmpty())
    }

    @Test
    fun qa15_reEnablePluginRestoresThemeInstantly() {
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        RojPluginManager.installFromZipBytes(zip)
        RojPluginManager.setPluginEnabled("com.roj.plugin.pinkblossom", false)
        assertNull(RojPluginManager.activeThemePlugin.value)

        RojPluginManager.setPluginEnabled("com.roj.plugin.pinkblossom", true)
        assertEquals("com.roj.plugin.pinkblossom", RojPluginManager.activeThemePlugin.value?.id)
    }

    @Test
    fun qa16_uninstallPluginDeletesSandboxAndRevertsCompletely() {
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        val res = RojPluginManager.installFromZipBytes(zip)
        val dir = File(res.plugin!!.installDirPath!!)
        assertTrue(dir.exists())

        assertTrue(RojPluginManager.uninstallPlugin(null, "com.roj.plugin.pinkblossom"))
        assertFalse(dir.exists())
        assertTrue(RojPluginManager.installedPlugins.value.isEmpty())
        assertNull(RojPluginManager.activeThemePlugin.value)
    }

    @Test
    fun qa17_installRejectsTamperedSha256() {
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        val res = RojPluginManager.installFromZipBytes(zip, expectedSha256 = "f".repeat(64))
        assertFalse(res.success)
        assertTrue(res.errorMessage!!.contains("SHA-256"))
    }

    @Test
    fun qa18_installBlocksZipSlipPathTraversalAttack() {
        val evilZip = buildZip(
            mapOf(
                "plugin.json" to pinkBlossomManifestJson,
                "../../escape.txt" to "pwned",
            ),
        )
        val res = RojPluginManager.installFromZipBytes(evilZip)
        assertFalse(res.success)
        assertTrue(RojPluginManager.installedPlugins.value.isEmpty())
    }

    @Test
    fun qa19_installRejectsZipMissingPluginJson() {
        val badZip = buildZip(mapOf("readme.txt" to "hello"))
        val res = RojPluginManager.installFromZipBytes(badZip)
        assertFalse(res.success)
        assertTrue(res.errorMessage!!.contains("plugin.json"))
    }

    @Test
    fun qa20_installRejectsEmptyPayload() {
        val res = RojPluginManager.installFromZipBytes(ByteArray(0))
        assertFalse(res.success)
    }

    @Test
    fun qa21_installRejectsIncompatibleFutureHostVersion() {
        val futureJson = pinkBlossomManifestJson.replace("\"minHostVersionCode\": 1000", "\"minHostVersionCode\": 9999")
        val zip = buildZip(mapOf("plugin.json" to futureJson))
        val res = RojPluginManager.installFromZipBytes(zip, hostVersionCode = 1000)
        assertFalse(res.success)
        assertTrue(res.errorMessage!!.contains("9999"))
    }

    @Test
    fun qa22_perPluginSettingsPersistAcrossReload() {
        val zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        RojPluginManager.installFromZipBytes(zip)
        RojPluginManager.updatePluginSetting("com.roj.plugin.pinkblossom", "petal_intensity", "medium")
        RojPluginManager.updatePluginSetting("com.roj.plugin.pinkblossom", "soft_corners", "false")

        // Cold reload from disk
        RojPluginManager.resetForTests()
        RojPluginManager.initWithDirectory(tempSandbox)
        val reloaded = RojPluginManager.installedPlugins.value.first { it.id == "com.roj.plugin.pinkblossom" }
        assertEquals("medium", reloaded.settingString("petal_intensity"))
        assertFalse(reloaded.settingBoolean("soft_corners"))
    }

    @Test
    fun qa23_updatingPluginPreservesUserSettingsAndEnabledState() {
        val v1Zip = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        RojPluginManager.installFromZipBytes(v1Zip)
        RojPluginManager.updatePluginSetting("com.roj.plugin.pinkblossom", "petal_intensity", "off")

        val v2Json = pinkBlossomManifestJson
            .replace("\"version\": \"1.0.0\"", "\"version\": \"1.1.0\"")
            .replace("\"versionCode\": 100", "\"versionCode\": 110")
        val v2Zip = buildZip(mapOf("plugin.json" to v2Json))
        val res = RojPluginManager.installFromZipBytes(v2Zip)

        assertTrue(res.success)
        assertEquals("1.1.0", res.plugin!!.manifest.version)
        assertEquals("off", res.plugin!!.settingString("petal_intensity"))
    }

    @Test
    fun qa24_priorityReorderingSwitchesActiveThemeDeterministically() {
        val zip1 = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        val zip2 = buildZip(mapOf("plugin.json" to secondThemeManifestJson))
        RojPluginManager.installFromZipBytes(zip1)
        RojPluginManager.installFromZipBytes(zip2)

        assertEquals("com.roj.plugin.pinkblossom", RojPluginManager.activeThemePlugin.value?.id)

        // Move Ocean Mist up to priority 0
        RojPluginManager.movePluginOrder("com.roj.plugin.oceanmist", -1)
        assertEquals("com.roj.plugin.oceanmist", RojPluginManager.activeThemePlugin.value?.id)

        // Disable Ocean Mist -> falls back to Pink Blossom!
        RojPluginManager.setPluginEnabled("com.roj.plugin.oceanmist", false)
        assertEquals("com.roj.plugin.pinkblossom", RojPluginManager.activeThemePlugin.value?.id)
    }

    @Test
    fun qa25_registryPersistsOrderAndEnabledStateAcrossRestart() {
        val zip1 = buildZip(mapOf("plugin.json" to pinkBlossomManifestJson))
        val zip2 = buildZip(mapOf("plugin.json" to secondThemeManifestJson))
        RojPluginManager.installFromZipBytes(zip1)
        RojPluginManager.installFromZipBytes(zip2)
        RojPluginManager.setPluginEnabled("com.roj.plugin.pinkblossom", false)
        RojPluginManager.movePluginOrder("com.roj.plugin.oceanmist", -1)

        RojPluginManager.resetForTests()
        RojPluginManager.initWithDirectory(tempSandbox)
        val list = RojPluginManager.installedPlugins.value
        assertEquals(2, list.size)
        assertEquals("com.roj.plugin.oceanmist", list[0].id)
        assertFalse(list[1].enabled)
    }

    @Test
    fun qa26_customRepoUrlsAddPersistAndProtectOfficialRepo() {
        assertTrue(RojPluginManager.addRepoUrl("https://example.com/custom-plugins/index.json"))
        assertEquals(2, RojPluginManager.repoUrls.value.size)

        // Official repo cannot be deleted
        assertFalse(RojPluginManager.removeRepoUrl(RojPluginIntegrity.OFFICIAL_PLUGIN_REPO_INDEX_URL))
        assertTrue(RojPluginManager.removeRepoUrl("https://example.com/custom-plugins/index.json"))
        assertEquals(1, RojPluginManager.repoUrls.value.size)
    }

    @Test
    fun qa27_addRepoUrlRejectsInvalidSchemes() {
        assertFalse(RojPluginManager.addRepoUrl("ftp://bad.example.com/index.json"))
        assertFalse(RojPluginManager.addRepoUrl("not-a-url"))
    }

    @Test
    fun qa28_externalApkManifestParsesLaunchActivityAndType() {
        val extJson = """
            {
              "id": "com.roj.ext.companion",
              "name": "ROJ External Companion",
              "version": "2.0.0",
              "versionCode": 200,
              "type": "EXTERNAL_APK",
              "category": "TOOLS",
              "capabilities": ["EXTERNAL_ACTIVITY", "UI_SLOTS"],
              "externalLaunchActivity": "com.roj.ext.companion.MainActivity"
            }
        """.trimIndent()
        val m = RojPluginManifest.fromJsonString(extJson)
        assertNotNull(m)
        assertEquals(RojPluginType.EXTERNAL_APK, m!!.type)
        assertEquals("com.roj.ext.companion.MainActivity", m.externalLaunchActivity)
        assertTrue(m.capabilities.contains(RojPluginCapability.EXTERNAL_ACTIVITY))
    }

    @Test
    fun qa29_requiresRestartFlagPropagatedInInstallResult() {
        val restartJson = pinkBlossomManifestJson.replace("\"requiresRestart\": false", "\"requiresRestart\": true")
        val zip = buildZip(mapOf("plugin.json" to restartJson))
        val res = RojPluginManager.installFromZipBytes(zip)
        assertTrue(res.success)
        assertTrue(res.requiresRestart)
    }

    @Test
    fun qa30_pinkBlossomDefaultSettingsResolveWithoutExplicitPrefs() {
        val m = RojPluginManifest.fromJsonString(pinkBlossomManifestJson)!!
        val installed = RojInstalledPlugin(manifest = m)
        assertEquals("subtle", installed.settingString("petal_intensity"))
        assertTrue(installed.settingBoolean("soft_corners"))
        assertTrue(installed.settingBoolean("ambient_gradient"))
    }

    private val secretStatsManifestJson = """
        {
          "id": "com.roj.plugin.statseditor",
          "name": "محرر الإحصائيات السري",
          "version": "1.0.0",
          "versionCode": 100,
          "category": "TOOLS",
          "type": "INTERNAL_PACKAGE",
          "minHostVersionCode": 1010,
          "iconEmoji": "🔐",
          "capabilities": ["STATS_OVERRIDE", "CUSTOM_PAGE"],
          "moduleId": "stats_editor",
          "pinCode": "91230"
        }
    """.trimIndent()

    private fun sampleRealStats() = StatsScreenState.Success(
        overview = StatsData.Overview(libraryMangaCount = 714, completedMangaCount = 143, totalReadDuration = 321L * 3_600_000L),
        titles = StatsData.Titles(globalUpdateItemCount = 31, startedMangaCount = 425, localMangaCount = 0),
        chapters = StatsData.Chapters(totalChapterCount = 48163, readChapterCount = 21441, downloadCount = 0),
        trackers = StatsData.Trackers(trackedTitleCount = 0, meanScore = Double.NaN, trackerCount = 0),
    )

    @Test
    fun qa31_secretStatsPluginManifestParsesPinAndCapability() {
        val m = RojPluginManifest.fromJsonString(secretStatsManifestJson)
        assertNotNull(m)
        assertEquals("stats_editor", m!!.moduleId)
        assertEquals("91230", m.pinCode)
        assertTrue(m.capabilities.contains(RojPluginCapability.STATS_OVERRIDE))
    }

    @Test
    fun qa32_secretStatsPinVerificationEnforces91230() {
        val zip = buildZip(mapOf("plugin.json" to secretStatsManifestJson))
        val res = RojPluginManager.installFromZipBytes(zip, hostVersionCode = 1010)
        assertTrue(res.success)
        assertTrue(RojPluginStatsBridge.verifyPin(res.plugin, "91230"))
        assertFalse(RojPluginStatsBridge.verifyPin(res.plugin, "12345"))
        assertFalse(RojPluginStatsBridge.verifyPin(res.plugin, ""))
    }

    @Test
    fun qa33_secretStatsOverridesAll12FieldsWhenEnabled() {
        val zip = buildZip(mapOf("plugin.json" to secretStatsManifestJson))
        RojPluginManager.installFromZipBytes(zip, hostVersionCode = 1010)
        RojPluginManager.updatePluginSettingsBatch(
            "com.roj.plugin.statseditor",
            mapOf(
                RojPluginStatsBridge.KEY_LIBRARY_COUNT to "999",
                RojPluginStatsBridge.KEY_COMPLETED_COUNT to "500",
                RojPluginStatsBridge.KEY_READ_DAYS to "30",
                RojPluginStatsBridge.KEY_READ_HOURS to "5",
                RojPluginStatsBridge.KEY_GLOBAL_UPDATE_COUNT to "88",
                RojPluginStatsBridge.KEY_STARTED_COUNT to "777",
                RojPluginStatsBridge.KEY_LOCAL_COUNT to "12",
                RojPluginStatsBridge.KEY_TOTAL_CHAPTERS to "100000",
                RojPluginStatsBridge.KEY_READ_CHAPTERS to "55555",
                RojPluginStatsBridge.KEY_DOWNLOADED_CHAPTERS to "420",
                RojPluginStatsBridge.KEY_TRACKED_TITLES to "64",
                RojPluginStatsBridge.KEY_MEAN_SCORE to "9.25",
                RojPluginStatsBridge.KEY_TRACKER_COUNT to "3",
            ),
        )
        val active = RojPluginManager.activeStatsOverridePlugin.value
        assertNotNull(active)
        val overridden = RojPluginStatsBridge.applyOverrides(sampleRealStats(), active)
        assertEquals(999, overridden.overview.libraryMangaCount)
        assertEquals(500, overridden.overview.completedMangaCount)
        assertEquals((30L * 24L + 5L) * 3_600_000L, overridden.overview.totalReadDuration)
        assertEquals(88, overridden.titles.globalUpdateItemCount)
        assertEquals(777, overridden.titles.startedMangaCount)
        assertEquals(12, overridden.titles.localMangaCount)
        assertEquals(100000, overridden.chapters.totalChapterCount)
        assertEquals(55555, overridden.chapters.readChapterCount)
        assertEquals(420, overridden.chapters.downloadCount)
        assertEquals(64, overridden.trackers.trackedTitleCount)
        assertEquals(9.25, overridden.trackers.meanScore)
        assertEquals(3, overridden.trackers.trackerCount)
    }

    @Test
    fun qa34_disablingSecretStatsPluginRevertsToRealCountersInstantly() {
        val zip = buildZip(mapOf("plugin.json" to secretStatsManifestJson))
        RojPluginManager.installFromZipBytes(zip, hostVersionCode = 1010)
        RojPluginManager.updatePluginSetting("com.roj.plugin.statseditor", RojPluginStatsBridge.KEY_LIBRARY_COUNT, "9999")
        assertEquals(9999, RojPluginStatsBridge.applyOverrides(sampleRealStats(), RojPluginManager.activeStatsOverridePlugin.value).overview.libraryMangaCount)

        // Turn OFF plugin -> activeStatsOverridePlugin becomes null -> real 714 returns immediately!
        RojPluginManager.setPluginEnabled("com.roj.plugin.statseditor", false)
        assertNull(RojPluginManager.activeStatsOverridePlugin.value)
        val reverted = RojPluginStatsBridge.applyOverrides(sampleRealStats(), RojPluginManager.activeStatsOverridePlugin.value)
        assertEquals(714, reverted.overview.libraryMangaCount)
        assertEquals(21441, reverted.chapters.readChapterCount)
    }

    @Test
    fun qa35_clearAllOverridesResetsToRealCountersWhileEnabled() {
        val zip = buildZip(mapOf("plugin.json" to secretStatsManifestJson))
        RojPluginManager.installFromZipBytes(zip, hostVersionCode = 1010)
        RojPluginManager.updatePluginSetting("com.roj.plugin.statseditor", RojPluginStatsBridge.KEY_READ_CHAPTERS, "99999")
        RojPluginStatsBridge.clearAllOverrides("com.roj.plugin.statseditor")
        val afterClear = RojPluginStatsBridge.applyOverrides(sampleRealStats(), RojPluginManager.activeStatsOverridePlugin.value)
        assertEquals(21441, afterClear.chapters.readChapterCount)
    }

    @Test
    fun qa36_isolatedPluginDataFilePersistsVocabAndWikiJson() {
        val zip = buildZip(mapOf("plugin.json" to secretStatsManifestJson))
        RojPluginManager.installFromZipBytes(zip, hostVersionCode = 1010)
        assertTrue(RojPluginManager.writePluginDataFile("com.roj.plugin.statseditor", """[{"english":"blade","arabic":"نصل"}]"""))
        val readBack = RojPluginManager.readPluginDataFile("com.roj.plugin.statseditor")
        assertNotNull(readBack)
        assertTrue(readBack!!.contains("نصل"))
    }
}
