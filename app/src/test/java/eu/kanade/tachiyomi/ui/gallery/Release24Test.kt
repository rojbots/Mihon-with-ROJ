package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.Wall
import eu.kanade.tachiyomi.ui.reader.roj.place
import eu.kanade.tachiyomi.ui.reader.roj.transform
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Release24Test {
    private fun Feed.query(sort: Sort, terms: String = "landscape") =
        searchUrl(Filter(text = terms, sort = sort.id, feeds = setOf(this)), Shelf(), 2).toHttpUrl()

    @Test fun scoreSyntaxAndPaging() {
        for (feed in listOf(Feed.GEL, Feed.SAFE, Feed.RULE)) {
            val query = feed.query(Sort.SCORE)
            assertEquals("landscape sort:score", query.queryParameter("tags"))
            assertEquals("1", query.queryParameter("pid"))
            assertEquals(
                "landscape sort:score:asc",
                feed.query(Sort.LOW_SCORE, "landscape,sort:id:asc").queryParameter("tags"),
            )
        }
        for (feed in listOf(Feed.DAN, Feed.DONSAFE, Feed.E621, Feed.E926, Feed.YAN, Feed.KON, Feed.KONSAFE)) {
            val query = feed.query(Sort.SCORE)
            assertEquals(setOf("landscape", "order:score"), query.queryParameter("tags")!!.split(" ").toSet())
            assertEquals("2", query.queryParameter("page"))
        }
        assertEquals("landscape order:id", Feed.KON.query(Sort.OLDEST).queryParameter("tags"))
    }

    @Test fun orderSurvivesDanbooruBudgetAndAliases() {
        val filter = Filter(text = "mountain,ماء,rating:g", sort = 2)
        val shelf = Shelf(aliases = mapOf("ماء" to "water"))
        val plan = Feed.DAN.tagPlan(filter, shelf)
        assertEquals(setOf("order:score", "mountain", "rating:g"), plan.sent.toSet())
        assertEquals(listOf("water"), plan.remaining)
        val row = Picture(Feed.DAN, "1", "", "", tags = listOf("water"))
        assertTrue(plan.matches(row))
        assertFalse(plan.matches(row.copy(tags = listOf("ice"))))
        val signedIn = shelf.copy(
            profiles = mapOf("DAN:m" to Account("m", "name", "test")),
            chosen = mapOf("DAN" to "DAN:m"),
        )
        assertTrue(Feed.DAN.tagPlan(filter, signedIn).remaining.isEmpty())
    }

    @Test fun providersUseNativeParameters() {
        val wall = Feed.WALL.query(Sort.LOW_FAVORITES)
        assertEquals("favorites", wall.queryParameter("sorting"))
        assertEquals("asc", wall.queryParameter("order"))
        assertEquals("toplist", Feed.WALL.query(Sort.TRENDING).queryParameter("sorting"))
        assertEquals("score", Feed.DERPI.query(Sort.LOW_SCORE).queryParameter("sf"))
        assertEquals("asc", Feed.DERPI.query(Sort.LOW_SCORE).queryParameter("sd"))
        assertEquals("asc", Feed.NATURE.query(Sort.OLDEST).queryParameter("order"))
        assertEquals("create_timestamp_asc", Feed.WIKI.query(Sort.OLDEST).queryParameter("gsrsort"))
        val zero = Feed.ZERO.query(Sort.FAVORITES, "blue sky,night")
        assertEquals("/blue+sky,night", zero.encodedPath)
        assertEquals("fav", zero.queryParameter("s"))
        assertNull(Feed.ZERO.query(Sort.FAVORITES, "").queryParameter("s"))
        assertEquals(zero.encodedQuery, zerochanRedirect(zero, "/Scenery")?.encodedQuery)
        assertNull(zerochanRedirect(zero, "https://outside.invalid/Scenery"))
    }

    @Test fun noUnsupportedOrMisleadingSorts() {
        for (feed in Feed.entries - setOf(Feed.LOCAL, Feed.PIN)) {
            val available = sortOptions(listOf(feed), true)
            assertTrue(Sort.DEFAULT in available)
            assertFalse(Sort.SOURCE in available)
            for ((sort, label) in available) {
                if (sort == Sort.DEFAULT) continue
                assertEquals(feed.command(sort, true) == null, "محلي" in label, "$feed $sort")
            }
        }
        assertFalse(Sort.SCORE in sortOptions(listOf(Feed.NASA), true))
        assertFalse(Sort.FAVORITES in sortOptions(listOf(Feed.ZERO), false))
        assertFalse(Sort.SCORE in sortOptions(listOf(Feed.GEL, Feed.WALL), true))
        assertTrue(Sort.SCORE in sortOptions(listOf(Feed.GEL, Feed.DAN), true))
        assertTrue(Sort.BEST in sortOptions(listOf(Feed.GEL, Feed.WALL), true))
        assertEquals("landscape sort:score", Feed.GEL.query(Sort.BEST).queryParameter("tags"))
        assertEquals("favorites", Feed.WALL.query(Sort.BEST).queryParameter("sorting"))
    }

    @Test fun modernAndLegacyResponsesKeepMetrics() {
        val row = Feed.E926.parseResults(
            """[{"id":42,"tags":["tree","water"],"stats":{"score":{"total":33},"fav_count":15,"comment_count":9},
            "files":{"original":{"width":720,"height":900,"url":"https://static1.e926.net/a.jpg"},
            "preview":{"jpg":"https://static1.e926.net/b.jpg"},"meta":{"size":3250,"md5":"abc"}}}]""",
        ).single()
        assertTrue(
            Filter(
                minScore = 30,
                minLikes = 12,
                minComments = 8,
                shape = 1,
                include = "water",
            ).accepts(row, emptyMap(), "", false),
        )
        assertEquals(3250L, row.sizeBytes)
        assertEquals("abc", row.digest)
        val old = Feed.E621.parseResults(
            """{"posts":[{"id":2,"file":{"url":"https://static1.e621.net/p.jpg"},
            "tags":{"artist":["a"]},"score":{"total":-3}}]}""",
        ).single()
        assertEquals(-3, old.score)
        assertEquals("a", old.artist)
        assertFalse(Filter(maxWidth = 200).accepts(old, emptyMap(), "", false))
    }

    @Test fun nativeOrderAndLocalMetadataAreDistinct() {
        val first = Picture(Feed.DAN, "1", "", "", hasScore = true, score = -5)
        val second = first.copy(id = "2", score = 10)
        val unknown = first.copy(id = "3", hasScore = false)
        val rows = listOf(first, unknown, second)
        assertEquals(rows, resultOrder(rows, Filter(feeds = setOf(Feed.DAN), sort = 2), Shelf()))
        assertEquals(listOf(second, first, unknown), order21(rows, 2))
        assertEquals(listOf(first, second, unknown), order21(rows, 10))
    }

    @Test fun cropFillsRealViewportWithoutDistortionOrEmptyEdges() {
        for (target in listOf(548f / 84f, 162f / 46f, 2f, 1080f / 2172f, 1f, 16f / 9f)) {
            for (source in listOf(.35f, 1f, 16f / 9f, 5f)) {
                for (zoom in listOf(1f, 2f, 6f)) {
                    for (edge in listOf(-100f, 0f, 100f)) {
                        val wall = Wall().transform(target, source, zoom, edge, edge)
                        val p = wall.place(target, source)
                        assertEquals(source, target * p.width / p.height, .0001f)
                        assertTrue(p.left <= .0001f && p.top <= .0001f)
                        assertTrue(p.left + p.width >= .9999f && p.top + p.height >= .9999f)
                        if (edge < 0) assertEquals(1f, p.top + p.height, .0001f)
                        if (edge > 0) assertEquals(0f, p.left, .0001f)
                    }
                }
            }
        }
    }

    @Test fun bothEndsOfTallImageReachThinCardAtBaseZoom() {
        val aspect = 548f / 84f
        val top = Wall().transform(aspect, .5f, 1f, dy = 20f)
        assertEquals(0f, top.place(aspect, .5f).top, .0001f)
        assertEquals(1f, top.transform(aspect, .5f, 1f, dy = -20f).place(aspect, .5f).run { this.top + height }, .0001f)
        val fit = Wall(fit = true).place(aspect, .5f)
        assertEquals(1f, fit.height)
        assertEquals(1f, fit.left * 2 + fit.width, .0001f)
    }
}
