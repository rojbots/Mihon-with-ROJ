// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojJsonCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

data class RojFilterPreset(
    val id: String,
    val sourceKey: String,
    val name: String,
    val createdAtMs: Long,
    val values: Map<String, Any?>,
    val cover:String="",
    val opacity:Float=0.85f,
    val options:Map<String,String> = emptyMap(),
)

/**
 * ROJ v13.0.0 — Per-Source Saved Filter Presets Store.
 *
 * Saves and restores complete SourceFilterDialog state (Text, CheckBox, TriState, Select, Sort,
 * and nested Filter.Group items) scoped to each source (`sourceId` or `sourceName`).
 */
object RojFilterPresetStore {

    private var storeFile: File? = null

    private val _presetsBySource = MutableStateFlow<Map<String, List<RojFilterPreset>>>(emptyMap())
    val presetsBySource: StateFlow<Map<String, List<RojFilterPreset>>> = _presetsBySource.asStateFlow()

    fun init(context: Context) {
        val f = File(context.applicationContext.filesDir, "roj_filter_presets.json")
        if (storeFile?.absolutePath == f.absolutePath) return
        initWithFile(f)
    }

    fun initWithFile(file: File) {
        synchronized(this) {
            storeFile = file
            if (!file.exists()) return
            val raw = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull() ?: return
            importJsonString(raw)
        }
    }

    fun resetForTests() {
        synchronized(this) {
            storeFile = null
            _presetsBySource.value = emptyMap()
        }
    }

    fun sourceKey(sourceId: Long, sourceName: String): String {
        return if (sourceId > 0L) "src_$sourceId" else "name_${sourceName.trim().lowercase()}"
    }

    fun presetsFor(sourceKey: String): List<RojFilterPreset> {
        return _presetsBySource.value[sourceKey].orEmpty()
    }

    fun savePreset(
        sourceKey: String,
        name: String,
        filters: FilterList,
        nowMs: Long = System.currentTimeMillis(),
    ): RojFilterPreset {
        val cleanName = name.trim().ifBlank { "Preset" }
        val captured = captureFromFilters(filters)
        synchronized(this) {
            val existing = _presetsBySource.value[sourceKey].orEmpty().toMutableList()
            val existingIdx = existing.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
            val preset = RojFilterPreset(
                id = if (existingIdx >= 0) existing[existingIdx].id else UUID.randomUUID().toString(),
                sourceKey = sourceKey,
                name = cleanName,
                createdAtMs = nowMs,
                values = captured,
            )
            if (existingIdx >= 0) {
                existing[existingIdx] = preset
            } else {
                existing.add(0, preset)
            }
            val next = LinkedHashMap(_presetsBySource.value)
            next[sourceKey] = existing
            _presetsBySource.value = next
            persistLocked()
            return preset
        }
    }

    @Synchronized
    fun putCard(src:String, previous:RojFilterPreset?, name:String, cover:String, alpha:Float,
        filters:FilterList, replaceValues:Boolean):RojFilterPreset {
        val card = RojFilterPreset(previous?.id ?: UUID.randomUUID().toString(), src,name.trim(),previous?.createdAtMs ?: System.currentTimeMillis(),
            if(previous!=null && !replaceValues) previous.values else captureFromFilters(filters),
            cover,alpha,if(previous!=null && !replaceValues) previous.options else choices(filters))
        val list=presetsFor(src).toMutableList()
        val index=list.indexOfFirst { it.id==card.id }
        if(index<0) list.add(0,card) else list[index]=card
        _presetsBySource.value=_presetsBySource.value+(src to list)
        persistLocked()
        return card
    }

    private fun choices(filters:FilterList):Map<String,String> {
        val result=mutableMapOf<String,String>()
        fun visit(items:List<*>,prefix:String) {
            items.forEachIndexed { index,item ->
                val f=item as? Filter<*> ?: return@forEachIndexed
                val key=prefix+index+":"+f.name
                when(f) {
                    is Filter.Group<*> -> visit(f.state,key+"/")
                    is Filter.TriState -> result[key]="@tri"
                    is Filter.Sort -> f.state?.index?.let { f.values.getOrNull(it)?.let { v -> result[key]=v } }
                    is Filter.Select<*> -> f.values.getOrNull(f.state)?.let { result[key]=it.toString() }
                    else -> Unit
                }
            }
        }
        visit(filters.list,"")
        return result
    }

    // Cross-source selections use group path and option label, never another extension's index.
    fun compatible(card:RojFilterPreset,filters:FilterList):Map<String,Any?> {
        val out=mutableMapOf<String,Any?>()
        fun path(k:String)=k.split('/').joinToString("/") { it.substringAfter(':').trim().lowercase() }
        val saved=card.values.keys.groupBy { path(it) }
        val dest=mutableListOf<Pair<String,Filter<*>>>()
        fun visit(items:List<*>,prefix:String) {
            items.forEachIndexed { i,v ->
                val f=v as? Filter<*> ?: return@forEachIndexed
                val k=prefix+i+":"+f.name
                if(f is Filter.Group<*>) visit(f.state,k+"/") else dest.add(k to f)
            }
        }
        visit(filters.list,"")
        for ((k,f) in dest) {
            if(f.name.isBlank() || dest.count { path(it.first)==path(k) }!=1) continue
            val old=saved[path(k)]?.singleOrNull() ?: continue
            val value=card.values[old] ?: continue
            val option=card.options[old]
            when(f) {
                is Filter.Text -> if(value is String) out[k]=value
                is Filter.CheckBox -> if(value is Boolean) out[k]=value
                is Filter.TriState -> if(value is Number && value.toInt() in 0..2 && option=="@tri") out[k]=value
                is Filter.Select<*> -> if(value is Number && option!=null && option!="@tri")
                    f.values.indices.singleOrNull { f.values[it].toString().equals(option,true) }?.let { out[k]=it }
                is Filter.Sort -> if(value is Map<*,*> && option!=null)
                    f.values.indices.singleOrNull { f.values[it].equals(option,true) }?.let {
                        out[k]=mapOf("index" to it,"ascending" to value["ascending"])
                    }
                else -> Unit
            }
        }
        return out
    }

