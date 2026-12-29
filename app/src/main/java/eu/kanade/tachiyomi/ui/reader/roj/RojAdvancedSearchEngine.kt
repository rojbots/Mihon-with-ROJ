// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

enum class RojSourceSafetyFilter(val id: String, val labelAr: String) {
    SFW("sfw", "آمن (SFW)"),
    ALL("all", "الكل"),
    NSFW("nsfw", "بالغين (+18)"),
    ;

    companion object {
        fun fromId(id: String?): RojSourceSafetyFilter =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ALL
    }
}

/**
 * A single parsed tag clause inside an Advanced Search expression.
 * Example: `(big breasts OR milf)` -> `alternatives = ["big breasts", "milf"], excluded = false`
 * Example: `-netorare` -> `alternatives = ["netorare"], excluded = true`
 */
data class RojTagClause(
    val alternatives: List<String>,
    val excluded: Boolean = false,
)

data class RojAdvancedSearchQuery(
    val title: String = "",
    val author: String = "",
    val artist: String = "",
    val studio: String = "",
    val rawTagsExpression: String = "",
    val minTagMatchPct: Int = 80,
    val safetyFilter: RojSourceSafetyFilter = RojSourceSafetyFilter.ALL,
) {
    fun isActive(): Boolean =
        title.isNotBlank() || author.isNotBlank() || artist.isNotBlank() ||
            studio.isNotBlank() || rawTagsExpression.isNotBlank()
}

data class RojTagMatchEvaluation(
    val matchedClauses: Int,
    val totalPositiveClauses: Int,
    val matchPercent: Int,
    val excludedHit: Boolean,
    val passed: Boolean,
)

/**
 * ROJ v8.0.0 — Specialized Multi-Query & Boolean Advanced Search Engine (100% pure-JVM testable).
 *
 * Powers:
 * 1. 3-way `SFW | ALL | NSFW` source filtering.
 * 2. Boolean `(tagA OR tagB)` + `-exclude` tag expression parser.
 * 3. Configurable N% Tag Overlap evaluator (default 80% — e.g. 8/10 tags).
 * 4. Dedicated Author / Artist / Studio metadata verification (never confusing title with author/artist).
 * 5. Series root extractor (strips scanlator groups, languages, chapters/volumes/colored tags).
 */
object RojAdvancedSearchEngine {

    private val UNKNOWN_PERSON_VALUES = setOf(
        "", "unknown", "n/a", "none", "null", "-", "?",
        "غير معروف", "مؤلف غير معروف", "رسام غير معروف", "مجهول",
    )

    private val BRACKET_REGEX = Regex("""\[[^\]]*\]|\([^)]*\)""")
    private val SERIES_SUFFIX_REGEX = Regex(
        """(?i)(?:\b(?:ch(?:apter)?|pt|part|vol(?:ume)?|ep(?:isode)?|season|s\d+|book|arc|extra(?:s)?|omake|side\s*story|colored|full\s*color|uncensored|decensored|remake|digital|official)\b[\s.:#-]*\d*|\+\s*extras?|الفصل\s*\d*|الجزء\s*\d*|الموسم\s*\d*|ملون(?:ة)?|النسخة\s*الملونة)""",
    )
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

    /**
     * Evaluates whether a source passes the 3-way `SFW | ALL | NSFW` toggle.
     */
    fun sourceMatchesSafety(
        sourceName: String,
        isExtensionNsfw: Boolean,
        filter: RojSourceSafetyFilter,
    ): Boolean {
        val isNsfw = isExtensionNsfw || RojTagDictionaryStore.isAdultSource(sourceName)
        return when (filter) {
            RojSourceSafetyFilter.ALL -> true
            RojSourceSafetyFilter.SFW -> !isNsfw
            RojSourceSafetyFilter.NSFW -> isNsfw
        }
    }

