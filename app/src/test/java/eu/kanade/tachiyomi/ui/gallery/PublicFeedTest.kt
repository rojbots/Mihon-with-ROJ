package eu.kanade.tachiyomi.ui.gallery

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Test

/** Diagnostic only. Availability changes between networks. Never use credentials or download images. */
class PublicFeedTest {
    @Test fun samplePublicMetadata() {
        if (System.getenv("ROJ_NETWORK_TESTS")!="true") return
        val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(7,TimeUnit.SECONDS).build()
        (Feed.entries-setOf(Feed.PIN,Feed.LOCAL)).forEach { feed ->
            val query=when(feed) {
                Feed.DAN -> "landscape,rating:g"
                Feed.GEL,Feed.KON,Feed.YAN -> "landscape,rating:safe"
                Feed.WALL -> "mountains"
                Feed.NASA -> "moon"
                else -> "landscape"
            }
            val url=feed.searchUrl(Filter(text=query),Shelf(),1)
                .replace("purity=110","purity=100").replace("mature=true","mature=false")
            require(feed.permits(url,true))
            val status=try {
                val req=Request.Builder().url(url).header("User-Agent","ROJ-Gallery/21 Android (public metadata compatibility test)").build()
                client.newCall(req).execute().use { r->
                    when {
                        !r.isSuccessful -> "HTTP-"+r.code
                        r.body.source().request(4194305) -> "oversize"
                        else -> "items-"+feed.parseResults(r.body.string()).size
                    }
                }
            } catch(e:Exception) { e.javaClass.simpleName }
            println("GALLERY-PROBE "+feed.name+" "+status)
        }
    }
}
