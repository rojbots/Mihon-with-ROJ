// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import kotlinx.serialization.Serializable
import java.net.URI
import java.util.Locale

enum class Feed(private val feedName: String, val host: String, val nsfw: Boolean, vararg val assets: String) {
    DAN("Danbooru","danbooru.donmai.us",true,"cdn.donmai.us"),
    SAFE("Safebooru","safebooru.org",false),
    GEL("Gelbooru","gelbooru.com",true),
    YAN("Yande.re","yande.re",true),
    KON("Konachan","konachan.com",true),
    KONSAFE("Konachan.net","konachan.net",false),
    WALL("Wallhaven","wallhaven.cc",true),
    OPEN("Openverse","api.openverse.org",true,"images.openverse.org","upload.wikimedia.org","live.staticflickr.com"),
    WIKI("Wikimedia Commons","commons.wikimedia.org",true,"upload.wikimedia.org"),
    NATURE("iNaturalist","api.inaturalist.org",false,"static.inaturalist.org","inaturalist-open-data.s3.amazonaws.com"),
    NASA("NASA Images","images-api.nasa.gov",false,"images-assets.nasa.gov"),
    ART("Art Institute of Chicago","api.artic.edu",true,"www.artic.edu"),
    DONSAFE("Safebooru · Donmai","safebooru.donmai.us",false,"cdn.donmai.us","danbooru.donmai.us"),
    E621("e621","e621.net",true,"static1.e621.net","static2.e621.net","static3.e621.net"),
    E926("e926","e926.net",false,"static1.e621.net","static2.e621.net","static3.e621.net","static1.e926.net"),
    DERPI("Derpibooru","derpibooru.org",true,"derpicdn.net"),
    ZERO("Zerochan","www.zerochan.net",true,"static.zerochan.net","s1.zerochan.net","s2.zerochan.net","s3.zerochan.net"),
    RULE("Rule34","api.rule34.xxx",true,"wimg.rule34.xxx","us.rule34.xxx","api-cdn.rule34.xxx"),
    LUS("Luscious","members.luscious.net",true,"luscious.net"),
    PIN("Legacy","",false), // retained for decoding previous shelves only
    LOCAL("الجهاز","",false);

    val title get() = if (this == LOCAL) rojLabel(feedName) else feedName

    fun permits(url: String, api: Boolean = false): Boolean = runCatching {
        val u = URI(url)
        val h = u.host?.lowercase(Locale.ROOT) ?: return false
        this != PIN && this != LOCAL && u.scheme == "https" && u.port in listOf(-1,443) &&
            u.rawUserInfo == null && (h == host || (!api && (h in assets || (this==DERPI && h.endsWith(".derpicdn.net")) ||
            (this==LUS && h.endsWith(".luscious.net")) || (this==RULE && h.endsWith(".rule34.xxx")) ||
            (this in setOf(GEL,SAFE,YAN,KON,KONSAFE,WALL) && h.endsWith(".$host")))))
    }.getOrDefault(false)
}

internal fun sampleFor(width:Int,height:Int,limit:Int):Int {
    require(width in 1..60000 && height in 1..60000 && limit>0)
    var sample=1
    while ((maxOf(width,height)+sample-1)/sample>limit) sample*=2
    return sample
}

fun canonical(s: String) = s.trim().lowercase(Locale.ROOT).replace(' ', '_')
fun parts(s: String) = s.split(',', '،', '\n').map(::canonical).filter(String::isNotBlank).distinct()

@Serializable
data class Picture(
    val feed: Feed, val id: String, val thumb: String, val full: String,
    val title: String = "", val tags: List<String> = emptyList(), val artist: String = "",
    val width: Int = 0, val height: Int = 0, val score: Int = 0, val rating: String = "",
    val likes:Int?=null,val views:Int?=null,val comments:Int?=null,val sizeBytes:Long=0,
    val by:String="", val date:String="", val sample:String="", val characters:String="", val series:String="",
    val origin:String="",val album:String="",val digest:String="",val hasScore:Boolean=false, val uploaderId:String="",
) {
    val key get() = feed.name + ":" + id
    fun valid() = id.isNotBlank() && feed.permits(thumb) && feed.permits(full)
}

