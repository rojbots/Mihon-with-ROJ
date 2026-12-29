// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class RojSourceSortMode(val id: String, val labelAr: String) {
    DEFAULT("default", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الافتراضي (حسب اللغة)"))),
    LAST_USED("last_used", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("آخر ما شاهدت"))),
    ALPHABETICAL("alphabetical", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أبجدي (A → Z)"))),
    INSTALL_DATE("install_date", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاريخ الإضافة / التحميل"))),
    UPDATE_DATE("update_date", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاريخ التحديث"))),
    CUSTOM("custom", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترتيب مخصص (يدوي)"))),
    ;

    companion object {
        fun fromId(id: String?): RojSourceSortMode =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

data class RojSourceOrderState(
    val sortMode: RojSourceSortMode = RojSourceSortMode.DEFAULT,
    val lastOpenedMap: Map<Long, Long> = emptyMap(),
    val customOrder: List<Long> = emptyList(),
)

/**
 * Persistent store for installed/pinned Sources sorting & custom user-defined ordering.
 */
object RojSourceOrderStore {

    private const val FILE_NAME = "roj_source_order.json"

    @Volatile
    private var storageFile: File? = null

    private val _state = MutableStateFlow(RojSourceOrderState())
    val state: StateFlow<RojSourceOrderState> = _state.asStateFlow()

    fun init(context: Context) {
        if (storageFile != null) return
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        storageFile = file
        loadFromDisk(file)
    }

    fun resetForTests() {
        storageFile = null
        _state.value = RojSourceOrderState()
    }

    fun setSortMode(mode: RojSourceSortMode) {
        _state.update { it.copy(sortMode = mode) }
        persist()
    }

    fun recordSourceOpened(sourceId: Long, nowMs: Long = System.currentTimeMillis()) {
        _state.update { cur ->
            val updated = cur.lastOpenedMap.toMutableMap()
            updated[sourceId] = nowMs
            cur.copy(lastOpenedMap = updated)
        }
        persist()
    }

    fun moveSourceUp(sourceId: Long, visibleIds: List<Long>) {
        val merged = mergeVisibleIntoCustomOrder(_state.value.customOrder, visibleIds)
        val idx = merged.indexOf(sourceId)
        if (idx <= 0) return
        val mutable = merged.toMutableList()
        val tmp = mutable[idx - 1]
        mutable[idx - 1] = mutable[idx]
        mutable[idx] = tmp
        _state.update { it.copy(sortMode = RojSourceSortMode.CUSTOM, customOrder = mutable) }
        persist()
    }

    fun moveSourceDown(sourceId: Long, visibleIds: List<Long>) {
        val merged = mergeVisibleIntoCustomOrder(_state.value.customOrder, visibleIds)
        val idx = merged.indexOf(sourceId)
        if (idx < 0 || idx >= merged.lastIndex) return
        val mutable = merged.toMutableList()
        val tmp = mutable[idx + 1]
        mutable[idx + 1] = mutable[idx]
        mutable[idx] = tmp
        _state.update { it.copy(sortMode = RojSourceSortMode.CUSTOM, customOrder = mutable) }
        persist()
    }

    fun moveSourceToTop(sourceId: Long, visibleIds: List<Long>) {
        val merged = mergeVisibleIntoCustomOrder(_state.value.customOrder, visibleIds).toMutableList()
        merged.remove(sourceId)
        merged.add(0, sourceId)
        _state.update { it.copy(sortMode = RojSourceSortMode.CUSTOM, customOrder = merged) }
        persist()
    }

    fun mergeVisibleIntoCustomOrder(existing: List<Long>, visibleIds: List<Long>): List<Long> {
        val out = LinkedHashSet<Long>(existing.size + visibleIds.size)
        val visibleSet = visibleIds.toHashSet()
        for (id in existing) {
            if (id in visibleSet) out.add(id)
        }
        for (id in visibleIds) {
            out.add(id)
        }
        return out.toList()
    }

    fun <T> sortSources(
        sources: List<T>,
        mode: RojSourceSortMode,
        idOf: (T) -> Long,
        nameOf: (T) -> String,
        lastOpenedOf: (T) -> Long,
        installTimeOf: (T) -> Long,
        updateTimeOf: (T) -> Long,
        customOrder: List<Long>,
    ): List<T> {
        return when (mode) {
            RojSourceSortMode.DEFAULT -> sources
            RojSourceSortMode.LAST_USED -> sources.sortedWith(
                compareByDescending<T> { lastOpenedOf(it) }
                    .thenBy { nameOf(it).lowercase() },
            )
            RojSourceSortMode.ALPHABETICAL -> sources.sortedBy { nameOf(it).lowercase() }
            RojSourceSortMode.INSTALL_DATE -> sources.sortedWith(
                compareByDescending<T> { installTimeOf(it) }
                    .thenBy { nameOf(it).lowercase() },
            )
            RojSourceSortMode.UPDATE_DATE -> sources.sortedWith(
                compareByDescending<T> { updateTimeOf(it) }
                    .thenBy { nameOf(it).lowercase() },
            )
            RojSourceSortMode.CUSTOM -> {
                val rank = HashMap<Long, Int>(customOrder.size * 2)
                customOrder.forEachIndexed { i, id -> rank[id] = i }
                sources.sortedWith(
                    compareBy<T> { rank[idOf(it)] ?: Int.MAX_VALUE }
                        .thenBy { nameOf(it).lowercase() },
                )
            }
        }
    }

    private fun loadFromDisk(file: File) {
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val mode = RojSourceSortMode.fromId(root.optString("sortMode"))
            val lastMap = mutableMapOf<Long, Long>()
            val lastObj = root.optJSONObject("lastOpenedMap")
            if (lastObj != null) {
                val keys = lastObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toLongOrNull() ?: continue
                    lastMap[id] = lastObj.optLong(k, 0L)
                }
            }
            val customList = mutableListOf<Long>()
            val customArr = root.optJSONArray("customOrder")
            if (customArr != null) {
                for (i in 0 until customArr.length()) {
                    customList.add(customArr.optLong(i))
                }
            }
            _state.value = RojSourceOrderState(
                sortMode = mode,
                lastOpenedMap = lastMap,
                customOrder = customList,
            )
        }
    }

    fun exportJsonString(): String {
        val snapshot = _state.value
        val root = JSONObject()
        root.put("sortMode", snapshot.sortMode.id)
        val lastObj = JSONObject()
        snapshot.lastOpenedMap.forEach { (id, ts) -> lastObj.put(id.toString(), ts) }
        root.put("lastOpenedMap", lastObj)
        val customArr = JSONArray()
        snapshot.customOrder.forEach { customArr.put(it) }
        root.put("customOrder", customArr)
        return root.toString()
    }

    fun importJsonString(raw: String) {
        if (raw.isBlank()) return
        runCatching {
            val root = JSONObject(raw)
            val mode = RojSourceSortMode.fromId(root.optString("sortMode"))
            val lastMap = mutableMapOf<Long, Long>()
            val lastObj = root.optJSONObject("lastOpenedMap")
            if (lastObj != null) {
                val keys = lastObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toLongOrNull() ?: continue
                    lastMap[id] = lastObj.optLong(k, 0L)
                }
            }
            val customList = mutableListOf<Long>()
            val customArr = root.optJSONArray("customOrder")
            if (customArr != null) {
                for (i in 0 until customArr.length()) {
                    customList.add(customArr.optLong(i))
                }
            }
            _state.value = RojSourceOrderState(
                sortMode = mode,
                lastOpenedMap = lastMap,
                customOrder = customList,
            )
            persist()
        }
    }

    private fun persist() {
        val file = storageFile ?: return
        runCatching {
            val payload = exportJsonString()
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(payload)
            if (!tmp.renameTo(file)) {
                file.writeText(payload)
                tmp.delete()
            }
        }
    }
}
