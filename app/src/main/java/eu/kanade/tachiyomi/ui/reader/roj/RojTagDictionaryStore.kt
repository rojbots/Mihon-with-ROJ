// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class RojTagScope(val id: String, private val labelKey: String) {
    ALL("all", "الكل"),
    SFW("sfw", "عادي (SFW)"),
    NSFW("nsfw", "بالغين (+18)"),
    SOURCE("source", "مصدر محدد"),
    ;

    val labelAr get() = rojLabel(labelKey)

    companion object {
        fun fromId(id: String?): RojTagScope =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ALL
    }
}

data class RojTagEntry(
    val tag: String,
    val translation: String,
    val scope: RojTagScope = RojTagScope.ALL,
    val sourceName: String = "",
    val isManual: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun normalizedTag(): String = tag.trim().lowercase(Locale.US)

    fun toJson(): JSONObject = JSONObject().apply {
        put("tag", tag)
        put("tr", translation)
        put("scope", scope.id)
        if (sourceName.isNotBlank()) put("src", sourceName)
        put("manual", isManual)
        put("ts", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject): RojTagEntry = RojTagEntry(
            tag = o.optString("tag", ""),
            translation = o.optString("tr", ""),
            scope = RojTagScope.fromId(o.optString("scope", "all")),
            sourceName = o.optString("src", ""),
            isManual = o.optBoolean("manual", false),
            updatedAt = o.optLong("ts", System.currentTimeMillis()),
        )
    }
}

/**
 * Persistent Scoped Tag Dictionary (v4.0.0).
 *
 * - Automatically caches every AI-translated manga tag so subsequent mangas reuse exact
 *   translations instantly with zero extra API calls!
 * - Supports manual `tag = الترجمة` editing (even without AI) and scoping by:
 *   ALL, SFW, NSFW (+18), or a specific Mihon Source (e.g. NHentai, GManga).
 * - Resolution priority: Exact Source > Rating (NSFW/SFW) > ALL.
 */
object RojTagDictionaryStore {

    private val _entries = MutableStateFlow<List<RojTagEntry>>(emptyList())
    val entries: StateFlow<List<RojTagEntry>> = _entries.asStateFlow()

    @Volatile
    private var storeFile: File? = null

    fun init(context: Context) {
        if (storeFile != null) return
        synchronized(this) {
            if (storeFile != null) return
            storeFile = File(context.applicationContext.filesDir, "roj_tag_dictionary.json")
            loadLocked()
        }
    }

