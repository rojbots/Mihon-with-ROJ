// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

fun decodeImage(data:ByteArray,limit:Int):Bitmap {
    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(data,0,data.size,opts)
    require(opts.outWidth in 1..60000 && opts.outHeight in 1..60000)
    opts.inSampleSize = sampleFor(opts.outWidth, opts.outHeight, limit)
    opts.inJustDecodeBounds=false
    return requireNotNull(BitmapFactory.decodeByteArray(data,0,data.size,opts))
}

class GalleryState(private val app:Application):AndroidViewModel(app) {
    val vault=GalleryVault(app)
    private val edits=Mutex()
    private val downloads=Semaphore(2)
    private val decoding=Semaphore(3)
    private val prefs=app.galleryPrefs()
    var hide by mutableStateOf(prefs.getBoolean("hide",true))
    var shelf by mutableStateOf(Shelf())
    var filter by mutableStateOf(Filter())
    var ready by mutableStateOf(false)
    var error by mutableStateOf(false)
    var tab by mutableIntStateOf(0)
    var album by mutableStateOf("")
    var smart by mutableStateOf("")
    var presetName by mutableStateOf<String?>(null)
    var msg by mutableStateOf("")
    var page by mutableIntStateOf(1)
    var results by mutableStateOf<List<Picture>>(emptyList())
    var failures by mutableStateOf<List<String>>(emptyList())
    var net by mutableStateOf(GalleryNetwork(app,false))
    var working by mutableStateOf(false)
    var busy by mutableStateOf<Set<String>>(emptySet())
    var connected by mutableStateOf(false)
    var viewing by mutableStateOf<List<Picture>>(emptyList())
    var online by mutableStateOf(false)
    var active by mutableStateOf<Filter?>(null)
    private var searchJob:Job?=null
    private val saving=mutableMapOf<String,Job>()
    init {
        viewModelScope.launch {
            try {
                shelf=vault.load()
                net=GalleryNetwork(app,shelf.protectedOnly)
                filter=shelf.last.copy(feeds=shelf.last.feeds-Feed.PIN)
                ready=true
            } catch (_:Exception) { error=true }
        }
    }
    fun refresh()=viewModelScope.launch {
        if(ready) guarded { edits.withLock { shelf=vault.load() } }
    }
    private suspend fun guarded(action:suspend ()->Unit) {
        try { action() } catch(e:CancellationException) { throw e }
        catch (_:Exception) { msg=rojLabel("تعذّر تنفيذ العملية. تحقق من الملف والاتصال ومساحة التخزين.") }
    }
    fun edit(change:(Shelf)->Shelf) = viewModelScope.launch {
        guarded { edits.withLock { shelf=vault.edit(change) } }
    }
    fun pauseBrowsing() {
        followJob?.cancel()
        searchJob?.cancel()
        working=false
        // Downloads are independent of the visible tab.
        viewing=emptyList()
    }
    fun reset() {
        failed.clear();pendingSave=emptyList();queuePaused=false;choosing=false
        followJob?.cancel(); followRows=emptyList();more=false;paused=false;profile=null
        searchJob?.cancel()
        saving.values.toList().forEach { it.cancel() }
        net.close()
        net=GalleryNetwork(app,shelf.protectedOnly)
        viewing=emptyList(); results=emptyList(); failures=emptyList(); working=false; online=false; active=null
    }
    fun setHidden(value:Boolean) {
        reset()
        hide=value
        prefs.edit().putBoolean("hide",value).apply()
        if(value) {
            filter=filter.copy(feeds=filter.feeds.filterNot { it.nsfw }.toSet())
            edit { it.copy(last=filter) }
        }
    }
    fun policy(value:Boolean) {
        reset()
        net.close()
        viewModelScope.launch { guarded { edits.withLock {
            shelf=vault.edit { it.copy(protectedOnly=value) }
            net.close(); net=GalleryNetwork(app,value)
        } } }
    }
    fun install(uri:Uri) = viewModelScope.launch { guarded {
        require(!GalleryTunnel.up())
        val raw=withContext(Dispatchers.IO) {
            val bytes=ByteArray(65537)
            val n=requireNotNull(app.contentResolver.openInputStream(uri)).use { stream ->
                var pos=0
                while(pos<bytes.size) {
                    val count=stream.read(bytes,pos,bytes.size-pos)
                    if(count<=0) break
                    pos+=count
                }
                pos
            }
            require(n<bytes.size)
            bytes.decodeToString(0,n).also { GalleryTunnel.checkProfile(it) }
        }
        reset()
        net.close()
        edits.withLock {
            shelf=vault.edit { it.copy(wire=raw,protectedOnly=true) }
            net.close();net=GalleryNetwork(app,true)
        }
        msg=rojLabel("حُفظ ملف WireGuard مشفّراً. الاتصال يشمل الجهاز عند تشغيله.")
    } }
    fun connect()=viewModelScope.launch { guarded {
        GalleryTunnel.start(app,shelf.wire)
        connected=GalleryTunnel.up()
    } }
    fun disconnect() {
        reset()
        viewModelScope.launch { guarded { GalleryTunnel.stop(); connected=GalleryTunnel.up() } }
    }
    var profile by mutableStateOf<Feed?>(null)
    var more by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var choosing by mutableStateOf(false)
    var pendingSave by mutableStateOf<List<Picture>>(emptyList())
    var followRows by mutableStateOf<List<Picture>>(emptyList())
    var followStatus by mutableStateOf("")
    private var followJob:Job?=null

