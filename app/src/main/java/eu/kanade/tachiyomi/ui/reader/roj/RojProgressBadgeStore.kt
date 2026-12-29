// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojJsonCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ROJ v12.0.2 — Precision Decimal Reading Progress Percentage & Live Cover Metadata Engine.
 *
 * Computes accurate decimal reading completion percentages (e.g. `0.57%`, `10.7%`, `50%`, `100%`)
 * for ANY manga (even works NOT added to favorites!) directly from chapter & page progress,
 * and holds session-only in-memory Favorites/Likes & Page counts (never persisted to disk so
 * live counts always refresh cleanly on every source visit).
 */
data class RojProgressBadgeConfig(
    val enabled: Boolean = true,
    val sizeMode: String = "small", // "tiny" | "small" | "medium"
    val corner: String = "top_end", // "top_end" | "top_start" | "bottom_end" | "bottom_start"
    val showCompleted100: Boolean = true,
    val showOnBrowse: Boolean = true,
    val showOnLibrary: Boolean = true,
    val showLikesBadge: Boolean = true,
    val showPagesBadge: Boolean = true,
    val compactNumbers: Boolean = false,
    val autoPrefetchBrowseMetadata: Boolean = true,
    val autoRefreshChaptersOnOpen: Boolean = false,
) {
    fun fontSizeSp(): Float = when (sizeMode) {
        "tiny" -> 8.5f
        "medium" -> 11.5f
        else -> 10.0f
    }
}

data class RojChapterProgressInput(
    val chapterId: Long,
    val read: Boolean,
    val lastPageRead: Long,
)

data class RojMangaMetadata(
    val likesCount: Long? = null,
    val pagesCount: Int? = null,
    val viewsCount: Long? = null,
) {
    val hasAny: Boolean get() = viewsCount != null || (likesCount != null && likesCount > 0L) || (pagesCount != null && pagesCount > 0)
}

object RojMangaMetadataParser {

    private val LIKES_REGEX = Regex(
        pattern = """(?im)(?:^|[\n\r|•·])\s*(?:favorited\s*by|favourited\s*by|favorites?|favourites?|likes?|bookmarks?|hearts?|الإعجابات|الاعجابات|إعجابات|اعجابات|المفضلة)\s*[:：\-]?\s*([0-9][0-9,._ \t]*[kKmM]?)""",
    )

    private val viewsPattern=Regex("""(?im)(?:^|[\n\r|•·])\s*(?:views?|reads?|visits?|readers?|(?:عدد\s+)?(?:المشاهدات|القراءات|الزيارات|مشاهدات|قراءات))\s*[:：\-]?\s*([0-9][0-9,._ \t]*[kKmM]?)""")
    private val PAGES_REGEX = Regex(
        pattern = """(?im)(?:^|[\n\r|•·])\s*(?:pages?|page\s*count|length|عدد\s*الصفحات|الصفحات|صفحات)\s*[:：\-]?\s*([0-9][0-9,._ \t]*)\s*(?:pages?|p|صفحة|صفحات)?""",
    )

    fun parse(
        description: String?,
        fallbackSingleChapterPages: Int? = null,
    ): RojMangaMetadata {
        val text = description.orEmpty().map { c ->
            when {
                c.isDigit() -> c.digitToInt().digitToChar()
                c == '٬' -> ','
                c == '٫' -> '.'
                else -> c
            }
        }.joinToString("")
        var likes: Long? = null
        var pages: Int? = null

        if (text.isNotBlank()) {
            LIKES_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { raw ->
                likes = parseFlexibleCount(raw)
            }
            PAGES_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { raw ->
                pages = parseFlexibleCount(raw)?.toInt()?.takeIf { it > 0 }
            }
        }

        if (pages == null && fallbackSingleChapterPages != null && fallbackSingleChapterPages > 0) {
            pages = fallbackSingleChapterPages
        }

        return RojMangaMetadata(likesCount = likes, pagesCount = pages,viewsCount=viewsPattern.find(text)?.groupValues?.get(1)?.let{parseFlexibleCount(it)})
    }

    internal fun parseFlexibleCount(raw: String): Long? {
        val base = raw.trim().replace(" ", "").replace("_", "")
        val cleaned = if (base.matches(Regex("[0-9]+,[0-9]{1,2}[kKmM]"))) base.replace(',','.') else base.replace(",","")
        if (cleaned.isEmpty()) return null
        val suffix = cleaned.lastOrNull()?.lowercaseChar()
        return when (suffix) {
            'k' -> cleaned.dropLast(1).toDoubleOrNull()?.let { (it * 1_000.0).toLong() }?.takeIf { it >= 0 }
            'm' -> cleaned.dropLast(1).toDoubleOrNull()?.let { (it * 1_000_000.0).toLong() }?.takeIf { it >= 0 }
            else -> cleaned.replace(".", "").toLongOrNull()?.takeIf { it >= 0 }
        }
    }
}