    private fun loadLocked() {
        val f = storeFile ?: return
        if (!f.exists()) {
            _entries.value = emptyList()
            return
        }
        val list = runCatching {
            val arr = JSONArray(f.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let {
                        val e = RojTagEntry.fromJson(it)
                        if (e.tag.isNotBlank() && e.translation.isNotBlank()) add(e)
                    }
                }
            }
        }.getOrDefault(emptyList())
        _entries.value = list
    }

    private fun saveLocked(list: List<RojTagEntry>) {
        val f = storeFile
        if (f != null) {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            runCatching { f.writeText(arr.toString()) }
        }
        _entries.value = list
    }

    fun isAdultSource(sourceName: String?): Boolean {
        val s = sourceName.orEmpty().lowercase(Locale.US)
        return listOf(
            "nhentai", "e-hentai", "exhentai", "hitomi", "hentai", "imhentai",
            "tsumino", "pururin", "doujin", "18+", "nsfw", "toomics", "toonily",
            "manhwa18", "manhwahentai", "manytoon", "hentai2read", "asmhentai", "9hentai",
        ).any { s.contains(it) }
    }

    /**
     * Resolves the best matching saved translation for [rawTag] given the current [sourceName].
     * Priority: Exact Source > NSFW/SFW match > ALL.
     */
    fun resolve(rawTag: String, sourceName: String = ""): String? {
        val key = rawTag.trim().lowercase(Locale.US)
        if (key.isEmpty()) return null
        val list = _entries.value
        val srcNorm = sourceName.trim().lowercase(Locale.US)
        val adult = isAdultSource(sourceName)

        // 1. Exact source match
        if (srcNorm.isNotEmpty()) {
            list.firstOrNull {
                it.normalizedTag() == key &&
                    it.scope == RojTagScope.SOURCE &&
                    it.sourceName.trim().lowercase(Locale.US) == srcNorm
            }?.let { return it.translation }
        }

        // 2. Rating match (NSFW or SFW)
        val ratingScope = if (adult) RojTagScope.NSFW else RojTagScope.SFW
        list.firstOrNull {
            it.normalizedTag() == key && it.scope == ratingScope
        }?.let { return it.translation }

        // 3. Global ALL match
        list.firstOrNull {
            it.normalizedTag() == key && it.scope == RojTagScope.ALL
        }?.let { return it.translation }

        return null
    }

    fun upsert(
        tag: String,
        translation: String,
        scope: RojTagScope = RojTagScope.ALL,
        sourceName: String = "",
        isManual: Boolean = true,
    ) {
        val cleanTag = tag.trim()
        val cleanTr = translation.trim()
        if (cleanTag.isEmpty() || cleanTr.isEmpty()) return
        val key = cleanTag.lowercase(Locale.US)
        val srcNorm = if (scope == RojTagScope.SOURCE) sourceName.trim() else ""

        synchronized(this) {
            val filtered = _entries.value.filterNot {
                it.normalizedTag() == key &&
                    it.scope == scope &&
                    it.sourceName.equals(srcNorm, ignoreCase = true)
            }
            val entry = RojTagEntry(
                tag = cleanTag,
                translation = cleanTr,
                scope = scope,
                sourceName = srcNorm,
                isManual = isManual,
            )
            saveLocked(listOf(entry) + filtered)
        }
    }

    fun upsertAllFromAi(
        translations: Map<String, String>,
        sourceName: String = "",
    ) {
        if (translations.isEmpty()) return
        val adult = isAdultSource(sourceName)
        val defaultScope = if (adult) RojTagScope.NSFW else RojTagScope.ALL
        synchronized(this) {
            val current = _entries.value.toMutableList()
            for ((rawTag, rawTr) in translations) {
                val cleanTag = rawTag.trim()
                val cleanTr = rawTr.trim()
                if (cleanTag.isEmpty() || cleanTr.isEmpty()) continue
                val key = cleanTag.lowercase(Locale.US)
                // Never overwrite a manual user entry automatically!
                val hasManual = current.any {
                    it.normalizedTag() == key && it.isManual &&
                        (it.scope == defaultScope || it.scope == RojTagScope.ALL)
                }
                if (hasManual) continue
                current.removeAll { it.normalizedTag() == key && it.scope == defaultScope }
                current.add(
                    0,
                    RojTagEntry(
                        tag = cleanTag,
                        translation = cleanTr,
                        scope = defaultScope,
                        sourceName = "",
                        isManual = false,
                    ),
                )
            }
            saveLocked(current)
        }
    }

    fun delete(entry: RojTagEntry) {
        val key = entry.normalizedTag()
        synchronized(this) {
            saveLocked(
                _entries.value.filterNot {
                    it.normalizedTag() == key &&
                        it.scope == entry.scope &&
                        it.sourceName.equals(entry.sourceName, ignoreCase = true)
                },
            )
        }
    }

    fun exportJson(): JSONArray {
        val arr = JSONArray()
        _entries.value.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun importJson(arr: JSONArray, merge: Boolean = true) {
        val incoming = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    val e = RojTagEntry.fromJson(it)
                    if (e.tag.isNotBlank() && e.translation.isNotBlank()) add(e)
                }
            }
        }
        synchronized(this) {
            if (!merge) {
                saveLocked(incoming)
            } else {
                val merged = _entries.value.toMutableList()
                for (e in incoming) {
                    merged.removeAll {
                        it.normalizedTag() == e.normalizedTag() &&
                            it.scope == e.scope &&
                            it.sourceName.equals(e.sourceName, ignoreCase = true)
                    }
                    merged.add(e)
                }
                saveLocked(merged)
            }
        }
    }

    // Pure JVM helper for unit tests
    fun resetForTest() {
        synchronized(this) {
            storeFile = null
            _entries.value = emptyList()
        }
    }
}
