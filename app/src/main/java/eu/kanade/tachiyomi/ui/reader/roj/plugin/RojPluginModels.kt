// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj.plugin

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import java.security.MessageDigest

/**
 * ROJ Plugin Platform — Core Data Models, Pure-JVM JSON Codec, & Integrity Helpers.
 *
 * Designed with ZERO Android framework dependencies so every manifest parser,
 * compatibility validator, SHA-256 verifier, and theme resolver is 100% verifiable
 * in fast JVM unit tests as well as on Android devices.
 */

enum class RojPluginType {
    INTERNAL_PACKAGE,
    EXTERNAL_APK,
    ;

    companion object {
        fun parse(raw: String?): RojPluginType = when (raw?.trim()?.uppercase()) {
            "EXTERNAL_APK", "APK" -> EXTERNAL_APK
            else -> INTERNAL_PACKAGE
        }
    }
}

enum class RojPluginCategory(private val labelKey: String) {
    THEME("المظهر والسمات"),
    UI_CUSTOMIZATION("تخصيص الواجهة"),
    TRANSLATION("الترجمة والذكاء"),
    READER("القارئ"),
    LIBRARY("المكتبة"),
    TOOLS("أدوات مساعدة"),
    OTHER("أخرى"),
    ;

    val arabicLabel get() = rojLabel(labelKey)

    companion object {
        fun parse(raw: String?): RojPluginCategory =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: OTHER
    }
}

enum class RojPluginCapability(private val labelKey: String) {
    THEME_ENGINE("محرك السمات والألوان"),
    BOTANICAL_OVERLAY("لمسات بصرية وزهرية"),
    UI_SLOTS("نقاط توسعة الواجهة"),
    SETTINGS_SECTION("قسم إعدادات مخصص"),
    READER_TOOLBAR("أدوات القارئ"),
    TRANSLATION_HOOK("توسعة الترجمة"),
    CUSTOM_PAGE("صفحة مخصصة"),
    EXTERNAL_ACTIVITY("نشاط تطبيق خارجي"),
    DEX_MODULE("وحدة برمجية موسّعة"),
    STATS_OVERRIDE("تعديل صفحة الإحصائيات"),
    ;

    val arabicLabel get() = rojLabel(labelKey)

