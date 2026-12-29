// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

data class RojBubbleState(
    val id: Int,
    val bounds: RectF,
    val displayBounds: RectF,
    val originalText: String,
    val translatedText: String = "",
    val isTranslated: Boolean = false,
    val customFontScale: Float = 1.0f,
    val manualOverride: Boolean = false,
    val engineUsed: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val customTextColor: Int? = null,
    val customBgColor: Int? = null,
    val customShape: String = "AUTO",
    val customFontStyle: String? = null,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val cleanOnly: Boolean = false,
    val rotation: Float = 0f,
    val widthScale: Float = 1f,
    val heightScale: Float = 1f,
    val repairScale: Int = 100,
    val paintMarks: String = "",
    val locked: Boolean = false,
    val isFreeText: Boolean = false,
    val lineRects: List<RectF> = emptyList(),
    val regionType: String = RojRegionType.ENGLISH_DIALOGUE.name,
    val ocrConfidence: Float = 1.0f,
    val isUncertain: Boolean = false,
    val bgType: String = "UNIFORM_WHITE",
) {
    fun resolvedRegionType(): RojRegionType =
        runCatching { RojRegionType.valueOf(regionType) }.getOrDefault(RojRegionType.ENGLISH_DIALOGUE)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("bl", bounds.left.toDouble())
        put("bt", bounds.top.toDouble())
        put("br", bounds.right.toDouble())
        put("bb", bounds.bottom.toDouble())
        put("dl", displayBounds.left.toDouble())
        put("dt", displayBounds.top.toDouble())
        put("dr", displayBounds.right.toDouble())
        put("db", displayBounds.bottom.toDouble())
        put("orig", originalText)
        put("trans", translatedText)
        put("active", isTranslated)
        put("scale", customFontScale.toDouble())
        put("manual", manualOverride)
        put("engine", engineUsed)
        put("ts", updatedAt)
        if (customTextColor != null) put("tc", customTextColor)
        if (customBgColor != null) put("bc", customBgColor)
        put("shape", customShape)
        if (customFontStyle != null) put("fstyle", customFontStyle)
        put("ox", offsetX.toDouble())
        put("oy", offsetY.toDouble())
        put("cleanOnly", cleanOnly)
        put("rotation", rotation.toDouble())
        put("widthScale", widthScale.toDouble())
        put("heightScale", heightScale.toDouble())
        put("repairScale", repairScale)
        put("paintMarks", paintMarks)
        put("locked", locked)
        put("free", isFreeText)
        put("rtype", regionType)
        put("oconf", ocrConfidence.toDouble())
        put("uncertain", isUncertain)
        put("bgt", bgType)
        if (lineRects.isNotEmpty()) {
            val lArr = JSONArray()
            lineRects.forEach { lr ->
                lArr.put(JSONArray().put(lr.left.toDouble()).put(lr.top.toDouble()).put(lr.right.toDouble()).put(lr.bottom.toDouble()))
            }
            put("lines", lArr)
        }
    }

    companion object {
        fun fromJson(o: JSONObject): RojBubbleState = RojBubbleState(
            id = o.optInt("id", 0),
            bounds = RectF(
                o.optDouble("bl", 0.0).toFloat(),
                o.optDouble("bt", 0.0).toFloat(),
                o.optDouble("br", 0.0).toFloat(),
                o.optDouble("bb", 0.0).toFloat(),
            ),
            displayBounds = RectF(
                o.optDouble("dl", o.optDouble("bl", 0.0)).toFloat(),
                o.optDouble("dt", o.optDouble("bt", 0.0)).toFloat(),
                o.optDouble("dr", o.optDouble("br", 0.0)).toFloat(),
                o.optDouble("db", o.optDouble("bb", 0.0)).toFloat(),
            ),
            originalText = o.optString("orig", ""),
            translatedText = o.optString("trans", ""),
            isTranslated = o.optBoolean("active", false),
            customFontScale = o.optDouble("scale", 1.0).toFloat().coerceIn(0.6f, 1.8f),
            manualOverride = o.optBoolean("manual", false),
            engineUsed = o.optString("engine", ""),
            updatedAt = o.optLong("ts", System.currentTimeMillis()),
            customTextColor = if (o.has("tc")) o.optInt("tc") else null,
            customBgColor = if (o.has("bc")) o.optInt("bc") else null,
            customShape = o.optString("shape", "AUTO"),
            customFontStyle = if (o.has("fstyle")) o.optString("fstyle") else null,
            offsetX = o.optDouble("ox", 0.0).toFloat(),
            offsetY = o.optDouble("oy", 0.0).toFloat(),
            cleanOnly = o.optBoolean("cleanOnly", false),
            rotation = o.optDouble("rotation", 0.0).toFloat(),
            widthScale = o.optDouble("widthScale", 1.0).toFloat(),
            heightScale = o.optDouble("heightScale", 1.0).toFloat(),
            repairScale = o.optInt("repairScale",100).coerceIn(0,180),
            paintMarks = o.optString("paintMarks", ""),
            locked = o.optBoolean("locked", false),
            isFreeText = o.optBoolean("free", false),
            regionType = o.optString("rtype", RojRegionType.ENGLISH_DIALOGUE.name),
            ocrConfidence = o.optDouble("oconf", 1.0).toFloat().coerceIn(0f, 1f),
            isUncertain = o.optBoolean("uncertain", false),
            bgType = o.optString("bgt", "UNIFORM_WHITE"),
            lineRects = run {
                val arr = o.optJSONArray("lines") ?: return@run emptyList()
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val a = arr.optJSONArray(i) ?: continue
                        if (a.length() >= 4) {
                            add(RectF().apply {
                                left = a.optDouble(0, 0.0).toFloat()
                                top = a.optDouble(1, 0.0).toFloat()
                                right = a.optDouble(2, 0.0).toFloat()
                                bottom = a.optDouble(3, 0.0).toFloat()
                            })
                        }
                    }
                }
            },
        )
    }
}

