package mihon.domain.source.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.source.models.RemoteMangaUpdate
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal
import kotlin.time.Clock
import kotlin.time.Instant

@Inject
class UpdateMangaFromRemote(
    private val sourceManager: SourceManager,
    private val chapterRepository: ChapterRepository,
    private val mangaRepository: MangaRepository,
    private val syncChaptersWithSource: SyncChaptersWithSource,
    private val coverCache: CoverCache,
    private val libraryPreferences: LibraryPreferences,
    private val downloadManager: DownloadManager,
) {
    suspend operator fun invoke(
        manga: Manga,
        fetchDetails: Boolean = false,
        fetchChapters: Boolean = false,
        manualFetch: Boolean = false,
        fetchWindow: ClosedRange<Instant>? = null,
    ): Result<RemoteMangaUpdate> {
        val source = sourceManager.getOrStub(manga.source)
        return invoke(
            source = source,
            manga = manga,
            fetchDetails = fetchDetails,
            fetchChapters = fetchChapters,
            manualFetch = manualFetch,
            fetchWindow = fetchWindow,
        )
    }

    suspend operator fun invoke(
        source: Source,
        manga: Manga,
        fetchDetails: Boolean = false,
        fetchChapters: Boolean = false,
        manualFetch: Boolean = false,
        fetchWindow: ClosedRange<Instant>? = null,
    ): Result<RemoteMangaUpdate> = withContext(Dispatchers.IO) {
        RojUpdateGate.run(source, manga.url, false) {
        try {
            val chapters = chapterRepository.getChapterByMangaId(manga.id)
                .sortedBy { it.sourceOrder }
            val update = source.getMangaUpdate(
                manga = manga.toSManga(),
                chapters = chapters.map(Chapter::toSChapter),
                fetchDetails = fetchDetails,
                fetchChapters = fetchChapters,
            )
            if (fetchDetails) {
                val data = eu.kanade.tachiyomi.ui.reader.roj.RojMangaMetadataParser.parse(update.manga.description)
                eu.kanade.tachiyomi.ui.reader.roj.RojProgressBadgeStore.recordMetadata(manga.id, data)
            }
            awaitUpdateFromSource(manga, update.manga, manualFetch)
            val newChapters = syncChaptersWithSource.await(
                rawSourceChapters = update.chapters,
                manga = manga,
                source = source,
                manualFetch = manualFetch,
                fetchWindow = fetchWindow,
            )
            val updatedManga = mangaRepository.getMangaById(manga.id)

            Result.success(RemoteMangaUpdate(manga = updatedManga, newChapters = newChapters))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.failure(e)
        }
        }.getOrElse { Result.failure(it) }
    }

    private suspend fun awaitUpdateFromSource(
        localManga: Manga,
        remoteManga: SManga,
        manualFetch: Boolean,
    ): Boolean {
        val remoteTitle = try {
            remoteManga.title
        } catch (_: UninitializedPropertyAccessException) {
            ""
        }

        // if the manga isn't a favorite (or 'update titles' preference is enabled), set its title from source and update in db
        val title =
            if (remoteTitle.isNotEmpty() && (!localManga.favorite || libraryPreferences.updateMangaTitles.get())) {
                remoteTitle
            } else {
                null
            }

        val coverLastModified = when {
            // Never refresh covers if the url is empty to avoid "losing" existing covers
            remoteManga.thumbnail_url.isNullOrEmpty() -> null
            !manualFetch && localManga.thumbnailUrl == remoteManga.thumbnail_url -> null
            localManga.isLocal() -> Clock.System.now()
            localManga.hasCustomCover(coverCache) -> {
                coverCache.deleteFromCache(localManga, false)
                null
            }
            else -> {
                coverCache.deleteFromCache(localManga, false)
                Clock.System.now()
            }
        }

        val thumbnailUrl = remoteManga.thumbnail_url?.takeIf { it.isNotEmpty() }

        val success = mangaRepository.updateRemote(
            MangaRemoteUpdate(
                id = localManga.id,
                title = title,
                coverLastModified = coverLastModified,
                author = remoteManga.author,
                artist = remoteManga.artist,
                description = remoteManga.description,
                genre = remoteManga.getGenres(),
                thumbnailUrl = thumbnailUrl,
                status = remoteManga.status.toLong(),
                updateStrategy = remoteManga.update_strategy,
                initialized = true,
                memo = remoteManga.memo,
            ),
        )
        if (success && title != null) {
            downloadManager.renameManga(localManga, title)
        }
        return success
    }
}

/** Foreground and card reads must never enter an extension together for one work. */
object RojUpdateGate {
    private val locks = Array(257) { kotlinx.coroutines.sync.Mutex() }
    private val cooldowns = java.util.concurrent.ConcurrentHashMap<Long,Long>()
    private val foreground = java.util.concurrent.ConcurrentHashMap<Long,java.util.concurrent.atomic.AtomicInteger>()
    private fun remaining(source: Source): Long {
        val host = (source as? eu.kanade.tachiyomi.source.online.HttpSource)?.let {
            runCatching { java.net.URI(it.baseUrl).host }.getOrNull()
        }
        return maxOf((cooldowns[source.id] ?: 0L)-System.currentTimeMillis(),
            host?.let { eu.kanade.tachiyomi.network.RojRetryWindow.remaining(it) } ?: 0L)
    }
    fun paused(source: Source) = remaining(source)>0 || (foreground[source.id]?.get() ?: 0)>0
    suspend fun <T> run(source: Source, url: String, badge: Boolean, block: suspend () -> T): Result<T> {
        val active = foreground.computeIfAbsent(source.id) { java.util.concurrent.atomic.AtomicInteger() }
        if (!badge) active.incrementAndGet()
        try {
            val key = source.id.toString()+":"+url.substringBefore('#').substringBefore('?').trimEnd('/')
            val lock = locks[(key.hashCode() and Int.MAX_VALUE)%locks.size]
            lock.lock()
            try {
                if (badge && active.get()>0) return Result.failure(IllegalStateException("Foreground request"))
                val wait = remaining(source)
                if (wait>0) return Result.failure(java.io.IOException("HTTP 429 · " + ((wait+999)/1000) + " s"))
                val result = block()
                val failure = (result as? Result<*>)?.exceptionOrNull()
                if (failure != null) note(source,failure)
                return Result.success(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                note(source,e)
                return Result.failure(e)
            } finally { lock.unlock() }
        } finally { if (!badge) active.decrementAndGet() }
    }
    private fun note(source: Source, e: Throwable) {
        if (generateSequence(e) { it.cause }.take(6).any { it.message?.contains("429")==true }) {
            cooldowns[source.id] = System.currentTimeMillis()+remaining(source).takeIf { it>0L }.let { it ?: 60000L }
        }
    }
}