    companion object {
        fun parse(raw: String?): RojPluginCapability? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class RojUiSlot {
    SETTINGS_MAIN,
    READER_TOOLBAR,
    LIBRARY_HEADER,
    MANGA_DETAILS,
    DOWNLOADS_HEADER,
    ;

    companion object {
        fun parse(raw: String?): RojUiSlot? =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class RojSettingType {
    BOOLEAN,
    CHOICE,
    TEXT,
    FLOAT,
    ;

    companion object {
        fun parse(raw: String?): RojSettingType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: TEXT
    }
}

data class RojPluginSettingField(
    val key: String,
    val label: String,
    val type: RojSettingType,
    val defaultValue: String,
    val options: List<Pair<String, String>> = emptyList(),
)

data class RojPluginUiContribution(
    val slot: RojUiSlot,
    val id: String,
    val title: String,
    val subtitle: String = "",
    val action: String = "OPEN_PLUGIN_SETTINGS",
    val order: Int = 100,
    val targetActivity: String? = null,
)

data class RojPluginPalette(
    val primary: String = "",
    val onPrimary: String = "",
    val primaryContainer: String = "",
    val onPrimaryContainer: String = "",
    val secondary: String = "",
    val onSecondary: String = "",
    val secondaryContainer: String = "",
    val onSecondaryContainer: String = "",
    val tertiary: String = "",
    val onTertiary: String = "",
    val tertiaryContainer: String = "",
    val onTertiaryContainer: String = "",
    val background: String = "",
    val onBackground: String = "",
    val surface: String = "",
    val onSurface: String = "",
    val surfaceVariant: String = "",
    val onSurfaceVariant: String = "",
    val surfaceContainerLowest: String = "",
    val surfaceContainerLow: String = "",
    val surfaceContainer: String = "",
    val surfaceContainerHigh: String = "",
    val surfaceContainerHighest: String = "",
    val outline: String = "",
    val outlineVariant: String = "",
    val gradientTop: String = "",
    val gradientBottom: String = "",
)

data class RojPluginThemeSpec(
    val styleId: String,
    val cornerRadiusDp: Int = 16,
    val cardElevationDp: Int = 1,
    val fontScale: Float = 1.0f,
    val botanicalAccent: String = "NONE",
    val petalColorHex: String = "#F48FB1",
    val petalAlphaLight: Float = 0.14f,
    val petalAlphaDark: Float = 0.12f,
    val light: RojPluginPalette = RojPluginPalette(),
    val dark: RojPluginPalette = RojPluginPalette(),
)

data class RojPluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Int,
    val author: String = "ROJ Community",
    val description: String = "",
    val category: RojPluginCategory = RojPluginCategory.OTHER,
    val type: RojPluginType = RojPluginType.INTERNAL_PACKAGE,
    val minHostVersionCode: Int = 1000,
    val iconEmoji: String = "🧩",
    val capabilities: List<RojPluginCapability> = emptyList(),
    val requiresRestart: Boolean = false,
    val dexEntryClass: String? = null,
    val externalLaunchActivity: String? = null,
    val moduleId: String? = null,
    val pinCode: String? = null,
    val settingsSchema: List<RojPluginSettingField> = emptyList(),
    val uiContributions: List<RojPluginUiContribution> = emptyList(),
    val themeSpec: RojPluginThemeSpec? = null,
) {
    fun defaultSettings(): Map<String, String> =
        settingsSchema.associate { it.key to it.defaultValue }

    companion object {
        fun fromJsonString(raw: String): RojPluginManifest? {
            val map = RojJsonCodec.parseObject(raw) ?: return null
            return fromMap(map)
        }

        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): RojPluginManifest? {
            val id = map["id"]?.toString()?.trim().orEmpty()
            val name = map["name"]?.toString()?.trim().orEmpty()
            if (id.isBlank() || name.isBlank()) return null

            val caps = (map["capabilities"] as? List<*>)
                ?.mapNotNull { RojPluginCapability.parse(it?.toString()) }
                ?: emptyList()

            val schema = (map["settingsSchema"] as? List<*>)
                ?.mapNotNull { entry ->
                    val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                    val key = m["key"]?.toString()?.trim().orEmpty()
                    val label = m["label"]?.toString()?.trim().orEmpty()
                    if (key.isBlank() || label.isBlank()) return@mapNotNull null
                    val opts = (m["options"] as? List<*>)?.mapNotNull { opt ->
                        val s = opt?.toString()?.trim().orEmpty()
                        if (s.isBlank()) {
                            null
                        } else if (s.contains(":")) {
                            val idx = s.indexOf(":")
                            s.substring(0, idx).trim() to s.substring(idx + 1).trim()
                        } else {
                            s to s
                        }
                    } ?: emptyList()
                    RojPluginSettingField(
                        key = key,
                        label = label,
                        type = RojSettingType.parse(m["type"]?.toString()),
                        defaultValue = m["default"]?.toString() ?: "",
                        options = opts,
                    )
                } ?: emptyList()

            val uiContribs = (map["uiContributions"] as? List<*>)
                ?.mapNotNull { entry ->
                    val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                    val slot = RojUiSlot.parse(m["slot"]?.toString()) ?: return@mapNotNull null
                    val cid = m["id"]?.toString()?.trim().orEmpty()
                    val title = m["title"]?.toString()?.trim().orEmpty()
                    if (cid.isBlank() || title.isBlank()) return@mapNotNull null
                    RojPluginUiContribution(
                        slot = slot,
                        id = cid,
                        title = title,
                        subtitle = m["subtitle"]?.toString().orEmpty(),
                        action = m["action"]?.toString()?.ifBlank { "OPEN_PLUGIN_SETTINGS" } ?: "OPEN_PLUGIN_SETTINGS",
                        order = (m["order"] as? Number)?.toInt() ?: 100,
                        targetActivity = m["targetActivity"]?.toString()?.takeIf { it.isNotBlank() },
                    )
                } ?: emptyList()

            val themeMap = map["themeSpec"] as? Map<String, Any?>
            val themeSpec = themeMap?.let { parseThemeSpec(it) }

            return RojPluginManifest(
                id = id,
                name = name,
                version = map["version"]?.toString()?.ifBlank { "1.0.0" } ?: "1.0.0",
                versionCode = (map["versionCode"] as? Number)?.toInt() ?: 1,
                author = map["author"]?.toString()?.ifBlank { "ROJ Community" } ?: "ROJ Community",
                description = map["description"]?.toString().orEmpty(),
                category = RojPluginCategory.parse(map["category"]?.toString()),
                type = RojPluginType.parse(map["type"]?.toString()),
                minHostVersionCode = (map["minHostVersionCode"] as? Number)?.toInt() ?: 1000,
                iconEmoji = map["iconEmoji"]?.toString()?.ifBlank { "🧩" } ?: "🧩",
                capabilities = caps,
                requiresRestart = map["requiresRestart"] == true,
                dexEntryClass = map["dexEntryClass"]?.toString()?.takeIf { it.isNotBlank() },
                externalLaunchActivity = map["externalLaunchActivity"]?.toString()?.takeIf { it.isNotBlank() },
                moduleId = map["moduleId"]?.toString()?.takeIf { it.isNotBlank() },
                pinCode = map["pinCode"]?.toString()?.takeIf { it.isNotBlank() },
                settingsSchema = schema,
                uiContributions = uiContribs,
                themeSpec = themeSpec,
            )
        }

        @Suppress("UNCHECKED_CAST")
        private fun parseThemeSpec(m: Map<String, Any?>): RojPluginThemeSpec {
            fun parsePalette(pm: Map<String, Any?>?): RojPluginPalette {
                if (pm == null) return RojPluginPalette()
                fun s(k: String) = pm[k]?.toString()?.trim().orEmpty()
                return RojPluginPalette(
                    primary = s("primary"),
                    onPrimary = s("onPrimary"),
                    primaryContainer = s("primaryContainer"),
                    onPrimaryContainer = s("onPrimaryContainer"),
                    secondary = s("secondary"),
                    onSecondary = s("onSecondary"),
                    secondaryContainer = s("secondaryContainer"),
                    onSecondaryContainer = s("onSecondaryContainer"),
                    tertiary = s("tertiary"),
                    onTertiary = s("onTertiary"),
                    tertiaryContainer = s("tertiaryContainer"),
                    onTertiaryContainer = s("onTertiaryContainer"),
                    background = s("background"),
                    onBackground = s("onBackground"),
                    surface = s("surface"),
                    onSurface = s("onSurface"),
                    surfaceVariant = s("surfaceVariant"),
                    onSurfaceVariant = s("onSurfaceVariant"),
                    surfaceContainerLowest = s("surfaceContainerLowest"),
                    surfaceContainerLow = s("surfaceContainerLow"),
                    surfaceContainer = s("surfaceContainer"),
                    surfaceContainerHigh = s("surfaceContainerHigh"),
                    surfaceContainerHighest = s("surfaceContainerHighest"),
                    outline = s("outline"),
                    outlineVariant = s("outlineVariant"),
                    gradientTop = s("gradientTop"),
                    gradientBottom = s("gradientBottom"),
                )
            }

            return RojPluginThemeSpec(
                styleId = m["styleId"]?.toString()?.ifBlank { "custom" } ?: "custom",
                cornerRadiusDp = ((m["cornerRadiusDp"] as? Number)?.toInt() ?: 16).coerceIn(4, 32),
                cardElevationDp = ((m["cardElevationDp"] as? Number)?.toInt() ?: 1).coerceIn(0, 12),
                fontScale = ((m["fontScale"] as? Number)?.toFloat() ?: 1.0f).coerceIn(0.85f, 1.25f),
                botanicalAccent = m["botanicalAccent"]?.toString()?.uppercase() ?: "NONE",
                petalColorHex = m["petalColorHex"]?.toString()?.ifBlank { "#F48FB1" } ?: "#F48FB1",
                petalAlphaLight = ((m["petalAlphaLight"] as? Number)?.toFloat() ?: 0.14f).coerceIn(0f, 0.4f),
                petalAlphaDark = ((m["petalAlphaDark"] as? Number)?.toFloat() ?: 0.12f).coerceIn(0f, 0.4f),
                light = parsePalette(m["light"] as? Map<String, Any?>),
                dark = parsePalette(m["dark"] as? Map<String, Any?>),
            )
        }
    }
}

data class RojRemotePluginEntry(
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Int,
    val author: String,
    val description: String,
    val category: RojPluginCategory,
    val type: RojPluginType,
    val minHostVersionCode: Int,
    val iconEmoji: String,
    val capabilities: List<RojPluginCapability>,
    val requiresRestart: Boolean,
    val sizeBytes: Long,
    val sha256: String,
    val manifestUrl: String,
    val downloadUrl: String,
    val sourceRepoUrl: String = "",
)

data class RojPluginRepoIndex(
    val schemaVersion: Int,
    val repoName: String,
    val repoUrl: String,
    val updatedAt: String,
    val plugins: List<RojRemotePluginEntry>,
) {
    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJsonString(raw: String, sourceUrl: String = ""): RojPluginRepoIndex? {
            val map = RojJsonCodec.parseObject(raw) ?: return null
            val list = (map["plugins"] as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                val id = m["id"]?.toString()?.trim().orEmpty()
                val name = m["name"]?.toString()?.trim().orEmpty()
                val downloadUrl = m["downloadUrl"]?.toString()?.trim().orEmpty()
                if (id.isBlank() || name.isBlank() || downloadUrl.isBlank()) return@mapNotNull null
                RojRemotePluginEntry(
                    id = id,
                    name = name,
                    version = m["version"]?.toString()?.ifBlank { "1.0.0" } ?: "1.0.0",
                    versionCode = (m["versionCode"] as? Number)?.toInt() ?: 1,
                    author = m["author"]?.toString()?.ifBlank { "ROJ Community" } ?: "ROJ Community",
                    description = m["description"]?.toString().orEmpty(),
                    category = RojPluginCategory.parse(m["category"]?.toString()),
                    type = RojPluginType.parse(m["type"]?.toString()),
                    minHostVersionCode = (m["minHostVersionCode"] as? Number)?.toInt() ?: 1000,
                    iconEmoji = m["iconEmoji"]?.toString()?.ifBlank { "🧩" } ?: "🧩",
                    capabilities = (m["capabilities"] as? List<*>)
                        ?.mapNotNull { RojPluginCapability.parse(it?.toString()) }
                        ?: emptyList(),
                    requiresRestart = m["requiresRestart"] == true,
                    sizeBytes = (m["sizeBytes"] as? Number)?.toLong() ?: 0L,
                    sha256 = m["sha256"]?.toString()?.trim()?.lowercase().orEmpty(),
                    manifestUrl = m["manifestUrl"]?.toString()?.trim().orEmpty(),
                    downloadUrl = downloadUrl,
                    sourceRepoUrl = sourceUrl.ifBlank { map["repoUrl"]?.toString().orEmpty() },
                )
            } ?: emptyList()

            return RojPluginRepoIndex(
                schemaVersion = (map["schemaVersion"] as? Number)?.toInt() ?: 1,
                repoName = map["repoName"]?.toString()?.ifBlank { "ROJ Plugin Repository" } ?: "ROJ Plugin Repository",
                repoUrl = map["repoUrl"]?.toString()?.ifBlank { sourceUrl } ?: sourceUrl,
                updatedAt = map["updatedAt"]?.toString().orEmpty(),
                plugins = list,
            )
        }
    }
}

data class RojInstalledPlugin(
    val manifest: RojPluginManifest,
    val enabled: Boolean = true,
    val order: Int = 0,
    val installedAt: Long = System.currentTimeMillis(),
    val installDirPath: String? = null,
    val externalPackageName: String? = null,
    val sourceRepoUrl: String = "",
    val settings: Map<String, String> = manifest.defaultSettings(),
) {
    val id: String get() = manifest.id

    fun settingString(key: String, default: String = ""): String =
        settings[key] ?: manifest.settingsSchema.firstOrNull { it.key == key }?.defaultValue ?: default

    fun settingBoolean(key: String, default: Boolean = false): Boolean =
        settingString(key, default.toString()).equals("true", ignoreCase = true)
}

object RojPluginIntegrity {
    const val CURRENT_HOST_VERSION_CODE = 1800
    const val OFFICIAL_PLUGIN_REPO_INDEX_URL =
        "https://raw.githubusercontent.com/rojbots/roj-mihon-plugins/plugins/index.json"

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifySha256(bytes: ByteArray, expectedHex: String): Boolean {
        val expected = expectedHex.trim().lowercase()
        if (expected.isBlank()) return true
        return sha256Hex(bytes).equals(expected, ignoreCase = true)
    }