    fun deletePreset(sourceKey: String, presetId: String) {
        synchronized(this) {
            val existing = _presetsBySource.value[sourceKey].orEmpty()
            val updated = existing.filterNot { it.id == presetId }
            val next = LinkedHashMap(_presetsBySource.value)
            if (updated.isEmpty()) {
                next.remove(sourceKey)
            } else {
                next[sourceKey] = updated
            }
            _presetsBySource.value = next
            persistLocked()
        }
    }

    fun captureFromFilters(filters: FilterList): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        captureList(filters.list, prefix = "", out = out)
        return out
    }

    private fun captureList(items: List<*>, prefix: String, out: MutableMap<String, Any?>) {
        items.forEachIndexed { idx, raw ->
            val filter = raw as? Filter<*> ?: return@forEachIndexed
            val key = "${prefix}${idx}:${filter.name}"
            when (filter) {
                is Filter.Text -> out[key] = filter.state
                is Filter.CheckBox -> out[key] = filter.state
                is Filter.TriState -> out[key] = filter.state
                is Filter.Select<*> -> out[key] = filter.state
                is Filter.Sort -> {
                    val sel = filter.state
                    if (sel != null) {
                        out[key] = mapOf("index" to sel.index, "ascending" to sel.ascending)
                    }
                }
                is Filter.Group<*> -> captureList(filter.state, prefix = "$key/", out = out)
                else -> {}
            }
        }
    }

    fun applyToFilters(filters: FilterList, values: Map<String, Any?>) {
        applyList(filters.list, prefix = "", values = values)
    }

    @Suppress("UNCHECKED_CAST")
    private fun applyList(items: List<*>, prefix: String, values: Map<String, Any?>) {
        items.forEachIndexed { idx, raw ->
            val filter = raw as? Filter<*> ?: return@forEachIndexed
            val key = "${prefix}${idx}:${filter.name}"
            when (filter) {
                is Filter.Text -> {
                    val v = values[key]
                    if (v != null) filter.state = v.toString()
                }
                is Filter.CheckBox -> {
                    val v = values[key] as? Boolean
                    if (v != null) filter.state = v
                }
                is Filter.TriState -> {
                    val v = (values[key] as? Number)?.toInt()
                    if (v != null) filter.state = v
                }
                is Filter.Select<*> -> {
                    val v = (values[key] as? Number)?.toInt()
                    if (v != null && v in filter.values.indices) filter.state = v
                }
                is Filter.Sort -> {
                    val m = values[key] as? Map<String, Any?>
                    val selIdx = (m?.get("index") as? Number)?.toInt()
                    val asc = m?.get("ascending") as? Boolean
                    if (selIdx != null && asc != null && selIdx in filter.values.indices) {
                        filter.state = Filter.Sort.Selection(index = selIdx, ascending = asc)
                    }
                }
                is Filter.Group<*> -> applyList(filter.state, prefix = "$key/", values = values)
                else -> {}
            }
        }
    }

    private fun persistLocked() {
        val f = storeFile ?: return
        val tmp = File(f.parentFile, f.name+".tmp")
        tmp.writeText(exportJsonString(),StandardCharsets.UTF_8)
        check(tmp.renameTo(f))
    }

    fun exportJsonString(): String {
        val sourcesMap = LinkedHashMap<String, Any?>()
        _presetsBySource.value.forEach { (srcKey, list) ->
            sourcesMap[srcKey] = list.map { p ->
                mapOf(
                    "id" to p.id,
                    "sourceKey" to p.sourceKey,
                    "name" to p.name,
                    "createdAtMs" to p.createdAtMs,
                    "values" to p.values,
                    "cover" to p.cover, "opacity" to p.opacity, "options" to p.options,
                )
            }
        }
        return RojJsonCodec.encode(mapOf("presetsBySource" to sourcesMap))
    }

    @Suppress("UNCHECKED_CAST")
    fun importJsonString(raw: String) {
        val root = RojJsonCodec.parseObject(raw) ?: return
        val bySrc = root["presetsBySource"] as? Map<String, Any?> ?: return
        synchronized(this) {
            val next = LinkedHashMap<String, List<RojFilterPreset>>()
            bySrc.forEach { (srcKey, listRaw) ->
                val list = (listRaw as? List<*>)?.mapNotNull { entry ->
                    val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                    val id = m["id"]?.toString()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    val name = m["name"]?.toString().orEmpty()
                    val cover = m["cover"]?.toString().orEmpty().takeIf { it.length < 250000 }.orEmpty()
                    if (name.isBlank() && cover.isEmpty()) return@mapNotNull null
                    val created = (m["createdAtMs"] as? Number)?.toLong() ?: 0L
                    val vals = (m["values"] as? Map<String, Any?>) ?: emptyMap()
                    RojFilterPreset(
                        id = id,
                        sourceKey = srcKey,
                        name = name,
                        createdAtMs = created,
                        values = vals,
                        cover = cover,
                        opacity = (m["opacity"] as? Number)?.toFloat()?.coerceIn(0.1f,1f) ?: 0.85f,
                        options = (m["options"] as? Map<*,*>)?.entries?.associate { it.key.toString() to it.value.toString() }.orEmpty(),
                    )
                }.orEmpty()
                if (list.isNotEmpty()) {
                    next[srcKey] = list
                }
            }
            _presetsBySource.value = next
        }
    }
}
