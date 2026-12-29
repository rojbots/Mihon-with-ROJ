package eu.kanade.tachiyomi.ui.gallery

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlinx.serialization.json.Json

class GalleryTest {
    val item = Picture(Feed.GEL,"7","https://img3.gelbooru.com/a","https://img3.gelbooru.com/b",
        tags=listOf("samira","night"),width=1080,height=1920)
    @Test fun mixedByDefault() {
        val s=Shelf()
        assertTrue(Feed.GEL in s.visible(false))
        assertTrue(s.selected(Filter(feeds=setOf(Feed.GEL)),true).isEmpty())
        assertFalse(Filter().accepts(item,emptyMap(),"",true))
        assertTrue(Filter().accepts(item,emptyMap(),"",false))
    }
    @Test fun rejectForeignHosts() {
        assertTrue(item.valid())
        listOf("http://gelbooru.com","https://gelbooru.com.x.org","https://x@gelbooru.com","https://gelbooru.com:8888").forEach {
            assertFalse(Feed.GEL.permits(it))
        }
        assertFalse(Feed.GEL.permits(item.thumb,true))
    }

    @Test fun savedSearch() {
        val f=Filter(person="سميرة",any="sun،night",shape=1,minWidth=1080,feeds=setOf(Feed.GEL))
        val s=Shelf(filters=mapOf("a" to f),aliases=mapOf("سميرة" to "samira")).toggle(item)
        val copy=Json.decodeFromString<Shelf>(Json.encodeToString(Shelf.serializer(),s))
        assertEquals(s,copy)
        assertTrue(f.accepts(item,copy.aliases,"",false))
        assertFalse(f.accepts(item,copy.aliases,"night",false))
        assertFalse(f.copy(minWidth=1090).accepts(item,copy.aliases,"",false))
        assertTrue(copy.toggle(item).favorites.isEmpty())
    }
    @Test fun nestedCollections() {
        val s=Shelf(albums=mapOf("Art" to setOf("a"),"Art/Sky" to setOf("b"),"Artists" to setOf("c")))
        assertEquals(setOf("a","b"),s.albumKeys("Art"))
        assertEquals(setOf("b"),s.albumKeys("Art/Sky"))
    }
    @Test fun galleryFiltersNeverReactivateHiddenFeeds() {
        val s=Shelf()
        val f=Filter(feeds=Feed.entries.toSet())
        assertTrue(Feed.SAFE in s.selected(f,true))
        assertTrue(s.selected(f,true).none { it.nsfw })
        assertTrue(s.selected(f,false).containsAll(Feed.entries.filter { it.nsfw }))
    }

    @Test fun notAllAndDimensions() {
        assertFalse(Filter(exclude="rain، samira").accepts(item,emptyMap(),"",false))
        assertFalse(Filter(include="night, dawn").accepts(item,emptyMap(),"",false))
        assertTrue(Filter(minHeight=1920,include="night, samira").accepts(item,emptyMap(),"",false))
        assertFalse(Filter(shape=2).accepts(item,emptyMap(),"",false))
    }
    @Test fun sampleIsPositiveAndBounded() {
        assertEquals(1,sampleFor(100,100,480))
        assertEquals(2,sampleFor(960,100,480))
        assertEquals(4,sampleFor(961,100,480))
        for (edge in 1..60000 step 19) {
            val n=sampleFor(60,edge,480)
            assertTrue(n>0 && n and (n-1)==0 && edge<=480*n)
        }
    }
    @Test fun oldReferencesStayOffline() {
        assertFalse(Feed.PIN in Shelf().visible(false))
        assertFalse(Feed.PIN.permits("https://example.org"))
    }
}
