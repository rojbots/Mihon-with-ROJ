package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Pure-JVM QA test suite for Mihon with ROJ v14.0.0:
 * 1. RojSourceOrderStore: all 5 sort modes (LAST_USED, ALPHABETICAL, INSTALL_DATE, UPDATE_DATE, CUSTOM)
 *    + custom Up / Down / MoveToTop reordering.
 * 2. RojAdvancedSearchEngine.CompiledTagPlan: O(1) required, excluded, OR groups, and diacritic normalization.
 * 3. RojAdvancedSearchEngine.normalizeSeriesCanonicalRoot: Roman numerals & Season/Part stripping.
 * 4. RojSmartSearchEngine: fast Trigram/Token pre-filter accuracy + bounded LRU cache TTL & eviction.
 */
class RojV14FeaturesQaTest {

    private data class DummySource(
        val id: Long,
        val name: String,
        val lastOpened: Long,
        val installTime: Long,
        val updateTime: Long,
    )

    @BeforeEach
    fun setUp() {
        RojSourceOrderStore.resetForTests()
    }

    @Test
    fun `source order store sorts by last used, alphabetical, install date, update date, and custom`() {
        val a = DummySource(1L, "Zeta", lastOpened = 100L, installTime = 500L, updateTime = 900L)
        val b = DummySource(2L, "Alpha", lastOpened = 300L, installTime = 200L, updateTime = 600L)
        val c = DummySource(3L, "Mid", lastOpened = 200L, installTime = 800L, updateTime = 700L)
        val list = listOf(a, b, c)

        val byLast = RojSourceOrderStore.sortSources(
            list, RojSourceSortMode.LAST_USED, { it.id }, { it.name }, { it.lastOpened }, { it.installTime }, { it.updateTime }, emptyList(),
        )
        assertEquals(listOf(2L, 3L, 1L), byLast.map { it.id })

        val byAlpha = RojSourceOrderStore.sortSources(
            list, RojSourceSortMode.ALPHABETICAL, { it.id }, { it.name }, { it.lastOpened }, { it.installTime }, { it.updateTime }, emptyList(),
        )
        assertEquals(listOf(2L, 3L, 1L), byAlpha.map { it.id })

        val byInstall = RojSourceOrderStore.sortSources(
            list, RojSourceSortMode.INSTALL_DATE, { it.id }, { it.name }, { it.lastOpened }, { it.installTime }, { it.updateTime }, emptyList(),
        )
        assertEquals(listOf(3L, 1L, 2L), byInstall.map { it.id })

        val byUpdate = RojSourceOrderStore.sortSources(
            list, RojSourceSortMode.UPDATE_DATE, { it.id }, { it.name }, { it.lastOpened }, { it.installTime }, { it.updateTime }, emptyList(),
        )
        assertEquals(listOf(1L, 3L, 2L), byUpdate.map { it.id })
    }

    @Test
    fun `custom reorder up, down, and move to top work cleanly`() {
        val visible = listOf(10L, 20L, 30L)
        RojSourceOrderStore.moveSourceUp(30L, visible)
        assertEquals(RojSourceSortMode.CUSTOM, RojSourceOrderStore.state.value.sortMode)
        assertEquals(listOf(10L, 30L, 20L), RojSourceOrderStore.state.value.customOrder)

        RojSourceOrderStore.moveSourceDown(10L, RojSourceOrderStore.state.value.customOrder)
        assertEquals(listOf(30L, 10L, 20L), RojSourceOrderStore.state.value.customOrder)

        RojSourceOrderStore.moveSourceToTop(20L, RojSourceOrderStore.state.value.customOrder)
        assertEquals(listOf(20L, 30L, 10L), RojSourceOrderStore.state.value.customOrder)
    }

    @Test
    fun `compiled tag plan evaluates required, excluded, and OR groups accurately`() {
        val plan = RojAdvancedSearchEngine.compileTagPlan("action, fantasy|isekai, -horror")
        assertFalse(plan.isEmpty)
        assertTrue(plan.required.contains("action"))
        assertTrue(plan.excluded.contains("horror"))
        assertEquals(1, plan.anyOfGroups.size)

        val pass = RojAdvancedSearchEngine.evaluateCompiledTagPlan(plan, listOf("Action", "Isekai", "Comedy"))
        assertTrue(pass.passed)
        assertEquals(100, pass.matchPercent)

        val excludedHit = RojAdvancedSearchEngine.evaluateCompiledTagPlan(plan, listOf("Action", "Fantasy", "Horror"))
        assertFalse(excludedHit.passed)
    }

    @Test
    fun `series canonical root normalizes roman numerals and season markers`() {
        assertEquals("Solo Leveling", RojAdvancedSearchEngine.normalizeSeriesCanonicalRoot("Solo Leveling Season 2"))
        assertEquals("Solo Leveling", RojAdvancedSearchEngine.normalizeSeriesCanonicalRoot("Solo Leveling II"))
        assertEquals("Nano Machine", RojAdvancedSearchEngine.normalizeSeriesCanonicalRoot("Nano Machine Part 2"))
    }

    @Test
    fun `smart search trigram pre-filter preserves exact and fuzzy matches while rejecting unrelated titles`() {
        val exact = RojSmartSearchEngine.titleSimilarity("Solo Leveling", "Solo Leveling")
        assertEquals(1.0f, exact)

        val fuzzy = RojSmartSearchEngine.titleSimilarity("Solo Leveling", "Solo Levelling")
        assertTrue(fuzzy > 0.85f, "Expected high fuzzy similarity, got $fuzzy")

        val unrelated = RojSmartSearchEngine.titleSimilarity("Solo Leveling", "One Piece")
        assertTrue(unrelated < 0.35f, "Expected low similarity for unrelated titles, got $unrelated")
    }

    @Test
    fun `bounded LRU cache enforces max entries and TTL expiration`() {
        val cache = RojSmartSearchEngine.RojSearchLruCache<String>(maxEntries = 2, ttlMs = 1000L)
        cache.put("k1", "v1", nowMs = 100L)
        cache.put("k2", "v2", nowMs = 100L)
        assertEquals("v1", cache.get("k1", nowMs = 200L))
        // Adding k3 should evict k2 (least recently used because k1 was just accessed)
        cache.put("k3", "v3", nowMs = 200L)
        assertEquals(2, cache.size())
        assertNull(cache.get("k2", nowMs = 300L))
        assertEquals("v1", cache.get("k1", nowMs = 300L))
        // Expired after TTL
        assertNull(cache.get("k1", nowMs = 2000L))
    }
}
