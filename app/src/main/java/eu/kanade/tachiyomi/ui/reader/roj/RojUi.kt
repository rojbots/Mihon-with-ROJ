// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import app.harf.HarfApp
import org.json.JSONObject
import java.util.Locale

/** ROJ interface resources. Reader translation targets are a separate preference. */
object RojUi {
    private data class Catalog(val tag: String, val values: JSONObject)

    @Volatile private var current: Catalog? = null
    private val english by lazy { load("en") }

    internal fun resourceTag(locale: Locale): String = when (val lang = locale.language) {
        "zh" -> if (locale.script == "Hant" || locale.country in listOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
        "pt" -> if (locale.country == "BR") "pt-BR" else "pt"
        "id", "in" -> "in"
        "iw" -> "he"
        "ka" -> "ka-GE"
        "nb", "no" -> "nb-NO"
        else -> lang
    }

    private fun load(tag: String) = try {
        HarfApp.app.assets.open("roj-l10n/$tag.json").bufferedReader().use { JSONObject(it.readText()) }
    } catch (_: java.io.FileNotFoundException) {
        JSONObject()
    }

    private fun lookup(tag: String): JSONObject {
        if (tag == "en") return english
        current?.takeIf { it.tag == tag }?.let { return it.values }
        return synchronized(this) {
            current?.takeIf { it.tag == tag }?.values ?: load(tag).also { current = Catalog(tag, it) }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun translate(ar: String, en: String = ""): String {
        val app = HarfApp.app ?: return en.ifEmpty { ar }
        val locale = app.resources.configuration.locales[0]
        if (locale.language == "ar") return ar
        val key = ar.trim()
        val translated = lookup(resourceTag(locale)).optString(key)
            .ifBlank { en.ifBlank { english.optString(key) } }
        return if (translated.isBlank()) ar else ar.replaceFirst(key, translated)
    }
}
