// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.net.Uri
import android.util.Base64
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojJsonCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * ROJ v11.0.0 — Next-Gen Smart Categories Store.
 *
 * Powers 3 optional, backup-synced library upgrades:
 * 1. Source -> Default Category auto-mapping (single tap Heart auto-saves; long-press Heart opens manual dialog).
 * 2. Sub-Categories / Genres inside any Category (manual assignment OR automatic tag-matching rules).
 * 3. Custom Background Image per Category or Sub-Category with opacity, dim overlay, and blur controls.
 */
data class RojSubCategory(
    val id: String,
    val parentCategoryId: Long,
    val name: String,
    val autoTags: List<String> = emptyList(),
    val order: Int = 0,
)

data class RojCategoryBackground(
    val targetKey: String, // "cat_<categoryId>" or "sub_<subCategoryId>"
    val imageFileName: String,
    val opacity: Float = 0.35f,
    val dimAlpha: Float = 0.35f,
    val blurDp: Float = 0f,
)

data class RojSmartCategoryState(
    val autoSourceCategoryEnabled: Boolean = true,
    val showSubCategoryBar: Boolean = true,
    val showCategoryBackgrounds: Boolean = true,
    val sourceCategoryMap: Map<Long, Long> = emptyMap(), // sourceId -> categoryId
    val sourceNames: Map<Long, String> = emptyMap(),
    val subCategories: List<RojSubCategory> = emptyList(),
    val manualMangaSubCategories: Map<Long, Set<String>> = emptyMap(), // mangaId -> set of subCategoryIds
    val backgrounds: Map<String, RojCategoryBackground> = emptyMap(), // targetKey -> bg
)

object RojSmartCategoryStore {

    private const val FILE_NAME = "roj_smart_categories.json"
    private const val BG_DIR_NAME = "roj_category_bgs"

    @Volatile
    private var rootDir: File? = null

    private val _state = MutableStateFlow(RojSmartCategoryState())
    val state: StateFlow<RojSmartCategoryState> = _state.asStateFlow()

    fun init(context: Context) {
        val dir = context.applicationContext.filesDir
        if (rootDir?.absolutePath == dir.absolutePath) return
        initWithDir(dir)
    }

    fun initWithDir(dir: File) {
        synchronized(this) {
            dir.mkdirs()
            rootDir = dir
            val f = File(dir, FILE_NAME)
            if (f.exists()) {
                val raw = runCatching { f.readText(StandardCharsets.UTF_8) }.getOrNull()
                if (!raw.isNullOrBlank()) importJsonString(raw, includeEmbeddedImages = false)
            }
        }
    }

    fun resetForTests() {
        synchronized(this) {
            rootDir = null
            _state.value = RojSmartCategoryState()
        }
    }

    fun bgDir(): File? = rootDir?.let { File(it, BG_DIR_NAME).apply { mkdirs() } }

    fun backgroundFileFor(targetKey: String): File? {
        val bg = _state.value.backgrounds[targetKey] ?: return null
        val dir = bgDir() ?: return null
        val f = File(dir, bg.imageFileName)
        return if (f.exists()) f else null
    }

    fun categoryBgKey(categoryId: Long): String = "cat_$categoryId"
    fun subCategoryBgKey(subCategoryId: String): String = "sub_$subCategoryId"

    fun setOptions(
        autoSourceCategoryEnabled: Boolean? = null,
        showSubCategoryBar: Boolean? = null,
        showCategoryBackgrounds: Boolean? = null,
    ) {
        synchronized(this) {
            val cur = _state.value
            _state.value = cur.copy(
                autoSourceCategoryEnabled = autoSourceCategoryEnabled ?: cur.autoSourceCategoryEnabled,
                showSubCategoryBar = showSubCategoryBar ?: cur.showSubCategoryBar,
                showCategoryBackgrounds = showCategoryBackgrounds ?: cur.showCategoryBackgrounds,
            )
            persistLocked()
        }
    }

