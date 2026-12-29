// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.*

data class TagHit(val name:String,val count:Int?,val category:String="")
fun Feed.tagUrl(input:String,s:Shelf,mode:Int=0,category:String="",page:Int=1):String? {
    val q=canonical(input)
    val a=s.account(this)
    val order=listOf("count","name","date").getOrElse(mode){"count"}
    return when(this){
        Feed.DAN,Feed.DONSAFE,Feed.E621,Feed.E926 -> url(this,"tags.json","search[name_matches]" to (q+"*"),
            "search[order]" to order,"search[category]" to category,"limit" to "40","page" to page.toString())
        Feed.SAFE,Feed.GEL,Feed.RULE -> if(this==Feed.SAFE && q.isNotBlank() && page==1 && mode==0 && category.isEmpty())url(this,"autocomplete.php","q" to q) else url(this,"index.php","page" to "dapi","s" to "tag","q" to "index","json" to "1",
            "name_pattern" to (q+"%"),"orderby" to if(mode==2)"id" else order,"order" to if(mode==1)"ASC" else "DESC",
            "limit" to "40","pid" to (page-1).toString(),"user_id" to a.login,"api_key" to a.token)
        Feed.YAN,Feed.KON,Feed.KONSAFE -> url(this,"tag.json","name" to q,"order" to order,"limit" to "40","page" to page.toString())
        Feed.DERPI->url(this,"api/v1/json/search/tags","q" to ("name:"+q.replace('_',' ')+"*"),"page" to page.toString(),"sf" to "images")
        else -> null
    }
}
fun parseTags(raw:String):List<TagHit>{
    if(raw.trimStart().startsWith("<")){
        // Only read the flat attributes. Never resolve XML entities.
        return Regex("""<tag\s+([^>]{1,2048})>""").findAll(raw).take(100).mapNotNull { m ->
            fun attr(key:String)=Regex(key+"=\"([^\"]*)\"").find(m.groupValues[1])?.groupValues?.get(1).orEmpty()
            attr("name").takeIf{it.isNotEmpty()}?.let{TagHit(it,attr("count").toIntOrNull(),attr("type"))}
        }.toList()
    }
    val obj=if(raw.trimStart().startsWith("{"))JSONObject(raw) else null
    val rows=if(obj==null)JSONArray(raw) else obj.optJSONArray("tag") ?: obj.optJSONArray("tags") ?: return emptyList()
    return rows.objects().mapNotNull { o->
        val name=o.str("name").ifBlank{o.str("value")}.trim()
        if(name.isBlank())null else TagHit(name,listOf("post_count","count","images").firstNotNullOfOrNull{o.str(it).toIntOrNull()} ?: o.str("label").substringAfterLast('(').substringBefore(')').toIntOrNull(),
            o.str("category").ifBlank{o.str("type")})
    }.distinctBy{it.name}
}
suspend fun GalleryNetwork.suggest(feed:Feed,input:String,s:Shelf,mode:Int=0,cat:String="",page:Int=1):List<TagHit> = withContext(Dispatchers.IO){
    val u=feed.tagUrl(input,s,mode,cat,page) ?: return@withContext emptyList()
    val a=s.account(feed)
    if(feed.needsKey && (a.token.isEmpty() || a.login.isEmpty()))throw java.io.IOException("401")
    parseTags(read(feed,u,true,a).decodeToString()).filter{
        (cat.isEmpty() || cat==it.category) && canonical(it.name).contains(canonical(input))
    }.take(40)
}
fun parsePair(value:String):Pair<String,String>?{
    val pairs=value.trim().substringAfter('?').split('&').associate{it.substringBefore('=') to it.substringAfter('=',"").trim()}
    val id=pairs["user_id"] ?: pairs["login"] ?: return null
    val key=pairs["api_key"] ?: return null
    return if(id.isNotBlank() && key.isNotBlank()) id to key else null
}
suspend fun GalleryNetwork.fetchPage(feed:Feed,f:Filter,s:Shelf,page:Int):List<Picture> = withContext(Dispatchers.IO){
    val a=s.account(feed)
    if(feed.needsKey && (a.login.isBlank() || a.token.isBlank()))throw java.io.IOException("401")
    if(feed==Feed.LUS)return@withContext albums(f,s,page)
    val data=read(feed,feed.searchUrl(f,s,page),true,a).decodeToString()
    feed.parseResults(data)
}
private suspend fun GalleryNetwork.albums(f:Filter,s:Shelf,page:Int):List<Picture> {
    val feed=Feed.LUS
    suspend fun list(photos:Boolean,term:String,n:Int):JSONObject{
        val op=if(photos)"AlbumListOwnPictures" else "AlbumListWithPeek"
        val kind=if(photos)"picture" else "album"
        val type=if(photos)"PictureListInput" else "AlbumListInput"
        val fields=if(photos)"id url_to_original tags { text }" else "id title content { title } tags { text }"
        val query="query $op(\$input: $type!) { $kind { list(input: \$input) { info { has_next_page } items { $fields } } } }"
        val filters=JSONArray()
        if(term.isNotBlank())filters.put(JSONObject().put("name",if(photos)"album_id" else "tagged").put("value",term))
        val input=JSONObject().put("page",n).put("display",if(photos)"position" else "date_newest").put("filters",filters)
        val body=JSONObject().put("operationName",op).put("query",query).put("variables",JSONObject().put("input",input))
        return JSONObject(read(feed,url(feed,"graphql/nobatch/","operationName" to op),true,bodyJson=body.toString()).decodeToString())
            .getJSONObject("data").getJSONObject(kind).getJSONObject("list")
    }
    val output=mutableListOf<Picture>()
    val albums=list(false,f.terms(s.aliases).firstOrNull().orEmpty(),page).getJSONArray("items").objects()
    for(album in albums){
        val kind=album.optJSONObject("content")?.str("title")?.lowercase().orEmpty()
        if(kind.isBlank() || !Regex("image|picture|art|photo|illustration|drawing").containsMatchIn(kind) ||
            Regex("comic|manga|doujin|chapter|manhwa|story",RegexOption.IGNORE_CASE).containsMatchIn(kind+" "+album.str("title")))continue
        var n=1
        do {
            delay(350)
            val res=list(true,album.str("id"),n++)
            for(pic in res.getJSONArray("items").objects()){
                val u=pic.str("url_to_original").replace(Regex("^//"),"https://")
                if(!feed.permits(u) || u.substringBefore('?').substringAfterLast('.').lowercase() !in setOf("jpg","jpeg","webp","png","gif"))continue
                val tags=(album.optJSONArray("tags").objects()+pic.optJSONArray("tags").objects()).map{it.str("text")}.distinct()
                output+=Picture(feed,pic.str("id"),u,u,album.str("title"),tags,album=album.str("title"))
            }
        }while(res.getJSONObject("info").optBoolean("has_next_page") && n<=10)
    }
    return output
}
