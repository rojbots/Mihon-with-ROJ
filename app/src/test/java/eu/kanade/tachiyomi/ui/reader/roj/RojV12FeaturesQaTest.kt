package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Pure-JVM QA test suite for Mihon with ROJ v12.0.2:
 * 1. High-precision decimal reading progress % (`0.57%`, `10.7%`, `50%`, `100%`) + 1-chapter `Pages:` fallback.
 * 2. Cover metadata parser (`Favorited by:`, `Pages:`, `Likes:`, Arabic labels, K/M suffixes, exact vs compact).
 * 3. Session-only live metadata cache (NOT persisted to disk, TTL freshness check, clearLiveMetadata reset).
 * 4. Native split-column merged chapters (`buildSplitRows`, `filterAndSortChapters`, `wideScrollMode` persistence).
 */
class RojV12FeaturesQaTest {

    @BeforeEach
    fun setUp() {
        RojProgressBadgeStore.resetForTests()
        RojMergedMangaStore.resetForTests()
    }

    @Test
    fun `decimal progress formats sub-1 percent to two decimals and mid-range cleanly`() {
        assertEquals("0.57%", RojProgressBadgeStore.formatPercentLabel(0.57))
        assertEquals("10.7%", RojProgressBadgeStore.formatPercentLabel(10.74))
        assertEquals("50%", RojProgressBadgeStore.formatPercentLabel(50.0))
        assertEquals("100%", RojProgressBadgeStore.formatPercentLabel(100.0))
        assertNull(RojProgressBadgeStore.formatPercentLabel(0.0))
        assertNull(RojProgressBadgeStore.formatPercentLabel(null as Double?))

        RojProgressBadgeStore.updateConfig { it.copy(showCompleted100 = false) }
        assertNull(RojProgressBadgeStore.formatPercentLabel(100.0))
        assertEquals("99.9%", RojProgressBadgeStore.formatPercentLabel(99.9))
    }

    @Test
    fun `single-chapter manga computes exact page percent using reader count or description Pages fallback`() {
        val half100 = RojProgressBadgeStore.computeProgressPercentDouble(
            chapters = listOf(RojChapterProgressInput(chapterId = 10L, read = false, lastPageRead = 49L)),
            pageCounts = emptyMap(),
            fallbackSingleChapterPages = 100,
        )
        assertEquals("50%", RojProgressBadgeStore.formatPercentLabel(half100))

        val half55 = RojProgressBadgeStore.computeProgressPercentDouble(
            chapters = listOf(RojChapterProgressInput(chapterId = 11L, read = false, lastPageRead = 27L)),
            pageCounts = emptyMap(),
            fallbackSingleChapterPages = 55,
        )
        assertEquals("50.9%", RojProgressBadgeStore.formatPercentLabel(half55))

        val chapters100 = List(100) { idx ->
            RojChapterProgressInput(
                chapterId = (idx + 1).toLong(),
                read = false,
                lastPageRead = if (idx == 0) 56L else 0L,
            )
        }
        val subOne = RojProgressBadgeStore.computeProgressPercentDouble(
            chapters = chapters100,
            pageCounts = mapOf(1L to 100),
        )
        assertEquals("0.57%", RojProgressBadgeStore.formatPercentLabel(subOne))
    }

    @Test
    fun `metadata parser extracts likes and pages from user sample and multilingual formats`() {
        val userSample = """
            Full English and Japanese titles:
            Joshi Kōsei Rich Thots
            Joshi Kōsei Rich Thots

            Pages: 55
            Favorited by: 1535
            Categories: doujinshi
            Parodies: original
        """.trimIndent()

        val parsed = RojMangaMetadataParser.parse(userSample)
        assertEquals(1535L, parsed.likesCount)
        assertEquals(55, parsed.pagesCount)

        val largeSample = "Favorites: 153,508\nLength: 214 pages"
        val parsedLarge = RojMangaMetadataParser.parse(largeSample)
        assertEquals(153508L, parsedLarge.likesCount)
        assertEquals(214, parsedLarge.pagesCount)
        assertEquals("153508", RojProgressBadgeStore.formatMetadataNumber(153508L, compact = false))
        assertEquals("153.5K", RojProgressBadgeStore.formatMetadataNumber(153508L, compact = true))

        val arabicSample = "الإعجابات: 420\nعدد الصفحات: 38"
        val parsedAr = RojMangaMetadataParser.parse(arabicSample)
        assertEquals(420L, parsedAr.likesCount)
        assertEquals(38, parsedAr.pagesCount)

        val fallbackOnly = RojMangaMetadataParser.parse("No metadata here", fallbackSingleChapterPages = 42)
        assertNull(fallbackOnly.likesCount)
        assertEquals(42, fallbackOnly.pagesCount)
    }

