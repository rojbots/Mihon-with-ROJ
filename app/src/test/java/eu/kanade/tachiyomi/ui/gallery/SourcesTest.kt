package eu.kanade.tachiyomi.ui.gallery

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SourcesTest {
    @Test fun mixedGel() {
        val raw="""{"post":[{"id":1,"rating":"general","file_url":"https://img3.gelbooru.com/a"},{"id":2,"rating":"explicit","file_url":"https://img3.gelbooru.com/b"},{"id":3,"file_url":"https://foreign.invalid/a"}]}"""
        assertEquals(listOf("general","explicit"),Feed.GEL.parseResults(raw).map { it.rating })
    }
    @Test fun credentialsAreScoped() {
        val s=Shelf(gelKey="test-key",gelId="55",wallKey="other-key")
        for (feed in Feed.entries - setOf(Feed.PIN,Feed.LOCAL)) {
            val url=feed.searchUrl(Filter(text="ستار، blue"),s,2)
            assertTrue(feed.permits(url,true))
            assertEquals(feed==Feed.GEL,url.contains("test-key"))
            assertEquals(feed==Feed.WALL,url.contains("other-key"))
        }
    }
    @Test fun parsesCommons() {
        val raw="""{"query":{"pages":{"1":{"pageid":1,"title":"File:Star","imageinfo":[{"url":"https://upload.wikimedia.org/a.jpg","width":2120}]}}}}"""
        assertEquals(2120,Feed.WIKI.parseResults(raw).single().width)
    }
    @Test fun parsesSafe() {
        val raw="""[{"id":1,"directory":12,"image":"abc.png","tags":"rain sun"}]"""
        assertEquals("https://safebooru.org/images/12/abc.png",Feed.SAFE.parseResults(raw).single().full)
    }
    @Test fun anonymousOpenverseLimit() {
        val u=Feed.OPEN.searchUrl(Filter(text="moon"),Shelf(),2)
        assertTrue(u.contains("page_size=20"))
        assertTrue(u.contains("page=2"))
    }
    @Test fun prefersLargeNasaImageFromApprovedHost() {
        val raw="""{"collection":{"items":[{"data":[{"nasa_id":"x"}],"links":[
            {"rel":"preview","width":640,"href":"https://images-assets.nasa.gov/s.jpg"},
            {"rel":"canonical","width":4100,"height":3000,"href":"https://images-assets.nasa.gov/l.jpg"},
            {"rel":"orig","href":"https://example.org/x.jpg"}
        ]}]}}"""
        val row=Feed.NASA.parseResults(raw).single()
        assertTrue(row.thumb.endsWith("/s.jpg"))
        assertTrue(row.full.endsWith("/l.jpg"))
        assertEquals(4100,row.width)
    }
    @Test fun downloadCanRemainAfterRemovingStar() {
        val p=Picture(Feed.LOCAL,"123","","")
        val s=Shelf(favorites=listOf(p),files=mapOf(p.key to "stored"),starredDownloads=setOf(p.key))
        assertTrue(s.liked(p.key))
        val unstarred=s.copy(starredDownloads=emptySet())
        assertFalse(unstarred.liked(p.key))
        assertEquals("stored",unstarred.files[p.key])
    }
}
