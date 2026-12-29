// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

// The IDs are part of the encrypted shelf format. Keep old searches readable.
internal enum class Sort(val id: Int, private val key: String) {
    DEFAULT(0, "ترتيب المصدر"),
    BEST(13, "الأفضل لكل مصدر"),
    SCORE(2, "الأعلى نقاطًا"),
    TRENDING(12, "الرائج"),
    FAVORITES(5, "الأكثر تفضيلًا"),
    VIEWS(7, "الأكثر مشاهدة"),
    COMMENTS(8, "الأكثر تعليقًا"),
    RESOLUTION(1, "أعلى دقة"),
    SIZE(9, "أكبر ملف"),
    OLDEST(4, "الأقدم"),
    LOW_SCORE(10, "الأقل نقاطًا"),
    LOW_FAVORITES(6, "الأقل تفضيلًا"),
    RANDOM(11, "عشوائي"),
    SOURCE(3, "المصدر"),
    ;

    val label get() = rojLabel(key)
}

internal val Filter.order get() = Sort.entries.firstOrNull { it.id == sort } ?: Sort.DEFAULT

private val danOrders = mapOf(
    Sort.RESOLUTION to "mpixels", Sort.SCORE to "score", Sort.OLDEST to "id_asc",
    Sort.FAVORITES to "favcount", Sort.LOW_FAVORITES to "favcount_asc",
    Sort.SIZE to "filesize", Sort.LOW_SCORE to "score_asc", Sort.RANDOM to "random", Sort.TRENDING to "rank",
)
private val eOrders = mapOf(
    Sort.SCORE to "score",
    Sort.LOW_SCORE to "score_asc",
    Sort.OLDEST to "id_asc",
    Sort.FAVORITES to "favcount",
    Sort.LOW_FAVORITES to "favcount_asc",
    Sort.RANDOM to "random",
)
private val moeOrders = mapOf(
    Sort.RESOLUTION to "mpixels",
    Sort.SCORE to "score",
    Sort.LOW_SCORE to "score_asc",
    Sort.OLDEST to "id",
)
private val gelOrders = mapOf(
    Sort.SCORE to "score",
    Sort.LOW_SCORE to "score:asc",
    Sort.OLDEST to "id:asc",
    Sort.RANDOM to "random",
)
private val wallOrders = mapOf(
    Sort.OLDEST to "date_added",
    Sort.FAVORITES to "favorites",
    Sort.LOW_FAVORITES to "favorites",
    Sort.VIEWS to "views",
    Sort.RANDOM to "random",
    Sort.TRENDING to "toplist",
)
private val derpiOrders = mapOf(
    Sort.SCORE to "score",
    Sort.LOW_SCORE to "score",
    Sort.OLDEST to "created_at",
    Sort.COMMENTS to "comments",
    Sort.FAVORITES to "faves",
    Sort.LOW_FAVORITES to "faves",
)

private fun Feed.bestSort() = when (this) {
    Feed.WALL, Feed.ZERO -> Sort.FAVORITES
    else -> Sort.SCORE
}

// A null command is never advertised as a server-side sort.
internal fun Feed.command(requested: Sort, hasQuery: Boolean): String? {
    val order = if (requested == Sort.BEST) bestSort() else requested
    return when (this) {
        Feed.DAN, Feed.DONSAFE -> danOrders[order]?.let { "order:$it" }
        Feed.E621, Feed.E926 -> eOrders[order]?.let { "order:$it" }
        Feed.KON, Feed.KONSAFE, Feed.YAN -> moeOrders[order]?.let { "order:$it" }
        Feed.GEL, Feed.RULE, Feed.SAFE -> gelOrders[order]?.let { "sort:$it" }
        Feed.WALL -> wallOrders[order]
        Feed.DERPI -> derpiOrders[order]
        Feed.ZERO -> if (order == Sort.FAVORITES && hasQuery) "fav" else null
        Feed.NATURE -> if (order == Sort.OLDEST) "created_at" else null
        Feed.WIKI -> if (order == Sort.OLDEST) "create_timestamp_asc" else null
        Feed.NASA, Feed.ART, Feed.LUS, Feed.OPEN, Feed.LOCAL, Feed.PIN -> null
    }
}