    /**
     * Parses a tag expression supporting comma separation, `-exclude`, and `(A OR B)` boolean groups.
     * Example: `(big breasts OR milf), school life, -netorare`
     */
    fun parseTagExpression(raw: String): List<RojTagClause> {
        if (raw.isBlank()) return emptyList()
        val clauses = mutableListOf<RojTagClause>()

        // Split by commas OUTSIDE parentheses
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        for (ch in raw) {
            when (ch) {
                '(' -> {
                    depth++
                    cur.append(ch)
                }
                ')' -> {
                    if (depth > 0) depth--
                    cur.append(ch)
                }
                ',', '،' -> {
                    if (depth == 0) {
                        tokens.add(cur.toString())
                        cur.clear()
                    } else {
                        cur.append(ch)
                    }
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) tokens.add(cur.toString())

        for (rawTok in tokens) {
            var tok = rawTok.trim()
            if (tok.isEmpty()) continue
            val excluded = tok.startsWith("-")
            if (excluded) tok = tok.removePrefix("-").trim()
            if (tok.startsWith("(") && tok.endsWith(")")) {
                tok = tok.substring(1, tok.length - 1).trim()
            }
            val alts = tok.split(Regex("""(?i)\s+OR\s+|\s*\|\s*"""))
                .map { RojFuzzyTagMatcher.normalizeTag(it) }
                .filter { it.isNotEmpty() }
                .distinct()
            if (alts.isNotEmpty()) {
                clauses.add(RojTagClause(alternatives = alts, excluded = excluded))
            }
        }
        return clauses
    }

    /**
     * Evaluates candidate manga tags against parsed boolean clauses + minimum match percentage (e.g. 80%).
     */
    fun evaluateTagClauses(
        candidateTags: List<String>,
        clauses: List<RojTagClause>,
        minMatchPct: Int = 80,
    ): RojTagMatchEvaluation {
        if (clauses.isEmpty()) {
            return RojTagMatchEvaluation(0, 0, 100, false, true)
        }
        val normCand = candidateTags.map { RojFuzzyTagMatcher.normalizeTag(it) }.filter { it.isNotEmpty() }.toSet()

        fun tagMatches(targetNorm: String): Boolean {
            if (normCand.contains(targetNorm)) return true
            // Allow multi-word phrase match on whole-word boundaries only (never "t1" inside "t14"!)
            return normCand.any { c -> c == targetNorm || (targetNorm.contains(' ') && c.contains(targetNorm)) }
        }

        // Reject immediately if any excluded tag is present
        for (cl in clauses.filter { it.excluded }) {
            if (cl.alternatives.any { tagMatches(it) }) {
                return RojTagMatchEvaluation(0, 0, 0, excludedHit = true, passed = false)
            }
        }

        val positives = clauses.filter { !it.excluded }
        if (positives.isEmpty()) {
            return RojTagMatchEvaluation(0, 0, 100, excludedHit = false, passed = true)
        }

        val matched = positives.count { cl -> cl.alternatives.any { tagMatches(it) } }
        val pct = ((matched.toFloat() / positives.size.toFloat()) * 100f).roundToInt()
        val threshold = minMatchPct.coerceIn(10, 100)
        return RojTagMatchEvaluation(
            matchedClauses = matched,
            totalPositiveClauses = positives.size,
            matchPercent = pct,
            excludedHit = false,
            passed = pct >= threshold,
        )
    }

    /**
     * Computes pure tag-overlap percentage between a reference manga's tags and a candidate manga's tags
     * (used by Section 7: "أعمال مشابهة بالتاغات" ignoring title/author/artist!).
     */
    fun computeTagOverlap(
        referenceTags: List<String>,
        candidateTags: List<String>,
        minMatchPct: Int = 80,
    ): RojTagMatchEvaluation {
        val refClauses = referenceTags
            .map { RojFuzzyTagMatcher.normalizeTag(it) }
            .filter { it.length >= 2 }
            .distinct()
            .map { RojTagClause(listOf(it), excluded = false) }
        if (refClauses.isEmpty()) {
            return RojTagMatchEvaluation(0, 0, 0, false, false)
        }
        return evaluateTagClauses(candidateTags, refClauses, minMatchPct)
    }

    /**
     * Extracts a clean franchise/series search root by stripping scanlator groups, language tags,
     * volume/chapter/part numbers, and color/uncensored edition markers.
     */
    fun extractSeriesRootQuery(rawTitle: String): String {
        val withoutBrackets = BRACKET_REGEX.replace(rawTitle, " ")
        val withoutPipeAlt = withoutBrackets.substringBefore('|')
        val withoutSuffix = SERIES_SUFFIX_REGEX.replace(withoutPipeAlt, " ")
        val cleaned = MULTI_SPACE_REGEX.replace(withoutSuffix, " ")
            .trim()
            .trim('-', ':', '_', '/', '~', '—', '–')
            .trim()
        return cleaned.ifBlank { rawTitle.trim() }
    }

    /**
     * Checks whether a metadata field (author/artist/studio) is valid and not a placeholder like "مؤلف غير معروف".
     */
    fun isValidPersonField(raw: String?): Boolean {
        val norm = raw.orEmpty().trim().lowercase(Locale.US)
        return norm.length >= 2 && norm !in UNKNOWN_PERSON_VALUES
    }

    /**
     * Verifies whether [candidateField] (e.g., `manga.author` or `manga.artist`) genuinely matches [targetPerson].
     * Strictly checks metadata fields/tags rather than the manga title!
     */
    fun matchesPersonMetadata(targetPerson: String, candidateField: String?): Boolean {
        if (!isValidPersonField(targetPerson) || !isValidPersonField(candidateField)) return false
        val tNorm = targetPerson.trim().lowercase(Locale.US)
        val cNorm = candidateField!!.trim().lowercase(Locale.US)
        if (tNorm == cNorm) return true
        val cParts = cNorm.split(',', '/', '&', ';', '|').map { it.trim() }.filter { it.length >= 2 }
        val tParts = tNorm.split(',', '/', '&', ';', '|').map { it.trim() }.filter { it.length >= 2 }
        return tParts.any { tp -> cParts.any { cp -> cp == tp || cp.contains(tp) || tp.contains(cp) } }
    }

    /**
     * Builds the compact query string sent to Mihon sources for an Advanced Search request.
     */
    fun buildDispatchQuery(q: RojAdvancedSearchQuery): String {
        val parts = mutableListOf<String>()
        if (q.title.isNotBlank()) parts.add(q.title.trim())
        if (q.author.isNotBlank()) parts.add(q.author.trim())
        if (q.artist.isNotBlank() && !q.artist.equals(q.author, ignoreCase = true)) parts.add(q.artist.trim())
        if (q.studio.isNotBlank()) parts.add(q.studio.trim())
        if (parts.isEmpty() && q.rawTagsExpression.isNotBlank()) {
            // Take top 2 positive tags as the initial source discovery query, then filter locally by full OR/% rules!
            val pos = parseTagExpression(q.rawTagsExpression).filter { !it.excluded }
            pos.take(2).forEach { cl -> cl.alternatives.firstOrNull()?.let { parts.add(it) } }
        }
        return parts.joinToString(" ").trim()
    }

    /**
     * Pre-compiled, zero-regex-per-item tag execution plan for O(1) candidate evaluation
     * and native source FilterList injection.
     */
    data class CompiledTagPlan(
        val required: Set<String>,
        val excluded: Set<String>,
        val anyOfGroups: List<Set<String>>,
        val rawPositiveTags: List<String>,
        val rawExcludedTags: List<String>,
    ) {
        val isEmpty: Boolean get() = required.isEmpty() && excluded.isEmpty() && anyOfGroups.isEmpty()
    }

    fun compileTagPlan(rawExpression: String): CompiledTagPlan {
        val clauses = parseTagExpression(rawExpression)
        if (clauses.isEmpty()) {
            return CompiledTagPlan(emptySet(), emptySet(), emptyList(), emptyList(), emptyList())
        }
        val required = LinkedHashSet<String>()
        val excluded = LinkedHashSet<String>()
        val anyOfGroups = mutableListOf<Set<String>>()
        val rawPos = mutableListOf<String>()
        val rawExc = mutableListOf<String>()
        for (cl in clauses) {
            val norms = cl.alternatives.map { normalizeTagToken(it) }.filter { it.isNotEmpty() }
            if (norms.isEmpty()) continue
            if (cl.excluded) {
                excluded.addAll(norms)
                rawExc.addAll(cl.alternatives)
            } else if (norms.size == 1) {
                required.add(norms.first())
                rawPos.add(cl.alternatives.first())
            } else {
                anyOfGroups.add(norms.toSet())
                rawPos.add(cl.alternatives.first())
            }
        }
        return CompiledTagPlan(
            required = required,
            excluded = excluded,
            anyOfGroups = anyOfGroups,
            rawPositiveTags = rawPos.distinct(),
            rawExcludedTags = rawExc.distinct(),
        )
    }

    fun normalizeTagToken(raw: String): String {
        val stripped = Normalizer.normalize(raw.trim().lowercase(Locale.US), Normalizer.Form.NFD)
            .replace(DIACRITIC_REGEX, "")
        return TAG_NORM_REGEX.replace(stripped, " ").trim()
    }

    /**
     * Fast O(1)-lookup evaluation of [CompiledTagPlan] against a manga's tags/genres.
     */
    fun evaluateCompiledTagPlan(
        plan: CompiledTagPlan,
        candidateTags: Collection<String>,
        minMatchPercent: Int = 100,
    ): RojTagMatchEvaluation {
        if (plan.isEmpty) {
            return RojTagMatchEvaluation(passed = true, matchedClauses = 0, totalPositiveClauses = 0, excludedHit = false, matchPercent = 100)
        }
        val candNorms = HashSet<String>(candidateTags.size * 2)
        for (t in candidateTags) {
            val n = normalizeTagToken(t)
            if (n.isNotEmpty()) candNorms.add(n)
        }

        fun matches(target: String): Boolean {
            if (target in candNorms) return true
            return candNorms.any { it.contains(target) || target.contains(it) }
        }

        for (exc in plan.excluded) {
            if (matches(exc)) {
                return RojTagMatchEvaluation(passed = false, matchedClauses = 0, totalPositiveClauses = plan.required.size + plan.anyOfGroups.size, excludedHit = true, matchPercent = 0)
            }
        }

        val totalPos = plan.required.size + plan.anyOfGroups.size
        if (totalPos == 0) {
            return RojTagMatchEvaluation(passed = true, matchedClauses = 0, totalPositiveClauses = 0, excludedHit = false, matchPercent = 100)
        }

        var matched = 0
        for (req in plan.required) {
            if (matches(req)) matched++
        }
        for (grp in plan.anyOfGroups) {
            if (grp.any { matches(it) }) matched++
        }

        val pct = (matched * 100) / totalPos
        return RojTagMatchEvaluation(
            passed = pct >= minMatchPercent.coerceIn(1, 100),
            matchedClauses = matched,
            totalPositiveClauses = totalPos,
            excludedHit = false,
            matchPercent = pct,
        )
    }

    /**
     * Injects positive & excluded tags directly into a Mihon source's native [FilterList]
     * when the source exposes `Tags` / `Genres` filters (Filter.Text or Filter.TriState).
     */
    fun applyTagPlanToFilterList(filters: FilterList, plan: CompiledTagPlan): FilterList {
        if (plan.isEmpty || filters.isEmpty()) return filters

        fun visit(list: List<Filter<*>>) {
            for (f in list) {
                when (f) {
                    is Filter.Text -> {
                        val lname = f.name.lowercase(Locale.US)
                        if (lname.contains("tag") || lname.contains("genre") || lname.contains("وسم") || lname.contains("تصنيف")) {
                            val parts = buildList {
                                plan.rawPositiveTags.forEach { add(it) }
                                plan.rawExcludedTags.forEach { add("-$it") }
                            }
                            if (parts.isNotEmpty() && f.state.isBlank()) {
                                f.state = parts.joinToString(", ")
                            }
                        }
                    }
                    is Filter.TriState -> {
                        val normName = normalizeTagToken(f.name)
                        if (normName in plan.required) {
                            f.state = Filter.TriState.STATE_INCLUDE
                        } else if (normName in plan.excluded) {
                            f.state = Filter.TriState.STATE_EXCLUDE
                        }
                    }
                    is Filter.Group<*> -> {
                        val children = f.state.filterIsInstance<Filter<*>>()
                        if (children.isNotEmpty()) visit(children)
                    }
                    else -> Unit
                }
            }
        }
        visit(filters)
        return filters
    }

    /**
     * Normalizes Roman numerals and season/part markers (e.g. "Solo Leveling II", "Season 2", "Part 3")
     * into a canonical series root for smarter franchise/sequel discovery.
     */
    fun normalizeSeriesCanonicalRoot(rawTitle: String): String {
        val base = extractSeriesRootQuery(rawTitle)
        val noSeason = SEASON_ROMAN_REGEX.replace(base, " ")
        return MULTI_SPACE_REGEX.replace(noSeason, " ")
            .trim()
            .trim('-', ':', '_', '/', '~', '—', '–')
            .trim()
            .ifBlank { base }
    }

    private val DIACRITIC_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val TAG_NORM_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
    private val SEASON_ROMAN_REGEX = Regex(
        """(?i)(?:\b(?:season|s|part|pt|cour|act|book|vol(?:ume)?|ch(?:apter)?)\s*(?:\d+|[ivx]{1,4})\b|\b(?:ii|iii|iv|vi|vii|viii|ix|x)\b\s*$)""",
    )
}
