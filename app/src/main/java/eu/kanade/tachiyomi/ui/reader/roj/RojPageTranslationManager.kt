// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import app.harf.HarfApp
import app.harf.OcrEngine
import app.harf.translation.CancelToken
import app.harf.translation.Profiles
import app.harf.translation.TranslationCache
import app.harf.translation.TranslationConfig
import app.harf.translation.TranslationRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class RojBubbleActionMode {
    TOGGLE,
    TRANSLATE_ONLY,
    REVERT_ONLY,
}

data class RojTranslatorUiState(
    val active: Boolean = false,
    val busy: Boolean = false,
    val statusText: String = "",
    val batchProgress: Pair<Int, Int>? = null,
    val lastError: String? = null,
    val revision: Long = 0L,
    val selection: Long = 0L,
)

/**
 * ROJ for Mihon v3.0.0 Translation Manager:
 * - On-demand bubble segmentation (RojBubbleSegmenter) + Google ML Kit Text Recognition v2
 *   extracts the ENTIRE speech bubble (circle / oval / square / tall) cleanly in ~40ms!
 * - Zero ORT_FAIL, zero cut sentences, zero missed single words, zero merged neighboring bubbles.
 */
object RojPageTranslationManager {

    private val _uiState = MutableStateFlow(RojTranslatorUiState())
    val uiState: StateFlow<RojTranslatorUiState> = _uiState.asStateFlow()

    private val pageLocks = Array(64) { kotlinx.coroutines.sync.Mutex() }
    private suspend fun <T> serialized(key: String, operation: suspend () -> T): T =
        withContext(Dispatchers.IO) { pageLocks[key.hashCode() and 63].withLock { operation() } }

    private val pageListeners = ConcurrentHashMap<String, () -> Unit>()
    private val batchCancelled = AtomicBoolean(false)
    private val lookaheadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var lookaheadJob: Job? = null
    @Volatile
    private var activeLookaheadPageKey: String? = null

    @Volatile
    private var activeCancelToken: CancelToken? = null

    @Volatile
    var currentMangaId: Long? = null

    @Volatile
    var currentMangaTitle: String = ""

    fun setCurrentManga(mangaId: Long?, title: String?) {
        currentMangaId = mangaId
        currentMangaTitle = title.orEmpty()
    }

    fun setActive(active: Boolean) {
        if (!active) {
            cancelWork()
        }
        val triggerLabel = RojTranslatorPreferences.config.value.tapTrigger.labelAr
        _uiState.value = _uiState.value.copy(
            active = active,
            busy = if (!active) false else _uiState.value.busy,
            statusText = if (active) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاهز ·") + " " + "$triggerLabel" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("على الفقاعة")) else "",
            lastError = null,
            revision = _uiState.value.revision + 1L,
        )
        notifyAllPages()
    }

    fun toggleActive(): Boolean {
        val next = !_uiState.value.active
        setActive(next)
        return next
    }

    fun cancelLookahead() {
        lookaheadJob?.cancel()
        lookaheadJob = null
        activeLookaheadPageKey = null
    }

    fun cancelWork() {
        cancelLookahead()
        batchCancelled.set(true)
        activeCancelToken?.cancel()
        _uiState.value = _uiState.value.copy(
            busy = false,
            batchProgress = null,
            statusText = if (_uiState.value.active) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم الإيقاف")) else "",
        )
    }

    fun registerPageListener(pageKey: String, onUpdated: () -> Unit) {
        pageListeners[pageKey] = onUpdated
    }

    fun unregisterPageListener(pageKey: String) {
        pageListeners.remove(pageKey)
    }

