package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

/**
 * ROJ v11.0.0 — Pure-JVM QA Suite for:
 * 1. External Progress Percentage Badge (multi-chapter dynamic recalculation + 1-chapter page math)
 * 2. Smart Categories (Source->Category auto-mapping, Sub-Categories, Auto-Tag rules, Wallpapers)
 * 3. Multi-Source Merged Manga ("مزيج": 2/3+ sources, collapsible columns, cross-source read sync)
 */
class RojV11FeaturesQaTest {

    private lateinit var tempDir: File

    @BeforeEach
    fun setUp() {
        tempDir = Files.createTempDirectory("roj_v11_qa_").toFile()
        RojProgressBadgeStore.resetForTests()
        RojSmartCategoryStore.resetForTests()
        RojMergedMangaStore.resetForTests()
        RojProgressBadgeStore.initWithFile(File(tempDir, "badge.json"))
        RojSmartCategoryStore.initWithDir(tempDir)
        RojMergedMangaStore.initWithFile(File(tempDir, "merged.json"))
    }

    @AfterEach
    fun tearDown() {
        RojProgressBadgeStore.resetForTests()
        RojSmartCategoryStore.resetForTests()
        RojMergedMangaStore.resetForTests()
        tempDir.deleteRecursively()
    }

    // --- Feature 1: Progress Badge ---

    @Test
    fun v11_01_unreadMangaReturnsNullProgress() {
        val chapters = listOf(
            RojChapterProgressInput(1, read = false, lastPageRead = 0),
            RojChapterProgressInput(2, read = false, lastPageRead = 0),
        )
        assertNull(RojProgressBadgeStore.computeProgressPercent(chapters))
    }

    @Test
    fun v11_02_multiChapterProgressRecalculatesWhenNewChaptersArrive() {
        val tenOfTen = (1L..10L).map { RojChapterProgressInput(it, read = true, lastPageRead = 20) }
        assertEquals(100, RojProgressBadgeStore.computeProgressPercent(tenOfTen))

        // 2 new unread chapters arrive -> drops from 100% to 83%!
        val tenOfTwelve = tenOfTen + listOf(
            RojChapterProgressInput(11, read = false, lastPageRead = 0),
            RojChapterProgressInput(12, read = false, lastPageRead = 0),
        )
        assertEquals(83, RojProgressBadgeStore.computeProgressPercent(tenOfTwelve))
    }

    @Test
    fun v11_03_singleChapterMangaComputesExactPagePercentage() {
        RojProgressBadgeStore.recordChapterPageCount(chapterId = 500L, pageCount = 50)
        val oneShot = listOf(RojChapterProgressInput(chapterId = 500L, read = false, lastPageRead = 33))
        // (33 + 1) / 50 = 68%
        assertEquals(68, RojProgressBadgeStore.computeProgressPercent(oneShot))

        val finished = listOf(RojChapterProgressInput(chapterId = 500L, read = true, lastPageRead = 49))
        assertEquals(100, RojProgressBadgeStore.computeProgressPercent(finished))
    }

    @Test
    fun v11_04_progressBadgeConfigPersistsAndFormatsEnglishPercent() {
        RojProgressBadgeStore.updateConfig { it.copy(sizeMode = "tiny", showCompleted100 = false) }
        assertEquals("68%", RojProgressBadgeStore.formatPercentLabel(68))
        assertNull(RojProgressBadgeStore.formatPercentLabel(100))

        val exported = RojProgressBadgeStore.exportJsonString()
        RojProgressBadgeStore.resetForTests()
        RojProgressBadgeStore.importJsonString(exported)
        assertEquals("tiny", RojProgressBadgeStore.config.value.sizeMode)
        assertFalse(RojProgressBadgeStore.config.value.showCompleted100)
    }

    // --- Feature 2: Smart Categories ---

    @Test
    fun v11_05_sourceToCategoryAutoMappingResolvesAndRespectsToggle() {
        RojSmartCategoryStore.setSourceCategoryMapping(sourceId = 101L, sourceName = "MangaSwat", categoryId = 7L)
        assertEquals(7L, RojSmartCategoryStore.resolveAutoCategoryForSource(101L))
        assertNull(RojSmartCategoryStore.resolveAutoCategoryForSource(999L))

        RojSmartCategoryStore.setOptions(autoSourceCategoryEnabled = false)
        assertNull(RojSmartCategoryStore.resolveAutoCategoryForSource(101L))
    }

    @Test
    fun v11_06_subCategoriesMatchAutoTagsInArabicAndEnglish() {
        val actionSub = RojSmartCategoryStore.addOrUpdateSubCategory(
            parentCategoryId = 7L,
            name = "أكشن",
            autoTags = listOf("Action", "أكشن", "Martial Arts"),
        )
        assertTrue(RojSmartCategoryStore.matchesSubCategory(actionSub, 1L, listOf("Fantasy", "Action")))
        assertTrue(RojSmartCategoryStore.matchesSubCategory(actionSub, 2L, listOf("مانهوا", "أكشن")))
        assertFalse(RojSmartCategoryStore.matchesSubCategory(actionSub, 3L, listOf("Romance", "Drama")))
    }