data class RojPageState(
    val pageKey: String,
    val chapterKey: String,
    val imageWidth: Int,
    val imageHeight: Int,
    val bubbles: List<RojBubbleState>,
    val outputLanguage: String = app.harf.HarfApp.app?.s("translation_target","ar") ?: "ar",
    val previewName: String = "baked.png",
    val fullScan: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun hasAnyTranslated(): Boolean = bubbles.any { it.isTranslated && (it.cleanOnly || it.translatedText.isNotBlank()) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("pageKey", pageKey)
        put("target", outputLanguage)
        put("preview", previewName)
        put("scan", fullScan)
        put("chapterKey", chapterKey)
        put("w", imageWidth)
        put("h", imageHeight)
        put("ts", updatedAt)
        val arr = JSONArray()
        bubbles.forEach { arr.put(it.toJson()) }
        put("bubbles", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): RojPageState {
            val arr = o.optJSONArray("bubbles") ?: JSONArray()
            val list = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(RojBubbleState.fromJson(it)) }
                }
            }
            return RojPageState(
                pageKey = o.optString("pageKey", ""),
                outputLanguage = o.optString("target","ar"),
                previewName = o.optString("preview", "baked.png").substringAfterLast('/'),
                fullScan = o.optString("scan", ""),
                chapterKey = o.optString("chapterKey", ""),
                imageWidth = o.optInt("w", 0),
                imageHeight = o.optInt("h", 0),
                bubbles = list,
                updatedAt = o.optLong("ts", System.currentTimeMillis()),
            )
        }
    }
}

data class RojCacheStats(
    val pageCount: Int,
    val totalBytes: Long,
)

/**
 * Persistent & retention-aware local cache for translated manga pages and bubble states.
 * Supports: PAGE_EXIT, CHAPTER_EXIT, ONE_DAY, SEVEN_DAYS, THIRTY_DAYS, FOREVER.
 */
