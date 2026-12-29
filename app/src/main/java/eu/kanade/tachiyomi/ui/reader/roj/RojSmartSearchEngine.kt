// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tachiyomi.domain.manga.model.Manga
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class RojSmartSearchConfig(
    val enabled: Boolean = false,
    val autoCleanComplexQuery: Boolean = true,
    val parallelArtistSearch: Boolean = true,
    val showExactSection: Boolean = true,
    val showCloseSection: Boolean = true,
    val showArtistSection: Boolean = true,
    val showAuthorSection: Boolean = true,
    val showSimilarTagsSection: Boolean = true,
    val collapseNoResultsByDefault: Boolean = true,
    val collapseFailedByDefault: Boolean = true,
    val safetyFilter: RojSourceSafetyFilter = RojSourceSafetyFilter.ALL,
    val similarTagThresholdPct: Int = 80,
    val showSeriesSection: Boolean = true,
    val showStudioSection: Boolean = true,
)

data class RojDecomposedQuery(
    val rawQuery: String,
    val cleanTitles: List<String>,
    val primaryCleanTitle: String,
    val extractedGroups: List<String>,
    val extractedArtists: List<String>,
    val searchQueriesToRun: List<String>,
)

data class RojRankedMangaResult(
    val manga: Manga,
    val source: Source,
    val score: Float,
    val matchReason: String,
)

data class RojSmartSearchOrganized(
    val decomposed: RojDecomposedQuery,
    val exactMatches: List<RojRankedMangaResult>,
    val closeAndVariantMatches: List<RojRankedMangaResult>,
    val sameArtistMatches: List<RojRankedMangaResult>,
    val sameAuthorMatches: List<RojRankedMangaResult>,
    val similarContentMatches: List<RojRankedMangaResult>,
    val loadingSources: List<Source>,
    val emptySources: List<Source>,
    val failedSources: List<Pair<Source, String>>,
)

/**
 * Smart Organized Global Search Engine ("البحث الدقيق") for ROJ with Mihon v5.0.0.
 *
 * - Decomposes complex manga/doujinshi titles like:
 *   `[Yolki Palki (Rororogi Mogera)] Kko to Yamioji Ha | Lady K & The Sick Man (+ Extras) [English] [LunaticSeibah]`
 *   into clean alternate titles (`Kko to Yamioji Ha`, `Lady K & The Sick Man`), groups (`Yolki Palki`),
 *   and artists (`Rororogi Mogera`), stripping noise (`+ Extras`, `Chapter X`, `Part X`, `Colored`, `ملون`, `[English]`).
 * - Classifies & ranks all results across sources into 7 crisp, clean tiers:
 *   1. Exact Match
 *   2. Close & Variant Matches (Parts / Chapters / Colored / Extras)
 *   3. Same Artist / Circle
 *   4. Same Author
 *   5. Similar Tags / Content
 *   6. Sources with No Results (collapsed by default with count)
 *   7. Failed Sources with error message (collapsed by default with count)
 */
object RojSmartSearchEngine {

    private val _config = MutableStateFlow(RojSmartSearchConfig())
    val config: StateFlow<RojSmartSearchConfig> = _config.asStateFlow()
    private val _advancedQuery = MutableStateFlow(RojAdvancedSearchQuery())
    val advancedQuery: StateFlow<RojAdvancedSearchQuery> = _advancedQuery.asStateFlow()

    fun setAdvancedQuery(q: RojAdvancedSearchQuery) {
        _advancedQuery.value = q
        updateConfig { it.copy(safetyFilter = q.safetyFilter, similarTagThresholdPct = q.minTagMatchPct) }
    }

    fun clearAdvancedQuery() {
        _advancedQuery.value = RojAdvancedSearchQuery(safetyFilter = _config.value.safetyFilter)
    }