object RojProgressBadgeStore {

    private const val LIVE_METADATA_TTL_MS = 20 * 60_000L

    private var storeFile: File? = null

    private val _config = MutableStateFlow(RojProgressBadgeConfig())
    val config: StateFlow<RojProgressBadgeConfig> = _config.asStateFlow()

    private val _chapterPageCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val chapterPageCounts: StateFlow<Map<Long, Int>> = _chapterPageCounts.asStateFlow()

    // Purely in-memory session cache (never written to disk so Likes & Pages stay live!)
    private val _cachedMetadata = MutableStateFlow<Map<Long, RojMangaMetadata>>(emptyMap())
    val cachedMetadata: StateFlow<Map<Long, RojMangaMetadata>> = _cachedMetadata.asStateFlow()

    private val liveMetadataFetchedAtMs = LinkedHashMap<Long, Long>()

    private val _liveSessionVersion = MutableStateFlow(0)
    val liveSessionVersion: StateFlow<Int> = _liveSessionVersion.asStateFlow()

    fun init(context: Context) {
        val f = File(context.applicationContext.filesDir, "roj_progress_badge.json")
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
            _config.value = RojProgressBadgeConfig()
            _chapterPageCounts.value = emptyMap()
            _cachedMetadata.value = emptyMap()
            liveMetadataFetchedAtMs.clear()
        }
    }

    fun updateConfig(transform: (RojProgressBadgeConfig) -> RojProgressBadgeConfig) {
        synchronized(this) {
            _config.value = transform(_config.value)
            persistLocked()
        }
    }

    fun recordChapterPageCount(chapterId: Long, pageCount: Int) {
        if (chapterId <= 0L || pageCount <= 0) return
        synchronized(this) {
            if (_chapterPageCounts.value[chapterId] == pageCount) return
            val next = LinkedHashMap(_chapterPageCounts.value)
            next[chapterId] = pageCount
            while (next.size > 5000) {
                val firstKey = next.keys.firstOrNull() ?: break
                next.remove(firstKey)
            }
            _chapterPageCounts.value = next
            persistLocked()
        }
    }

    fun isMetadataFresh(mangaId: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mangaId <= 0L) return false
        synchronized(this) {
            val meta = _cachedMetadata.value[mangaId] ?: return false
            if (!meta.hasAny) return false
            val ts = liveMetadataFetchedAtMs[mangaId] ?: return false
            return (nowMs - ts) <= LIVE_METADATA_TTL_MS
        }
    }

    fun clearLiveMetadata() {
        synchronized(this) {
            _cachedMetadata.value = emptyMap()
            liveMetadataFetchedAtMs.clear()
            _liveSessionVersion.value = _liveSessionVersion.value + 1
        }
    }

    fun recordMetadata(
        mangaId: Long,
        metadata: RojMangaMetadata,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (mangaId <= 0L || !metadata.hasAny) return
        synchronized(this) {
            val next = LinkedHashMap(_cachedMetadata.value)
            val previous = next[mangaId]
            next[mangaId] = RojMangaMetadata(metadata.likesCount ?: previous?.likesCount,metadata.pagesCount ?: previous?.pagesCount,metadata.viewsCount ?: previous?.viewsCount)
            liveMetadataFetchedAtMs[mangaId] = nowMs
            while (next.size > 1200) {
                val firstKey = next.keys.firstOrNull() ?: break
                next.remove(firstKey)
                liveMetadataFetchedAtMs.remove(firstKey)
            }
            _cachedMetadata.value = next
            // Intentionally NOT persisted to disk — live Likes & Pages refresh on every visit!
        }
    }

    fun computeProgressPercentDouble(
        chapters: List<RojChapterProgressInput>,
        pageCounts: Map<Long, Int> = _chapterPageCounts.value,
        fallbackSingleChapterPages: Int? = null,
    ): Double? {
        if (chapters.isEmpty()) return null

        if (chapters.size == 1) {
            val ch = chapters[0]
            if (ch.read) return 100.0
            if (ch.lastPageRead <= 0L) return null
            val knownTotal = pageCounts[ch.chapterId]?.takeIf { it > 0 }
                ?: fallbackSingleChapterPages?.takeIf { it > 0 }
            val denom = knownTotal ?: maxOf((ch.lastPageRead + 5L).toInt(), 20)
            val pct = ((ch.lastPageRead + 1).toDouble() / denom.toDouble()) * 100.0
            return pct.coerceIn(0.01, 99.9)
        }

        val total = chapters.size
        val readCount = chapters.count { it.read }
        if (readCount == total) return 100.0

        var partial = 0.0
        for (ch in chapters) {
            if (!ch.read && ch.lastPageRead > 0L) {
                val knownTotal = pageCounts[ch.chapterId]?.takeIf { it > 0 }
                val denom = knownTotal ?: maxOf((ch.lastPageRead + 5L).toInt(), 20)
                partial += ((ch.lastPageRead + 1).toDouble() / denom.toDouble()).coerceIn(0.01, 0.99)
            }
        }

        if (readCount == 0 && partial <= 0.0) return null
        val pct = ((readCount.toDouble() + partial) / total.toDouble()) * 100.0
        return pct.coerceIn(0.01, 99.9)
    }

    fun computeProgressPercent(
        chapters: List<RojChapterProgressInput>,
        pageCounts: Map<Long, Int> = _chapterPageCounts.value,
        fallbackSingleChapterPages: Int? = null,
    ): Int? {
        val exact = computeProgressPercentDouble(chapters, pageCounts, fallbackSingleChapterPages) ?: return null
        if (exact >= 99.95) return 100
        return exact.roundToInt().coerceIn(1, 99)
    }

    fun formatPercentLabel(percent: Double?): String? {
        if (percent == null || percent <= 0.0) return null
        if (percent >= 99.95) {
            return if (_config.value.showCompleted100) "100%" else null
        }
        if (percent < 1.0) {
            return String.format(Locale.US, "%.2f%%", percent)
        }
        val rounded1 = (percent * 10.0).roundToInt() / 10.0
        if (rounded1 >= 100.0) return "99.9%"
        return if (abs(rounded1 - rounded1.toInt()) < 0.001) {
            "${rounded1.toInt()}%"
        } else {
            String.format(Locale.US, "%.1f%%", rounded1)
        }
    }

    fun formatPercentLabel(percent: Int?): String? {
        if (percent == null || percent <= 0) return null
        return formatPercentLabel(percent.toDouble())
    }

    fun formatMetadataNumber(
        value: Long,
        compact: Boolean = _config.value.compactNumbers,
    ): String {
        if (!compact) return value.toString()
        return when {
            value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
            value >= 10_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0).replace(".0K", "K")
            else -> value.toString()
        }
    }

    private fun persistLocked() {
        val f = storeFile ?: return
        runCatching { f.writeText(exportJsonString(), StandardCharsets.UTF_8) }
    }

    fun exportJsonString(): String {
        val c = _config.value
        val payload = mapOf(
            "enabled" to c.enabled,
            "sizeMode" to c.sizeMode,
            "corner" to c.corner,
            "showCompleted100" to c.showCompleted100,
            "showOnBrowse" to c.showOnBrowse,
            "showOnLibrary" to c.showOnLibrary,
            "showLikesBadge" to c.showLikesBadge,
            "showPagesBadge" to c.showPagesBadge,
            "compactNumbers" to c.compactNumbers,
            "autoPrefetchBrowseMetadata" to c.autoPrefetchBrowseMetadata,
            "autoRefreshChaptersOnOpen" to c.autoRefreshChaptersOnOpen,
            "chapterPageCounts" to _chapterPageCounts.value.mapKeys { it.key.toString() },
        )
        return RojJsonCodec.encode(payload)
    }

    @Suppress("UNCHECKED_CAST")
    fun importJsonString(raw: String) {
        val map = RojJsonCodec.parseObject(raw) ?: return
        synchronized(this) {
            val prev = _config.value
            _config.value = RojProgressBadgeConfig(
                enabled = (map["enabled"] as? Boolean) ?: prev.enabled,
                sizeMode = map["sizeMode"]?.toString()?.ifBlank { prev.sizeMode } ?: prev.sizeMode,
                corner = map["corner"]?.toString()?.ifBlank { prev.corner } ?: prev.corner,
                showCompleted100 = (map["showCompleted100"] as? Boolean) ?: prev.showCompleted100,
                showOnBrowse = (map["showOnBrowse"] as? Boolean) ?: prev.showOnBrowse,
                showOnLibrary = (map["showOnLibrary"] as? Boolean) ?: prev.showOnLibrary,
                showLikesBadge = (map["showLikesBadge"] as? Boolean) ?: prev.showLikesBadge,
                showPagesBadge = (map["showPagesBadge"] as? Boolean) ?: prev.showPagesBadge,
                compactNumbers = (map["compactNumbers"] as? Boolean) ?: prev.compactNumbers,
                autoPrefetchBrowseMetadata = (map["autoPrefetchBrowseMetadata"] as? Boolean) ?: prev.autoPrefetchBrowseMetadata,
                autoRefreshChaptersOnOpen = (map["autoRefreshChaptersOnOpen"] as? Boolean) ?: prev.autoRefreshChaptersOnOpen,
            )
            val countsMap = map["chapterPageCounts"] as? Map<String, Any?>
            if (countsMap != null) {
                val merged = LinkedHashMap(_chapterPageCounts.value)
                countsMap.forEach { (k, v) ->
                    val cid = k.toLongOrNull()
                    val cnt = (v as? Number)?.toInt()
                    if (cid != null && cnt != null && cnt > 0) merged[cid] = cnt
                }
                _chapterPageCounts.value = merged
            }
            persistLocked()
        }
    }
}
