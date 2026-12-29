// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject

internal fun url(feed:Feed,path:String,vararg params:Pair<String,String>):String {
    val b=HttpUrl.Builder().scheme("https").host(feed.host).addPathSegments(path)
    params.forEach { (k,v)->if (v.isNotBlank()) b.addQueryParameter(k,v) }
    return b.build().toString()
}
fun Feed.searchUrl(f:Filter,s:Shelf,page:Int):String {
    require(page in 1..1000)
    val auth=s.account(this)
    val terms = f.terms(s.aliases)
    val command = command(f.order, terms.isNotEmpty())
    val tags = if (booru) tagPlan(f, s).sent.joinToString(" ") else ""
    val direction = if (f.order in setOf(Sort.OLDEST, Sort.LOW_SCORE, Sort.LOW_FAVORITES)) "asc" else "desc"
    val q=terms.joinToString(" ").replace('_',' ')
    val pg=page.toString()
    val per="30"
    return when(this) {
        Feed.ZERO -> url(this,terms.joinToString(",") { it.replace('_', '+') },"json" to "1","p" to pg,"l" to per,"s" to (command ?: if(terms.isEmpty()) "" else "id"))
        Feed.LUS -> url(this,"graphql/nobatch/","operationName" to "AlbumListWithPeek")
        Feed.DERPI -> url(this,"api/v1/json/search/images","q" to terms.joinToString(", ").replace('_',' ').ifBlank{"*"},
            "per_page" to per,"page" to pg,"sf" to (command ?: "created_at"),"sd" to direction)
        Feed.DAN,Feed.DONSAFE,Feed.E621,Feed.E926,Feed.YAN,Feed.KON,Feed.KONSAFE -> url(this,if(this in setOf(Feed.KON,Feed.KONSAFE,Feed.YAN)) "post.json" else "posts.json",
            "limit" to per,"page" to pg,"tags" to tags)
        Feed.GEL,Feed.SAFE,Feed.RULE -> url(this,"index.php","page" to "dapi","s" to "post","q" to "index","json" to "1",
            "pid" to (page-1).toString(),"limit" to per,"tags" to tags,
            "user_id" to (if(needsKey) auth.login else ""),"api_key" to (if(needsKey) auth.token else ""))
        Feed.WALL -> url(this,"api/v1/search","q" to q,"page" to pg,
            "sorting" to (command ?: "date_added"),"order" to direction,
            "atleast" to (if(f.minWidth>0 && f.minHeight>0) "${f.minWidth}x${f.minHeight}" else ""),"purity" to (if(auth.token.isBlank()) "110" else "111"),"apikey" to auth.token)
        Feed.OPEN -> url(this,"v1/images/","q" to q,"page" to pg,"page_size" to "20","mature" to "true")
        Feed.WIKI -> url(this,"w/api.php","action" to "query","format" to "json","generator" to "search",
            "gsrsort" to command.orEmpty(),"gsrnamespace" to "6","gsrsearch" to q.ifBlank { "nature" },"gsrlimit" to per,
            "gsroffset" to ((page-1)*30).toString(),"prop" to "imageinfo","iiprop" to "url|size|user|timestamp","iiurlwidth" to "480")
        Feed.NATURE -> url(this,"v1/observations","q" to q,"order_by" to (command ?: "created_at"),"order" to direction,"photos" to "true","page" to pg,"per_page" to "16","photo_license" to "cc0,cc-by,cc-by-sa")
        Feed.NASA -> url(this,"search","q" to q.ifBlank { "space" },"media_type" to "image","page" to pg,"page_size" to per)
        Feed.ART -> url(this,"api/v1/artworks/search","q" to q,"page" to pg,"limit" to per,
            "fields" to "id,title,artist_title,image_id,thumbnail,term_titles")
        else -> error("local")
    }
}
internal fun JSONObject.str(k:String)=optString(k,"").takeUnless { it=="null" }.orEmpty()
internal fun JSONArray?.objects()= (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
private fun String.absolute()=if(startsWith("//")) "https:$this" else this
fun Feed.parseResults(raw:String):List<Picture> {
    val obj=if(raw.trimStart().startsWith("{")) JSONObject(raw) else null
    if (obj?.has("error") == true || obj?.optBoolean("success", true) == false) throw java.io.IOException("API")
    val rows=when {
        obj==null -> JSONArray(raw).objects()
        this==Feed.ZERO -> obj.getJSONArray("items").objects()
        this==Feed.DERPI -> obj.getJSONArray("images").objects()
        this==Feed.E621 || this==Feed.E926 -> obj.getJSONArray("posts").objects()
        this==Feed.WIKI -> obj.optJSONObject("query")?.optJSONObject("pages")?.let { pages ->
            pages.keys().asSequence().mapNotNull { pages.optJSONObject(it) }.sortedBy { it.optInt("index") }.toList()
        }.orEmpty()
        this==Feed.NASA -> obj.getJSONObject("collection").getJSONArray("items").objects()
        this==Feed.OPEN || this==Feed.NATURE -> obj.getJSONArray("results").objects()
        needsKey || this==Feed.SAFE -> if (obj.optJSONObject("@attributes")?.optInt("count")==0) emptyList() else obj.getJSONArray("post").objects()
        else -> obj.getJSONArray("data").objects()
    }
    return rows.take(60).mapNotNull { o ->
        var id=o.str("id")
        var preview=o.str("preview_file_url").ifEmpty { o.str("preview_url") }
        var full=o.str("file_url")
        var title=o.str("title")
        var artist=o.str("tag_string_artist")
        var tags=o.str("tag_string").ifEmpty { o.str("tags") }.split(' ').filter { it.isNotBlank() }
        var w=o.optInt("image_width",o.optInt("width"))
        var h=o.optInt("image_height",o.optInt("height"))
        var created = o.str("created_at").ifBlank { o.str("created") }.ifBlank { o.str("indexed_on") }
        var bytes = o.optLong("file_size", o.optJSONObject("file")?.optLong("size") ?: o.optLong("size"))
        var score = o.optJSONObject("score")?.number("total") ?: o.number("score")
        var likes = o.number("fav_count", "favorites", "faves", "favorite_count", "faves_count")
        var comments = o.number("comment_count", "comments", "comments_count")
        var digest = o.str("md5").ifBlank { o.optJSONObject("file")?.str("md5").orEmpty() }
        var sample = o.str("large_file_url").ifBlank { o.str("sample_url") }.ifBlank { o.optJSONObject("sample")?.str("url").orEmpty() }
        var uploader = o.str("uploader_name").ifBlank { o.str("owner") }.ifBlank { o.str("author") }.ifBlank { o.str("uploader") }.ifBlank { o.str("uploader_id") }
        var rating=o.str("rating")
        when(this) {
            Feed.ZERO -> {
                full=o.str("full").ifBlank{o.str("file_url")};preview=o.str("small").ifBlank{o.str("thumbnail")}
                title=o.str("tag");tags=o.optJSONArray("tags")?.let{a->List(a.length()){a.optString(it)}} ?: listOf(title)
            }
            Feed.E621,Feed.E926 -> {
                // Both the legacy nested post and the newer flat posts API are in use.
                val files = o.optJSONObject("files")
                val file = files?.optJSONObject("original") ?: o.optJSONObject("file") ?: return@mapNotNull null
                full = file.str("url")
                w = file.optInt("width")
                h = file.optInt("height")
                preview = o.optJSONObject("preview")?.str("url").orEmpty()
                if (files != null) {
                    val meta = files.optJSONObject("meta")
                    bytes = meta?.optLong("size") ?: 0L
                    digest = meta?.str("md5").orEmpty()
                    preview = files.optJSONObject("preview")?.str("jpg").orEmpty()
                    sample = files.optJSONObject("sample")?.str("jpg").orEmpty()
                    val stats = o.optJSONObject("stats")
                    score = stats?.optJSONObject("score")?.number("total")
                    likes = stats?.number("fav_count")
                    comments = stats?.number("comment_count")
                }
                val grouped = o.optJSONObject("tags")
                tags = if (grouped == null) o.optJSONArray("tags").strings() else {
                    artist = grouped.optJSONArray("artist").strings().joinToString(" ")
                    grouped.keys().asSequence().flatMap { grouped.optJSONArray(it).strings() }.toList()
                }
            }
            Feed.DERPI -> {
                val rep=o.optJSONObject("representations") ?: return@mapNotNull null
                full=rep.str("full");preview=rep.str("medium")
                tags=o.optJSONArray("tags")?.let{a->List(a.length()){a.optString(it)}}.orEmpty()
                artist=tags.firstOrNull{it.startsWith("artist:")}?.removePrefix("artist:").orEmpty()
            }
            Feed.SAFE,Feed.GEL,Feed.RULE -> {
                if(full.isBlank() && o.str("image").isNotBlank()) {
                    full="https://$host/images/"+o.str("directory")+"/"+o.str("image")
                }
                if(preview.isBlank() && o.str("image").isNotBlank())
                    preview="https://$host/thumbnails/"+o.str("directory")+"/thumbnail_"+o.str("image").substringBeforeLast('.')+".jpg"
            }
            Feed.WALL -> {
                preview=o.optJSONObject("thumbs")?.str("small").orEmpty()
                full=o.str("path"); w=o.optInt("dimension_x"); h=o.optInt("dimension_y")
                rating=o.str("purity"); title=o.str("category")
            }
            Feed.OPEN -> {
                preview=o.str("thumbnail"); full=o.str("url"); artist=o.str("creator")
                tags=o.optJSONArray("tags").objects().map { it.str("name") }
                rating=if(o.optBoolean("mature")) "mature" else ""
            }
            Feed.WIKI -> {
                val info=o.optJSONArray("imageinfo")?.optJSONObject(0) ?: return@mapNotNull null
                created=info.str("timestamp"); bytes=info.optLong("size"); uploader=info.str("user")
                id=o.str("pageid"); preview=info.str("thumburl"); full=info.str("url")
                w=info.optInt("width"); h=info.optInt("height")
            }
            Feed.NATURE -> {
                val photo=o.optJSONArray("photos")?.optJSONObject(0) ?: return@mapNotNull null
                val dims=photo.optJSONObject("original_dimensions")
                val taxon=o.optJSONObject("taxon")
                id=photo.str("id")
                artist=photo.str("attribution")
                uploader=o.optJSONObject("user")?.str("login").orEmpty()
                preview=photo.str("url").replace("/square.","/medium.")
                full=photo.str("url").replace("/square.","/original.")
                w=dims?.optInt("width") ?: 0; h=dims?.optInt("height") ?: 0
                title=taxon?.str("name").orEmpty()
                tags=listOf(title,taxon?.str("preferred_common_name").orEmpty()).filter { it.isNotBlank() }
            }
            Feed.NASA -> {
                val data=o.optJSONArray("data")?.optJSONObject(0) ?: return@mapNotNull null
                created=data.str("date_created")
                id=data.str("nasa_id"); title=data.str("title"); artist=data.str("photographer")
                val links=o.optJSONArray("links").objects()
                preview=links.firstOrNull { it.str("rel")=="preview" }?.str("href").orEmpty()
                val best=links.filter { it.optLong("size",0L)<=24L*1024*1024 && permits(it.str("href")) }
                    .maxByOrNull { if(it.str("rel")=="orig") Int.MAX_VALUE else it.optInt("width",0) }
                full=best?.str("href") ?: preview
                w=best?.optInt("width") ?: 0
                h=best?.optInt("height") ?: 0
                tags=data.optJSONArray("keywords")?.let { a-> List(a.length()) { a.optString(it) } }.orEmpty()
            }
            Feed.ART -> {
                val image=o.str("image_id").ifBlank { return@mapNotNull null }
                val base="https://www.artic.edu/iiif/2/$image/full/"
                preview=base+"400,/0/default.jpg"; full=base+"1686,/0/default.jpg"
                artist=o.str("artist_title")
                tags=o.optJSONArray("term_titles")?.let { a-> List(a.length()) { a.optString(it) } }.orEmpty()
                w=o.optJSONObject("thumbnail")?.optInt("width") ?: 0
                h=o.optJSONObject("thumbnail")?.optInt("height") ?: 0
            }
            else -> Unit
        }
        if(full.substringBefore('?').substringAfterLast('.').lowercase() in setOf("webm","mp4","mkv","mov","swf","zip","pdf"))return@mapNotNull null
        if (full.isBlank()) full=preview
        if (preview.isBlank() || !permits(preview.absolute())) preview=full
        if (this==Feed.OPEN && !permits(full)) full=preview
        Picture(this,id,preview.absolute(),full.absolute(),title.take(300),tags.take(400),artist.take(180),w,h,
            score ?: 0, rating,
            likes = likes, views = o.number("views", "view_count"), comments = comments,
            sizeBytes = bytes, by = uploader, date = isoDate(created),
            sample = sample.absolute().takeIf { permits(it) }.orEmpty(),
            characters=o.str("tag_string_character"),series=o.str("tag_string_copyright"),origin=o.str("source").takeIf{it.startsWith("https://")}.orEmpty(),
            album=o.str("album_name"),digest = digest, hasScore = score != null,
            uploaderId = o.str("uploader_id").ifBlank { o.str("creator_id") }).takeIf { it.valid() }
    }
}

private fun JSONArray?.strings() = if (this == null) emptyList() else List(length()) { optString(it) }
private fun JSONObject.number(vararg keys:String)=keys.firstNotNullOfOrNull{str(it).toIntOrNull()}
private fun isoDate(value:String):String {
    if(value.toLongOrNull()!=null)return runCatching{java.time.Instant.ofEpochSecond(value.toLong()).toString()}.getOrDefault("")
    return if(value.take(4).toIntOrNull()!=null)value else runCatching{
        java.time.ZonedDateTime.parse(value,java.time.format.DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy",java.util.Locale.ENGLISH)).toInstant().toString()
    }.getOrDefault("")
}
