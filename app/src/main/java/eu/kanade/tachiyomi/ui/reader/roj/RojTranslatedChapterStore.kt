// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class RojTranslatedChapterVersion(
    val id: String,
    val mangaId: Long,
    val chapterId: Long,
    val displayName: String,
    val pageCount: Int,
    val translatedPageCount: Int,
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("mangaId", mangaId)
        put("chapterId", chapterId)
        put("displayName", displayName)
        put("pageCount", pageCount)
        put("translatedPageCount", translatedPageCount)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject): RojTranslatedChapterVersion = RojTranslatedChapterVersion(
            id = o.optString("id", UUID.randomUUID().toString()),
            mangaId = o.optLong("mangaId", -1L),
            chapterId = o.optLong("chapterId", -1L),
            displayName = o.optString("displayName", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخة مترجمة"))),
            pageCount = o.optInt("pageCount", 0),
            translatedPageCount = o.optInt("translatedPageCount", 0),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        )
    }
}

/**
 * Local persistent storage for Saved Translated Chapter Versions ("النسخ المترجمة المحفوظة").
 *
 * Versions can be created either:
 * 1. From the Chapter List one-tap "Translate Chapter" button, OR
 * 2. From inside the Reader via the "حفظ النسخة المترجمة" quick-bar button.
 *
 * Each version is stored locally on the device, displayed as a clear sub-version row underneath
 * its parent chapter in the Chapter List, and supports Rename, Delete, and instant Open in Reader.
 */
object RojTranslatedChapterStore {

    private val _versions = MutableStateFlow<List<RojTranslatedChapterVersion>>(emptyList())
    val versions: StateFlow<List<RojTranslatedChapterVersion>> = _versions.asStateFlow()

    @Volatile
    private var rootDir: File? = null

    fun init(context: Context) {
        if (rootDir != null) return
        synchronized(this) {
            if (rootDir != null) return
            val dir = File(context.applicationContext.filesDir, "roj_translated_chapters").apply {
                if (!exists()) mkdirs()
            }
            rootDir = dir
            loadIndexLocked()
        }
    }

    private fun indexFile(): File = File(rootDir!!, "index.json")

    private fun versionDir(versionId: String): File = File(rootDir!!, versionId)