@Serializable
data class Filter(
    val text: String = "", val person: String = "", val artist: String = "",
    val include: String = "", val any: String = "", val exclude: String = "",
    val feeds: Set<Feed> = setOf(Feed.SAFE), val minWidth: Int = 0, val minHeight: Int = 0,
    val shape: Int = 0, val sort: Int = 0, val rating: String = "",
    val groups:List<String> = emptyList(),val uploader:String="",val series:String="",val studio:String="",
    val minLikes:Int?=null,val maxLikes:Int?=null,val minScore:Int?=null,val maxScore:Int?=null,
    val minViews:Int?=null,val maxViews:Int?=null,val minComments:Int?=null,val maxComments:Int?=null,
    val maxWidth:Int=0,val maxHeight:Int=0,val maxMB:Int=0,val format:String="",val days:Int=0,
    val start:String="",val end:String="",val ai:Int=0,val unseen:Boolean=false,
) {
    fun terms(aliases: Map<String,String>) = (parts(text) + parts(person) + parts(artist) + parts(include) + parts(series) + parts(studio))
        .map { aliases[it] ?: it }.distinct()
    fun accepts(p: Picture, aliases: Map<String,String>, block: String, hide: Boolean, local: Boolean = false): Boolean {
        if (hide && p.feed.nsfw) return false
        fun within(x:Int?,a:Int?,b:Int?)=(a==null || x!=null && x>=a) && (b==null || x!=null && x<=b)
        if(!within(p.likes,minLikes,maxLikes) || !within(p.views,minViews,maxViews) ||
            !within(p.score.takeIf{p.hasScore},minScore,maxScore) || !within(p.comments,minComments,maxComments))return false
        if(maxWidth>0 && p.width !in 1..maxWidth || maxHeight>0 && p.height !in 1..maxHeight)return false
        if(maxMB>0 && (p.sizeBytes<=0 || p.sizeBytes>maxMB*1048576L))return false
        if (format.isNotBlank()) {
            val extension = p.full.substringBefore('?').substringAfterLast('.').lowercase()
            if (extension != format && !(format == "jpg" && extension == "jpeg")) return false
        }
        if (uploader.isNotBlank() && (local || !p.feed.booru || uploader.trim().all(Char::isDigit)) &&
            canonical(p.by) != canonical(uploader) && p.uploaderId != uploader.trim()) return false
        if(days>0 || start.isNotBlank() || end.isNotBlank()){
            val date=runCatching { java.time.LocalDate.parse(p.date.take(10)) }.getOrNull() ?: return false
            if(days>0 && date.isBefore(java.time.LocalDate.now().minusDays(days.toLong()-1)))return false
            if(start.isNotBlank() && date.toString()<start || end.isNotBlank() && date.toString()>end)return false
        }
        if (p.width < minWidth || p.height < minHeight) return false
        if (shape != 0 && (minOf(p.width,p.height) == 0 || when(shape) {
            1 -> p.width >= p.height
            2 -> p.width <= p.height
            else -> p.width != p.height
        })) return false
        if (rating.isNotBlank() && !p.rating.equals(rating.trim(),true)) return false
        val labels = p.tags.map(::canonical).toSet()
        val desc = canonical(p.title + " " + p.artist)
        fun matches(term: String): Boolean {
            val t = aliases[term] ?: term
            return t in labels || canonical(p.artist) == t || ((labels.isEmpty() || local) && desc.contains(t))
        }
        if ((parts(block)+parts(exclude)).any(::matches)) return false
        if ((groups+any).any { parts(it).let { g -> g.isNotEmpty() && g.none(::matches) } }) return false
        if(!(parts(series)+parts(studio)).all(::matches))return false
        val generated=labels.any { it in setOf("ai-generated","ai_generated","ai_assisted","ai-generated_artwork") }
        if(ai==1 && !generated || ai==2 && generated)return false
        if (!parts(include).all(::matches) || !parts(person).all(::matches)) return false
        if (artist.isNotBlank() && !parts(artist).all { matches(it) || canonical(p.artist).contains(aliases[it] ?: it) }) return false
        return !local || parts(text).all { matches(it) || desc.contains(it) }
    }
}

