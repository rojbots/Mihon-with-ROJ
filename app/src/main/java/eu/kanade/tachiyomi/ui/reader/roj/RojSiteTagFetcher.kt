// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * A single tag entry fetched from a live manga/doujin site (Tier 1).
 * [count] is null whenever the site does not publish an item count for that tag.
 */
data class RojSiteTagItem(
    val tag: String,
    val count: Int? = null,
)

/**
 * Tier 1 Live Site Tag Fetcher (ROJ v7.1.0).
 *
 * Attempts to fetch live matching tags (+ item counts when available) from the active source's
 * website before falling back silently to Tier 2 (the user's growing local tag encyclopedia).
 *
 * All HTML/JSON/count parsers are pure-JVM and 100% unit-testable.
 */
object RojSiteTagFetcher {

    private data class CacheEntry(
        val items: List<RojSiteTagItem>,
        val savedAtMs: Long = System.currentTimeMillis(),
    )

    private const val CACHE_TTL_MS = 10 * 60 * 1000L // 10 minutes
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    // Android ICU safe regexes (all ] and } escaped where needed)
    private val NHENTAI_TAG_REGEX = Regex(
        """<span\s+class="name"[^>]*>([^<]{1,64})</span>\s*<span\s+class="count"[^>]*>([^<]{1,20})</span>""",
        RegexOption.IGNORE_CASE,
    )
    private val GENERIC_TAG_LINK_REGEX = Regex(
        """<a[^>]+href="[^"]*(?:/tag/|/tags/|/genre/|/genres/)[^"]*"[^>]*>\s*([^<]{2,56}?)\s*(?:\((\d[\d,.\s]*[kKmM]?)\))?\s*</a>""",
        RegexOption.IGNORE_CASE,
    )
    private val HTML_ENTITY_AMP = Regex("&amp;", RegexOption.IGNORE_CASE)

