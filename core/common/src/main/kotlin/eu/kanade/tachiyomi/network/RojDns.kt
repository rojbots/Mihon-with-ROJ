package eu.kanade.tachiyomi.network

import android.content.Context
import android.net.Network
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Dns
import okhttp3.OkHttpClient

// One resolver pool per transport. Never pass application cookies or auth headers to DoH.
class RojDns(context:Context,private val defaultId:()->Int,private val network:Network?=null) {
    private val prefs=context.getSharedPreferences("roj.routes",Context.MODE_PRIVATE)
    private val resolvers=ConcurrentHashMap<Int,Dns>()
    fun lookup(host:String,scope:String=host):List<InetAddress>{
        val id=prefs.getInt("dns."+scope,-2).let { if(it == -2) defaultId() else it }
        val addresses=if(id<=0) network?.getAllByName(host)?.toList() ?: Dns.SYSTEM.lookup(host)
            else resolvers.computeIfAbsent(id){ create(it) }.lookup(host)
        if(addresses.isEmpty())throw UnknownHostException()
        return rotate(addresses,prefs.getInt("offset."+scope,0))
    }
    private fun create(id:Int):Dns {
        val builder=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(12,java.util.concurrent.TimeUnit.SECONDS)
        if(network!=null) builder.socketFactory(network.socketFactory).proxy(Proxy.NO_PROXY)
        return when(id){
            PREF_DOH_CLOUDFLARE -> builder.dohCloudflare()
            PREF_DOH_GOOGLE -> builder.dohGoogle()
            PREF_DOH_ADGUARD -> builder.dohAdGuard()
            PREF_DOH_QUAD9 -> builder.dohQuad9()
            PREF_DOH_ALIDNS -> builder.dohAliDNS()
            PREF_DOH_DNSPOD -> builder.dohDNSPod()
            PREF_DOH_360 -> builder.doh360()
            PREF_DOH_QUAD101 -> builder.dohQuad101()
            PREF_DOH_MULLVAD -> builder.dohMullvad()
            PREF_DOH_CONTROLD -> builder.dohControlD()
            PREF_DOH_NJALLA -> builder.dohNajalla()
            PREF_DOH_SHECAN -> builder.dohShecan()
            else -> throw UnknownHostException()
        }.build().dns
    }
    companion object {
        fun <T> rotate(items:List<T>,step:Int):List<T>{
            if(items.size<2)return items
            val n=Math.floorMod(step,items.size)
            return items.drop(n)+items.take(n)
        }
    }
}