internal val Feed.metrics: Set<Sort> get() = when (this) {
    Feed.DAN, Feed.DONSAFE -> setOf(Sort.SCORE, Sort.FAVORITES)
    Feed.E621, Feed.E926, Feed.DERPI -> setOf(Sort.SCORE, Sort.FAVORITES, Sort.COMMENTS)
    Feed.SAFE -> setOf(Sort.SCORE, Sort.COMMENTS)
    Feed.WALL -> setOf(Sort.VIEWS, Sort.FAVORITES)
    Feed.NATURE -> setOf(Sort.FAVORITES, Sort.COMMENTS)
    Feed.GEL, Feed.RULE, Feed.KON, Feed.KONSAFE, Feed.YAN -> setOf(Sort.SCORE)
    else -> emptySet()
}
internal val Feed.hasSize get() = this in setOf(
    Feed.DAN, Feed.DONSAFE, Feed.E621, Feed.E926, Feed.WALL,
    Feed.YAN, Feed.KON, Feed.KONSAFE, Feed.WIKI, Feed.DERPI, Feed.ZERO,
)
internal val Feed.hasDate get() = booru ||
    this in setOf(Feed.DERPI, Feed.WALL, Feed.NATURE, Feed.WIKI, Feed.NASA, Feed.OPEN)
internal val Feed.hasDimensions get() = this != Feed.LUS

private fun Feed.canOrderLocally(sort: Sort) = when (sort) {
    Sort.RESOLUTION -> hasDimensions
    Sort.SIZE -> hasSize
    Sort.OLDEST -> hasDate
    Sort.RANDOM, Sort.SOURCE -> true
    Sort.LOW_SCORE -> Sort.SCORE in metrics
    Sort.LOW_FAVORITES -> Sort.FAVORITES in metrics
    else -> sort in metrics
}

internal fun sortOptions(feeds: List<Feed>, hasQuery: Boolean): Map<Sort, String> = buildMap {
    put(
        Sort.DEFAULT,
        if (feeds.all {
                it.booru || it == Feed.WALL || it == Feed.DERPI || it == Feed.LUS
            }
        ) {
            rojLabel("الأحدث")
        } else {
            Sort.DEFAULT.label
        },
    )
    if (feeds.isEmpty()) return@buildMap
    for (order in Sort.entries - Sort.DEFAULT) {
        if (order == Sort.SOURCE && feeds.size == 1) continue
        if (order == Sort.BEST && feeds.map { it.bestSort() }.distinct().size < 2) continue
        val remote = feeds.count { it.command(order, hasQuery) != null }
        if (!feeds.all { it.command(order, hasQuery) != null || it.canOrderLocally(order) }) continue
        val suffix = when (remote) {
            feeds.size -> ""
            0 -> (" " + rojLabel("· محلي"))
            else -> (" " + rojLabel("· محلي جزئيًا"))
        }
        val best = feeds.all { it.bestSort() == order } && remote == feeds.size
        put(order, (if (best) (rojLabel("الأفضل ·") + " ") else "") + order.label + suffix)
    }
}

internal data class TagPlan(val sent: List<String>, val remaining: List<String>) {
    fun matches(p: Picture) = remaining.all { tag ->
        if (tag.startsWith('-')) tag.drop(1) !in p.tags else p.tags.any { canonical(it) == tag }
    }
}

private val freeDanTags = setOf(
    "rating", "status", "is", "age", "date", "id", "limit", "score",
    "downvotes", "favcount", "width", "height", "ratio", "mpixels", "filesize", "filetype", "duration",
    "md5", "pixiv_id", "pixiv", "parent", "child", "upvote", "embedded", "tagcount",
)

internal fun Feed.tagPlan(f: Filter, shelf: Shelf): TagPlan {
    val terms = f.terms(shelf.aliases)
    if (this == Feed.LUS) return TagPlan(terms.take(1), terms.drop(1))
    if (!booru) return TagPlan(terms, emptyList())
    val sort = command(f.order, terms.isNotEmpty())
    val uploader = f.uploader.takeIf {
        it.isNotBlank() && !it.trim().all(Char::isDigit)
    }?.let { "user:" + canonical(it) }
    val query = terms.filterNot { sort != null && (it.startsWith("order:") || it.startsWith("sort:")) }
    val controls = listOfNotNull(uploader, sort)
    if (this != Feed.DAN && this != Feed.DONSAFE) return TagPlan((query + controls).distinct(), emptyList())

    // Danbooru counts order and user against the tag budget. Keep them on the server.
    val account = shelf.account(this)
    val limit = if (account.login.isNotBlank() && account.token.isNotBlank()) 3 else 2
    val (free, counted) = query.partition { ':' in it && it.substringBefore(':') in freeDanTags }
    val prioritized = (controls + counted.sortedByDescending { ':' in it }).distinct()
    return TagPlan(free + prioritized.take(limit), prioritized.drop(limit))
}

internal fun resultOrder(rows: List<Picture>, f: Filter, shelf: Shelf): List<Picture> {
    // Preserve server rank, tie breaks and page order for a single query.
    val feed = f.feeds.singleOrNull()
    if (feed != null && feed.command(f.order, f.terms(shelf.aliases).isNotEmpty()) != null &&
        f.branches(shelf).size == 1
    ) {
        return rows
    }
    return order21(rows, f.sort)
}