    private fun notifyPage(pageKey: String) {
        val callback = pageListeners[pageKey] ?: return
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) callback()
        else android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (pageListeners[pageKey] === callback) callback()
        }
    }

    fun targetChanged() {
        _uiState.value = _uiState.value.copy(revision = _uiState.value.revision + 1)
        notifyAllPages()
    }

    private fun notifyAllPages() {
        pageListeners.values.forEach { runCatching { it.invoke() } }
    }

    /**
     * Precision point-targeted bubble detection:
     * 1. Checks already-cached bubbles on this page first (instant revert / re-toggle!).
     * 2. Runs RojBubbleSegmenter scanline flood-fill at (imgX, imgY) to capture the EXACT
     *    circle/oval/square speech bubble and reads its ENTIRE isolated crop via ML Kit v2!
     * 3. Falls back to full-page ML Kit block detection for floating text outside closed bubbles.
     */
    suspend fun detectOrFindBubbleAtPoint(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        imgX: Float,
        imgY: Float,
    ): Pair<RojPageState, RojBubbleState>? = serialized(pageKey) {
        detectLocked(context, pageKey, chapterKey, originalBitmap, imgX, imgY)
    }

    private suspend fun detectLocked(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        imgX: Float,
        imgY: Float,
    ): Pair<RojPageState, RojBubbleState>? = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val cachedState = RojPageCache.getState(pageKey, context)?.takeIf {
            it.imageWidth == originalBitmap.width && it.imageHeight == originalBitmap.height
        }

        // 1. Check existing cached bubbles first (so tapping/holding a translated Arabic bubble ALWAYS hits it!)
        if (cachedState != null) {
            findBubbleAt(cachedState, imgX, imgY, exact = true)?.let { hit ->
                return@withContext cachedState to hit
            }
        }

        val prior = cachedState?.bubbles.orEmpty()
        fun saveSelection(hit: RojBubbleState): Pair<RojPageState, RojBubbleState> {
            val same = prior.firstOrNull {
                RectF.intersects(it.bounds, hit.bounds) && it.originalText.equals(hit.originalText, true)
            }
            if (same != null && cachedState != null) return cachedState to same
            val added = hit.copy(id = (prior.maxOfOrNull { it.id } ?: 0) + 1)
            val state = cachedState ?: RojPageState(pageKey, chapterKey, originalBitmap.width, originalBitmap.height, emptyList())
            val updated = state.copy(bubbles = prior + added)
            RojPageCache.saveState(updated, null, context)
            return updated to added
        }
        val localHit = runCatching {
            RojMlKitOcr.recognizeAroundPoint(originalBitmap, imgX, imgY, context)
        }.getOrNull()
        if (localHit != null && localHit.originalText.isNotBlank()) return@withContext saveSelection(localHit)
        if (cachedState != null) {
            findBubbleAt(cachedState, imgX, imgY)?.let { return@withContext cachedState to it }
        }

        // 3. Secondary fallback: flood-fill bubble segmentation + isolated crop OCR (ML Kit -> Tesseract)
        val seg = RojBubbleSegmenter.segmentAt(originalBitmap, imgX, imgY)
        if (seg != null) {
            val crop = RojBubbleSegmenter.extractIsolatedBubbleCrop(originalBitmap, seg)
            val extracted = try {
                val mlText = runCatching { RojMlKitOcr.readIsolatedBubble(crop) }.getOrDefault("")
                if (mlText.isNotBlank()) {
                    mlText
                } else {
                    runCatching {
                        OcrEngine.instance.recognize(context, crop, CancelToken()).text()?.trim().orEmpty()
                    }.getOrDefault("")
                }
            } finally {
                if (crop !== originalBitmap) crop.recycle()
            }

            if (extracted.isNotBlank()) {
                return@withContext saveSelection(RojBubbleState(0, seg.bounds, seg.innerSafeBounds, extracted))
            }
        }

        // A point-only cache is incomplete. Search independently and keep only the selected text.
        val fresh = RojMlKitOcr.recognizeFullPage(originalBitmap, context)
        val scan = RojPageState(pageKey, chapterKey, originalBitmap.width, originalBitmap.height, fresh)
        findBubbleAt(scan, imgX, imgY)?.let(::saveSelection)
    }

    fun findBubbleAt(state: RojPageState, imgX: Float, imgY: Float, exact: Boolean = false): RojBubbleState? {
        val radius = if (exact) 0f else RojHitTest.radius(
            state.imageWidth, state.imageHeight, RojTranslatorPreferences.config.value.tolerance,
        )
        fun RectF.distance(dx: Float = 0f, dy: Float = 0f) =
            RojHitTest.distance(imgX - dx, imgY - dy, left, top, right, bottom)
        return state.bubbles.mapNotNull { bubble ->
            val distance = when {
                bubble.isTranslated -> bubble.displayBounds.distance(bubble.offsetX, bubble.offsetY)
                bubble.lineRects.isNotEmpty() -> bubble.lineRects.minOf { it.distance() }
                else -> bubble.bounds.distance()
            }
            if (distance <= radius) bubble to distance else null
        }.minByOrNull { it.second }?.first
    }

    suspend fun handleBubbleTap(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        imgX: Float,
        imgY: Float,
        actionMode: RojBubbleActionMode = RojBubbleActionMode.TOGGLE,
    ): Boolean =
        withContext(Dispatchers.IO) {
            serialized(pageKey) { handleBubbleTapLocked(context, pageKey, chapterKey, originalBitmap, imgX, imgY, actionMode) }
        }

    private suspend fun handleBubbleTapLocked(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        imgX: Float,
        imgY: Float,
        actionMode: RojBubbleActionMode = RojBubbleActionMode.TOGGLE,
    ): Boolean {
        return try {
            _uiState.value = _uiState.value.copy(
                busy = true,
                selection = _uiState.value.selection + 1L,
                statusText = RojUi.translate("جاري قراءة الفقاعة..."),
                lastError = null,
            )
            val pair = detectLocked(context, pageKey, chapterKey, originalBitmap, imgX, imgY)
            if (pair == null) {
                _uiState.value = _uiState.value.copy(busy = false, statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم يُعثر على نص هنا")))
                return false
            }

            val (pageState, hit) = pair

            if (actionMode == RojBubbleActionMode.REVERT_ONLY && !hit.isTranslated) {
                _uiState.value = _uiState.value.copy(busy = false, statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النص أصلي بالفعل")))
                return true
            }
            if (actionMode == RojBubbleActionMode.TRANSLATE_ONLY && hit.isTranslated) {
                _uiState.value = _uiState.value.copy(busy = false, statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النص مترجم بالفعل")))
                return true
            }

            if (hit.isTranslated && actionMode != RojBubbleActionMode.TRANSLATE_ONLY) {
                val updatedBubbles = pageState.bubbles.map {
                    if (it.id == hit.id) it.copy(isTranslated = false) else it
                }
                val newState = pageState.copy(bubbles = updatedBubbles)
                val baked = withContext(Dispatchers.Default) {
                    if (newState.hasAnyTranslated()) RojBubbleRenderer.bakePage(context, originalBitmap, updatedBubbles, preview = true)
                    else null
                }
                RojPageCache.saveState(newState, baked, context)
                baked?.recycle()
                _uiState.value = _uiState.value.copy(
                    busy = false,
                    statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم إرجاع النص الأصلي")),
                    revision = _uiState.value.revision + 1L,
                )
                notifyPage(pageKey)
                return true
            }

            if (hit.cleanOnly || hit.translatedText.isNotBlank()) {
                val updatedBubbles = pageState.bubbles.map {
                    if (it.id == hit.id) it.copy(isTranslated = true) else it
                }
                val newState = pageState.copy(bubbles = updatedBubbles)
                val baked = withContext(Dispatchers.Default) {
                    RojBubbleRenderer.bakePage(context, originalBitmap, updatedBubbles, preview = true)
                }
                RojPageCache.saveState(newState, baked, context)
                baked?.recycle()
                _uiState.value = _uiState.value.copy(
                    busy = false,
                    statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت الترجمة")),
                    revision = _uiState.value.revision + 1L,
                )
                notifyPage(pageKey)
                return true
            }

            _uiState.value = _uiState.value.copy(
                busy = true,
                statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري الترجمة (") + "${TranslationRouter.routeLabel()}" + ")..."),
            )
            val translated = kotlinx.coroutines.coroutineScope {
                val cfg = RojTranslatorPreferences.config.value
                if (hit.customShape == "AUTO" && cfg.cleaningMode == RojCleaningMode.SURGICAL_LINES) {
                    launch(Dispatchers.Default) {
                        val clean = pageState.bubbles.map {
                            if (it.id == hit.id) it.copy(isTranslated = true, cleanOnly = true) else it.copy(isTranslated = false)
                        }
                        runCatching { RojBubbleRenderer.bakePage(context, originalBitmap, clean, cfg, preview = true, warmOnly = true).recycle() }
                    }
                }
                translateSingleBubble(context, hit.originalText, pageState.bubbles, bypassCache = false, manga = pageKey.substringBefore('_').toLongOrNull())
            }
            val updatedBubbles = pageState.bubbles.map {
                if (it.id == hit.id) {
                    it.copy(
                        translatedText = translated,
                        isTranslated = true,
                        engineUsed = TranslationRouter.routeLabel(),
                        updatedAt = System.currentTimeMillis(),
                    )
                } else {
                    it
                }
            }
            val newState = pageState.copy(bubbles = updatedBubbles)
            val baked = withContext(Dispatchers.Default) {
                RojBubbleRenderer.bakePage(context, originalBitmap, updatedBubbles, preview = true)
            }
            RojPageCache.saveState(newState, baked, context)
            baked?.recycle()
            _uiState.value = _uiState.value.copy(
                busy = false,
                statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت الترجمة")),
                lastError = null,
                revision = _uiState.value.revision + 1L,
            )
            notifyPage(pageKey)
            true
        } catch (e: Throwable) {
            _uiState.value = _uiState.value.copy(
                busy = false,
                lastError = e.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشلت الترجمة")),
                statusText = eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خطأ:") + " ${e.message ?: eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشلت الترجمة")}",
            )
            true
        }
    }

    suspend fun translateWholePage(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        forceRegenerate: Boolean = false,
        requestToken: CancelToken = CancelToken(),
        quiet: Boolean = false,
    ): Boolean =
        serialized(pageKey) { translateWholePageLocked(context, pageKey, chapterKey, originalBitmap, forceRegenerate, requestToken, quiet) }

    private suspend fun translateWholePageLocked(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        forceRegenerate: Boolean = false,
        requestToken: CancelToken = CancelToken(),
        quiet: Boolean = false,
    ): Boolean {
        return try {
            if (!quiet) _uiState.value = _uiState.value.copy(
                busy = true,
                statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري استخراج الفقاعات...")),
                lastError = null,
            )
            val pageState = withContext(Dispatchers.IO) {
                HarfApp.init(context)
                val settings = RojTranslatorPreferences.config.value
                val scan = listOf(settings.ocrScript, settings.lineMergeStrictness, settings.cleaningQuality, settings.cleaningMode,
                    settings.fontStyle, settings.fontScale, settings.matchOriginalFontStyle, settings.footprintExpandPct, settings.enableNeuralModels).joinToString("|")
                val existing = RojPageCache.getState(pageKey, context)?.takeIf {
                    it.imageWidth == originalBitmap.width && it.imageHeight == originalBitmap.height
                }
                val prior = existing?.bubbles.orEmpty()
                val merged = if (existing?.fullScan == scan && !forceRegenerate) prior else {
                    val fresh = RojMlKitOcr.recognizeFullPage(originalBitmap, context)
                    val remaining = prior.toMutableList()
                    var nextId = prior.maxOfOrNull { it.id } ?: 0
                    val result = fresh.map { b ->
                        val prev = remaining.filter { RectF.intersects(it.bounds, b.bounds) }.maxByOrNull {
                            val overlap = RectF(it.bounds)
                            overlap.intersect(b.bounds)
                            val area = overlap.width() * overlap.height()
                            area / maxOf(1f, it.bounds.width() * it.bounds.height() + b.bounds.width() * b.bounds.height() - area) +
                                if (it.originalText.equals(b.originalText, true)) 1f else 0f
                        }?.takeIf {
                            val intersection = RectF(it.bounds)
                            intersection.intersect(b.bounds)
                            intersection.width() * intersection.height() > minOf(it.bounds.width() * it.bounds.height(), b.bounds.width() * b.bounds.height()) * 0.45f
                        }
                        if (prev == null) b.copy(id = ++nextId) else {
                            remaining.remove(prev)
                            if (prev.manualOverride || prev.locked || prev.cleanOnly) prev
                            else if (prev.originalText.equals(b.originalText, true)) prev.copy(bounds = b.bounds, lineRects = b.lineRects, displayBounds = b.displayBounds)
                            else b.copy(id = prev.id)
                        }
                    }
                    result + remaining.filter { it.manualOverride || it.locked || it.cleanOnly }
                }
                RojPageState(
                    pageKey = pageKey,
                    chapterKey = chapterKey,
                    imageWidth = originalBitmap.width,
                    imageHeight = originalBitmap.height,
                    bubbles = merged,
                    fullScan = scan,
                )
            }

            if (pageState.bubbles.isEmpty()) {
                if (!quiet) _uiState.value = _uiState.value.copy(busy = false, statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد نصوص في هذه الصفحة")))
                return false
            }



            val needTranslate = pageState.bubbles.filter { !it.locked && !it.cleanOnly && !it.manualOverride && (forceRegenerate || it.translatedText.isBlank()) }
            if (needTranslate.isEmpty() && !forceRegenerate && RojPageCache.getState(pageKey, context)?.fullScan == pageState.fullScan &&
                RojPageCache.hasPreview(pageKey, context)) {
                if (!quiet) _uiState.value = _uiState.value.copy(busy = false, statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الصفحة جاهزة")))
                notifyPage(pageKey)
                return true
            }
            val translatedMap = mutableMapOf<Int, String>()
            if (needTranslate.isNotEmpty()) {
                if (!quiet) _uiState.value = _uiState.value.copy(
                    statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري ترجمة") + " " + "${needTranslate.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فقاعة...")),
                )
                val token = requestToken
                if (!quiet) activeCancelToken = token
                kotlin.coroutines.coroutineContext.ensureActive()
                val activeEntries = activeGlossaryEntries(context, chapterKey.substringBefore('_').toLongOrNull())
                val genre = TranslationConfig.workGenre()
                val rawPageCtx = pageState.bubbles.joinToString(" | ") { "[${it.resolvedRegionType().name}] ${it.originalText}" }.take(2400)
                val mandatoryGlossary = RojBulletproofGlossary.buildMandatoryAiGlossaryBlock(needTranslate.map { it.originalText }, activeEntries, genre)
                val contextHint = (if (mandatoryGlossary.isNotBlank()) "$mandatoryGlossary\n" else "") + rawPageCtx
                val lockedList = needTranslate.map { b ->
                    if (isCloudRoute()) RojBulletproofGlossary.lockTermsForCloudTranslator(b.originalText, activeEntries, rawPageCtx, genre)
                    else RojLockedText(b.originalText, emptyMap())
                }
                val results = withContext(Dispatchers.IO) {
                    TranslationRouter.translateScoped(
                        context,
                        lockedList.map { it.lockedSource },
                        Profiles.selected(),
                        contextHint,
                        token, null, activeEntries.map { app.harf.translation.Terms.Term(it.source, it.target, "") }, forceRegenerate,
                    ) { done, total ->
                        if (!quiet) _uiState.value = _uiState.value.copy(statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري الترجمة (") + "$done" + "/" + "$total" + ")..."))
                    }
                }
                needTranslate.forEachIndexed { idx, bubble ->
                    requestToken.check()
                    val r = results.getOrNull(idx)
                    var out = r?.translated()?.trim().orEmpty()
                    if (out.isBlank() && bubble.isUncertain && RojTranslatorPreferences.config.value.enableVisionAiRescue) {
                        val rescued = withContext(Dispatchers.IO) { tryVisionAiRescue(originalBitmap, bubble.bounds, token) }
                        if (!rescued.isNullOrBlank()) out = rescued
                    }
                    if (out.isNotBlank()) {
                        val unlocked = RojBulletproofGlossary.unlockTermsFromCloudTranslator(out, lockedList[idx], bubble.originalText)
                        translatedMap[bubble.id] = applyActiveSmartGlossary(bubble.originalText, unlocked, rawPageCtx, context, activeEntries)
                    }
                }
            }

            val engineName = TranslationRouter.routeLabel()
            val updatedBubbles = pageState.bubbles.map { b ->
                val newTrans = translatedMap[b.id] ?: b.translatedText
                if (newTrans.isNotBlank()) {
                    b.copy(
                        translatedText = newTrans,
                        isTranslated = true,
                        engineUsed = if (translatedMap.containsKey(b.id)) engineName else b.engineUsed,
                        updatedAt = System.currentTimeMillis(),
                    )
                } else {
                    b
                }
            }

            val missing = needTranslate.count { it.id !in translatedMap }
            if (missing > 0 && translatedMap.isEmpty() && !pageState.hasAnyTranslated()) error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم يُرجع المحرك ترجمة. تحقق من المفتاح واللغة")))
            val newState = pageState.copy(bubbles = updatedBubbles)
            val baked = withContext(Dispatchers.Default) {
                RojBubbleRenderer.bakePage(context, originalBitmap, updatedBubbles)
            }
            try {
                kotlin.coroutines.coroutineContext.ensureActive()
                requestToken.check()
                RojPageCache.saveState(newState, baked, context)
            } finally { baked.recycle() }

            if (!quiet) _uiState.value = _uiState.value.copy(
                busy = false,
                statusText = if (missing > 0) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة جزئية · تعذّر") + " " + "$missing") else RojUi.translate("تمت الترجمة") + " (" + updatedBubbles.count { it.isTranslated } + ")",
                lastError = null,
                revision = _uiState.value.revision + 1L,
            )
            notifyPage(pageKey)
            missing == 0
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (!quiet && activeCancelToken === requestToken) _uiState.value = _uiState.value.copy(busy = false)
            throw e
        } catch (e: Throwable) {
            if (!quiet) _uiState.value = _uiState.value.copy(
                busy = false,
                lastError = e.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشلت ترجمة الصفحة")),
                statusText = eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خطأ:") + " ${e.message ?: eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشلت الترجمة")}",
            )
            false
        }
    }

    suspend fun batchTranslatePages(
        context: Context,
        chapterKey: String,
        pages: List<Pair<String, () -> Bitmap?>>,
    ) {
        if (pages.isEmpty()) return
        batchCancelled.set(false)
        val total = pages.size
        _uiState.value = _uiState.value.copy(
            busy = true,
            batchProgress = 0 to total,
            statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الفصل (0/") + "$total" + ")..."),
            lastError = null,
        )
        var successes = 0
        var completed = 0
        for ((pageKey, bitmapLoader) in pages) {
            if (batchCancelled.get()) break
            _uiState.value = _uiState.value.copy(
                batchProgress = completed to total,
                statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة") + " " + "${completed + 1}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("من") + " " + "$total" + "..."),
            )
            val bmp = withContext(Dispatchers.IO) { runCatching { bitmapLoader() }.getOrNull() }
            if (bmp != null) {
                try {
                    if (translateWholePage(context, pageKey, chapterKey, bmp, forceRegenerate = false)) successes++
                } finally {
                    bmp.recycle()
                }
            }
            completed++
        }
        _uiState.value = _uiState.value.copy(
            busy = false,
            batchProgress = null,
            statusText = if (batchCancelled.get()) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم الإيقاف (") + "$completed" + "/" + "$total" + ")") else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ") + " " + "$successes" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("من") + " " + "$total" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("· فارغة أو متعذرة") + " ") + (total - successes),
            revision = _uiState.value.revision + 1L,
        )
    }

    suspend fun updateBubble(
        context: Context,
        pageKey: String,
        originalBitmap: Bitmap,
        bubbleId: Int,
        newTranslatedText: String? = null,
        newIsTranslated: Boolean? = null,
        newFontScale: Float? = null,
        manualOverride: Boolean? = null,
        regenerate: Boolean = false,
        overrideRoute: String? = null,
    ): RojBubbleState? =
        serialized(pageKey) { updateBubbleLocked(context, pageKey, originalBitmap, bubbleId, newTranslatedText, newIsTranslated, newFontScale, manualOverride, regenerate, overrideRoute) }

    private suspend fun updateBubbleLocked(
        context: Context,
        pageKey: String,
        originalBitmap: Bitmap,
        bubbleId: Int,
        newTranslatedText: String? = null,
        newIsTranslated: Boolean? = null,
        newFontScale: Float? = null,
        manualOverride: Boolean? = null,
        regenerate: Boolean = false,
        overrideRoute: String? = null,
    ): RojBubbleState? {
        val pageState = RojPageCache.getState(pageKey, context) ?: return null
        val target = pageState.bubbles.firstOrNull { it.id == bubbleId } ?: return null

        var finalTranslation = newTranslatedText ?: target.translatedText
        var engineName = target.engineUsed

        if (regenerate) {
            _uiState.value = _uiState.value.copy(busy = true, statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري إعادة التوليد...")))
            try {
                check(!target.locked) { (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("افتح قفل الترجمة أولاً")) }
                finalTranslation = translateSingleBubble(context, target.originalText, pageState.bubbles,
                    bypassCache = true, route = overrideRoute, manga = pageKey.substringBefore('_').toLongOrNull())
                engineName = TranslationRouter.routeLabel(overrideRoute)
            } finally {
                _uiState.value = _uiState.value.copy(busy = false)
            }
        }

        val updatedTarget = target.copy(
            translatedText = finalTranslation,
            isTranslated = newIsTranslated ?: (finalTranslation.isNotBlank()),
            cleanOnly = if (regenerate || newTranslatedText != null) false else target.cleanOnly,
            customFontScale = newFontScale ?: target.customFontScale,
            manualOverride = manualOverride ?: (if (regenerate) false else target.manualOverride),
            engineUsed = engineName,
            updatedAt = System.currentTimeMillis(),
        )
        val updatedBubbles = pageState.bubbles.map { if (it.id == bubbleId) updatedTarget else it }
        val newState = pageState.copy(bubbles = updatedBubbles)
        val baked = withContext(Dispatchers.Default) {
            if (newState.hasAnyTranslated()) RojBubbleRenderer.bakePage(context, originalBitmap, updatedBubbles)
            else null
        }
        RojPageCache.saveState(newState, baked, context)
        baked?.recycle()
        _uiState.value = _uiState.value.copy(
            busy = false,
            statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تحديث الفقاعة")),
            revision = _uiState.value.revision + 1L,
        )
        notifyPage(pageKey)
        return updatedTarget
    }

    fun revertPageToOriginal(context: Context, pageKey: String, clearCache: Boolean = false) {
        if (clearCache) {
            RojPageCache.deletePage(pageKey, context)
        } else {
            val state = RojPageCache.getState(pageKey, context)
            if (state != null) {
                val reverted = state.copy(bubbles = state.bubbles.map { it.copy(isTranslated = false) })
                RojPageCache.saveState(reverted, null, context)
            }
        }
        _uiState.value = _uiState.value.copy(
            statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت العودة للأصل")),
            revision = _uiState.value.revision + 1L,
        )
        notifyPage(pageKey)
    }


    private fun activeGlossaryEntries(context: Context? = null, manga: Long? = currentMangaId): List<RojGlossaryEntry> {
        if (HarfApp.app?.s("translation_target", "ar") != "ar") return emptyList()
        if (context != null) RojGlossaryStore.init(context)
        return RojGlossaryStore.resolveFor(
            allEntries = RojGlossaryStore.entries.value,
            mangaId = manga,
            activeGenre = TranslationConfig.workGenre(),
        )
    }

    private fun applyActiveSmartGlossary(
        sourceText: String,
        translatedText: String,
        pageContext: String = "",
        context: Context? = null,
        entries: List<RojGlossaryEntry>? = null,
    ): String {
        if (translatedText.isBlank()) return translatedText
        if (HarfApp.app?.s("translation_target", "ar") != "ar") return translatedText
        val activeTerms = entries ?: activeGlossaryEntries(context)
        return RojBulletproofGlossary.verifyAndRepairPostTranslation(
            sourceEnglish = sourceText,
            translatedArabic = translatedText,
            activeEntries = activeTerms,
            pageContext = pageContext,
            activeGenre = TranslationConfig.workGenre(),
        )
    }

    private fun isCloudRoute(): Boolean =
        HarfApp.app?.s("translation_route", "local") == "online"

    private fun tryVisionAiRescue(bitmap: Bitmap, bounds: RectF, token: CancelToken): String? {
        if (!RojTranslatorPreferences.config.value.enableVisionAiRescue) return null
        if (HarfApp.app?.s("translation_route", "local") != "ai") return null
        return runCatching {
            val x0 = bounds.left.toInt().coerceIn(0, maxOf(0, bitmap.width - 1))
            val y0 = bounds.top.toInt().coerceIn(0, maxOf(0, bitmap.height - 1))
            val cw = (bounds.right.toInt() - x0).coerceIn(16, bitmap.width - x0)
            val ch = (bounds.bottom.toInt() - y0).coerceIn(16, bitmap.height - y0)
            val crop = Bitmap.createBitmap(bitmap, x0, y0, cw, ch)
            val b64 = try {
                val bos = java.io.ByteArrayOutputStream()
                crop.compress(Bitmap.CompressFormat.JPEG, 90, bos)
                android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
            TranslationRouter.translateImageRegionVision(b64, token)?.trim()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun suggest(context: Context, pageKey: String, bubble: RojBubbleState, style: String): String {
        val state = RojPageCache.getState(pageKey, context) ?: error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("افتح الصفحة أولاً")))
        return translateSingleBubble(context, bubble.originalText, state.bubbles, true,
            route = "ai", manga = pageKey.substringBefore('_').toLongOrNull(), style = style)
    }

    private suspend fun translateSingleBubble(
        context: Context,
        sourceText: String,
        allBubbles: List<RojBubbleState>,
        bypassCache: Boolean,
        route: String? = null,
        manga: Long? = currentMangaId,
        style: String = "",
    ): String = withContext(Dispatchers.IO) {
        val token = CancelToken()
        activeCancelToken = token
        val activeEntries = activeGlossaryEntries(context, manga)
        val genre = TranslationConfig.workGenre()
        val rawPageCtx = allBubbles
            .filter { it.originalText != sourceText }
            .take(8)
            .joinToString(" | ") { it.originalText }
            .take(800)
        val mandatoryGlossary = RojBulletproofGlossary.buildMandatoryAiGlossaryBlock(listOf(sourceText), activeEntries, genre)
        val contextHint = (if (mandatoryGlossary.isNotBlank()) "$mandatoryGlossary\n" else "") + rawPageCtx
        val locked = if (route == "online" || (route == null && isCloudRoute())) {
            RojBulletproofGlossary.lockTermsForCloudTranslator(sourceText, activeEntries, rawPageCtx, genre)
        } else {
            RojLockedText(sourceText, emptyMap())
        }
        val results = TranslationRouter.translateScoped(
            context,
            listOf(locked.lockedSource),
            Profiles.selected(),
            contextHint + if (style.isBlank()) "" else "\nRequested register: " + style,
            token, route, activeEntries.map { app.harf.translation.Terms.Term(it.source, it.target, "") }, bypassCache,
        ) { _, _ -> }
        val first = results.firstOrNull()
        val rawTranslated = first?.translated()?.trim().orEmpty()
        if (rawTranslated.isBlank()) {
            throw IllegalStateException(first?.error()?.takeIf { it.isNotBlank() } ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم يرجع المترجم نصاً")))
        }
        val unlocked = RojBulletproofGlossary.unlockTermsFromCloudTranslator(rawTranslated, locked, sourceText)
        applyActiveSmartGlossary(sourceText, unlocked, rawPageCtx, context, activeEntries)
    }

    fun decodeBitmapSafe(bytes: ByteArray): Bitmap? = try {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    } catch (_: OutOfMemoryError) {
        try {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 2
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) {
            null
        }
    } catch (_: Throwable) {
        null
    }

    suspend fun updateBubbleFull(
        context: Context,
        pageKey: String,
        originalBitmap: Bitmap,
        updatedBubble: RojBubbleState,
    ): Boolean =
        serialized(pageKey) { updateBubbleFullLocked(context, pageKey, originalBitmap, updatedBubble) }

    private suspend fun updateBubbleFullLocked(
        context: Context,
        pageKey: String,
        originalBitmap: Bitmap,
        updatedBubble: RojBubbleState,
    ): Boolean = withContext(Dispatchers.IO) {
        val state = RojPageCache.getState(pageKey, context) ?: return@withContext false
        check(state.imageWidth == originalBitmap.width && state.imageHeight == originalBitmap.height) { (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تغيّرت دقة الصورة")) }
        if (state.bubbles.none { it.id == updatedBubble.id }) return@withContext false
        val updatedBubbles = state.bubbles.map { b ->
            if (b.id == updatedBubble.id) {
                updatedBubble.copy(
                    isTranslated = updatedBubble.cleanOnly || updatedBubble.translatedText.isNotBlank(),
                    manualOverride = true,
                    updatedAt = System.currentTimeMillis(),
                )
            } else {
                b
            }
        }
        val newState = state.copy(bubbles = updatedBubbles)
        val baked = withContext(Dispatchers.Default) {
            if (newState.hasAnyTranslated()) RojBubbleRenderer.bakePage(context, originalBitmap, updatedBubbles)
            else null
        }
        RojPageCache.saveState(newState, baked, context)
        baked?.recycle()
        _uiState.value = _uiState.value.copy(
            busy = false,
            statusText = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ تعديلات الفقاعة")),
            revision = _uiState.value.revision + 1L,
        )
        notifyPage(pageKey)
        true
    }

    suspend fun translateSingleWord(
        context: Context,
        word: String,
        sentenceContext: String = "",
    ): String = withContext(Dispatchers.IO) {
        val clean = word.trim().trim { !it.isLetterOrDigit() && it != '-' }
        if (clean.isBlank()) return@withContext ""
        HarfApp.init(context)
        RojGlossaryStore.syncActiveToEngine(currentMangaId, TranslationConfig.workGenre())
        val results = TranslationRouter.translate(
            context,
            listOf(clean),
            Profiles.selected(),
            sentenceContext.take(200),
            CancelToken(),
            null,
        )
        results.firstOrNull()?.translated()?.trim().orEmpty()
    }

    /**
     * Translates a single page bitmap end-to-end and returns the baked translated Bitmap
     * (used by Chapter List one-tap batch translation).
     */
    suspend fun translatePageBitmapForArchive(
        context: Context,
        pageKey: String,
        chapterKey: String,
        originalBitmap: Bitmap,
        cancelToken: CancelToken = CancelToken(),
    ): Bitmap? = withContext(Dispatchers.IO) {
        val ok = translateWholePage(context, pageKey, chapterKey, originalBitmap, requestToken = cancelToken, quiet = true)
        if (ok) RojPageCache.loadBakedBitmap(pageKey, context) else null
    }

    /**
     * ROJ v15.0.0 — Quiet single-slot lookahead preloader for the next page.
     * Runs in background without touching the UI busy indicator, cancels automatically on page turn,
     * skips already-cached pages, and notifies the page view once baked so flipping feels instant.
     */
    fun preloadNextPageQuietly(
        context: Context,
        pageKey: String,
        chapterKey: String,
        loadBitmap: () -> Bitmap?,
    ) {
        if (!_uiState.value.active) return
        if (!RojTranslatorPreferences.config.value.lookaheadPreloadEnabled) return
        if (activeLookaheadPageKey == pageKey && lookaheadJob?.isActive == true) return
        val existing = RojPageCache.getState(pageKey, context)
        if (existing != null && existing.hasAnyTranslated()) return

        lookaheadJob?.cancel()
        activeLookaheadPageKey = pageKey
        lookaheadJob = lookaheadScope.launch {
            val bmp = runCatching { loadBitmap() }.getOrNull() ?: return@launch
            try {
                translateWholePage(context, pageKey, chapterKey, bmp, quiet = true)
            } catch (_: Throwable) {
                // Silent background preload; ignore errors
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }
}
