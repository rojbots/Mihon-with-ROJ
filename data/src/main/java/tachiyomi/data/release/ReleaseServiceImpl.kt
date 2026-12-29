package tachiyomi.data.release

import android.os.Build
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.domain.release.model.Release
import tachiyomi.domain.release.service.ReleaseService

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class ReleaseServiceImpl(
    private val networkService: NetworkHelper,
    private val json: Json,
) : ReleaseService {

    override suspend fun latest(arguments: GetApplicationRelease.Arguments): Release? {
        val release = withContext(Dispatchers.IO) {
            with(json) {
                networkService.client
                    .newCall(GET("https://api.github.com/repos/${arguments.repository}/releases/latest"))
                    .awaitSuccess()
                    .parseAs<GithubRelease>()
            }
        }

        val downloadLink = getDownloadLink(release = release, isFoss = arguments.isFoss) ?: return null

        return Release(
            version = release.version,
            info = release.info.substringBeforeLast("<!-->"),
            releaseLink = release.releaseLink,
            downloadLink = downloadLink,
        )
    }

    private fun getDownloadLink(release: GithubRelease, isFoss: Boolean): String? =
        selectRojApk(release, Build.SUPPORTED_ABIS.toList(), isFoss)
}

internal fun selectRojApk(release: GithubRelease, abis: List<String>, isFoss: Boolean): String? {
    val tag = release.version
    if (!tag.matches(Regex("""v[0-9]+[.][0-9]+[.][0-9]+"""))) return null
    val base = "https://github.com/rojbots/Mihon-with-ROJ/releases/download/$tag/"
    val prefix = "Mihon-with-ROJ-${tag.drop(1)}-" + if (isFoss) "foss-" else ""
    val variants = abis.flatMap { if (it == "arm64-v8a") listOf("arm64", it) else listOf(it) } + "universal"
    return variants.firstNotNullOfOrNull { abi ->
        val name = "$prefix$abi.apk"
        release.assets.firstOrNull { it.name == name && it.downloadLink == base + name }?.downloadLink
    }
}