    fun setSourceCategoryMapping(sourceId: Long, sourceName: String, categoryId: Long?) {
        synchronized(this) {
            val cur = _state.value
            val nextMap = LinkedHashMap(cur.sourceCategoryMap)
            val nextNames = LinkedHashMap(cur.sourceNames)
            if (categoryId == null) {
                nextMap.remove(sourceId)
            } else {
                nextMap[sourceId] = categoryId
                if (sourceName.isNotBlank()) nextNames[sourceId] = sourceName
            }
            _state.value = cur.copy(sourceCategoryMap = nextMap, sourceNames = nextNames)
            persistLocked()
        }
    }

    fun resolveAutoCategoryForSource(sourceId: Long): Long? {
        val s = _state.value
        if (!s.autoSourceCategoryEnabled) return null
        return s.sourceCategoryMap[sourceId]
    }

    fun addOrUpdateSubCategory(
        parentCategoryId: Long,
        name: String,
        autoTags: List<String>,
        existingId: String? = null,
    ): RojSubCategory {
        synchronized(this) {
            val cur = _state.value
            val cleanTags = autoTags.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
            val id = existingId?.takeIf { it.isNotBlank() } ?: "sub_${System.currentTimeMillis()}_${cur.subCategories.size}"
            val item = RojSubCategory(
                id = id,
                parentCategoryId = parentCategoryId,
                name = name.trim(),
                autoTags = cleanTags,
                order = cur.subCategories.firstOrNull { it.id == id }?.order ?: cur.subCategories.size,
            )
            val next = cur.subCategories.filterNot { it.id == id } + item
            _state.value = cur.copy(subCategories = next.sortedBy { it.order })
            persistLocked()
            return item
        }
    }

    @Synchronized
    fun moveSub(id:String, delta:Int) {
        val cur=_state.value
        val list=cur.subCategories.sortedBy { it.order }.toMutableList()
        val i=list.indexOfFirst { it.id==id }
        if(i<0) return
        val indexes=list.indices.filter { list[it].parentCategoryId==list[i].parentCategoryId }
        val other=indexes.getOrNull(indexes.indexOf(i)+delta) ?: return
        java.util.Collections.swap(list,i,other)
        _state.value=cur.copy(subCategories=list.mapIndexed { ix,sub -> sub.copy(order=ix) })
        persistLocked()
    }

    fun deleteSubCategory(subCategoryId: String) {
        synchronized(this) {
            val cur = _state.value
            val nextSubs = cur.subCategories.filterNot { it.id == subCategoryId }
            val nextManual = cur.manualMangaSubCategories.mapValues { (_, set) -> set - subCategoryId }
                .filterValues { it.isNotEmpty() }
            val nextBgs = cur.backgrounds - subCategoryBgKey(subCategoryId)
            _state.value = cur.copy(
                subCategories = nextSubs,
                manualMangaSubCategories = nextManual,
                backgrounds = nextBgs,
            )
            persistLocked()
        }
    }

    fun toggleMangaManualSubCategory(mangaId: Long, subCategoryId: String) {
        synchronized(this) {
            val cur = _state.value
            val nextManual = LinkedHashMap(cur.manualMangaSubCategories)
            val existing = nextManual[mangaId].orEmpty()
            val updated = if (subCategoryId in existing) existing - subCategoryId else existing + subCategoryId
            if (updated.isEmpty()) nextManual.remove(mangaId) else nextManual[mangaId] = updated
            _state.value = cur.copy(manualMangaSubCategories = nextManual)
            persistLocked()
        }
    }

    fun subCategoriesFor(parentCategoryId: Long): List<RojSubCategory> =
        _state.value.subCategories.filter { it.parentCategoryId == parentCategoryId }.sortedBy { it.order }

    /**
     * Pure-JVM matching engine: returns true if a manga belongs to `sub` either by manual
     * assignment OR by automatic genre/tag rule matching (case-insensitive, supports Arabic & English).
     */
    fun matchesSubCategory(
        sub: RojSubCategory,
        mangaId: Long,
        mangaGenres: List<String>?,
    ): Boolean {
        val manual = _state.value.manualMangaSubCategories[mangaId]
        if (manual != null && sub.id in manual) return true
        if (sub.autoTags.isEmpty() || mangaGenres.isNullOrEmpty()) return false
        val normalizedGenres = mangaGenres.map { it.trim().lowercase() }
        return sub.autoTags.any { rule ->
            val needle = rule.trim().lowercase()
            needle.isNotBlank() && normalizedGenres.any { g -> g == needle || g.contains(needle) }
        }
    }

