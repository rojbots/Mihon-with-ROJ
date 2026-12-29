package eu.kanade.tachiyomi.ui.gallery

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlinx.serialization.json.Json

class Release21Test {
    private val image=Picture(Feed.DAN,"42","https://cdn.donmai.us/a.jpg","https://cdn.donmai.us/b.jpg",
        tags=listOf("city","blue_sky","night"),likes=30,views=400,artist="A/B")
    private val f=Filter(include="city",any="blue sky, cloud",groups=listOf("night, sunset"),exclude="watermark")
    @Test fun multipleGroups(){
        assertTrue(f.accepts(image,emptyMap(),"",false))
        assertTrue(f.accepts(image.copy(tags=image.tags+"cloud"),emptyMap(),"",false))
        for(t in listOf("city","night","blue_sky"))assertFalse(f.accepts(image.copy(tags=image.tags-t),emptyMap(),"",false))
        assertFalse(f.accepts(image.copy(tags=image.tags+"watermark"),emptyMap(),"",false))
        assertEquals(2,f.branches(Shelf()).size)
        assertTrue(f.branches(Shelf()).all{it.terms(emptyMap()).contains("city")})
    }
    @Test fun countsNeverAssumeZero(){
        assertTrue(Filter(minLikes=30,maxViews=400).accepts(image,emptyMap(),"",false))
        assertFalse(Filter(maxLikes=29).accepts(image,emptyMap(),"",false))
        assertFalse(Filter(minComments=0).accepts(image,emptyMap(),"",false))
    }
    @Test fun safeNames(){
        val parts=image.outputName("../{artist}/{id}.{extension}",1,"","jpg")
        assertEquals("42.jpg",parts.last())
        assertTrue(parts.none{it==".." || it.contains("/")})
    }
    @Test fun pasteAndScope(){
        assertEquals("42" to "k",parsePair("&api_key=k&user_id=42"))
        val s=Shelf(chosen=mapOf("GEL" to "GEL:mine"),profiles=mapOf("GEL:mine" to Account("mine","42","testtoken")))
        assertTrue(Feed.GEL.tagUrl("sky",s)!!.contains("testtoken"))
        assertFalse(Feed.SAFE.tagUrl("sky",s)!!.contains("testtoken"))
        assertFalse(Feed.GEL.permits("https://img.gelbooru.com/t",true))
        assertEquals(s,Json.decodeFromString(Shelf.serializer(),Json.encodeToString(Shelf.serializer(),s)))
    }
    @Test fun noVideo(){
        assertTrue(Feed.DAN.parseResults("""[{"id":1,"file_url":"https://cdn.donmai.us/v.webm"}]""").isEmpty())
    }
    @Test fun tags(){
        assertEquals(363770,parseTags("""[{"label":"sky (363770)","value":"sky"}]""").single().count)
        assertEquals(TagHit("sky",24,"0"),parseTags("""<tags><tag type="0" count="24" name="sky"/></tags>""").single())
        assertEquals(TagHit("sky",123,"0"),parseTags("""[{"name":"sky","post_count":123,"category":0}]""").single())
    }
    @Test fun newFeeds(){
        val a=Feed.E926.parseResults("""{"posts":[{"id":3,"file":{"url":"https://static1.e621.net/a.jpg","width":200,"height":300},"tags":{"artist":["painter"]},"fav_count":23,"score":{"total":30}}]}""").single()
        assertEquals(23,a.likes);assertEquals(30,a.score);assertEquals("painter",a.artist)
        val b=Feed.DERPI.parseResults("""{"images":[{"id":1,"representations":{"full":"https://derpicdn.net/file.png"},"faves":89}]}""").single()
        assertEquals(89,b.likes)
    }
}