    fun isHostCompatible(minHostVersionCode: Int, hostVersionCode: Int = CURRENT_HOST_VERSION_CODE): Boolean =
        hostVersionCode >= minHostVersionCode

    fun parseHexColorArgb(hex: String?, fallbackArgb: Long): Long {
        val clean = hex?.trim()?.removePrefix("#").orEmpty()
        return when (clean.length) {
            6 -> clean.toLongOrNull(16)?.let { 0xFF000000L or it } ?: fallbackArgb
            8 -> clean.toLongOrNull(16) ?: fallbackArgb
            else -> fallbackArgb
        }
    }

    fun formatByteSize(bytes: Long): String = when {
        bytes <= 0L -> "—"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    }
}

/**
 * Lightweight, zero-dependency pure-Kotlin JSON parser & serializer.
 * Avoids Android's `org.json` stub limitations in JVM unit tests while remaining
 * rock-solid on both Android and desktop JVMs.
 */
object RojJsonCodec {
    fun parseObject(input: String): Map<String, Any?>? = runCatching {
        val p = Parser(input)
        p.skipWs()
        val v = p.parseValue()
        @Suppress("UNCHECKED_CAST")
        v as? Map<String, Any?>
    }.getOrNull()

    fun parseArray(input: String): List<Any?>? = runCatching {
        val p = Parser(input)
        p.skipWs()
        val v = p.parseValue()
        v as? List<Any?>
    }.getOrNull()

