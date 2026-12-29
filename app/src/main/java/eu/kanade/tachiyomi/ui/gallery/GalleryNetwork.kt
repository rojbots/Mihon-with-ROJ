// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import android.content.Context
import mihon.app.di.appGraph
import eu.kanade.tachiyomi.network.RojDns
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.net.Proxy
import java.net.InetAddress
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType

object GalleryTunnel : Tunnel {
    private val lock = Mutex()
    private var backend: GoBackend? = null
    @Volatile private var running = false
    override fun getName() = "RojGallery"
    override fun onStateChange(newState: Tunnel.State) { running = newState == Tunnel.State.UP }
    fun up() = running
    fun vpn(c: Context):Network? {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.activeNetwork?.takeIf { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)==true }
    }
    fun checkProfile(raw:String): Config {
        require(raw.length in 30..65536)
        val config=Config.parse(raw.byteInputStream())
        val iface=config.getInterface()
        require(iface.excludedApplications.isEmpty() && iface.includedApplications.isEmpty())
        require(iface.dnsServers.isNotEmpty())
        require(config.peers.size==1)
        val peer=config.peers.first()
        require(peer.allowedIps.any { it.toString()=="0.0.0.0/0" })
        require(peer.endpoint.isPresent)
        val host=peer.endpoint.get().host
        require(host.matches(Regex("[0-9.]+")) || (':' in host && host.matches(Regex("[0-9A-Fa-f:]+"))))
        return config
    }
    suspend fun start(c:Context, raw:String) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!running) {
                require(vpn(c)==null && VpnService.prepare(c)==null)
                val profile=checkProfile(raw)
                val b=backend ?: GoBackend(c.applicationContext).also { backend=it }
                b.setState(this@GalleryTunnel,Tunnel.State.UP,profile)
            }
            withTimeout(8000) { while (vpn(c)==null) delay(150) }
        }
    }
    suspend fun stop() = withContext(Dispatchers.IO) {
        lock.withLock { backend?.setState(this@GalleryTunnel,Tunnel.State.DOWN,null) }
    }
}