@Serializable
data class Shelf(
    val favorites: List<Picture> = emptyList(), val files: Map<String,String> = emptyMap(),
    val previews: Map<String,String> = emptyMap(), val style: Int = 0,
    val filters: Map<String,Filter> = emptyMap(), val aliases: Map<String,String> = emptyMap(),
    val albums: Map<String,Set<String>> = emptyMap(), val block: String = "",
    val last: Filter = Filter(), val columns: Int = 2, val protectedOnly: Boolean = false,
    val gelId: String = "", val gelKey: String = "", val wallKey: String = "",
    val profiles:Map<String,Account> = emptyMap(), val chosen:Map<String,String> = emptyMap(),
    val sessions:Map<String,Filter> = emptyMap(), val following:Map<String,Filter> = emptyMap(),
    val seen:List<String> = emptyList(), val history:Boolean=false,
    val covers:Map<String,String> = emptyMap(),val opacity:Map<String,Float> = emptyMap(),
    val folder:String="",val template:String="{source}/{artist}/{artist}_{id}.{extension}",
    val batchTemplate:String="{source}/{album}/{index}_{id}.{extension}",
    val quality:Int=2,val mobile:Int=2,val hideBars:Boolean=true,val compact:Boolean=true,
    val prefetch:Int=6,val badges:Boolean=true,val quickSave:Boolean=true,val gap:Int=4,
    val doubleTap:Boolean=true,val mergeCopies:Boolean=true,val showSize:Boolean=false,
    val starredDownloads: Set<String> = emptySet(),
    val wire: String = "", val autoSave: Boolean = false,
) {
    fun liked(key:String) = if(key in files) key in starredDownloads else favorites.any { it.key==key }
    fun visible(hide: Boolean) = Feed.entries.filter { it != Feed.PIN && (!hide || !it.nsfw) }
    fun selected(f: Filter, hide: Boolean) = visible(hide).filter { it in f.feeds && it != Feed.LOCAL }
    fun albumKeys(name:String):Set<String> = albums.filterKeys {
        it==name || it.startsWith(name+"/")
    }.values.flatten().toSet()
    fun toggle(p: Picture) = copy(favorites = if (favorites.any { it.key == p.key })
        favorites.filterNot { it.key == p.key } else listOf(p) + favorites)
}

@Serializable
data class Account(val name:String="",val login:String="",val token:String="",val quality:Int=-1,
    val folder:String="",val pattern:String="",val sync:Boolean=false)
fun Shelf.account(f:Feed):Account = profiles[chosen[f.name]] ?: when(f){
    Feed.GEL -> Account(f.title,gelId,gelKey)
    Feed.WALL -> Account(f.title,token=wallKey)
    else -> Account(f.title)
}
val Feed.needsKey get()=this==Feed.GEL || this==Feed.RULE
val Feed.supportsKey get()=needsKey || this in setOf(Feed.DAN,Feed.DONSAFE,Feed.WALL,Feed.E621,Feed.E926)
val Feed.booru get()=this in setOf(Feed.DAN,Feed.DONSAFE,Feed.E621,Feed.E926,Feed.GEL,Feed.RULE,Feed.SAFE,Feed.KON,Feed.KONSAFE,Feed.YAN)
fun Filter.branches(s:Shelf):List<Filter>{
    // Choose the smallest disjunction for network fan-out. Check every group on each hit.
    val choices=(groups+any).map(::parts).filter{it.isNotEmpty()}.minByOrNull{it.size} ?: return listOf(this)
    return choices.map { copy(include=(listOf(s.aliases[it] ?: it)+parts(include)).joinToString(",")) }.distinct()
}
fun order21(rows:List<Picture>,sort:Int)=when(sort){
    1->rows.sortedByDescending{it.width.toLong()*it.height}
    2->rows.sortedByDescending { p -> p.score.takeIf { p.hasScore } }
    3->rows.sortedBy{it.feed.title}
    4->rows.sortedBy{it.date.ifBlank{it.id.padStart(20,'0')}}
    5->rows.sortedByDescending{it.likes}
    6->rows.sortedBy{it.likes ?: Int.MAX_VALUE}
    7->rows.sortedByDescending{it.views}
    8->rows.sortedByDescending{it.comments}
    9->rows.sortedByDescending{it.sizeBytes}
    10->rows.sortedBy{if(it.hasScore) it.score else Int.MAX_VALUE}
    11->rows.sortedBy { kotlin.random.Random(it.key.hashCode()).nextInt() }
    else->rows
}