    private fun loadIndexLocked() {
        val file = indexFile()
        if (!file.exists()) {
            _versions.value = emptyList()
            return
        }
        val parsed = runCatching {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(RojTranslatedChapterVersion.fromJson(it)) }
                }
            }
        }.getOrDefault(emptyList())
        _versions.value = parsed.sortedByDescending { it.createdAt }
    }

    private fun saveIndexLocked(list: List<RojTranslatedChapterVersion>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        runCatching { indexFile().writeText(arr.toString()) }
        _versions.value = list.sortedByDescending { it.createdAt }
    }

    fun versionsForChapter(chapterId: Long): List<RojTranslatedChapterVersion> =
        _versions.value.filter { it.chapterId == chapterId }

    fun versionsForManga(mangaId: Long): List<RojTranslatedChapterVersion> =
        _versions.value.filter { it.mangaId == mangaId }

    /**
     * Saves the currently cached translated pages for [chapterId] from inside the Reader
     * as a permanent local translated sub-version!
     */
    fun saveFromCurrentReaderCache(
        context: Context,
        mangaId: Long,
        chapterId: Long,
        chapterName: String,
        totalPages: Int,
        customName: String? = null,
    ): RojTranslatedChapterVersion? {
        init(context)
        val chapterKey = "${mangaId}_${chapterId}"
        val states = RojPageCache.getStatesForChapter(chapterKey, context)
            .filter { it.hasAnyTranslated() }
        if (states.isEmpty()) return null

        val id = UUID.randomUUID().toString().take(12)
        val dir = versionDir(id).apply { mkdirs() }
        val existingCount = versionsForChapter(chapterId).size
        val defaultName = buildString {
            append("Tr - ")
            append(chapterName.ifBlank { "Chapter" })
            if (existingCount > 0) append(" (${existingCount + 1})")
        }
        val finalName = customName?.trim().takeIf { !it.isNullOrBlank() } ?: defaultName

        var savedPages = 0
        for (state in states) {
            val safeKey = state.pageKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            runCatching {
                File(dir, "$safeKey.json").writeText(state.toJson().toString())
                val bakedBmp = RojPageCache.loadBakedBitmap(state.pageKey, context)
                if (bakedBmp == null) return@runCatching
                if (bakedBmp != null) {
                    try {
                        FileOutputStream(File(dir, "$safeKey.png")).use { out ->
                            check(bakedBmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                        }
                    } finally {
                        bakedBmp.recycle()
                    }
                }
                savedPages++
            }
        }
        if (savedPages == 0) {
            dir.deleteRecursively()
            return null
        }

        val record = RojTranslatedChapterVersion(
            id = id,
            mangaId = mangaId,
            chapterId = chapterId,
            displayName = finalName,
            pageCount = maxOf(totalPages, savedPages),
            translatedPageCount = savedPages,
        )
        synchronized(this) {
            saveIndexLocked(_versions.value + record)
        }
        return record
    }

    /**
     * Creates a new version directory for streaming pages during batch Chapter List translation.
     */
    fun beginBatchVersion(context: Context): String {
        init(context)
        val id = UUID.randomUUID().toString().take(12)
        versionDir(id).mkdirs()
        return id
    }

    fun writeBatchPage(
        context: Context,
        versionId: String,
        pageKey: String,
        state: RojPageState?,
        bakedBitmap: Bitmap?,
    ) {
        init(context)
        val dir = versionDir(versionId).apply { if (!exists()) mkdirs() }
        val safeKey = pageKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val image = requireNotNull(bakedBitmap)
        FileOutputStream(File(dir, "$safeKey.png")).use { out ->
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        File(dir, "$safeKey.json").writeText(requireNotNull(state).toJson().toString())
    }

    fun commitBatchVersion(
        context: Context,
        versionId: String,
        mangaId: Long,
        chapterId: Long,
        chapterName: String,
        totalPages: Int,
        translatedPages: Int,
    ): RojTranslatedChapterVersion {
        init(context)
        val existingCount = versionsForChapter(chapterId).size
        val displayName = buildString {
            append("Tr - ")
            append(chapterName.ifBlank { "Chapter" })
            if (existingCount > 0) append(" (${existingCount + 1})")
        }
        val record = RojTranslatedChapterVersion(
            id = versionId,
            mangaId = mangaId,
            chapterId = chapterId,
            displayName = displayName,
            pageCount = totalPages,
            translatedPageCount = translatedPages,
        )
        synchronized(this) {
            saveIndexLocked(_versions.value + record)
        }
        return record
    }

    fun abortBatchVersion(context: Context, versionId: String) {
        init(context)
        runCatching { versionDir(versionId).deleteRecursively() }
    }

    /**
     * Loads a saved translated version into [RojPageCache] and enables translator mode
     * so opening the chapter in ReaderActivity displays the saved translated pages immediately!
     */
    fun activateForReading(context: Context, versionId: String): Boolean {
        init(context)
        val dir = versionDir(versionId)
        if (!dir.exists()) return false
        val jsonFiles = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        var restored = 0
        for (jf in jsonFiles) {
            runCatching {
                val state = RojPageState.fromJson(JSONObject(jf.readText()))
                val imgFile = File(dir, jf.nameWithoutExtension + ".png").takeIf { it.exists() } ?: File(dir, jf.nameWithoutExtension + ".jpg")
                val bmp = if (imgFile.exists()) BitmapFactory.decodeFile(imgFile.absolutePath) else null
                if (bmp == null) return@runCatching
                RojPageCache.saveState(state, bmp, context)
                bmp?.recycle()
                restored++
            }
        }
        if (restored > 0) {
            RojPageTranslationManager.setActive(true)
        }
        return restored > 0
    }

    fun rename(context: Context, versionId: String, newName: String) {
        init(context)
        val clean = newName.trim()
        if (clean.isBlank()) return
        synchronized(this) {
            val updated = _versions.value.map {
                if (it.id == versionId) it.copy(displayName = clean) else it
            }
            saveIndexLocked(updated)
        }
    }

    fun delete(context: Context, versionId: String) {
        init(context)
        synchronized(this) {
            runCatching { versionDir(versionId).deleteRecursively() }
            saveIndexLocked(_versions.value.filterNot { it.id == versionId })
        }
    }

    fun exportMetadataJson(): JSONArray {
        val arr = JSONArray()
        _versions.value.forEach { arr.put(it.toJson()) }
        return arr
    }
}
