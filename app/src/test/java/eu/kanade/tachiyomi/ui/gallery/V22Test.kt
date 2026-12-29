package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.*
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class V22Test {
    @Test fun mediaRouting(){
        for(host in listOf("img1","img10","video-cdn2","img4")){
            assertEquals("https://img4.gelbooru.com/a%20b.jpg?v=3",mediaHost(Feed.GEL,"https://"+host+".gelbooru.com/a%20b.jpg?v=3"))
        }
        for(url in listOf("https://img1.gelbooru.com.invalid/x","http://img1.gelbooru.com/a","https://user@img1.gelbooru.com/a")){
            assertFalse(Feed.GEL.permits(url))
            assertEquals(url,mediaHost(Feed.GEL,url))
        }
        assertFalse(Feed.GEL.permits("https://img4.gelbooru.com/",true))
    }
    @Test fun numericAndYear(){
        assertEquals("21" to "",limits(0,"20","",false))
        assertEquals("" to "19",limits(1,"20","",false))
        assertEquals("2024-01-01" to "2024-12-31",limits(4,"2024","",true))
        assertEquals("2024-02-29" to "",limits(0,"2024-02-28","",true))
        assertTrue(runCatching{limits(3,"6","3",false)}.isFailure)
        assertEquals(listOf(">9","<21"),extensionRange("10","20",false))
        assertEquals(listOf("<4d",">0d"),extensionRange("2025-01-01","2025-01-03",true,LocalDate.of(2025,1,4)))
    }
    @Test fun statistics(){
        val m=RojMangaMetadataParser.parse("Views: 1,259\nLikes: 30\nPages: 19")
        assertEquals(1259L,m.viewsCount)
        assertEquals(30L,m.likesCount)
        assertEquals(19,m.pagesCount)
        assertEquals(123L,RojMangaMetadataParser.parse("المشاهدات: ١٢٣").viewsCount)
        assertNull(RojMangaMetadataParser.parse("Pages: 19").viewsCount)
    }
}