class GalleryNetwork(context:Context,private val strict:Boolean) {
    private val app=context.applicationContext
    private var bound:Network?=null
    private val clients=mutableMapOf<Feed,OkHttpClient>()
    private var routes:RojDns?=null
    @Volatile private var closed=false
    @Synchronized fun close() { closed=true; clear() }
    @Synchronized fun clear() {
        val old = clients.values.toList()
        clients.clear()
        routes=null
        bound = null
        old.forEach { retired ->
            // Evicting TLS sockets can write close_notify. Never run it on the UI thread.
            Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable {
                runCatching { retired.dispatcher.cancelAll() }
                runCatching { retired.connectionPool.evictAll() }
            })
        }
    }
    @Synchronized private fun client(feed:Feed):OkHttpClient {
        check(!closed)
        val n = if(strict) GalleryTunnel.vpn(app) ?: throw IOException("VPN") else null
        if(n==bound) clients[feed]?.let { return it } else clear()
        val resolver=routes ?: RojDns(app,{app.appGraph.networkPreferences.dohProvider.get()},n).also{routes=it}
        bound=n
        val b=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .proxy(Proxy.NO_PROXY).retryOnConnectionFailure(false)
            .connectTimeout(10,TimeUnit.SECONDS).callTimeout(30,TimeUnit.SECONDS)
        if(n!=null) b.socketFactory(n.socketFactory)
        b.dns(object:Dns {
            override fun lookup(hostname:String):List<InetAddress> {
                val ips=resolver.lookup(hostname,"feed."+feed.name)
                return ips.filterNot { ip -> ip.isLoopbackAddress || ip.isAnyLocalAddress || ip.isLinkLocalAddress ||
                    ip.isSiteLocalAddress || ip.isMulticastAddress ||
                    (ip.address.size==16 && (ip.address[0].toInt() and 254)==252) }
                    .ifEmpty { throw java.net.UnknownHostException() }
            }
        })
        b.addInterceptor { chain ->
            if (closed || (n!=null && GalleryTunnel.vpn(app)!=n)) throw IOException("VPN")
            chain.proceed(chain.request())
        }
        return b.build().also { clients[feed]=it }
    }
    suspend fun media(p:Picture,url:String):ByteArray {
        val mapped=mediaHost(p.feed,url)
        return try { read(p.feed,mapped) }
        catch(e:IOException) {
            if(mapped==url || e.message in setOf("429","VPN")) throw e
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            read(p.feed,url)
        }
    }
    private val limits=java.util.concurrent.ConcurrentHashMap<Feed,Long>()
    private val slots=kotlinx.coroutines.sync.Semaphore(5)
    suspend fun read(feed:Feed,url:String,api:Boolean=false,auth:Account?=null,bodyJson:String?=null,action:String?=null):ByteArray = withContext(Dispatchers.IO) {
        slots.acquire()
        try {
            require(feed.permits(url,api))
            val size=if(api) 4L*1024*1024 else 24L*1024*1024
            var target=url.toHttpUrl()
            repeat(4) {
                ensureActive()
                if ((limits[feed] ?: 0L)>System.currentTimeMillis()) throw IOException("429")
                val req=Request.Builder().url(target).header("User-Agent","ROJ-Gallery/26.0 (Android; rojbots/Mihon-with-ROJ)")
                    .header("Accept",if(api) "application/json" else "image/*").apply {
                        if(feed==Feed.GEL) header("Referer","https://gelbooru.com/")
                        if(api && auth!=null && auth.token.isNotBlank() && feed in setOf(Feed.DAN,Feed.DONSAFE,Feed.E621,Feed.E926))
                            header("Authorization",okhttp3.Credentials.basic(auth.login,auth.token))
                        if(bodyJson!=null && api && feed==Feed.LUS) post(bodyJson.toRequestBody("application/json".toMediaType()))
                        if(action!=null && api && feed==Feed.DAN) {
                            if(action=="DELETE")delete() else post(action.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                        }
                    }.build()
                val call=client(feed).newCall(req)
                val watcher=launch { try { awaitCancellation() } finally { call.cancel() } }
                try {
                    call.execute().use { response ->
                        if (response.isRedirect && api && feed == Feed.ZERO) {
                            // A tag alias can resolve to a bare canonical path without the JSON parameters.
                            val location = response.header("Location") ?: throw IOException()
                            target = zerochanRedirect(target, location) ?: throw IOException()
                            return@repeat
                        }
                        if(response.isRedirect && !api) {
                            val next=target.resolve(response.header("Location") ?: "") ?: throw IOException()
                            require(feed.permits(next.toString()))
                            target=next
                            return@repeat
                        }
                        if(response.code==429) limits[feed]=System.currentTimeMillis()+
                            (response.header("Retry-After")?.toLongOrNull() ?: 60L).coerceIn(1,86400)*1000
                        if(!response.isSuccessful) throw IOException(response.code.toString())
                        val body=response.body
                        require(body.contentLength()<=size)
                        if(!api && body.contentType()!=null && body.contentType()?.subtype!="octet-stream") require(body.contentType()?.toString()?.substringBefore(';')?.lowercase() in
                            setOf("image/jpeg","image/png","image/webp","image/gif","image/avif","image/bmp","image/jpg"))
                        val src=body.source()
                        require(!src.request(size+1))
                        ensureActive()
                        return@withContext src.readByteArray()
                    }
                } finally { watcher.cancel() }
            }
            throw IOException()
        } finally { slots.release() }
    }
}

// Port of GelbooruImageUrlResolver, khoadng/Boorusama, GPL-3.0
private val gelHosts=Regex("""^(img|video-cdn)\d+\.gelbooru\.com$""")
internal fun mediaHost(feed:Feed,url:String):String {
    if(feed!=Feed.GEL || !feed.permits(url)) return url
    val uri=url.toHttpUrl()
    return if(gelHosts.matches(uri.host)) uri.newBuilder().host("img4.gelbooru.com").build().toString() else url
}

internal fun zerochanRedirect(from: okhttp3.HttpUrl, location: String): okhttp3.HttpUrl? {
    val next = from.resolve(location) ?: return null
    if (!Feed.ZERO.permits(next.toString(), api = true)) return null
    return next.newBuilder().encodedQuery(from.encodedQuery).build().takeUnless { it == from }
}