    /**
     * Parses human-formatted tag counts such as "8938", "8,938", "(8.9K)", "1.2M" -> Int?.
     */
    fun parseCountString(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val clean = raw.trim()
            .removePrefix("(")
            .removeSuffix(")")
            .replace(",", "")
            .replace(" ", "")
            .uppercase(Locale.US)
        if (clean.isEmpty()) return null
        return try {
            when {
                clean.endsWith("M") -> (clean.dropLast(1).toDouble() * 1_000_000.0).roundToInt()
                clean.endsWith("K") -> (clean.dropLast(1).toDouble() * 1_000.0).roundToInt()
                else -> clean.toIntOrNull()
            }?.takeIf { it > 0 }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Pure-JVM HTML parser supporting NHentai-style `<span class="name">...<span class="count">`
     * and generic `<a href=".../tag/...">name (count)</a>` tag directories.
     */
    fun parseTagHtml(html: String): List<RojSiteTagItem> {
        if (html.isBlank()) return emptyList()
        val map = LinkedHashMap<String, RojSiteTagItem>()

        fun putTag(rawName: String, rawCount: String?) {
            val cleaned = HTML_ENTITY_AMP.replace(rawName, "&").trim()
            if (cleaned.length < 2 || cleaned.length > 56) return
            if (cleaned.contains('<') || cleaned.contains('>')) return
            val key = cleaned.lowercase(Locale.US)
            val count = parseCountString(rawCount)
            val prev = map[key]
            if (prev == null || (prev.count == null && count != null)) {
                map[key] = RojSiteTagItem(tag = cleaned, count = count)
            }
        }

        // 1. NHentai / doujin tag cards with explicit name + count spans
        for (m in NHENTAI_TAG_REGEX.findAll(html)) {
            putTag(m.groupValues[1], m.groupValues[2])
        }

        // 2. Generic tag/genre anchor links (optional count in parentheses)
        if (map.size < 8) {
            for (m in GENERIC_TAG_LINK_REGEX.findAll(html)) {
                putTag(m.groupValues[1], m.groupValues.getOrNull(2))
            }
        }

        return map.values.sortedByDescending { it.count ?: -1 }
    }

    /**
     * Pure-JVM parser for MangaDex official `/manga/tag` JSON response.
     */
    fun parseMangaDexTagsJson(json: String): List<RojSiteTagItem> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val root = JSONObject(json)
            val arr = root.optJSONArray("data") ?: return emptyList()
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val attrs = item.optJSONObject("attributes") ?: continue
                    val nameObj = attrs.optJSONObject("name") ?: continue
                    val en = nameObj.optString("en", "").trim()
                    if (en.length >= 2) add(RojSiteTagItem(tag = en, count = null))
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Tier 1 Live Site Query:
     * Fetches matching tags (+ counts when supported by the site) for [sourceBaseUrl] / [sourceName].
     * Always fails gracefully to `emptyList()` so Tier 2 (user's local encyclopedia) takes over instantly.
     */
    fun fetchLiveTags(
        sourceName: String,
        sourceBaseUrl: String,
        query: String,
    ): List<RojSiteTagItem> {
        val cleanBase = sourceBaseUrl.trim().trimEnd('/')
        val lowerSrc = sourceName.trim().lowercase(Locale.US)
        val lowerBase = cleanBase.lowercase(Locale.US)
        val q = query.trim().lowercase(Locale.US)

        if (cleanBase.isBlank() && lowerSrc.isBlank()) return emptyList()

        val cacheKey = "$lowerBase|$lowerSrc|${q.take(24)}"
        cache[cacheKey]?.let { entry ->
            if (System.currentTimeMillis() - entry.savedAtMs < CACHE_TTL_MS) {
                return entry.items
            }
        }

        val fetched: List<RojSiteTagItem> = runCatching {
            when {
                lowerBase.contains("mangadex") || lowerSrc.contains("mangadex") -> {
                    val allKey = "mangadex_all"
                    val cachedAll = cache[allKey]?.takeIf { System.currentTimeMillis() - it.savedAtMs < CACHE_TTL_MS }?.items
                    val all = cachedAll ?: run {
                        val body = httpGet("https://api.mangadex.org/manga/tag")
                        parseMangaDexTagsJson(body).also {
                            if (it.isNotEmpty()) cache[allKey] = CacheEntry(it)
                        }
                    }
                    if (q.isEmpty()) all else all.filter { it.tag.lowercase(Locale.US).contains(q) }
                }

                lowerBase.contains("nhentai") || lowerSrc.contains("nhentai") -> {
                    val host = if (cleanBase.startsWith("http")) cleanBase else "https://nhentai.net"
                    val url = if (q.isNotEmpty()) {
                        "$host/tags/popular?q=${URLEncoder.encode(q, "UTF-8")}"
                    } else {
                        "$host/tags/popular"
                    }
                    val html = httpGet(url)
                    parseTagHtml(html)
                }

                cleanBase.startsWith("http://") || cleanBase.startsWith("https://") -> {
                    val encodedQ = URLEncoder.encode(q, "UTF-8")
                    val candidateUrls = if (q.isNotEmpty()) {
                        listOf("$cleanBase/tags/?q=$encodedQ", "$cleanBase/tags")
                    } else {
                        listOf("$cleanBase/tags", "$cleanBase/genres")
                    }
                    var found: List<RojSiteTagItem> = emptyList()
                    for (u in candidateUrls) {
                        val body = runCatching { httpGet(u) }.getOrDefault("")
                        val parsed = parseTagHtml(body)
                        if (parsed.isNotEmpty()) {
                            found = parsed
                            break
                        }
                    }
                    found
                }

                else -> emptyList()
            }
        }.getOrDefault(emptyList())

        if (fetched.isNotEmpty()) {
            cache[cacheKey] = CacheEntry(fetched)
        }
        return fetched
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4000
            readTimeout = 4500
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
        }
        return try {
            if (conn.responseCode !in 200..299) return ""
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(8192)
                val sb = StringBuilder()
                var read: Int
                while (reader.read(buf).also { read = it } != -1 && sb.length < 350_000) {
                    sb.append(buf, 0, read)
                }
                sb.toString()
            }
        } finally {
            conn.disconnect()
        }
    }
}