    fun encode(value: Any?): String {
        val sb = StringBuilder()
        writeValue(value, sb)
        return sb.toString()
    }

    private fun writeValue(value: Any?, sb: StringBuilder) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Number -> sb.append(value.toString())
            is String -> writeString(value, sb)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(k.toString(), sb)
                    sb.append(':')
                    writeValue(v, sb)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeValue(item, sb)
                }
                sb.append(']')
            }
            else -> writeString(value.toString(), sb)
        }
    }

    private fun writeString(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (c.code < 0x20) {
                        sb.append("\\u%04x".format(c.code))
                    } else {
                        sb.append(c)
                    }
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWs()
            if (pos >= s.length) error("Unexpected EOF")
            return when (val c = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> {
                    expect("true")
                    true
                }
                'f' -> {
                    expect("false")
                    false
                }
                'n' -> {
                    expect("null")
                    null
                }
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected char '$c' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') error("Expected ':' at $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= s.length) error("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (pos >= s.length) error("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            if (pos >= s.length || s[pos] != '"') error("Expected '\"' at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) error("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = s.substring(pos, (pos + 4).coerceAtMost(s.length))
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) {
                token.toDouble()
            } else {
                token.toLongOrNull() ?: token.toDouble()
            }
        }

        private fun expect(lit: String) {
            if (!s.startsWith(lit, pos)) error("Expected '$lit' at $pos")
            pos += lit.length
        }
    }
}
