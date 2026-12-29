// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.domain.manga.model.toSManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import mihon.domain.source.interactor.RojUpdateGate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ChromeReaderMode
import mihon.icons.materialsymbols.roundedfilled.Favorite
import tachiyomi.domain.manga.model.Manga
import java.util.concurrent.ConcurrentHashMap

// Linear-inspired dark frosted pill tokens (awesome-design-md: linear.app)
private val RojPillSurface = Color(0xD90F1011)
private val RojPillHairline = Color(0x5534343A)
private val RojPillInk = Color(0xFFF7F8F8)
private val RojLikesAccent = Color(0xFFFB7185)
private val RojPagesAccent = Color(0xFF93C5FD)

object RojMangaMetadataPrefetcher {
    private class Queue {
        val serial = Semaphore(1)
        var next = 0L
        var failures = 0
        var misses = 0
        var skipUntil = 0L
    }
    private val queues = ConcurrentHashMap<Long, Queue>()
    private val global = Semaphore(2)
    private val missing = object : android.util.LruCache<Long,Long>(1500) {}
    private val inFlight = ConcurrentHashMap.newKeySet<Long>()

    suspend fun fetchLiveMetadataIfNeeded(context: Context, manga: Manga, isBrowse: Boolean) {
        val id = manga.id
        if (id<=0 || manga.source<=0 || RojProgressBadgeStore.isMetadataFresh(id)) return
        val quick = RojMangaMetadataParser.parse(manga.description)
        if (quick.likesCount!=null && quick.viewsCount!=null && quick.pagesCount!=null) {
            RojProgressBadgeStore.recordMetadata(id,quick)
            return
        }
        if ((missing.get(id) ?: 0L)>System.currentTimeMillis()) return
        delay(if(isBrowse) 850L else 1250L)
        if (!inFlight.add(id)) return
        try {
            val graph=context.applicationContext.appGraph
            val stored=withContext(Dispatchers.IO) { graph.getManga.await(id) }
            val local=RojMangaMetadataParser.parse(stored?.description)
            if (local.likesCount!=null && local.viewsCount!=null && local.pagesCount!=null) {
                RojProgressBadgeStore.recordMetadata(id,local)
                return
            }
            val source=graph.sourceManager.getOrStub(manga.source)
            val q=queues.computeIfAbsent(manga.source) { Queue() }
            q.serial.withPermit {
                if (q.skipUntil>System.currentTimeMillis() || RojUpdateGate.paused(source)) return@withPermit
                delay((q.next-System.currentTimeMillis()).coerceAtLeast(0))
                if (RojProgressBadgeStore.isMetadataFresh(id) || RojUpdateGate.paused(source)) return@withPermit
                val result=global.withPermit {
                    withContext(Dispatchers.IO) {
                        RojUpdateGate.run(source,manga.url,true) {
                            q.next=System.currentTimeMillis()+1400L
                            source.getMangaUpdate(manga.toSManga(),emptyList(),fetchDetails=true,fetchChapters=false)
                        }
                    }
                }
                if (result.isFailure) {
                    q.failures=(q.failures+1).coerceAtMost(5)
                    if(q.failures>=2 || result.exceptionOrNull()?.message?.contains("429")==true) q.skipUntil=System.currentTimeMillis()+300000L
                    q.next=System.currentTimeMillis()+(2000L shl q.failures)
                } else {
                    q.failures=0
                    val data=RojMangaMetadataParser.parse(result.getOrThrow().manga.description)
                    if (data.hasAny) {
                        q.misses=0
                        RojProgressBadgeStore.recordMetadata(id,data)
                    } else {
                        missing.put(id,System.currentTimeMillis()+1800000L)
                        if (++q.misses>=4) {
                            q.misses=0
                            q.skipUntil=System.currentTimeMillis()+600000L
                        }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { missing.put(id,System.currentTimeMillis()+60000L) }
        finally { inFlight.remove(id) }
    }
}

/**
 * ROJ v12.0.2 — Precision decimal external reading progress badge (e.g. `0.57%`, `10.7%`, `50%`, `100%`).
 */
@Composable
fun RojMangaProgressBadge(
    mangaId: Long,
    isBrowse: Boolean,
    description: String? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(context) { RojProgressBadgeStore.init(context) }

    val cfg by RojProgressBadgeStore.config.collectAsState()
    val pageCounts by RojProgressBadgeStore.chapterPageCounts.collectAsState()
    val cachedMetaMap by RojProgressBadgeStore.cachedMetadata.collectAsState()

    if (!cfg.enabled) return
    if (isBrowse && !cfg.showOnBrowse) return
    if (!isBrowse && !cfg.showOnLibrary) return
    if (mangaId <= 0L) return

    val cachedPages = cachedMetaMap[mangaId]?.pagesCount

    val percent by produceState<Double?>(initialValue = null, mangaId, description, pageCounts, cachedPages, cfg.enabled) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val chapters = context.appGraph.getChaptersByMangaId.await(mangaId)
                if (chapters.isEmpty()) return@runCatching null
                val inputs = chapters.map {
                    RojChapterProgressInput(
                        chapterId = it.id,
                        read = it.read,
                        lastPageRead = it.lastPageRead.toLong(),
                    )
                }
                val parsedPages = cachedPages
                    ?: RojMangaMetadataParser.parse(
                        description?.takeIf { it.isNotBlank() }
                            ?: context.appGraph.getManga.await(mangaId)?.description,
                    ).pagesCount
                RojProgressBadgeStore.computeProgressPercentDouble(
                    chapters = inputs,
                    pageCounts = pageCounts,
                    fallbackSingleChapterPages = parsedPages,
                )
            }.getOrNull()
        }
    }

    val label = RojProgressBadgeStore.formatPercentLabel(percent) ?: return
    val accentColor = if ((percent ?: 0.0) >= 99.95) Color(0xFF4ADE80) else Color(0xFF38BDF8)

    Text(
        text = label,
        color = accentColor,
        fontSize = cfg.fontSizeSp().sp,
        fontWeight = FontWeight.Bold,
        lineHeight = (cfg.fontSizeSp() + 2f).sp,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(RojPillSurface)
            .border(0.5.dp, RojPillHairline, RoundedCornerShape(9.dp))
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

/**
 * ROJ v12.0.2 — Stacked Native-Icon Cover Metadata Badges directly underneath the top-start (InLibrary) icon:
 * 1. Favorites / Likes count with native Material Symbols Favorite vector icon (no emoji!)
 * 2. Page count with native Material Symbols ChromeReaderMode vector icon (no emoji!)
 * Automatically fetches live fresh details for visible cards with scroll-cancellation & 429 backoff.
 */
@Composable
fun RojMangaMetadataBadgesColumn(
    mangaId: Long,
    isBrowse: Boolean,
    description: String? = null,
    manga: Manga? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(context) { RojProgressBadgeStore.init(context) }

    val cfg by RojProgressBadgeStore.config.collectAsState()
    val pageCounts by RojProgressBadgeStore.chapterPageCounts.collectAsState()
    val cachedMetaMap by RojProgressBadgeStore.cachedMetadata.collectAsState()
    val sessionVersion by RojProgressBadgeStore.liveSessionVersion.collectAsState()

    if (!cfg.showLikesBadge && !cfg.showPagesBadge) return
    if (isBrowse && !cfg.showOnBrowse) return
    if (!isBrowse && !cfg.showOnLibrary) return
    if (mangaId <= 0L && description.isNullOrBlank()) return

    val cachedMeta = cachedMetaMap[mangaId]

    // Viewport-bound structured coroutine: automatically cancels if scrolled off-screen!
    LaunchedEffect(mangaId, manga?.source, isBrowse, cfg.autoPrefetchBrowseMetadata, sessionVersion) {
        if (manga != null && cfg.autoPrefetchBrowseMetadata) {
            RojMangaMetadataPrefetcher.fetchLiveMetadataIfNeeded(
                context = context,
                manga = manga,
                isBrowse = isBrowse,
            )
        }
    }

    val metadata by produceState(
        initialValue = cachedMeta ?: RojMangaMetadataParser.parse(description),
        mangaId,
        isBrowse,
        description,
        cachedMeta,
        pageCounts,
        cfg.showLikesBadge,
        cfg.showPagesBadge,
    ) {
        val quick = RojMangaMetadataParser.parse(description)
        val mergedQuick = RojMangaMetadata(
            likesCount = cachedMeta?.likesCount ?: quick.likesCount,
            pagesCount = cachedMeta?.pagesCount ?: quick.pagesCount,
            viewsCount=cachedMeta?.viewsCount ?: quick.viewsCount,
        )
        if (isBrowse || (mergedQuick.likesCount != null && mergedQuick.pagesCount != null)) {
            value = mergedQuick
            return@produceState
        }
        // Library fallback: read DB description & single-chapter page count
        value = withContext(Dispatchers.IO) {
            runCatching {
                val fullDesc = description?.takeIf { it.isNotBlank() }
                    ?: if (mangaId > 0L) context.appGraph.getManga.await(mangaId)?.description else null
                var fallbackPages: Int? = null
                if (mangaId > 0L && cfg.showPagesBadge) {
                    val chapters = context.appGraph.getChaptersByMangaId.await(mangaId)
                    if (chapters.size == 1) {
                        fallbackPages = pageCounts[chapters[0].id]?.takeIf { it > 0 }
                    }
                }
                val parsed = RojMangaMetadataParser.parse(fullDesc, fallbackSingleChapterPages = fallbackPages)
                RojMangaMetadata(
                    likesCount = cachedMeta?.likesCount ?: parsed.likesCount,
                    pagesCount = cachedMeta?.pagesCount ?: parsed.pagesCount,
                    viewsCount=cachedMeta?.viewsCount ?: parsed.viewsCount,
                )
            }.getOrDefault(mergedQuick)
        }
    }

    val likes = metadata.likesCount?.takeIf { cfg.showLikesBadge && it > 0L }
    val pages = metadata.pagesCount?.takeIf { cfg.showPagesBadge && it > 0 }
    val views=metadata.viewsCount?.takeIf{cfg.showLikesBadge}
    if (likes == null && pages == null && views==null) return

    val fontSp = (cfg.fontSizeSp() - 0.5f).coerceAtLeast(8.0f)
    val iconSizeDp = (fontSp + 2f).dp

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.5.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        if (views!=null) Text(RojProgressBadgeStore.formatMetadataNumber(views,cfg.compactNumbers)+(" " + rojLabel("مشاهدة")),
            modifier=Modifier.clip(RoundedCornerShape(9.dp)).background(RojPillSurface).padding(horizontal=5.dp,vertical=2.dp),
            color=RojPillInk,fontSize=fontSp.sp,lineHeight=(fontSp+1.5f).sp,maxLines=1)
        if (likes != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(RojPillSurface)
                    .border(0.5.dp, RojPillHairline, RoundedCornerShape(9.dp))
                    .padding(horizontal = 4.5.dp, vertical = 1.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.RoundedFilled.Favorite,
                    contentDescription = null,
                    tint = RojLikesAccent,
                    modifier = Modifier.size(iconSizeDp),
                )
                Text(
                    text = RojProgressBadgeStore.formatMetadataNumber(likes, cfg.compactNumbers),
                    color = RojPillInk,
                    fontSize = fontSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = (fontSp + 1.5f).sp,
                )
            }
        }
        if (pages != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(RojPillSurface)
                    .border(0.5.dp, RojPillHairline, RoundedCornerShape(9.dp))
                    .padding(horizontal = 4.5.dp, vertical = 1.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.AutoMirroredRounded.ChromeReaderMode,
                    contentDescription = null,
                    tint = RojPagesAccent,
                    modifier = Modifier.size(iconSizeDp),
                )
                Text(
                    text = pages.toString(),
                    color = RojPillInk,
                    fontSize = fontSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = (fontSp + 1.5f).sp,
                )
            }
        }
    }
}