object RojPageCache {
    private val memoryStates = ConcurrentHashMap<String, RojPageState>()
    private var rootDir: File? = null

    fun init(context: Context) {
        if (rootDir == null) {
            rootDir = File(context.applicationContext.filesDir, "roj_translated_pages").apply {
                if (!exists()) mkdirs()
            }
        }
    }

    private fun dir(context: Context? = null): File {
        rootDir?.let { return it }
        if (context != null) init(context)
        return rootDir ?: error("RojPageCache not initialized")
    }

    private fun language() = app.harf.HarfApp.app?.s("translation_target","ar") ?: "ar"
    private fun slot(key: String, lang: String = language()) = if (lang == "ar") key else "lang-" + lang + "-" + key
    private var lastPrune = 0L
    @Volatile private var hot: Pair<String, Bitmap>? = null

    private fun safeName(pageKey: String): String =
        pageKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    private fun pageDir(pageKey: String, context: Context? = null): File =
        File(dir(context), safeName(slot(pageKey)))

    fun getState(pageKey: String, context: Context? = null): RojPageState? {
        memoryStates[slot(pageKey)]?.let { state ->
            if (!isExpired(state.updatedAt)) return state
            deletePage(pageKey, context)
            return null
        }
        val metaFile = File(pageDir(pageKey, context), "meta.json")
        if (!metaFile.exists()) return null
        return try {
            val state = RojPageState.fromJson(JSONObject(metaFile.readText(Charsets.UTF_8)))
            if (isExpired(state.updatedAt)) {
                deletePage(pageKey, context)
                null
            } else {
                memoryStates[slot(pageKey)] = state
                state
            }
        } catch (_: Exception) {
            null
        }
    }

    private val ephemeral = ConcurrentHashMap<String, ByteArray>()