    val failed=mutableStateMapOf<String,Picture>()
    private val downloadJobs=mutableMapOf<String,Picture>()
    var queuePaused by mutableStateOf(false)

    private val cursors=mutableMapOf<Pair<Feed,Filter>,Int>()
    fun seen(p:Picture){
        if(shelf.history)edit{it.copy(seen=(listOf(p.key)+it.seen).distinct().take(5000))}
    }
    fun follow(name:String,f:Filter){
        if(name.isBlank())return
        edit{it.copy(following=it.following+(name to f))}
        msg=rojLabel("أضيف إلى المتابعة")
    }
    fun refreshFollowing(name:String=""){
        followJob?.cancel()
        followRows=emptyList()
        val s=shelf
        val client=net
        val filters=s.following.filterKeys{name.isBlank() || it==name}.values
        if(filters.isEmpty()){followStatus="";return}
        online=true
        followStatus=rojLabel("جارٍ تحديث المتابعات")
        followJob=viewModelScope.launch {
            var errors=0
            val jobs=filters.flatMap{f->s.selected(f,hide).flatMap{source->f.branches(s).map{source to it}}}.distinct()
            for((source,f) in jobs){
                try {
                    val rows=client.fetchPage(source,f,s,1)
                    ensureActive()
                    val plan = source.tagPlan(f, s)
                    followRows=(followRows+rows.filter{plan.matches(it) && f.accepts(it,s.aliases,s.block,hide) && (!f.unseen || it.key !in s.seen)})
                        .distinctBy{if(s.mergeCopies)it.digest.ifEmpty{it.key} else it.key}.sortedByDescending{it.date}
                }catch(e:CancellationException){throw e}catch(_:Exception){errors++}
                delay(350)
            }
            followStatus=(rojLabel("آخر المنشورات ·") + " ")+followRows.size+if(errors>0)" · " + rojLabel("تعذر تحديث") + " $errors" else ""
        }
    }
    fun openSource(feed:Feed,browse:()->Unit){
        presetName = null
        if(feed.needsKey && (shelf.account(feed).token.isBlank() || shelf.account(feed).login.isBlank())){profile=feed;return}
        filter=(shelf.sessions[feed.name] ?: Filter()).copy(feeds=setOf(feed))
        browse()
    }
    fun runSearch(next:Boolean=false) {
        if(next && (working || !more || paused))return
        val requested = (if (next) active else filter) ?: return
        val options = sortOptions(shelf.selected(requested, hide), requested.terms(shelf.aliases).isNotEmpty())
        val f = if (next || requested.order in options) requested else requested.copy(sort = 0).also {
            filter = it
            msg = rojLabel("لا تدعم المصادر المحددة هذا الترتيب. استُخدم ترتيب المصدر.")
        }
        val data=shelf
        val sources=data.selected(f,hide)
        if(sources.isEmpty()){msg=rojLabel("اختر مصدراً للبحث.");return}
        if(sources.size==1 && sources.first().needsKey && data.account(sources.first()).token.isBlank()){profile=sources.first();return}
        if(data.protectedOnly && GalleryTunnel.vpn(app)==null){msg=rojLabel("الاتصال المحمي مطلوب. افتح إعدادات الاتصال.");return}
        searchJob?.cancel()
        val client=net
        val hidden=hide
        if(!next){
            results=emptyList()
            cursors.clear()
            sources.forEach{source-> f.branches(data).forEach{cursors[source to it]=1}}
            edit { s->s.copy(last=f,sessions=if(sources.size==1)s.sessions+(sources.first().name to f) else s.sessions) }
        }
        active=f;tab=1;working=true;online=true;failures=emptyList();paused=false;more=true
        searchJob=viewModelScope.launch {
            try{
                val before=results.size
                var rounds=0
                do {
                    val entries=cursors.toMap()
                    entries.entries.groupBy{it.key.first}.map{(feed,list)->launch {
                        for((branch,n) in list){
                            val request=branch.second
                            try{
                                val rows=client.fetchPage(feed,request,data,n)
                                ensureActive()
                                val plan = feed.tagPlan(request, data)
                                val accepted=rows.filter { p->
                                    plan.matches(p) && f.accepts(p,data.aliases,data.block,hidden) && (!f.unseen || p.key !in data.seen)
                                }
                                results=(results+accepted).distinctBy{if(data.mergeCopies)it.digest.ifEmpty{it.key} else it.key}
                                if(rows.isEmpty() || n>=1000)cursors.remove(branch) else cursors[branch]=n+1
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){
                                failures=(failures+(feed.title+" "+(e.message?.toIntOrNull() ?: rojLabel("تعذّر الاتصال أو قراءة الرد")))).distinct()
                                break
                            }
                            if(list.size>1)delay(400)
                        }
                    }}.joinAll()
                    rounds++
                    if(results.size==before && cursors.isNotEmpty())delay(450)
                }while(results.size==before && rounds<4 && cursors.isNotEmpty() && failures.isEmpty())
                more=cursors.isNotEmpty()
                paused=more && results.size==before
                page=if(next)page+1 else 1
            }finally{if(isActive)working=false}
        }
    }
    fun requestSave(rows:List<Picture>){
        if(queuePaused){msg=rojLabel("استأنف التنزيلات من المزيد");return}
        if(rows.isEmpty())return
        if(shelf.folder.isBlank()){
            pendingSave=rows
            choosing=true
        }else rows.forEachIndexed{i,p->save(p,index=i+1,bulk=rows.size>1)}
    }
    fun pauseQueue(){
        queuePaused=true
        failed.putAll(downloadJobs)
        saving.values.toList().forEach{it.cancel()}
    }
    fun resumeQueue(){
        queuePaused=false
        requestSave(failed.values.toList())
    }
    fun like(p:Picture) {
        val account=shelf.account(p.feed)
        if(p.feed==Feed.DAN && account.sync && account.token.isNotBlank() && p.id.all(Char::isDigit) && !(hide && p.feed.nsfw)){
            val removing=shelf.liked(p.key)
            val client=net
            viewModelScope.launch{
                try{
                    client.read(p.feed,url(p.feed,if(removing)"favorites/"+p.id+".json" else "favorites.json"),
                        true,account,action=if(removing)"DELETE" else "post_id="+p.id)
                }catch(e:CancellationException){throw e}catch(_:Exception){msg=rojLabel("تم التغيير محلياً وتعذرت مزامنة القلب")}
            }
        }
        if(p.key in shelf.files) {
            edit { s -> if (p.key !in s.files) s else s.copy(starredDownloads=
                if(p.key in s.starredDownloads) s.starredDownloads-p.key else s.starredDownloads+p.key) }
            return
        }
        val adding=shelf.favorites.none { it.key==p.key }
        if(!adding){remove(p);return}
        val client=net
        viewModelScope.launch {
            guarded {
                edits.withLock {
                    shelf=vault.edit { s -> if(s.favorites.any { it.key==p.key }) s else s.toggle(p) }
                }
                if(p.feed==Feed.PIN)return@guarded
                if(shelf.autoSave) {requestSave(listOf(p));return@guarded}
                if(!online || client!==net)return@guarded
                try {
                    val thumb=decoding.withPermit {
                        val data=client.media(p,p.thumb)
                        withContext(Dispatchers.Default) {
                            val image=decodeImage(data,480)
                            try {
                                java.io.ByteArrayOutputStream().use { out ->
                                    check(image.compress(Bitmap.CompressFormat.JPEG,83,out))
                                    out.toByteArray()
                                }
                            } finally { image.recycle() }
                        }
                    }
                    edits.withLock { shelf=vault.preview(p,thumb) }
                } catch (e:CancellationException) { throw e }
                catch (_:Exception) { msg=rojLabel("حُفظ المرجع دون معاينة محلية") }
            }
        }
    }
    fun save(p:Picture,local:Uri?=null,index:Int=1,bulk:Boolean=false) {
        if(p.key in busy || p.key in shelf.files || p.feed==Feed.PIN || (hide && p.feed.nsfw))return
        val client=net
        busy=busy+p.key
        failed.remove(p.key)
        val opts=shelf
        val query=active?.text.orEmpty()
        if(local==null)downloadJobs[p.key]=p
        saving[p.key]=viewModelScope.launch {
            try { guarded {
                downloads.withPermit {
                    val data=try{ if(local==null) client.media(p,p.full) else localBytes(local) }
                    catch(e:Exception){if(local==null && e !is CancellationException)failed[p.key]=p;throw e}
                    val meta=withContext(Dispatchers.Default) {
                        decodeImage(data,64).recycle()
                        BitmapFactory.Options().apply { inJustDecodeBounds=true; BitmapFactory.decodeByteArray(data,0,data.size,this) }
                    }
                    ensureActive()
                    val pic=p.copy(width=meta.outWidth,height=meta.outHeight)
                    if(local==null && opts.folder !in setOf("","private")){
                        try{ exportPicture(app,opts,pic,data,index,bulk,query,meta.outMimeType.orEmpty()) }
                        catch(e:Exception){if(e !is CancellationException)failed[p.key]=p;throw e}
                    }
                    edits.withLock { shelf=vault.download(pic,data) }
                    msg=if(local!=null || opts.folder=="private")rojLabel("حُفظت الصورة مشفّرة") else rojLabel("حُفظت في المجلد وفي المكتبة")
                }
            } } finally { busy=busy-p.key; saving.remove(p.key);downloadJobs.remove(p.key) }
        }
    }
    private suspend fun localBytes(uri:Uri)=withContext(Dispatchers.IO) {
        requireNotNull(app.contentResolver.openInputStream(uri)).use { stream ->
            val out=java.io.ByteArrayOutputStream()
            val buf=ByteArray(16384)
            while(true) {
                val n=stream.read(buf)
                if(n<0)break
                require(out.size()+n<=24*1024*1024)
                out.write(buf,0,n)
            }
            out.toByteArray()
        }
    }
    fun importImage(uri:Uri) = save(Picture(Feed.LOCAL,UUID.randomUUID().toString(),"","",rojLabel("صورة محلية")),uri)
    fun remove(p:Picture)=viewModelScope.launch {
        saving[p.key]?.cancelAndJoin()
        guarded { edits.withLock { shelf=vault.remove(p) } }
    }
    suspend fun image(p:Picture,full:Boolean):Bitmap? {
        if(p.feed==Feed.PIN || (hide && p.feed.nsfw)) return null
        val file=shelf.files[p.key] ?: (if(!full || !online)shelf.previews[p.key] else null)
        val client=net
        if(file==null && !online)return null
        val q=quality(p)
        return decoding.withPermit {
            suspend fun decode(bytes:ByteArray)=withContext(Dispatchers.Default) {
                decodeImage(bytes, if(full) 4096 else listOf(384,720,1280,2048)[q])
            }
            if(file!=null) return@withPermit decode(vault.bytes(file))
            val candidates=when {
                full -> listOf(p.full)
                q==3 -> listOf(p.full,p.sample,p.thumb)
                q==2 -> listOf(p.sample,p.full,p.thumb)
                else -> listOf(p.thumb,p.sample,p.full)
            }.filter { it.isNotBlank() }.distinct()
            var problem:Exception=java.io.IOException()
            for(url in candidates){
                currentCoroutineContext().ensureActive()
                try { return@withPermit decode(client.media(p,url)) }
                catch(e:Exception){
                    if(e !is java.io.IOException && e !is IllegalArgumentException || e.message in setOf("429","VPN")) throw e
                    problem=e
                }
            }
            throw problem
        }
    }
    fun quality(p:Picture):Int {
        val override=shelf.account(p.feed).quality
        if(override in 0..3)return override
        return if(app.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered)shelf.mobile else shelf.quality
    }
    override fun onCleared() { net.close(); super.onCleared() }
}