    fun setSafetyFilter(sf: RojSourceSafetyFilter) {
        updateConfig { it.copy(safetyFilter = sf) }
    }

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences("roj_smart_search_prefs", Context.MODE_PRIVATE)
            prefs = p
            _config.value = RojSmartSearchConfig(
                enabled = p.getBoolean("enabled", false),
                autoCleanComplexQuery = p.getBoolean("auto_clean", true),
                parallelArtistSearch = p.getBoolean("parallel_artist", true),
                showExactSection = p.getBoolean("sec_exact", true),
                showCloseSection = p.getBoolean("sec_close", true),
                showArtistSection = p.getBoolean("sec_artist", true),
                showAuthorSection = p.getBoolean("sec_author", true),
                showSimilarTagsSection = p.getBoolean("sec_tags", true),
                collapseNoResultsByDefault = p.getBoolean("col_empty", true),
                collapseFailedByDefault = p.getBoolean("col_failed", true),
                safetyFilter = RojSourceSafetyFilter.fromId(p.getString("safety_filter", "all")),
                similarTagThresholdPct = p.getInt("sim_tag_pct", 80).coerceIn(30, 100),
                showSeriesSection = p.getBoolean("sec_series", true),
                showStudioSection = p.getBoolean("sec_studio", true),
            )
        }
    }

    fun updateConfig(transform: (RojSmartSearchConfig) -> RojSmartSearchConfig) {
        val next = transform(_config.value)
        _config.value = next
        prefs?.edit()?.apply {
            putBoolean("enabled", next.enabled)
            putBoolean("auto_clean", next.autoCleanComplexQuery)
            putBoolean("parallel_artist", next.parallelArtistSearch)
            putBoolean("sec_exact", next.showExactSection)
            putBoolean("sec_close", next.showCloseSection)
            putBoolean("sec_artist", next.showArtistSection)
            putBoolean("sec_author", next.showAuthorSection)
            putBoolean("sec_tags", next.showSimilarTagsSection)
            putBoolean("col_empty", next.collapseNoResultsByDefault)
            putBoolean("col_failed", next.collapseFailedByDefault)
            putString("safety_filter", next.safetyFilter.id)
            putInt("sim_tag_pct", next.similarTagThresholdPct)
            putBoolean("sec_series", next.showSeriesSection)
            putBoolean("sec_studio", next.showStudioSection)
        }?.apply()
    }

    fun toggleEnabled() = updateConfig { it.copy(enabled = !it.enabled) }

    private val NOISE_TAGS = setOf(
        "english", "eng", "arabic", "ar", "japanese", "jp", "chinese", "korean",
        "translated", "uncensored", "decensored", "digital", "colored", "full color",
        "color", "ongoing", "complete", "completed", "raw", "extras", "+ extras",
        "ملون", "ملونة", "مترجم", "مترجمة", "كامل", "كاملة",
    )

    private val VARIANT_NOISE_REGEX = Regex(
        """(?i)(\b(?:ch(?:apter)?|pt|part|vol(?:ume)?|ep(?:isode)?|extra(?:s)?|omake|colored|full\s*color|decensored|uncensored|digital|all\s*parts)\b[\s.:#-]*\d*|\+\s*extras?|الفصل\s*\d*|الجزء\s*\d*|ملون(?:ة)?)""",
    )

    /**
     * Parses a raw search string into clean alternate titles, extracted groups/artists,
     * and the deduplicated list of queries to run across Mihon sources.
     */
    fun decomposeQuery(rawQuery: String, cfg: RojSmartSearchConfig = _config.value): RojDecomposedQuery {
        return runCatching { decomposeQueryInternal(rawQuery, cfg) }.getOrElse {
            val safe = rawQuery.trim()
            RojDecomposedQuery(safe, listOf(safe), safe, emptyList(), emptyList(), if (safe.isNotBlank()) listOf(safe) else emptyList())
        }
    }

    private fun decomposeQueryInternal(rawQuery: String, cfg: RojSmartSearchConfig): RojDecomposedQuery {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            return RojDecomposedQuery("", emptyList(), "", emptyList(), emptyList(), emptyList())
        }

        val groups = mutableListOf<String>()
        val artists = mutableListOf<String>()

        // 1. Extract leading `[Group (Artist)]` or `[Artist]` tags
        val bracketRegex = Regex("""\[([^\]]+)\]|\(([^)]+)\)""")
        var working = trimmed
        for (m in bracketRegex.findAll(trimmed)) {
            val content = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
            val lower = content.lowercase(Locale.US)
            if (lower in NOISE_TAGS || Regex("""^c\d{2,3}$""").matches(lower) || lower.startsWith("+")) {
                continue
            }
            // Check for `Group (Artist)` pattern inside [...]
            val innerParen = Regex("""^(.+?)\s*\(([^)]+)\)$""").find(content)
            if (innerParen != null) {
                val g = innerParen.groupValues[1].trim()
                val a = innerParen.groupValues[2].trim()
                if (g.length >= 2) groups.add(g)
                if (a.length >= 2) artists.add(a)
            } else if (m.value.startsWith("[") && m.range.first < trimmed.length / 2) {
                // Early bracket is usually group/artist; late bracket is usually translator/language
                if (content.length >= 2 && !lower.contains("scan") && !lower.contains("trans")) {
                    groups.add(content)
                }
            }
        }

        // 2. Strip all [...] and (...) and {...} blocks to isolate core titles
        working = working
            .replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\{[^}]*\}"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        // 3. Split alternate titles on `|` or ` / `
        val rawTitleParts = working
            .split(Regex("""\s*\|\s*|\s+/\s+"""))
            .map { stripVariantNoise(it) }
            .filter { it.length >= 2 }
            .distinct()

        val cleanTitles = if (rawTitleParts.isNotEmpty()) rawTitleParts else listOf(stripVariantNoise(trimmed).ifBlank { trimmed })
        val primary = cleanTitles.first()

        // 4. Build smart queries to run
        val queries = LinkedHashSet<String>()
        if (cfg.autoCleanComplexQuery) {
            // Add primary clean title (and second alt title if present, e.g. English title after `|`)
            queries.add(primary)
            cleanTitles.getOrNull(1)?.let { queries.add(it) }
        } else {
            queries.add(trimmed)
        }
        if (cfg.parallelArtistSearch) {
            artists.firstOrNull()?.let { queries.add(it) }
        }

        return RojDecomposedQuery(
            rawQuery = trimmed,
            cleanTitles = cleanTitles,
            primaryCleanTitle = primary,
            extractedGroups = groups.distinct(),
            extractedArtists = artists.distinct(),
            searchQueriesToRun = queries.toList(),
        )
    }

    fun stripVariantNoise(title: String): String {
        return title
            .replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(VARIANT_NOISE_REGEX, " ")
            .replace(Regex("""[^\p{L}\p{N}\s&'-]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun normalizeForCompare(s: String): String {
        return stripVariantNoise(s)
            .lowercase(Locale.US)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /**
     * Combined Token Jaccard + Substring + Normalized Levenshtein similarity score in [0.0..1.0].
     */
    fun titleSimilarity(queryTitle: String, candidateTitle: String): Float {
        val a = normalizeForCompare(queryTitle)
        val b = normalizeForCompare(candidateTitle)
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1.0f

        // Check if candidate has `|` alternate titles — score against best part!
        if (candidateTitle.contains('|')) {
            val bestPart = candidateTitle.split('|')
                .map { titleSimilarity(queryTitle, it) }
                .maxOrNull() ?: 0f
            if (bestPart > 0.85f) return bestPart
        }

        val tokensA = a.split(' ').filter { it.length >= 2 }.toSet()
        val tokensB = b.split(' ').filter { it.length >= 2 }.toSet()
        val jaccard = if (tokensA.isNotEmpty() && tokensB.isNotEmpty()) {
            val inter = tokensA.intersect(tokensB).size.toFloat()
            val union = tokensA.union(tokensB).size.toFloat()
            inter / union
        } else {
            0f
        }

        val containsBoost = when {
            b.contains(a) || a.contains(b) -> {
                val lenRatio = min(a.length, b.length).toFloat() / max(a.length, b.length).toFloat()
                0.72f + lenRatio * 0.25f
            }
            else -> 0f
        }

        if (containsBoost >= 0.90f || jaccard >= 0.90f) {
            return max(containsBoost, jaccard * 0.95f)
        }
        val lenRatio = min(a.length, b.length).toFloat() / max(a.length, b.length).toFloat()
        val lev = if (jaccard > 0f || containsBoost > 0f || (lenRatio >= 0.45f && sharesNgram(a, b))) {
            normalizedLevenshtein(a, b)
        } else {
            0f
        }
        return max(containsBoost, max(jaccard * 0.95f, lev))
    }

    private fun normalizedLevenshtein(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        if (maxLen > 120) return 0f
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return (1f - prev[b.length].toFloat() / maxLen).coerceIn(0f, 1f)
    }

    /**
     * Organizes raw Global Search results from Mihon into clean, prioritized tiers.
     */
    fun organizeResults(
        rawQuery: String,
        items: Map<Source, SearchItemResult>,
        cfg: RojSmartSearchConfig = _config.value,
    ): RojSmartSearchOrganized {
        val dec = decomposeQuery(rawQuery, cfg)
        val exact = mutableListOf<RojRankedMangaResult>()
        val close = mutableListOf<RojRankedMangaResult>()
        val artistList = mutableListOf<RojRankedMangaResult>()
        val authorList = mutableListOf<RojRankedMangaResult>()
        val similar = mutableListOf<RojRankedMangaResult>()
        val loading = mutableListOf<Source>()
        val empty = mutableListOf<Source>()
        val failed = mutableListOf<Pair<Source, String>>()

        val artistNeedles = (dec.extractedArtists + dec.extractedGroups)
            .map { it.lowercase(Locale.US) }
            .filter { it.length >= 2 }

        for ((source, result) in items) {
            when (result) {
                SearchItemResult.Loading -> loading.add(source)
                is SearchItemResult.Error -> failed.add(source to (result.throwable.message ?: rojLabel("فشل الاتصال بالمصدر")))
                is SearchItemResult.Success -> {
                    if (result.result.isEmpty()) {
                        empty.add(source)
                        continue
                    }
                    for (manga in result.result) {
                        val bestScore = dec.cleanTitles.maxOfOrNull { titleSimilarity(it, manga.title) }
                            ?: titleSimilarity(rawQuery, manga.title)
                        val titleLower = manga.title.lowercase(Locale.US)
                        val artistField = manga.artist.orEmpty().lowercase(Locale.US)
                        val authorField = manga.author.orEmpty().lowercase(Locale.US)

                        val matchesArtist = artistNeedles.any { needle ->
                            artistField.contains(needle) || titleLower.contains("($needle)") || titleLower.contains("[$needle]")
                        }
                        val matchesAuthor = artistNeedles.any { needle ->
                            authorField.contains(needle)
                        }

                        when {
                            bestScore >= 0.90f -> exact.add(
                                RojRankedMangaResult(manga, source, bestScore, rojLabel("مطابقة تامة")),
                            )
                            bestScore >= 0.48f -> close.add(
                                RojRankedMangaResult(manga, source, bestScore, rojLabel("تشابه") + " ${(bestScore * 100).toInt()}%"),
                            )
                            matchesArtist -> artistList.add(
                                RojRankedMangaResult(manga, source, 0.70f, rojLabel("نفس الرسام/المجموعة")),
                            )
                            matchesAuthor -> authorList.add(
                                RojRankedMangaResult(manga, source, 0.65f, rojLabel("نفس المؤلف")),
                            )
                            else -> similar.add(
                                RojRankedMangaResult(manga, source, bestScore, rojLabel("محتوى/نتيجة ذات صلة")),
                            )
                        }
                    }
                }
            }
        }

        return RojSmartSearchOrganized(
            decomposed = dec,
            exactMatches = exact.sortedByDescending { it.score },
            closeAndVariantMatches = close.sortedByDescending { it.score },
            sameArtistMatches = artistList.sortedByDescending { it.score },
            sameAuthorMatches = authorList.sortedByDescending { it.score },
            similarContentMatches = similar.sortedByDescending { it.score },
            loadingSources = loading,
            emptySources = empty,
            failedSources = failed,
        )
    }

    private fun sharesNgram(a: String, b: String): Boolean {
        val n = if (min(a.length, b.length) >= 3) 3 else 2
        if (a.length < n || b.length < n) return a.firstOrNull() == b.firstOrNull()
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        val grams = HashSet<String>((shorter.length - n + 1) * 2)
        for (i in 0..shorter.length - n) {
            grams.add(shorter.substring(i, i + n))
        }
        for (i in 0..longer.length - n) {
            if (longer.substring(i, i + n) in grams) return true
        }
        return false
    }

    /**
     * Adaptive concurrency tailored for mid-range & low-RAM Android devices
     * (4 concurrent source searches on mid-range, 6 on high-end).
     */
    fun recommendedConcurrency(context: Context?): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        val isLowRam = runCatching {
            val am = context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)
        return when {
            isLowRam || cores <= 4 -> 3
            cores <= 6 -> 4
            else -> 6
        }
    }

    /**
     * Bounded, thread-safe in-memory LRU cache (max 20 entries, 5-minute TTL)
     * to make repeat queries and filter toggles instant with tiny RAM footprint.
     */
    class RojSearchLruCache<V>(
        private val maxEntries: Int = 20,
        private val ttlMs: Long = 5 * 60 * 1000L,
    ) {
        private data class Entry<V>(val value: V, val expiresAt: Long)

        private val map = object : LinkedHashMap<String, Entry<V>>(maxEntries + 2, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<V>>?): Boolean {
                return size > maxEntries
            }
        }

        @Synchronized
        fun get(key: String, nowMs: Long = System.currentTimeMillis()): V? {
            val e = map[key] ?: return null
            if (nowMs > e.expiresAt) {
                map.remove(key)
                return null
            }
            return e.value
        }

        @Synchronized
        fun put(key: String, value: V, nowMs: Long = System.currentTimeMillis()) {
            map[key] = Entry(value, nowMs + ttlMs)
        }

        @Synchronized
        fun clear() {
            map.clear()
        }

        @Synchronized
        fun size(): Int = map.size
    }
}
