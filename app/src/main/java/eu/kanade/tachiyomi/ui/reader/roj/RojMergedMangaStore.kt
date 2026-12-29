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
import kotlin.math.abs

/**
 * ROJ v12.0.0 — Native Split-Column Multi-Source Merged Manga ("مزيج / صفحة مشتركة") Store.
 *
 * Links 2, 3, 4+ manga entries from different sources into a single shared merge group:
 * - Splits the native main chapter list itself into 2, 3, or 4 side-by-side columns with
 *   full native chapter features (read/unread, bookmark, download/delete, ROJ translate,
 *   sort/filter sync, long-press action sheet, and cross-source chapter read sync).
 * - Remembers per-source column collapse/expand state AND Fit vs Wide scroll mode.
 */
data class RojMergedMember(
    val mangaId: Long,
    val sourceId: Long,
    val sourceName: String,
    val title: String,
    val addedAt: Long = System.currentTimeMillis(),
)

data class RojMergeGroup(
    val groupId: String,
    val title: String,
    val members: List<RojMergedMember>,
    val collapsedMangaIds: Set<Long> = emptySet(),
    val syncReadAcrossSources: Boolean = true,
    val wideScrollMode: Boolean = false,
)

/**
 * Pure-JVM filter/sort descriptor mirroring Mihon's main Manga chapter flags.
 */
data class RojMergedFilterSpec(
    val sortDescending: Boolean = true,
    val unreadMode: Int = 0, // 0 = all, 1 = unread only, 2 = read only
    val bookmarkedMode: Int = 0, // 0 = all, 1 = bookmarked only, 2 = not bookmarked
    val downloadedMode: Int = 0, // 0 = all, 1 = downloaded only, 2 = not downloaded
)

object RojMergedMangaStore {

    private const val FILE_NAME = "roj_merged_manga.json"

    @Volatile
    private var storeFile: File? = null

    private val _groups = MutableStateFlow<List<RojMergeGroup>>(emptyList())
    val groups: StateFlow<List<RojMergeGroup>> = _groups.asStateFlow()

