// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import app.harf.HarfApp
import app.harf.translation.Terms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class RojGlossaryScopeType(val id: String, private val labelKey: String) {
    GLOBAL("global", "عام (لكل المانغا)"),
    GENRE("genre", "حسب التصنيف / الوضع"),
    MANGA("manga", "لهذه المانغا فقط"),
    ;

    val labelAr get() = rojLabel(labelKey)

    companion object {
        fun fromId(id: String?): RojGlossaryScopeType =
            entries.firstOrNull { it.id == id } ?: GLOBAL
    }
}

data class RojGlossaryEntry(
    val id: String = UUID.randomUUID().toString(),
    val source: String,
    val target: String,
    val scopeType: RojGlossaryScopeType = RojGlossaryScopeType.GLOBAL,
    val scopeValue: String = "*", // "*" for global, genre id (e.g. "murim", "adult", "manga"), or mangaId.toString()
    val scopeLabel: String = rojLabel("الكل"),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("source", source)
        put("target", target)
        put("scopeType", scopeType.id)
        put("scopeValue", scopeValue)
        put("scopeLabel", scopeLabel)
    }

    companion object {
        fun fromJson(o: JSONObject): RojGlossaryEntry = RojGlossaryEntry(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            source = o.optString("source", "").trim(),
            target = o.optString("target", "").trim(),
            scopeType = RojGlossaryScopeType.fromId(o.optString("scopeType")),
            scopeValue = o.optString("scopeValue", "*"),
            scopeLabel = o.optString("scopeLabel", rojLabel("الكل")),
        )
    }
}

/**
 * Rich Scoped Glossary Manager supporting:
 * - Global terms (all manga)
 * - Genre/Mode terms (manga, manhwa, manhua, murim, fantasy, romance, adult, novel)
 * - Per-Manga terms (bound to specific mangaId so character names never collide across series)
 *
 * Syncs the active resolved terms into HarfApp's Terms store before every translation call.
 */
object RojGlossaryStore {
    val GENRE_SCOPES: List<Pair<String, String>> = listOf(
        "manga" to rojLabel("مانغا"),
        "manhwa" to rojLabel("مانهوا"),
        "manhua" to rojLabel("مانهوا صينية"),
        "murim" to rojLabel("موريم / فنون قتالية"),
        "fantasy" to rojLabel("فانتازيا / إيسيكاي"),
        "romance" to rojLabel("رومانسي / شوجو"),
        "adult" to rojLabel("للبالغين / هنتاي"),
        "novel" to rojLabel("روايات"),
    )

    private var storeFile: File? = null
    private val _entries = MutableStateFlow<List<RojGlossaryEntry>>(emptyList())
    val entries: StateFlow<List<RojGlossaryEntry>> = _entries.asStateFlow()

    fun init(context: Context) {
        if (storeFile == null) {
            storeFile = File(context.applicationContext.filesDir, "roj_scoped_glossary.json")
            load()
        }
    }

    fun load() {
        val f = storeFile ?: return
        if (!f.exists()) {
            _entries.value = emptyList()
            return
        }
        try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val list = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let {
                        val e = RojGlossaryEntry.fromJson(it)
                        if (e.source.isNotBlank() && e.target.isNotBlank()) add(e)
                    }
                }
            }
            _entries.value = list
        } catch (_: Exception) {
            _entries.value = emptyList()
        }
    }

    private fun persist(list: List<RojGlossaryEntry>) {
        _entries.value = list
        val f = storeFile ?: return
        try {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            f.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun add(entry: RojGlossaryEntry) {
        if (entry.source.isBlank() || entry.target.isBlank()) return
        val next = _entries.value.filterNot {
            it.source.equals(entry.source, ignoreCase = true) &&
                it.scopeType == entry.scopeType &&
                it.scopeValue == entry.scopeValue
        } + entry
        persist(next)
    }

    fun delete(id: String) {
        persist(_entries.value.filterNot { it.id == id })
    }

    fun replaceAll(newEntries: List<RojGlossaryEntry>) {
        persist(newEntries.filter { it.source.isNotBlank() && it.target.isNotBlank() })
    }

    /**
     * Resolves active glossary terms for a specific manga & genre with priority:
     * Per-Manga > Genre > Global.
     */
    fun resolveFor(
        allEntries: List<RojGlossaryEntry>,
        mangaId: Long?,
        activeGenre: String?,
    ): List<RojGlossaryEntry> {
        val mangaKey = mangaId?.toString()
        val genreKey = activeGenre?.lowercase()
        val bySource = LinkedHashMap<String, RojGlossaryEntry>()

        // 1. Global (lowest priority)
        allEntries.filter { it.scopeType == RojGlossaryScopeType.GLOBAL }.forEach {
            bySource[it.source.lowercase()] = it
        }
        // 2. Genre (medium priority)
        if (!genreKey.isNullOrBlank()) {
            allEntries.filter {
                it.scopeType == RojGlossaryScopeType.GENRE &&
                    it.scopeValue.equals(genreKey, ignoreCase = true)
            }.forEach {
                bySource[it.source.lowercase()] = it
            }
        }
        // 3. Per-Manga (highest priority)
        if (!mangaKey.isNullOrBlank()) {
            allEntries.filter {
                it.scopeType == RojGlossaryScopeType.MANGA &&
                    it.scopeValue == mangaKey
            }.forEach {
                bySource[it.source.lowercase()] = it
            }
        }
        return bySource.values.toList()
    }

    /**
     * Pushes resolved active terms into HarfApp's Terms store before translating a page/bubble.
     */
    fun syncActiveToEngine(mangaId: Long?, activeGenre: String?) {
        if (HarfApp.app == null) return
        val active = resolveFor(_entries.value, mangaId, activeGenre)
        runCatching {
            val harfTerms = active.map { Terms.Term(it.source, it.target, "") }
            Terms.save(harfTerms)
        }
    }

    fun exportJsonArray(): JSONArray = JSONArray().apply {
        _entries.value.forEach { put(it.toJson()) }
    }

    fun importJsonArray(arr: JSONArray, merge: Boolean = true) {
        val incoming = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    val e = RojGlossaryEntry.fromJson(it)
                    if (e.source.isNotBlank() && e.target.isNotBlank()) add(e)
                }
            }
        }
        if (!merge) {
            replaceAll(incoming)
        } else {
            val combined = _entries.value.toMutableList()
            for (item in incoming) {
                combined.removeAll {
                    it.source.equals(item.source, ignoreCase = true) &&
                        it.scopeType == item.scopeType &&
                        it.scopeValue == item.scopeValue
                }
                combined.add(item)
            }
            persist(combined)
        }
    }
}
