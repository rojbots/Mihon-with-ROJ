package eu.kanade.tachiyomi.network

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import kotlinx.coroutines.CoroutineScope
import mihon.core.metro.AppCoroutineScope
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Inject
@SingleIn(AppScope::class)
class NetworkHelper(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    private val preferences: NetworkPreferences,
) {

    val cookieJar = AndroidCookieJar()

    private fun clientBuilder(): OkHttpClient.Builder = run {
        val builder = OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(30.seconds)
            .readTimeout(30.seconds)
            .callTimeout(2.minutes)
            .cache(
                Cache(
                    directory = File(context.cacheDir, "network_cache"),
                    maxSize = 5L * 1024 * 1024, // 5 MiB
                ),
            )
            .addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor { chain ->
                chain.proceed(chain.request()).also { response ->
                    if (response.code == 429) RojRetryWindow.record(response.request.url.host, response.header("Retry-After"))
                }
            }
            .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))

        if (preferences.verboseLogging.get()) {
            val httpLoggingInterceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.HEADERS
                if (preferences.redactSensitiveHeaders.get()) {
                    redactHeader("Authorization")
                    redactHeader("Auth")
                    redactHeader("Cookie")
                    redactHeader("Set-Cookie")
                    redactHeader("Proxy-Authorization")
                }
            }
            builder.addNetworkInterceptor(httpLoggingInterceptor)
        }

        val routes=RojDns(context,{ preferences.dohProvider.get() })
        builder.dns(object:okhttp3.Dns{
            override fun lookup(hostname:String)=routes.lookup(hostname)
        })
    }

    val client: OkHttpClient by lazy {
        clientBuilder()
            .addInterceptor(
                CloudflareInterceptor(context, cookieJar, scope, ::defaultUserAgentProvider),
            )
            .build()
    }

    /**
     * @deprecated Since extension-lib 1.5
     */
    @Deprecated("The regular client handles Cloudflare by default")
    @Suppress("UNUSED")
    val cloudflareClient: OkHttpClient get() = client

    fun defaultUserAgentProvider() = preferences.defaultUserAgent.get().trim()
}

object RojRetryWindow {
    private val limits = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun record(host: String, header: String?) {
        val now = System.currentTimeMillis()
        val ms = header?.trim()?.toLongOrNull()?.coerceIn(0L,86400L)?.times(1000L)
            ?: header?.let { runCatching {
                java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", java.util.Locale.US).parse(it)!!.time - now
            }.getOrNull() } ?: 60000L
        limits.merge(host, now+ms.coerceIn(1000L,86400000L)) { a,b -> maxOf(a,b) }
    }
    fun remaining(host: String) = ((limits[host] ?: 0L)-System.currentTimeMillis()).coerceAtLeast(0L)
}