    @Synchronized
    fun saveState(state: RojPageState, bakedBitmap: Bitmap? = null, context: Context? = null) {
        check(state.outputLanguage == language()) { "Translation language changed" }
        val key = state.pageKey
        val current = memoryStates[slot(key)]
        val now = System.currentTimeMillis()
        val active = state.hasAnyTranslated()
        if (RojTranslatorPreferences.config.value.cacheRetention == RojCacheRetention.PAGE_EXIT) {
            if (!active) ephemeral.remove(slot(key))
            else if (bakedBitmap != null) {
                val output = java.io.ByteArrayOutputStream()
                check(bakedBitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                ephemeral[slot(key)] = output.toByteArray()
            }
            memoryStates[slot(key)] = state.copy(updatedAt = now)
            return
        }
        val folder = pageDir(key, context).apply { mkdirs() }
        val previous = current?.previewName ?: "baked.png"
        val name = if (active && bakedBitmap != null) "preview-" + java.util.UUID.randomUUID() + ".png" else previous
        val updated = state.copy(updatedAt = now, previewName = name)
        if (name != previous) {
            FileOutputStream(File(folder, name)).use { output ->
                check(requireNotNull(bakedBitmap).compress(Bitmap.CompressFormat.PNG, 100, output))
                output.fd.sync()
            }
        }
        val meta = android.util.AtomicFile(File(folder, "meta.json"))
        val writer = meta.startWrite()
        try {
            writer.write(updated.toJson().toString().toByteArray())
            meta.finishWrite(writer)
        } catch (e: Throwable) {
            meta.failWrite(writer)
            throw e
        }
        if (name != previous) {
            hot = null
            if (bakedBitmap != null && bakedBitmap.allocationByteCount <= 12*1024*1024) {
                hot = name to bakedBitmap.copy(Bitmap.Config.ARGB_8888,false)
            }
        }
        memoryStates[slot(key)] = updated
        if (updated.bubbles.any { it.manualOverride }) File(folder, "edited").createNewFile()
        folder.listFiles()?.filter { it.extension == "png" && (!active || it.name != name) }?.forEach { it.delete() }
        ephemeral.remove(slot(key))
        val capMb = RojTranslatorPreferences.config.value.cacheMaxSizeMb.coerceIn(50, 500)
        if (now-lastPrune !in 0L..15000L) {
            lastPrune = now
            enforceLruBudget(capMb.toLong() * 1024L * 1024L, context)
        }
    }

    fun hasPreview(key: String, context: Context): Boolean {
        val state = getState(key, context) ?: return false
        return state.hasAnyTranslated() && (ephemeral.containsKey(slot(key)) || File(pageDir(key, context), state.previewName).length() > 0)
    }

    fun loadBakedBitmap(pageKey: String, context: Context? = null): Bitmap? {
        val state = getState(pageKey, context) ?: return null
        if (!state.hasAnyTranslated()) return null
        ephemeral[slot(pageKey)]?.let { return BitmapFactory.decodeByteArray(it, 0, it.size) }
        hot?.takeIf { it.first == state.previewName }?.let { return it.second.copy(Bitmap.Config.ARGB_8888,true) }
        return BitmapFactory.decodeFile(File(pageDir(pageKey, context), state.previewName).absolutePath)
    }

    fun onPageLeft(pageKey: String, context: Context? = null) {
        if (RojTranslatorPreferences.config.value.cacheRetention == RojCacheRetention.PAGE_EXIT) {
            deletePage(pageKey, context)
        }
    }

    fun onChapterLeft(chapterKey: String, context: Context? = null) {
        val retention = RojTranslatorPreferences.config.value.cacheRetention
        if (retention == RojCacheRetention.CHAPTER_EXIT || retention == RojCacheRetention.PAGE_EXIT) {
            val keysToRemove = memoryStates.values
                .filter { it.chapterKey == chapterKey }
                .map { it.pageKey }
            memoryStates.entries.removeIf { (k,v) ->
                if (v.chapterKey == chapterKey) { ephemeral.remove(k); true } else false
            }
            keysToRemove.forEach { deletePage(it, context) }
            try {
                dir(context).listFiles()?.forEach { folder ->
                    val metaFile = File(folder, "meta.json")
                    if (metaFile.exists()) {
                        val state = RojPageState.fromJson(JSONObject(metaFile.readText(Charsets.UTF_8)))
                        if (state.chapterKey == chapterKey) {
                            folder.deleteRecursively()
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun deletePage(pageKey: String, context: Context? = null) {
        context?.getSharedPreferences("roj_editor_drafts", Context.MODE_PRIVATE)?.let { prefs ->
            val edit = prefs.edit()
            prefs.all.keys.filter { it.startsWith(pageKey + "_") }.forEach { edit.remove(it) }
            edit.apply()
        }
        hot = null
        ephemeral.remove(slot(pageKey))
        memoryStates.remove(slot(pageKey))
        try {
            pageDir(pageKey, context).deleteRecursively()
        } catch (_: Exception) {
        }
    }

    fun pruneExpired(context: Context? = null) {
        val retention = RojTranslatorPreferences.config.value.cacheRetention
        if (retention == RojCacheRetention.FOREVER) return
        val now = System.currentTimeMillis()
        if (retention.ttlMs > 0L) {
            memoryStates.entries.removeIf { (_, v) -> now - v.updatedAt > retention.ttlMs }
            try {
                dir(context).listFiles()?.forEach { folder ->
                    val metaFile = File(folder, "meta.json")
                    if (!metaFile.exists()) {
                        folder.deleteRecursively()
                    } else {
                        val ts = try {
                            JSONObject(metaFile.readText(Charsets.UTF_8)).optLong("ts", 0L)
                        } catch (_: Exception) {
                            0L
                        }
                        if (now - ts > retention.ttlMs) {
                            folder.deleteRecursively()
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun clearAll(context: Context? = null) {
        context?.getSharedPreferences("roj_editor_drafts", Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
        hot = null
        ephemeral.clear()
        memoryStates.clear()
        try {
            dir(context).listFiles()?.forEach { it.deleteRecursively() }
        } catch (_: Exception) {
        }
    }

    fun stats(context: Context? = null): RojCacheStats {
        val base = try {
            dir(context)
        } catch (_: Exception) {
            return RojCacheStats(0, 0L)
        }
        var count = 0
        var bytes = 0L
        base.listFiles()?.forEach { folder ->
            if (folder.isDirectory) {
                count++
                folder.walkTopDown().forEach { f ->
                    if (f.isFile) bytes += f.length()
                }
            }
        }
        return RojCacheStats(count, bytes)
    }

    private fun isExpired(updatedAt: Long): Boolean {
        val retention = RojTranslatorPreferences.config.value.cacheRetention
        if (retention == RojCacheRetention.FOREVER) return false
        if (retention.ttlMs <= 0L) return false
        return System.currentTimeMillis() - updatedAt > retention.ttlMs
    }

    private fun chapterKeyMatches(stored: String, query: String): Boolean {
        if (stored == query) return true
        if (stored.endsWith("_$query") || query.endsWith("_$stored")) return true
        return false
    }

    fun getStatesForChapter(chapterKey: String, context: Context? = null): List<RojPageState> {
        if (context != null) init(context)
        if (chapterKey.isBlank()) return emptyList()
        val byKey = LinkedHashMap<String, RojPageState>()
        memoryStates.values
            .filter { it.outputLanguage == language() && chapterKeyMatches(it.chapterKey, chapterKey) && !isExpired(it.updatedAt) }
            .forEach { byKey[it.pageKey] = it }
        val dir = rootDir
        if (dir != null && dir.exists()) {
            dir.listFiles()?.forEach { child ->
                val metaFile = if (child.isDirectory) File(child, "meta.json") else if (child.name.endsWith(".json")) child else null
                if (metaFile != null && metaFile.exists()) {
                    runCatching {
                        val state = RojPageState.fromJson(JSONObject(metaFile.readText(Charsets.UTF_8)))
                        if (state.outputLanguage == language() && chapterKeyMatches(state.chapterKey, chapterKey) && !isExpired(state.updatedAt) && !byKey.containsKey(state.pageKey)) {
                            byKey[state.pageKey] = state
                        }
                    }
                }
            }
        }
        return byKey.values.sortedBy { it.pageKey.substringAfterLast('_').toIntOrNull() ?: 0 }
    }

    /**
     * Pure-JVM LRU planner: given `(folderName, sizeBytes, lastModifiedMs)` entries,
     * returns the names of oldest entries to evict so remaining total stays <= [maxBytes].
     */
    fun selectFoldersToEvict(
        entries: List<Triple<String, Long, Long>>,
        maxBytes: Long,
    ): List<String> {
        val cap = maxBytes.coerceAtLeast(0L)
        var total = entries.sumOf { it.second.coerceAtLeast(0L) }
        if (total <= cap) return emptyList()
        val sortedOldest = entries.sortedBy { it.third }
        val toEvict = mutableListOf<String>()
        for ((name, sz, _) in sortedOldest) {
            if (total <= cap) break
            toEvict.add(name)
            total -= sz.coerceAtLeast(0L)
        }
        return toEvict
    }

    fun enforceLruBudget(maxBytes: Long, context: Context? = null) {
        val base = runCatching { dir(context) }.getOrNull() ?: return
        val folders = base.listFiles()?.filter { it.isDirectory } ?: return
        val entries = folders.filterNot { File(it, "edited").exists() }.map { folder ->
            val size = folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val metaTs = File(folder, "meta.json").takeIf { it.exists() }?.lastModified() ?: folder.lastModified()
            Triple(folder.name, size, metaTs)
        }
        val evictNames = selectFoldersToEvict(entries, maxBytes)
        if (evictNames.isEmpty()) return
        val evictSet = evictNames.toHashSet()
        folders.forEach { folder ->
            if (folder.name in evictSet) {
                runCatching { folder.deleteRecursively() }
            }
        }
    }
}