    fun init(context: Context) {
        val f = File(context.applicationContext.filesDir, FILE_NAME)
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
            _groups.value = emptyList()
        }
    }

    fun groupForManga(mangaId: Long): RojMergeGroup? =
        _groups.value.firstOrNull { g -> g.members.any { it.mangaId == mangaId } }

    fun mergeMembers(first: RojMergedMember, second: RojMergedMember): RojMergeGroup {
        require(first.mangaId != second.mangaId) { "Cannot merge a manga with itself" }
        synchronized(this) {
            val g1 = groupForManga(first.mangaId)
            val g2 = groupForManga(second.mangaId)

            val combinedMembers = LinkedHashMap<Long, RojMergedMember>()
            g1?.members?.forEach { combinedMembers[it.mangaId] = it }
            g2?.members?.forEach { combinedMembers[it.mangaId] = it }
            combinedMembers.putIfAbsent(first.mangaId, first)
            combinedMembers.putIfAbsent(second.mangaId, second)

            val combinedCollapsed = (g1?.collapsedMangaIds.orEmpty() + g2?.collapsedMangaIds.orEmpty())
            val groupId = g1?.groupId ?: g2?.groupId ?: "merge_${System.currentTimeMillis()}"
            val title = g1?.title?.ifBlank { first.title } ?: first.title.ifBlank { second.title }
            val sync = g1?.syncReadAcrossSources ?: g2?.syncReadAcrossSources ?: true
            val wide = g1?.wideScrollMode ?: g2?.wideScrollMode ?: false

            val merged = RojMergeGroup(
                groupId = groupId,
                title = title,
                members = combinedMembers.values.toList(),
                collapsedMangaIds = combinedCollapsed,
                syncReadAcrossSources = sync,
                wideScrollMode = wide,
            )

            val remaining = _groups.value.filterNot { it.groupId == g1?.groupId || it.groupId == g2?.groupId }
            _groups.value = remaining + merged
            persistLocked()
            return merged
        }
    }

    fun removeMember(groupId: String, mangaId: Long) {
        synchronized(this) {
            val next = _groups.value.mapNotNull { g ->
                if (g.groupId != groupId) {
                    g
                } else {
                    val left = g.members.filterNot { it.mangaId == mangaId }
                    if (left.size < 2) null else g.copy(members = left, collapsedMangaIds = g.collapsedMangaIds - mangaId)
                }
            }
            _groups.value = next
            persistLocked()
        }
    }

    fun toggleColumnCollapsed(groupId: String, mangaId: Long) {
        synchronized(this) {
            _groups.value = _groups.value.map { g ->
                if (g.groupId != groupId) {
                    g
                } else {
                    val nextCollapsed = if (mangaId in g.collapsedMangaIds) {
                        g.collapsedMangaIds - mangaId
                    } else {
                        g.collapsedMangaIds + mangaId
                    }
                    g.copy(collapsedMangaIds = nextCollapsed)
                }
            }
            persistLocked()
        }
    }

    fun setSyncRead(groupId: String, enabled: Boolean) {
        synchronized(this) {
            _groups.value = _groups.value.map { g ->
                if (g.groupId == groupId) g.copy(syncReadAcrossSources = enabled) else g
            }
            persistLocked()
        }
    }

    fun setWideScrollMode(groupId: String, enabled: Boolean) {
        synchronized(this) {
            _groups.value = _groups.value.map { g ->
                if (g.groupId == groupId) g.copy(wideScrollMode = enabled) else g
            }
            persistLocked()
        }
    }

    /**
     * Pure-JVM helper: given a read chapter number (e.g. `160.0`) from Source 1, finds all
     * matching chapter IDs in linked sources whose chapterNumber matches within epsilon `0.001`.
     */
    fun findMatchingChapterIds(
        readChapterNumber: Double,
        candidateChapters: List<Pair<Long, Double>>,
    ): List<Long> {
        if (readChapterNumber < 0.0) return emptyList()
        return candidateChapters
            .filter { (_, num) -> num >= 0.0 && abs(num - readChapterNumber) < 0.001 }
            .map { it.first }
    }

    /**
     * Pure-JVM helper: slices per-source chapter lists into synchronized native split-column rows
     * for direct emission into the main `LazyColumn` (zero nested scroll!).
     */
    fun <T> buildSplitRows(
        expandedMembers: List<RojMergedMember>,
        chaptersByManga: Map<Long, List<T>>,
    ): List<List<T?>> {
        if (expandedMembers.isEmpty()) return emptyList()
        val maxRows = expandedMembers.maxOfOrNull { chaptersByManga[it.mangaId]?.size ?: 0 } ?: 0
        if (maxRows == 0) return emptyList()
        return List(maxRows) { rowIdx ->
            expandedMembers.map { member ->
                chaptersByManga[member.mangaId]?.getOrNull(rowIdx)
            }
        }
    }

    /**
     * Pure-JVM helper: applies main-screen sort direction and read/bookmark/download filters
     * consistently across all merged source columns.
     */
    fun <T> filterAndSortChapters(
        chapters: List<T>,
        spec: RojMergedFilterSpec,
        isRead: (T) -> Boolean,
        isBookmarked: (T) -> Boolean,
        isDownloaded: (T) -> Boolean,
        chapterNumber: (T) -> Double,
        sourceOrder: (T) -> Long,
    ): List<T> {
        val filtered = chapters.filter { ch ->
            val passUnread = when (spec.unreadMode) {
                1 -> !isRead(ch)
                2 -> isRead(ch)
                else -> true
            }
            val passBookmark = when (spec.bookmarkedMode) {
                1 -> isBookmarked(ch)
                2 -> !isBookmarked(ch)
                else -> true
            }
            val passDownload = when (spec.downloadedMode) {
                1 -> isDownloaded(ch)
                2 -> !isDownloaded(ch)
                else -> true
            }
            passUnread && passBookmark && passDownload
        }

        val comparator = compareBy<T>({ chapterNumber(it) }, { -sourceOrder(it) })
        return if (spec.sortDescending) {
            filtered.sortedWith(comparator.reversed())
        } else {
            filtered.sortedWith(comparator)
        }
    }

    private fun persistLocked() {
        val f = storeFile ?: return
        runCatching { f.writeText(exportJsonString(), StandardCharsets.UTF_8) }
    }

    fun exportJsonString(): String {
        val arr = _groups.value.map { g ->
            mapOf(
                "groupId" to g.groupId,
                "title" to g.title,
                "syncReadAcrossSources" to g.syncReadAcrossSources,
                "wideScrollMode" to g.wideScrollMode,
                "collapsedMangaIds" to g.collapsedMangaIds.toList(),
                "members" to g.members.map { m ->
                    mapOf(
                        "mangaId" to m.mangaId,
                        "sourceId" to m.sourceId,
                        "sourceName" to m.sourceName,
                        "title" to m.title,
                        "addedAt" to m.addedAt,
                    )
                },
            )
        }
        return RojJsonCodec.encode(arr)
    }

    @Suppress("UNCHECKED_CAST")
    fun importJsonString(raw: String) {
        val arr = RojJsonCodec.parseArray(raw) ?: return
        synchronized(this) {
            val loaded = arr.mapNotNull { item ->
                val m = item as? Map<String, Any?> ?: return@mapNotNull null
                val gid = m["groupId"]?.toString()?.trim().orEmpty()
                if (gid.isBlank()) return@mapNotNull null
                val members = (m["members"] as? List<*>)?.mapNotNull { entry ->
                    val em = entry as? Map<String, Any?> ?: return@mapNotNull null
                    val mid = (em["mangaId"] as? Number)?.toLong() ?: return@mapNotNull null
                    val sid = (em["sourceId"] as? Number)?.toLong() ?: 0L
                    RojMergedMember(
                        mangaId = mid,
                        sourceId = sid,
                        sourceName = em["sourceName"]?.toString().orEmpty(),
                        title = em["title"]?.toString().orEmpty(),
                        addedAt = (em["addedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    )
                }.orEmpty()
                if (members.size < 2) return@mapNotNull null
                val collapsed = (m["collapsedMangaIds"] as? List<*>)
                    ?.mapNotNull { (it as? Number)?.toLong() }
                    ?.toSet()
                    .orEmpty()
                RojMergeGroup(
                    groupId = gid,
                    title = m["title"]?.toString().orEmpty(),
                    members = members,
                    collapsedMangaIds = collapsed,
                    syncReadAcrossSources = (m["syncReadAcrossSources"] as? Boolean) ?: true,
                    wideScrollMode = (m["wideScrollMode"] as? Boolean) ?: false,
                )
            }
            _groups.value = loaded
            persistLocked()
        }
    }
}