    fun saveBackgroundFromUri(
        context: Context,
        targetKey: String,
        uri: Uri,
        opacity: Float = 0.35f,
        dimAlpha: Float = 0.35f,
        blurDp: Float = 0f,
    ): Boolean {
        init(context)
        val dir = bgDir() ?: return false
        val fileName = "${targetKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.img"
        val dest = File(dir, fileName)
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Cannot open URI")
        }.isSuccess
        if (!ok) return false
        synchronized(this) {
            val cur = _state.value
            val prev = cur.backgrounds[targetKey]
            val bg = RojCategoryBackground(
                targetKey = targetKey,
                imageFileName = fileName,
                opacity = (prev?.opacity ?: opacity).coerceIn(0.05f, 1.0f),
                dimAlpha = (prev?.dimAlpha ?: dimAlpha).coerceIn(0.0f, 0.85f),
                blurDp = (prev?.blurDp ?: blurDp).coerceIn(0f, 24f),
            )
            _state.value = cur.copy(backgrounds = cur.backgrounds + (targetKey to bg))
            persistLocked()
        }
        return true
    }

    fun updateBackgroundStyle(
        targetKey: String,
        opacity: Float? = null,
        dimAlpha: Float? = null,
        blurDp: Float? = null,
    ) {
        synchronized(this) {
            val cur = _state.value
            val prev = cur.backgrounds[targetKey] ?: return
            val updated = prev.copy(
                opacity = (opacity ?: prev.opacity).coerceIn(0.05f, 1.0f),
                dimAlpha = (dimAlpha ?: prev.dimAlpha).coerceIn(0.0f, 0.85f),
                blurDp = (blurDp ?: prev.blurDp).coerceIn(0f, 24f),
            )
            _state.value = cur.copy(backgrounds = cur.backgrounds + (targetKey to updated))
            persistLocked()
        }
    }

    fun removeBackground(targetKey: String) {
        synchronized(this) {
            val cur = _state.value
            val prev = cur.backgrounds[targetKey]
            if (prev != null) {
                bgDir()?.let { runCatching { File(it, prev.imageFileName).delete() } }
            }
            _state.value = cur.copy(backgrounds = cur.backgrounds - targetKey)
            persistLocked()
        }
    }

    private fun persistLocked() {
        val dir = rootDir ?: return
        runCatching {
            File(dir, FILE_NAME).writeText(exportJsonString(includeEmbeddedImages = false), StandardCharsets.UTF_8)
        }
    }

    fun exportJsonString(includeEmbeddedImages: Boolean = true): String {
        val s = _state.value
        val bgList = s.backgrounds.values.map { bg ->
            val m = LinkedHashMap<String, Any?>()
            m["targetKey"] = bg.targetKey
            m["imageFileName"] = bg.imageFileName
            m["opacity"] = bg.opacity.toDouble()
            m["dimAlpha"] = bg.dimAlpha.toDouble()
            m["blurDp"] = bg.blurDp.toDouble()
            if (includeEmbeddedImages) {
                val f = bgDir()?.let { File(it, bg.imageFileName) }
                if (f != null && f.exists() && f.length() <= 3_500_000L) {
                    runCatching {
                        m["imageBase64"] = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                    }
                }
            }
            m
        }

        val payload = mapOf(
            "autoSourceCategoryEnabled" to s.autoSourceCategoryEnabled,
            "showSubCategoryBar" to s.showSubCategoryBar,
            "showCategoryBackgrounds" to s.showCategoryBackgrounds,
            "sourceCategoryMap" to s.sourceCategoryMap.mapKeys { it.key.toString() },
            "sourceNames" to s.sourceNames.mapKeys { it.key.toString() },
            "subCategories" to s.subCategories.map {
                mapOf(
                    "id" to it.id,
                    "parentCategoryId" to it.parentCategoryId,
                    "name" to it.name,
                    "autoTags" to it.autoTags,
                    "order" to it.order,
                )
            },
            "manualMangaSubCategories" to s.manualMangaSubCategories
                .mapKeys { it.key.toString() }
                .mapValues { it.value.toList() },
            "backgrounds" to bgList,
        )
        return RojJsonCodec.encode(payload)
    }

    @Suppress("UNCHECKED_CAST")
    fun importJsonString(raw: String, includeEmbeddedImages: Boolean = true) {
        val map = RojJsonCodec.parseObject(raw) ?: return
        synchronized(this) {
            val srcMap = LinkedHashMap<Long, Long>()
            (map["sourceCategoryMap"] as? Map<String, Any?>)?.forEach { (k, v) ->
                val sid = k.toLongOrNull()
                val cid = (v as? Number)?.toLong()
                if (sid != null && cid != null) srcMap[sid] = cid
            }

            val srcNames = LinkedHashMap<Long, String>()
            (map["sourceNames"] as? Map<String, Any?>)?.forEach { (k, v) ->
                val sid = k.toLongOrNull()
                val name = v?.toString().orEmpty()
                if (sid != null && name.isNotBlank()) srcNames[sid] = name
            }

            val subs = (map["subCategories"] as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<String, Any?> ?: return@mapNotNull null
                val id = m["id"]?.toString()?.trim().orEmpty()
                val name = m["name"]?.toString()?.trim().orEmpty()
                val parentId = (m["parentCategoryId"] as? Number)?.toLong() ?: return@mapNotNull null
                if (id.isBlank() || name.isBlank()) return@mapNotNull null
                val tags = (m["autoTags"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf { t -> t.isNotBlank() } }.orEmpty()
                RojSubCategory(
                    id = id,
                    parentCategoryId = parentId,
                    name = name,
                    autoTags = tags,
                    order = (m["order"] as? Number)?.toInt() ?: 0,
                )
            } ?: emptyList()

            val manualMap = LinkedHashMap<Long, Set<String>>()
            (map["manualMangaSubCategories"] as? Map<String, Any?>)?.forEach { (k, v) ->
                val mid = k.toLongOrNull() ?: return@forEach
                val set = (v as? List<*>)?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }?.toSet().orEmpty()
                if (set.isNotEmpty()) manualMap[mid] = set
            }

            val bgs = LinkedHashMap<String, RojCategoryBackground>()
            (map["backgrounds"] as? List<*>)?.forEach { entry ->
                val m = entry as? Map<String, Any?> ?: return@forEach
                val key = m["targetKey"]?.toString()?.trim().orEmpty()
                val fname = m["imageFileName"]?.toString()?.trim().orEmpty()
                if (key.isBlank() || fname.isBlank()) return@forEach
                if (includeEmbeddedImages) {
                    val b64 = m["imageBase64"]?.toString().orEmpty()
                    if (b64.isNotBlank()) {
                        bgDir()?.let { dir ->
                            runCatching {
                                File(dir, fname).writeBytes(Base64.decode(b64, Base64.DEFAULT))
                            }
                        }
                    }
                }
                bgs[key] = RojCategoryBackground(
                    targetKey = key,
                    imageFileName = fname,
                    opacity = ((m["opacity"] as? Number)?.toFloat() ?: 0.35f).coerceIn(0.05f, 1.0f),
                    dimAlpha = ((m["dimAlpha"] as? Number)?.toFloat() ?: 0.35f).coerceIn(0.0f, 0.85f),
                    blurDp = ((m["blurDp"] as? Number)?.toFloat() ?: 0f).coerceIn(0f, 24f),
                )
            }

            _state.value = RojSmartCategoryState(
                autoSourceCategoryEnabled = (map["autoSourceCategoryEnabled"] as? Boolean) ?: true,
                showSubCategoryBar = (map["showSubCategoryBar"] as? Boolean) ?: true,
                showCategoryBackgrounds = (map["showCategoryBackgrounds"] as? Boolean) ?: true,
                sourceCategoryMap = srcMap,
                sourceNames = srcNames,
                subCategories = subs.sortedBy { it.order },
                manualMangaSubCategories = manualMap,
                backgrounds = bgs,
            )
            persistLocked()
        }
    }
}