    @Test
    fun `progress badge config persists while live likes and pages remain session-only in memory`() {
        RojProgressBadgeStore.updateConfig {
            it.copy(
                showLikesBadge = false,
                showPagesBadge = true,
                compactNumbers = true,
                autoPrefetchBrowseMetadata = false,
            )
        }
        val t0 = 1_000_000L
        RojProgressBadgeStore.recordMetadata(777L, RojMangaMetadata(likesCount = 153508L, pagesCount = 55), nowMs = t0)
        assertTrue(RojProgressBadgeStore.isMetadataFresh(777L, nowMs = t0 + 60_000L))
        // Requests for cover metadata are spaced out to limit source traffic.
        val expiry = t0 + 20 * 60_000L
        assertTrue(RojProgressBadgeStore.isMetadataFresh(777L, nowMs = expiry - 1))
        assertTrue(RojProgressBadgeStore.isMetadataFresh(777L, nowMs = expiry))
        assertFalse(RojProgressBadgeStore.isMetadataFresh(777L, nowMs = expiry + 1))

        val json = RojProgressBadgeStore.exportJsonString()
        RojProgressBadgeStore.resetForTests()
        RojProgressBadgeStore.importJsonString(json)

        val restored = RojProgressBadgeStore.config.value
        assertFalse(restored.showLikesBadge)
        assertTrue(restored.showPagesBadge)
        assertTrue(restored.compactNumbers)
        assertFalse(restored.autoPrefetchBrowseMetadata)
        // Live likes/pages must NOT be restored from disk JSON
        assertNull(RojProgressBadgeStore.cachedMetadata.value[777L])

        // Session reset clears RAM cache cleanly
        RojProgressBadgeStore.recordMetadata(777L, RojMangaMetadata(likesCount = 200L, pagesCount = 40), nowMs = t0)
        assertEquals(200L, RojProgressBadgeStore.cachedMetadata.value[777L]?.likesCount)
        RojProgressBadgeStore.clearLiveMetadata()
        assertNull(RojProgressBadgeStore.cachedMetadata.value[777L])
    }

    @Test
    fun `native split-column merged rows align 3 sources and respect filters, sort, and wideScrollMode`() {
        val m1 = RojMergedMember(1L, 100L, "Azora", "Solo Leveling")
        val m2 = RojMergedMember(2L, 200L, "MangaDex", "Solo Leveling")
        val m3 = RojMergedMember(3L, 300L, "TeamX", "Solo Leveling")

        val g = RojMergedMangaStore.mergeMembers(m1, m2)
        val g3 = RojMergedMangaStore.mergeMembers(m1, m3)
        assertEquals(3, g3.members.size)

        RojMergedMangaStore.setWideScrollMode(g.groupId, true)
        val json = RojMergedMangaStore.exportJsonString()
        RojProgressBadgeStore.resetForTests()
        RojMergedMangaStore.resetForTests()
        RojMergedMangaStore.importJsonString(json)
        assertTrue(RojMergedMangaStore.groupForManga(1L)!!.wideScrollMode)

        val rows = RojMergedMangaStore.buildSplitRows(
            expandedMembers = listOf(m1, m2, m3),
            chaptersByManga = mapOf(
                1L to listOf("Ch 3", "Ch 2", "Ch 1"),
                2L to listOf("Ch 1"),
                3L to listOf("Ch 2", "Ch 1"),
            ),
        )
        assertEquals(3, rows.size)
        assertEquals(listOf("Ch 3", "Ch 1", "Ch 2"), rows[0])
        assertEquals(listOf("Ch 2", null, "Ch 1"), rows[1])
        assertEquals(listOf("Ch 1", null, null), rows[2])

        data class FakeCh(val num: Double, val read: Boolean, val bm: Boolean, val dl: Boolean, val order: Long)
        val sample = listOf(
            FakeCh(1.0, read = true, bm = false, dl = true, order = 0L),
            FakeCh(2.0, read = false, bm = true, dl = false, order = 1L),
            FakeCh(3.0, read = false, bm = false, dl = true, order = 2L),
        )
        val unreadDesc = RojMergedMangaStore.filterAndSortChapters(
            chapters = sample,
            spec = RojMergedFilterSpec(sortDescending = true, unreadMode = 1),
            isRead = { it.read },
            isBookmarked = { it.bm },
            isDownloaded = { it.dl },
            chapterNumber = { it.num },
            sourceOrder = { it.order },
        )
        assertEquals(listOf(3.0, 2.0), unreadDesc.map { it.num })

        val dlAsc = RojMergedMangaStore.filterAndSortChapters(
            chapters = sample,
            spec = RojMergedFilterSpec(sortDescending = false, downloadedMode = 1),
            isRead = { it.read },
            isBookmarked = { it.bm },
            isDownloaded = { it.dl },
            chapterNumber = { it.num },
            sourceOrder = { it.order },
        )
        assertEquals(listOf(1.0, 3.0), dlAsc.map { it.num })
    }
}