    @Test
    fun v11_07_manualSubCategoryAssignmentWorksWithoutTags() {
        val favSub = RojSmartCategoryStore.addOrUpdateSubCategory(
            parentCategoryId = 7L,
            name = "مختاراتي",
            autoTags = emptyList(),
        )
        assertFalse(RojSmartCategoryStore.matchesSubCategory(favSub, 42L, emptyList()))
        RojSmartCategoryStore.toggleMangaManualSubCategory(42L, favSub.id)
        assertTrue(RojSmartCategoryStore.matchesSubCategory(favSub, 42L, emptyList()))
    }

    @Test
    fun v11_08_smartCategoryStoreExportImportRoundTripPreservesAllRules() {
        RojSmartCategoryStore.setSourceCategoryMapping(202L, "Azora", 5L)
        RojSmartCategoryStore.addOrUpdateSubCategory(5L, "فانتازيا", listOf("Fantasy", "Isekai"))
        val exported = RojSmartCategoryStore.exportJsonString(includeEmbeddedImages = false)

        RojSmartCategoryStore.resetForTests()
        RojSmartCategoryStore.initWithDir(tempDir)
        RojSmartCategoryStore.importJsonString(exported, includeEmbeddedImages = false)

        assertEquals(5L, RojSmartCategoryStore.resolveAutoCategoryForSource(202L))
        assertEquals(1, RojSmartCategoryStore.subCategoriesFor(5L).size)
        assertEquals("فانتازيا", RojSmartCategoryStore.subCategoriesFor(5L)[0].name)
    }

    // --- Feature 3: Multi-Source Merged Manga ("مزيج") ---

    @Test
    fun v11_09_mergeTwoAndThreeSourcesIntoSingleGroup() {
        val m1 = RojMergedMember(10L, 1L, "Azora", "Mount Hua")
        val m2 = RojMergedMember(20L, 2L, "MangaSwat", "Return of Mount Hua")
        val m3 = RojMergedMember(30L, 3L, "Gmanga", "عودة طائفة جبل هوا")

        val g2 = RojMergedMangaStore.mergeMembers(m1, m2)
        assertEquals(2, g2.members.size)

        val g3 = RojMergedMangaStore.mergeMembers(m1, m3)
        assertEquals(3, g3.members.size)
        assertEquals(g3.groupId, RojMergedMangaStore.groupForManga(20L)?.groupId)
        assertEquals(g3.groupId, RojMergedMangaStore.groupForManga(30L)?.groupId)
    }

    @Test
    fun v11_10_toggleColumnCollapseAndExpandPerSource() {
        val g = RojMergedMangaStore.mergeMembers(
            RojMergedMember(10L, 1L, "Azora", "Work"),
            RojMergedMember(20L, 2L, "MangaSwat", "Work"),
        )
        assertFalse(20L in g.collapsedMangaIds)

        RojMergedMangaStore.toggleColumnCollapsed(g.groupId, 20L)
        assertTrue(20L in RojMergedMangaStore.groupForManga(10L)!!.collapsedMangaIds)

        RojMergedMangaStore.toggleColumnCollapsed(g.groupId, 20L)
        assertFalse(20L in RojMergedMangaStore.groupForManga(10L)!!.collapsedMangaIds)
    }

    @Test
    fun v11_11_removingMemberDissolvesGroupWhenFewerThanTwoRemain() {
        val g = RojMergedMangaStore.mergeMembers(
            RojMergedMember(10L, 1L, "Azora", "Work"),
            RojMergedMember(20L, 2L, "MangaSwat", "Work"),
        )
        RojMergedMangaStore.removeMember(g.groupId, 20L)
        assertNull(RojMergedMangaStore.groupForManga(10L))
        assertNull(RojMergedMangaStore.groupForManga(20L))
    }

    @Test
    fun v11_12_crossSourceChapterReadSyncMatchesExactNumbersAndIgnoresUnnumbered() {
        val otherChapters = listOf(
            1001L to 159.0,
            1002L to 160.0,
            1003L to 160.5,
            1004L to -1.0,
        )
        assertEquals(listOf(1002L), RojMergedMangaStore.findMatchingChapterIds(160.0, otherChapters))
        assertTrue(RojMergedMangaStore.findMatchingChapterIds(-1.0, otherChapters).isEmpty())
    }

    @Test
    fun v11_13_mergedGroupsBackupExportImportRoundTrip() {
        val g = RojMergedMangaStore.mergeMembers(
            RojMergedMember(10L, 1L, "Azora", "Work"),
            RojMergedMember(20L, 2L, "MangaSwat", "Work"),
        )
        RojMergedMangaStore.toggleColumnCollapsed(g.groupId, 20L)
        val raw = RojMergedMangaStore.exportJsonString()

        RojMergedMangaStore.resetForTests()
        RojMergedMangaStore.initWithFile(File(tempDir, "merged2.json"))
        RojMergedMangaStore.importJsonString(raw)

        val restored = RojMergedMangaStore.groupForManga(10L)
        assertNotNull(restored)
        assertEquals(2, restored!!.members.size)
        assertTrue(20L in restored.collapsedMangaIds)
    }
}
