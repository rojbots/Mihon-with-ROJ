// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.interactor.GetLibraryManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * A tag search result combining Tier 1 (live site tag + optional popularity count)
 * and Tier 2 (user's growing local translated tag encyclopedia).
 *
 * IMPORTANT: [arabicLabel] is ONLY populated from the user's own saved translations
 * in [RojTagDictionaryStore] — never auto-translated!
 */
data class RojTagCandidate(
    val canonicalTag: String,
    val arabicLabel: String = "",
    val count: Int? = null,
    val fromSite: Boolean = false,
    val fromUserDict: Boolean = false,
)

/**
 * Pure-JVM 2-Tier Smart Tag Matcher & Popularity Ranker (ROJ v7.1.0).
 *
 * - Supports English OR Arabic search (typing Arabic finds the matching saved English tag!).
 * - Merges Tier 1 (live site tags with popularity counts) + Tier 2 (user's saved translated
 *   tag encyclopedia + library tags), attaching user Arabic translations strictly from saved files.
 * - Sorts results cleanly: match tier (Exact > Prefix > Contains > Fuzzy), then site popularity
 *   count descending (e.g. `(8938) big ass` before `(838) big car`), then user-saved tags first.
 */
object RojFuzzyTagMatcher {

    private val recentTags = mutableListOf<String>()

    fun recordRecentTag(tag: String) {
        val clean = tag.trim()
        if (clean.isEmpty()) return
        synchronized(recentTags) {
            recentTags.removeAll { it.equals(clean, ignoreCase = true) }
            recentTags.add(0, clean)
            if (recentTags.size > 8) recentTags.removeAt(recentTags.lastIndex)
        }
    }

    fun getRecentTags(): List<String> = synchronized(recentTags) { recentTags.toList() }

    fun normalizeTag(s: String): String =
        s.trim().lowercase(Locale.US).replace('_', ' ').replace('-', ' ').replace(Regex("\\s+"), " ")

    /**
     * Merges Tier 1 live site items with Tier 2 user encyclopedia entries, attaching saved Arabic
     * translations ONLY from [userDictionaryResolver] (never auto-translating).
     */
    fun mergeTier1AndTier2(
        siteItems: List<RojSiteTagItem>,
        userDictEntries: List<RojTagEntry>,
        libraryTags: List<String>,
        userDictionaryResolver: (String) -> String?,
    ): List<RojTagCandidate> {
        val merged = LinkedHashMap<String, RojTagCandidate>()

        // 1. Tier 1: Live site tags (carry popularity count when provided by site)
        for (item in siteItems) {
            val clean = item.tag.trim()
            if (clean.isEmpty()) continue
            val key = normalizeTag(clean)
            val savedAr = userDictionaryResolver(clean).orEmpty()
            merged[key] = RojTagCandidate(
                canonicalTag = clean,
                arabicLabel = savedAr,
                count = item.count,
                fromSite = true,
                fromUserDict = savedAr.isNotBlank(),
            )
        }

        // 2. Tier 2A: User's growing translated tag encyclopedia (RojTagDictionaryStore)
        for (entry in userDictEntries) {
            val clean = entry.tag.trim()
            if (clean.isEmpty()) continue
            val key = normalizeTag(clean)
            val existing = merged[key]
            if (existing == null) {
                merged[key] = RojTagCandidate(
                    canonicalTag = clean,
                    arabicLabel = entry.translation.trim(),
                    count = null,
                    fromSite = false,
                    fromUserDict = true,
                )
            } else if (existing.arabicLabel.isBlank() && entry.translation.isNotBlank()) {
                merged[key] = existing.copy(
                    arabicLabel = entry.translation.trim(),
                    fromUserDict = true,
                )
            }
        }

        // 3. Tier 2B: Tags/artists discovered in user's local Mihon library
        for (raw in libraryTags) {
            val clean = raw.trim()
            if (clean.length < 2) continue
            val key = normalizeTag(clean)
            if (!merged.containsKey(key)) {
                val savedAr = userDictionaryResolver(clean).orEmpty()
                merged[key] = RojTagCandidate(
                    canonicalTag = clean,
                    arabicLabel = savedAr,
                    count = null,
                    fromSite = false,
                    fromUserDict = savedAr.isNotBlank(),
                )
            }
        }

        return merged.values.toList()
    }

    /**
     * Searches & ranks tag candidates by:
     * 1. Match tier: Exact (4) > Prefix (3) > Word/Contains (2) > Fuzzy (1)
     * 2. Popularity count descending (`(8938)` before `(838)`)
     * 3. User-translated encyclopedia entries prioritized over unranked items
     * 4. Alphabetical tie-breaker
     */
    fun search(query: String, pool: List<RojTagCandidate>, limit: Int = 35): List<RojTagCandidate> {
        val q = normalizeTag(query)
        if (q.isEmpty()) {
            return pool.sortedWith(
                compareByDescending<RojTagCandidate> { it.count ?: -1 }
                    .thenByDescending { it.fromUserDict }
                    .thenBy { it.canonicalTag.lowercase(Locale.US) },
            ).take(limit)
        }

        data class Scored(val cand: RojTagCandidate, val tier: Int, val fuzzy: Float)

        val scored = pool.mapNotNull { cand ->
            val normTag = normalizeTag(cand.canonicalTag)
            val normAr = normalizeTag(cand.arabicLabel)
            val tagWords = normTag.split(' ')
            val arWords = if (normAr.isNotEmpty()) normAr.split(' ') else emptyList()

            when {
                normTag == q || (normAr.isNotEmpty() && normAr == q) ->
                    Scored(cand, 4, 1.0f)

                normTag.startsWith(q) || (normAr.isNotEmpty() && normAr.startsWith(q)) ->
                    Scored(cand, 3, 0.95f)

                tagWords.any { it.startsWith(q) } || arWords.any { it.startsWith(q) } ->
                    Scored(cand, 2, 0.88f)

                normTag.contains(q) || (normAr.isNotEmpty() && normAr.contains(q)) ->
                    Scored(cand, 2, 0.82f)

                else -> {
                    val s1 = fuzzyScore(q, normTag)
                    val s2 = if (normAr.isNotEmpty()) fuzzyScore(q, normAr) else 0f
                    val best = max(s1, s2)
                    if (best >= 0.52f) Scored(cand, 1, best) else null
                }
            }
        }

        return scored
            .sortedWith(
                compareByDescending<Scored> { it.tier }
                    .thenByDescending { it.cand.count ?: -1 }
                    .thenByDescending { it.fuzzy }
                    .thenByDescending { it.cand.fromUserDict }
                    .thenBy { it.cand.canonicalTag.lowercase(Locale.US) },
            )
            .take(limit)
            .map { it.cand }
    }

    private fun fuzzyScore(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        if (maxLen > 64) return 0f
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

    fun appendTagWithComma(existing: String, tag: String, exclude: Boolean): String {
        val cleanTag = if (exclude && !tag.startsWith("-")) "-$tag" else tag
        val cur = existing.trim()
        if (cur.isEmpty()) return cleanTag
        val sep = if (cur.endsWith(",")) " " else ", "
        return "$cur$sep$cleanTag"
    }

    fun formatCount(count: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(count)
}

/**
 * 2-Tier Smart Tag Picker & Growing Local Encyclopedia (ROJ v7.1.0).
 *
 * - Tier 1: Queries active site's live tag list + popularity counts when available.
 * - Tier 2: Seamless fallback & merge with user's growing translated tag encyclopedia
 *   (`RojTagDictionaryStore`) + local Mihon library tags.
 * - NEVER auto-translates tags: displays Arabic translation ONLY if already saved by the user.
 * - Supports searching in English OR Arabic (returns the canonical English tag for the site filter).
 */
@Composable
fun RojSmartTagPickerDialog(
    fieldLabel: String,
    currentValue: String,
    sourceName: String = "",
    sourceBaseUrl: String = "",
    onAppendTag: (newValue: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var excludeMode by remember { mutableStateOf(false) }
    var liveValue by remember(currentValue) { mutableStateOf(currentValue) }
    var isFetchingSite by remember { mutableStateOf(false) }
    var siteTagCount by remember { mutableStateOf(0) }
    var libraryTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var siteItems by remember { mutableStateOf<List<RojSiteTagItem>>(emptyList()) }
    val recentList = remember { mutableStateListOf<String>().apply { addAll(RojFuzzyTagMatcher.getRecentTags()) } }

    // Load Tier 2 local encyclopedia & library tags immediately
    LaunchedEffect(fieldLabel) {
        RojTagDictionaryStore.init(context)
        libraryTags = withContext(Dispatchers.IO) {
            val lowerField = fieldLabel.lowercase(Locale.US)
            val lib = runCatching { Injekt.get<GetLibraryManga>().await() }.getOrDefault(emptyList())
            val out = LinkedHashSet<String>()
            for (lm in lib) {
                if (lowerField.contains("artist") || lowerField.contains("author")) {
                    lm.manga.artist?.split(',')?.forEach { a -> a.trim().takeIf { it.length >= 2 }?.let { out.add(it) } }
                    lm.manga.author?.split(',')?.forEach { a -> a.trim().takeIf { it.length >= 2 }?.let { out.add(it) } }
                } else {
                    lm.manga.genre.orEmpty().forEach { g -> g.trim().takeIf { it.length >= 2 }?.let { out.add(it) } }
                }
            }
            out.toList()
        }
    }

    // Tier 1: Debounced live site tag query (only when field is tag/genre-like and query is Latin or empty)
    LaunchedEffect(query, sourceBaseUrl, sourceName, fieldLabel) {
        val lowerField = fieldLabel.lowercase(Locale.US)
        val isTagField = lowerField.contains("tag") || lowerField.contains("genre") || lowerField.contains("categor") || lowerField.contains("وسم") || lowerField.contains("تصنيف")
        val hasArabicQuery = query.any { it.code in 0x0600..0x06FF }
        if (!isTagField || (sourceBaseUrl.isBlank() && sourceName.isBlank()) || hasArabicQuery) {
            isFetchingSite = false
            return@LaunchedEffect
        }
        if (query.isNotBlank()) delay(280L)
        isFetchingSite = true
        val fetched = withContext(Dispatchers.IO) {
            RojSiteTagFetcher.fetchLiveTags(sourceName, sourceBaseUrl, query)
        }
        if (fetched.isNotEmpty()) {
            siteItems = fetched
            siteTagCount = fetched.size
        }
        isFetchingSite = false
    }

    val userEntries = RojTagDictionaryStore.entries.value
    val mergedPool = remember(siteItems, userEntries, libraryTags, sourceName) {
        RojFuzzyTagMatcher.mergeTier1AndTier2(
            siteItems = siteItems,
            userDictEntries = userEntries,
            libraryTags = libraryTags,
            userDictionaryResolver = { tag -> RojTagDictionaryStore.resolve(tag, sourceName) },
        )
    }
    val matches = remember(query, mergedPool) {
        RojFuzzyTagMatcher.search(query, mergedPool, limit = 40)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("موسوعة التاغات الذكية ·") + " " + "$fieldLabel"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                val statusLabel = when {
                    siteTagCount > 0 -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الموقع (") + "$siteTagCount" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاغ) + موسوعتك (") + "${userEntries.size}" + ")")
                    userEntries.isNotEmpty() -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("موسوعتك المحفوظة (") + "${userEntries.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاغ مترجم)"))
                    else -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاغات مكتبتك المحلية (") + "${libraryTags.size}" + ")")
                }
                Text(
                    text = statusLabel,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (liveValue.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = liveValue,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    liveValue = ""
                                    onAppendTag("")
                                },
                            ) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مسح")), fontSize = 11.sp)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ابحث بالإنجليزية أو العربية (مثال: bi أو مدرسة)"))) },
                    singleLine = true,
                    trailingIcon = {
                        if (isFetchingSite) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = !excludeMode,
                        onClick = { excludeMode = false },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ تضمين")), fontSize = 11.sp) },
                    )
                    FilterChip(
                        selected = excludeMode,
                        onClick = { excludeMode = true },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("- استبعاد")), fontSize = 11.sp) },
                    )
                }

                // Quick recent tags bar when search box is empty
                if (query.isBlank() && recentList.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        recentList.forEach { rt ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.clickable {
                                    val updated = RojFuzzyTagMatcher.appendTagWithComma(liveValue, rt, excludeMode)
                                    liveValue = updated
                                    onAppendTag(updated)
                                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أُضيف:") + " " + "$rt"), Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Text(
                                    text = "↺ $rt",
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()

                if (matches.isEmpty()) {
                    Text(
                        text = if (query.isBlank()) {
                            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ابدأ بالكتابة للبحث في تاغات الموقع أو موسوعتك المحفوظة."))
                        } else {
                            rojLabel("لا توجد نتائج مطابقة") + " «$query»"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        items(matches, key = { it.canonicalTag.lowercase(Locale.US) }) { cand ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val updated = RojFuzzyTagMatcher.appendTagWithComma(
                                            existing = liveValue,
                                            tag = cand.canonicalTag,
                                            exclude = excludeMode,
                                        )
                                        liveValue = updated
                                        onAppendTag(updated)
                                        RojFuzzyTagMatcher.recordRecentTag(cand.canonicalTag)
                                        recentList.clear()
                                        recentList.addAll(RojFuzzyTagMatcher.getRecentTags())
                                        query = ""
                                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أُضيف:") + " " + "${cand.canonicalTag}"), Toast.LENGTH_SHORT).show()
                                    },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    // Canonical English Tag + Optional Site Popularity Count
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        if (cand.count != null) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                            ) {
                                                Text(
                                                    text = RojFuzzyTagMatcher.formatCount(cand.count),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = cand.canonicalTag,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    // User-Saved Arabic Translation ONLY (never auto-translated!)
                                    if (cand.arabicLabel.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                        ) {
                                            Text(
                                                text = cand.arabicLabel,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم"))) }
        },
    )
}
