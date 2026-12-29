// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.BitmapFactory
import app.harf.HarfApp
import app.harf.translation.CancelToken
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tachiyomi.domain.chapter.model.Chapter
import eu.kanade.domain.chapter.model.toSChapter
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentHashMap

enum class RojBatchState {
    IDLE,
    RUNNING,
    DONE,
    ERROR,
}

data class RojChapterTranslateProgress(
    val chapterId: Long,
    val state: RojBatchState = RojBatchState.IDLE,
    val percent: Int = 0, // Strictly 0..99 while running, 100 ONLY when fully completed & saved!
    val donePages: Int = 0,
    val totalPages: Int = 0,
    val errorMessage: String? = null,
)

/**
 * One-Tap Chapter Batch Translator for the Chapter List screen (v4.0.0).
 *
 * - Runs asynchronously in background so the user can browse freely.
 * - Reports exact progress percentage (0%..99% while translating, 100% + checkmark ONLY once
 *   every page is translated and committed to [RojTranslatedChapterStore]).
 * - Automatically reads from local downloaded chapter files if downloaded, or fetches online
 *   pages via [HttpSource] seamlessly.
 */
object RojChapterBatchTranslator {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Map<Long, RojChapterTranslateProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, RojChapterTranslateProgress>> = _progress.asStateFlow()

    private val activeJobs = ConcurrentHashMap<Long, Pair<Job, CancelToken>>()

    private fun update(chapterId: Long, entry: RojChapterTranslateProgress) {
        val next = LinkedHashMap(_progress.value)
        next[chapterId] = entry
        _progress.value = next
    }

    fun isRunning(chapterId: Long): Boolean =
        _progress.value[chapterId]?.state == RojBatchState.RUNNING

    fun cancel(chapterId: Long) {
        activeJobs.remove(chapterId)?.let { (job, token) ->
            token.cancel()
            job.cancel()
        }
        val next = LinkedHashMap(_progress.value)
        next.remove(chapterId)
        _progress.value = next
    }

    fun startTranslateChapter(
        context: Context,
        manga: Manga,
        chapter: Chapter,
        source: Source?,
    ) {
        val chapterId = chapter.id
        if (isRunning(chapterId)) {
            cancel(chapterId)
            return
        }

        val appCtx = context.applicationContext
        RojTranslatedChapterStore.init(appCtx)
        HarfApp.init(appCtx)


        val token = CancelToken()
        update(
            chapterId,
            RojChapterTranslateProgress(
                chapterId = chapterId,
                state = RojBatchState.RUNNING,
                percent = 1,
                donePages = 0,
                totalPages = 0,
            ),
        )

        val job = scope.launch {
            val versionId = RojTranslatedChapterStore.beginBatchVersion(appCtx)
            try {
                val downloadManager = runCatching { Injekt.get<DownloadManager>() }.getOrNull()
                val localDownloadedPages = if (source != null && downloadManager != null &&
                    downloadManager.isChapterDownloaded(chapter.name, chapter.scanlator, chapter.url, manga.title, source.id)
                ) {
                    runCatching {
                        downloadManager.buildPageList(source, manga, chapter)
                    }.getOrNull()
                } else {
                    null
                }

                val pages = localDownloadedPages
                    ?: if (source is HttpSource) {
                        source.getPageList(chapter.toSChapter())
                    } else {
                        throw IllegalStateException((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر غير مدعوم للترجمة المباشرة بدون تحميل الفصل")))
                    }

                if (pages.isEmpty()) {
                    throw IllegalStateException((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد صفحات في هذا الفصل")))
                }

                val total = pages.size
                var translatedCount = 0
                val chapterKey = "${manga.id}_${chapterId}"

                for ((index, page) in pages.withIndex()) {
                    if (token.cancelled()) {
                        RojTranslatedChapterStore.abortBatchVersion(appCtx, versionId)
                        return@launch
                    }

                    val bmp = loadPageBitmap(page, source)
                    val pageKey = "${chapterKey}_$index"
                    if (bmp != null) {
                        try {
                            val baked = RojPageTranslationManager.translatePageBitmapForArchive(
                                context = appCtx,
                                pageKey = pageKey,
                                chapterKey = chapterKey,
                                originalBitmap = bmp,
                                cancelToken = token,
                            )
                            val savedState = RojPageCache.getState(pageKey, appCtx)
                            if (baked != null) {
                                RojTranslatedChapterStore.writeBatchPage(appCtx, versionId, pageKey, savedState, baked)
                                baked.recycle()
                                translatedCount++
                            }
                        } finally {
                            bmp.recycle()
                        }
                    }

                    // Keep percentage strictly <= 99 until full commit completes!
                    val rawPct = (((index + 1).toFloat() / total.toFloat()) * 99f).toInt().coerceIn(1, 99)
                    update(
                        chapterId,
                        RojChapterTranslateProgress(
                            chapterId = chapterId,
                            state = RojBatchState.RUNNING,
                            percent = rawPct,
                            donePages = index + 1,
                            totalPages = total,
                        ),
                    )
                }

                if (token.cancelled()) {
                    RojTranslatedChapterStore.abortBatchVersion(appCtx, versionId)
                    return@launch
                }

                if (translatedCount == 0) error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم تُحفظ أي صفحة مترجمة")))
                RojTranslatedChapterStore.commitBatchVersion(
                    context = appCtx,
                    versionId = versionId,
                    mangaId = manga.id,
                    chapterId = chapterId,
                    chapterName = chapter.name,
                    totalPages = total,
                    translatedPages = translatedCount,
                )

                // ONLY now report 100% + DONE!
                update(
                    chapterId,
                    RojChapterTranslateProgress(
                        chapterId = chapterId,
                        state = if (translatedCount == total) RojBatchState.DONE else RojBatchState.ERROR,
                        errorMessage = if (translatedCount == total) null else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخة جزئية · صفحات فارغة أو متعذرة") + " ") + (total - translatedCount),
                        percent = translatedCount * 100 / total,
                        donePages = translatedCount,
                        totalPages = total,
                    ),
                )
            } catch (e: Throwable) {
                RojTranslatedChapterStore.abortBatchVersion(appCtx, versionId)
                update(
                    chapterId,
                    RojChapterTranslateProgress(
                        chapterId = chapterId,
                        state = RojBatchState.ERROR,
                        percent = 0,
                        errorMessage = e.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشلت ترجمة الفصل")),
                    ),
                )
            } finally {
                activeJobs.remove(chapterId)
            }
        }
        activeJobs[chapterId] = job to token
    }

    private suspend fun loadPageBitmap(
        page: eu.kanade.tachiyomi.source.model.Page,
        source: Source?,
    ): android.graphics.Bitmap? {
        // 1. Local URI (downloaded chapter)
        page.uri?.let { uri ->
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                if (bmp != null) return bmp
            }
        }
        // 2. Online HttpSource fetch
        if (source is HttpSource) {
            if (page.imageUrl.isNullOrBlank()) {
                page.imageUrl = runCatching { source.getImageUrl(page) }.getOrNull()
            }
            if (!page.imageUrl.isNullOrBlank()) {
                val resp = runCatching { source.getImage(page) }.getOrNull()
                if (resp != null) {
                    return resp.use { r ->
                        if (r.isSuccessful) {
                            BitmapFactory.decodeStream(r.body.byteStream())
                        } else {
                            null
                        }
                    }
                }
            }
        }
        return null
    }
}
