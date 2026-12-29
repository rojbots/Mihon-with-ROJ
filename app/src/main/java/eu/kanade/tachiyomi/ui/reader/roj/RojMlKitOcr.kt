// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import app.harf.OcrEngine
import app.harf.translation.CancelToken
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ROJ Vision v7.0.0 — Multi-Stage Line-Clustered OCR with Smart Escalation & Zero-Hallucination Verification.
 *
 * Fast path first (~30ms):
 * - Extracts individual OCR lines via Google ML Kit v2 and clusters them with [RojSurgicalCleaner.clusterLines]
 *   (vertical continuity + column overlap + pixel ink-wall barriers).
 *
 * Smart escalation (only when needed for mobile speed):
 * - Detects missed visual text regions (solid black boxes with white text, low-contrast/SFX regions)
 *   via [RojVisualRegionDetector.findMissedVisualRegions].
 * - Re-reads dark-background, low-confidence, or visually missed regions using contrast-stretched /
 *   polarity-inverted crops (ML Kit Enhanced + optional Tesseract [OcrEngine] fallback).
 * - Reconciles all candidates through [RojOcrVerifier.verifyCandidates] (zero hallucination, strict
 *   preservation of punctuation/names/slang/SFX) and classifies via [RojTextClassifier].
 * - Sorts full-page results in authentic Manga RTL or Webtoon reading order.
 */
object RojMlKitOcr {

    @Volatile
    private var latinRecognizer: TextRecognizer? = null

    private val jaReader by lazy { TextRecognition.getClient(com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions.Builder().build()) }
    private val koReader by lazy { TextRecognition.getClient(com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions.Builder().build()) }
    private val zhReader by lazy { TextRecognition.getClient(com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions.Builder().build()) }
    private fun recognizer(): TextRecognizer {
        when (RojTranslatorPreferences.config.value.ocrScript) {
            "ja" -> return jaReader
            "ko" -> return koReader
            "zh" -> return zhReader
        }
        return latinRecognizer ?: synchronized(this) {
            latinRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .also { latinRecognizer = it }
        }
    }

    /**
     * Reads the COMPLETE text inside a single isolated speech bubble crop in clean reading order.
     */
    fun readIsolatedBubble(crop: Bitmap): String {
        val image = InputImage.fromBitmap(crop, 0)
        val result: Text = Tasks.await(recognizer().process(image), 12, TimeUnit.SECONDS)
        if (result.textBlocks.isEmpty()) return ""

        val lineBoxes = result.textBlocks
            .flatMap { it.lines }
            .mapNotNull { line ->
                val txt = line.text.trim()
                val bb = line.boundingBox
                if (txt.isEmpty() || bb == null) null
                else RojLineBox(bb.left.toFloat(), bb.top.toFloat(), bb.right.toFloat(), bb.bottom.toFloat(), txt)
            }
        val ordered = RojSurgicalCleaner.sortLinesInReadingOrder(lineBoxes)
        return joinMangaLines(ordered.map { it.text })
    }

    /**
     * Cleanly joins wrapped manga dialogue lines into a single natural sentence
     * (handles hyphenated line breaks like "SOMETH-\nING" -> "SOMETHING").
     */
    fun joinMangaLines(lines: List<String>): String {
        if (lines.isEmpty()) return ""
        val sb = StringBuilder()
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (sb.isEmpty()) {
                sb.append(line)
            } else {
                val prev = sb.toString()
                if (prev.endsWith("-") && !prev.endsWith("--") && line.first().isLetter()) {
                    sb.deleteCharAt(sb.length - 1)
                    sb.append(line)
                } else {
                    sb.append(' ').append(line)
                }
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Point-targeted ROJ Vision recognition around (imgX, imgY) with automatic dark-bubble &
     * low-confidence escalation (contrast/invert + Tesseract fallback).
     */
    fun recognizeAroundPoint(
        bitmap: Bitmap,
        imgX: Float,
        imgY: Float,
        context: Context? = null,
    ): RojBubbleState? {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 24 || bh < 24) return null

        val cfg = RojTranslatorPreferences.config.value
        val winW = min(bw, max(540, (min(bw, bh) * 0.78f).roundToInt()))
        val winH = min(bh, max(680, (min(bw, bh) * 0.95f).roundToInt()))
        val x0 = (imgX - winW * 0.5f).roundToInt().coerceIn(0, max(0, bw - winW))
        val y0 = (imgY - winH * 0.5f).roundToInt().coerceIn(0, max(0, bh - winH))
        val cw = min(winW, bw - x0)
        val ch = min(winH, bh - y0)
        if (cw < 24 || ch < 24) return null

        val rawCrop = Bitmap.createBitmap(bitmap, x0, y0, cw, ch)
        val cropPixels = IntArray(cw * ch)
        rawCrop.getPixels(cropPixels, 0, cw, 0, 0, cw, ch)

        val scale = if (min(cw, ch) < 520) 1.9f else 1.4f
        val upW = (cw * scale).roundToInt().coerceAtMost(1500)
        val upH = (ch * scale).roundToInt().coerceAtMost(1500)
        val effScaleX = upW.toFloat() / cw
        val effScaleY = upH.toFloat() / ch

        val upscaled = Bitmap.createBitmap(upW, upH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(upscaled)
        canvas.drawBitmap(rawCrop, null, RectF(0f, 0f, upW.toFloat(), upH.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        if (rawCrop !== bitmap) rawCrop.recycle()

        val cropLines = mutableListOf<RojLineBox>()
        try {
            val image = InputImage.fromBitmap(upscaled, 0)
            val result: Text = Tasks.await(recognizer().process(image), 12, TimeUnit.SECONDS)
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val bb = line.boundingBox ?: continue
                    val txt = line.text.trim()
                    if (txt.isEmpty()) continue
                    cropLines.add(
                        RojLineBox(
                            left = bb.left / effScaleX,
                            top = bb.top / effScaleY,
                            right = bb.right / effScaleX,
                            bottom = bb.bottom / effScaleY,
                            text = txt,
                        ),
                    )
                }
            }
        } finally {
            upscaled.recycle()
        }

        val localX = imgX - x0
        val localY = imgY - y0
        val radius = RojHitTest.radius(bw, bh, cfg.tolerance)
        fun choose(lines: List<RojLineBox>): RojLineCluster? {
            if (lines.isEmpty()) return null
            val groups = RojSurgicalCleaner.clusterLines(lines, cropPixels, cw, ch, cfg.lineMergeStrictness)
            return RojHitTest.nearest(groups, localX, localY, radius)
        }

        // A confident line elsewhere in the crop says nothing about the touched area.
        // Keep actual line coordinates on the contrast pass so repairs stay inside the text.
        val chosen = choose(cropLines) ?: run {
            val left = max(0, localX.roundToInt() - min(cw / 3, 380))
            val top = max(0, localY.roundToInt() - min(ch / 4, 245))
            val right = min(cw, localX.roundToInt() + min(cw / 3, 380))
            val bottom = min(ch, localY.roundToInt() + min(ch / 4, 245))
            val region = RojFloatBox(
                (x0 + left).toFloat(), (y0 + top).toFloat(),
                (x0 + right).toFloat(), (y0 + bottom).toFloat(),
            )
            val enhanced = RojVisualRegionDetector.prepareEscalatedCrop(bitmap, region) ?: return null
            try {
                val lines = mutableListOf<RojLineBox>()
                collectLinesFromTile(enhanced, 0, lines)
                val sx = (right - left).toFloat() / enhanced.width
                val sy = (bottom - top).toFloat() / enhanced.height
                choose(lines.map {
                    RojLineBox(left + it.left * sx, top + it.top * sy, left + it.right * sx, top + it.bottom * sy, it.text)
                })
            } finally {
                enhanced.recycle()
            }
        } ?: return null

        val fullLineRects = chosen.lines.map { l ->
            RectF().apply {
                left = (x0 + l.left).coerceIn(0f, bw.toFloat())
                top = (y0 + l.top).coerceIn(0f, bh.toFloat())
                right = (x0 + l.right).coerceIn(0f, bw.toFloat())
                bottom = (y0 + l.bottom).coerceIn(0f, bh.toFloat())
            }
        }
        val unionFloat = RojFloatBox(
            left = (x0 + chosen.unionBox.left).coerceIn(0f, bw.toFloat()),
            top = (y0 + chosen.unionBox.top).coerceIn(0f, bh.toFloat()),
            right = (x0 + chosen.unionBox.right).coerceIn(0f, bw.toFloat()),
            bottom = (y0 + chosen.unionBox.bottom).coerceIn(0f, bh.toFloat()),
        )
        val unionFull = unionFloat.toRectF()

        // Verify raw OCR; escalate only if uncertain or dark-background
        val bgInfo = RojRestorationEngine.classifyBitmapBackground(bitmap, unionFull)
        // ROJ Studio v9.0: PaddleOCR v4 Neural Line Ensemble catches bold comic-font misreads (e.g. CUM vs CHM)!
        val ensembleText = if (context != null && cfg.ocrScript == "latin" && cfg.enableNeuralModels && RojComicOcrEnsemble.isAvailable(context)) {
            val reconciledLines = chosen.lines.mapIndexed { idx, ln ->
                val padTxt = fullLineRects.getOrNull(idx)?.let { r ->
                    RojComicOcrEnsemble.recognizeLineCrop(context, bitmap, r)
                }.orEmpty()
                if (padTxt.isNotBlank()) RojComicOcrEnsemble.reconcileLineEnsemble(ln.text, padTxt) else ln.text
            }
            joinMangaLines(reconciledLines)
        } else {
            chosen.joinedText
        }
        var verified = RojOcrVerifier.verifySingle(ensembleText, "ENSEMBLE_V9", 0.88f)
        if (cfg.ocrScript == "latin" && (verified.isUncertain || bgInfo.type == RojBackgroundType.UNIFORM_DARK)) {
            val escalated = escalateSingleRegion(bitmap, unionFloat, chosen.joinedText, context)
            if (escalated != null && escalated.text.isNotBlank()) {
                verified = escalated
            }
        }

        val cls = RojTextClassifier.classify(
            text = verified.text,
            box = unionFloat,
            pageWidth = bw,
            pageHeight = bh,
            lineCount = chosen.lines.size,
            ocrConfidence = verified.confidence,
            isOverComplexArt = bgInfo.type == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE,
        )
        val safeFootprint = RojSurgicalCleaner.computePixelSafeFootprint(
            original = bitmap,
            unionBox = unionFull,
            expandPct = cfg.footprintExpandPct,
        )

        return RojBubbleState(
            id = 0,
            bounds = unionFull,
            displayBounds = safeFootprint,
            originalText = verified.text,
            isFreeText = bgInfo.type == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE,
            lineRects = fullLineRects,
            regionType = cls.type.name,
            ocrConfidence = verified.confidence,
            isUncertain = verified.isUncertain,
            bgType = bgInfo.type.name,
        )
    }

    /**
     * Full-page ROJ Vision pipeline for whole-page / chapter batch translation:
     * 1. Tiles tall Webtoon strips so text is never downscaled away.
     * 2. Clusters lines with pixel ink-wall barriers.
     * 3. Runs decoupled [RojVisualRegionDetector] on downsampled grid to rescue missed black boxes / SFX.
     * 4. Verifies every region with [RojOcrVerifier] (smart escalation only when needed).
     * 5. Classifies every region with [RojTextClassifier] and sorts in Manga RTL / Webtoon reading order.
     */
    fun recognizeFullPage(bitmap: Bitmap, context: Context? = null): List<RojBubbleState> {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 24 || bh < 24) return emptyList()

        val cfg = RojTranslatorPreferences.config.value
        val rawLines = mutableListOf<RojLineBox>()
        val tileMaxH = 2200
        val overlap = 180

        if (bh <= 2600) {
            collectLinesFromTile(bitmap, 0, rawLines)
        } else {
            var y = 0
            while (y < bh) {
                val h = min(tileMaxH, bh - y)
                if (h >= 32) {
                    val slice = Bitmap.createBitmap(bitmap, 0, y, bw, h)
                    try {
                        collectLinesFromTile(slice, y, rawLines)
                    } finally {
                        slice.recycle()
                    }
                }
                if (y + h >= bh) break
                y += (tileMaxH - overlap)
            }
        }

        val deduped = deduplicateLines(rawLines)

        // Downsample bitmap once for fast ink-wall barrier checks AND decoupled visual region detection
        val step = max(1, min(bw, bh) / 600)
        val gw = max(1, bw / step)
        val gh = max(1, bh / step)
        val gridPixels = IntArray(gw * gh)
        val rowBuf = IntArray(bw)
        for (gy in 0 until gh) {
            val py = min(bh - 1, gy * step)
            bitmap.getPixels(rowBuf, 0, bw, 0, py, bw, 1)
            val base = gy * gw
            for (gx in 0 until gw) {
                gridPixels[base + gx] = rowBuf[min(bw - 1, gx * step)]
            }
        }

        val scaledLines = deduped.map { l ->
            RojLineBox(l.left / step, l.top / step, l.right / step, l.bottom / step, l.text)
        }
        val vertical = if (cfg.ocrScript == "ja" || cfg.ocrScript == "zh") scaledLines.filter { it.height > it.width * 1.7f } else emptyList()
        val baseClusters = RojSurgicalCleaner.clusterLines(
            lines = if (vertical.isEmpty()) scaledLines else scaledLines - vertical.toSet(),
            pixels = gridPixels,
            imgW = gw,
            imgH = gh,
            strictness = cfg.lineMergeStrictness,
        ).toMutableList()

        val columns = vertical.sortedByDescending { it.right }.toMutableList()
        while (columns.isNotEmpty()) {
            val group = mutableListOf(columns.removeAt(0))
            while (columns.isNotEmpty()) {
                val last = group.last()
                val next = columns.firstOrNull { candidate ->
                    val overlap = min(last.bottom, candidate.bottom) - max(last.top, candidate.top)
                    val gap = last.left - candidate.right
                    overlap > 0.55f * min(last.height, candidate.height) && gap >= -0.25f * last.width && gap < last.width * 0.85f
                } ?: break
                group.add(next)
                columns.remove(next)
            }
            val box = RojFloatBox(group.minOf { it.left }, group.minOf { it.top }, group.maxOf { it.right }, group.maxOf { it.bottom })
            baseClusters.add(RojLineCluster(lines = group, unionBox = box, joinedText = group.joinToString("") { it.text }))
        }

        // Decoupled Visual Region Detector: rescue missed dark boxes / stylized SFX (capped at 5 for mobile speed)
        val existingGridBoxes = baseClusters.map { it.unionBox }
        val missedGridBoxes = RojVisualRegionDetector.findMissedVisualRegions(
            pixels = gridPixels,
            imgW = gw,
            imgH = gh,
            existingBoxes = existingGridBoxes,
            maxCandidates = 5,
        )
        for (mBox in missedGridBoxes) {
            val fullBox = RojFloatBox(
                left = (mBox.left * step).coerceIn(0f, bw.toFloat()),
                top = (mBox.top * step).coerceIn(0f, bh.toFloat()),
                right = (mBox.right * step).coerceIn(0f, bw.toFloat()),
                bottom = (mBox.bottom * step).coerceIn(0f, bh.toFloat()),
            )
            val rescued = escalateSingleRegion(bitmap, fullBox, null, context)
            if (rescued != null && rescued.text.isNotBlank() && rescued.confidence >= 0.50f) {
                val rescuedLine = RojLineBox(mBox.left, mBox.top, mBox.right, mBox.bottom, rescued.text)
                baseClusters.add(
                    RojLineCluster(
                        lines = listOf(rescuedLine),
                        unionBox = mBox,
                        joinedText = rescued.text,
                    ),
                )
            }
        }

        if (baseClusters.isEmpty()) return emptyList()

        // Sort in authentic Manga RTL or Webtoon reading order
        val orderedClusters = RojTextClassifier.sortReadingOrder(baseClusters, gw, gh)

        var nextId = 1
        var escalationsUsed = 0
        val maxPageEscalations = 6

        return orderedClusters.mapNotNull { cl ->
            if (cl.joinedText.isBlank()) return@mapNotNull null
            val fullLineRects = cl.lines.map { l ->
                RectF().apply {
                    left = (l.left * step).coerceIn(0f, bw.toFloat())
                    top = (l.top * step).coerceIn(0f, bh.toFloat())
                    right = (l.right * step).coerceIn(0f, bw.toFloat())
                    bottom = (l.bottom * step).coerceIn(0f, bh.toFloat())
                }
            }
            val unionFloat = RojFloatBox(
                left = (cl.unionBox.left * step).coerceIn(0f, bw.toFloat()),
                top = (cl.unionBox.top * step).coerceIn(0f, bh.toFloat()),
                right = (cl.unionBox.right * step).coerceIn(0f, bw.toFloat()),
                bottom = (cl.unionBox.bottom * step).coerceIn(0f, bh.toFloat()),
            )
            val unionFull = unionFloat.toRectF()
            val bgInfo = RojRestorationEngine.classifyBitmapBackground(bitmap, unionFull)

            val ensembleFullText = if (context != null && cfg.ocrScript == "latin" && cfg.enableNeuralModels && RojComicOcrEnsemble.isAvailable(context)) {
                val reconciledLines = cl.lines.mapIndexed { idx, ln ->
                    val padTxt = fullLineRects.getOrNull(idx)?.let { r ->
                        RojComicOcrEnsemble.recognizeLineCrop(context, bitmap, r)
                    }.orEmpty()
                    if (padTxt.isNotBlank()) RojComicOcrEnsemble.reconcileLineEnsemble(ln.text, padTxt) else ln.text
                }
                joinMangaLines(reconciledLines)
            } else {
                cl.joinedText
            }
            var verified = RojOcrVerifier.verifySingle(ensembleFullText, "ENSEMBLE_V9", 0.88f)
            if ((verified.isUncertain || bgInfo.type == RojBackgroundType.UNIFORM_DARK) && cfg.ocrScript == "latin" && escalationsUsed < maxPageEscalations) {
                escalationsUsed++
                val escalated = escalateSingleRegion(bitmap, unionFloat, cl.joinedText, context)
                if (escalated != null && escalated.text.isNotBlank()) {
                    verified = escalated
                }
            }

            val cls = RojTextClassifier.classify(
                text = verified.text,
                box = unionFloat,
                pageWidth = bw,
                pageHeight = bh,
                lineCount = cl.lines.size,
                ocrConfidence = verified.confidence,
                isOverComplexArt = bgInfo.type == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE,
            )

            // Skip pure noise / page numbers / non-Latin untouched SFX; NEVER drop UNCERTAIN
            if (!cls.isTranslatable && !(cfg.ocrScript != "latin" && cls.type == RojRegionType.NON_LATIN)) return@mapNotNull null

            val safeFootprint = RojSurgicalCleaner.computePixelSafeFootprint(
                original = bitmap,
                unionBox = unionFull,
                expandPct = cfg.footprintExpandPct,
            )
            RojBubbleState(
                id = nextId++,
                bounds = unionFull,
                displayBounds = safeFootprint,
                originalText = verified.text,
                isFreeText = bgInfo.type == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE,
                lineRects = fullLineRects,
                regionType = cls.type.name,
                ocrConfidence = verified.confidence,
                isUncertain = verified.isUncertain,
                bgType = bgInfo.type.name,
            )
        }
    }

    /**
     * Multi-engine escalation for a single difficult region:
     * Runs contrast-normalized + auto-inverted ML Kit pass, and optionally Tesseract [OcrEngine]
     * if confidence is still low, then reconciles all candidates via [RojOcrVerifier].
     */
    private fun escalateSingleRegion(
        bitmap: Bitmap,
        box: RojFloatBox,
        rawText: String?,
        context: Context?,
    ): RojVerifiedOcr? {
        val enhancedCrop = RojVisualRegionDetector.prepareEscalatedCrop(bitmap, box) ?: return null
        val candidates = mutableListOf<RojOcrCandidate>()
        if (!rawText.isNullOrBlank()) {
            candidates.add(RojOcrCandidate(rawText, "MLKIT_RAW", 0.78f))
        }
        try {
            val mlEnh = runCatching { readIsolatedBubble(enhancedCrop) }.getOrDefault("")
            if (mlEnh.isNotBlank()) {
                candidates.add(RojOcrCandidate(mlEnh, "MLKIT_ENHANCED", 0.86f))
            }

            // Escalate to Tesseract only if still empty or uncertain and Android context is available
            val interim = RojOcrVerifier.verifyCandidates(candidates)
            if (context != null && (candidates.isEmpty() || interim.isUncertain)) {
                val tessText = runCatching {
                    OcrEngine.instance.recognize(context, enhancedCrop, CancelToken()).text()?.trim().orEmpty()
                }.getOrDefault("")
                if (tessText.isNotBlank()) {
                    candidates.add(RojOcrCandidate(tessText, "TESSERACT", 0.76f))
                }
            }
        } finally {
            enhancedCrop.recycle()
        }

        if (candidates.isEmpty()) return null
        return RojOcrVerifier.verifyCandidates(candidates)
    }

    private fun collectLinesFromTile(
        tile: Bitmap,
        offsetY: Int,
        out: MutableList<RojLineBox>,
    ) {
        val image = InputImage.fromBitmap(tile, 0)
        val result: Text = Tasks.await(recognizer().process(image), 15, TimeUnit.SECONDS)
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val bb = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isEmpty()) continue
                out.add(
                    RojLineBox(
                        left = bb.left.toFloat(),
                        top = (bb.top + offsetY).toFloat(),
                        right = bb.right.toFloat(),
                        bottom = (bb.bottom + offsetY).toFloat(),
                        text = text,
                    ),
                )
            }
        }
    }

    private fun deduplicateLines(items: List<RojLineBox>): List<RojLineBox> {
        val kept = mutableListOf<RojLineBox>()
        for (cand in items) {
            val dup = kept.any { eb ->
                val ix0 = max(eb.left, cand.left)
                val iy0 = max(eb.top, cand.top)
                val ix1 = min(eb.right, cand.right)
                val iy1 = min(eb.bottom, cand.bottom)
                if (ix1 <= ix0 || iy1 <= iy0) return@any false
                val inter = (ix1 - ix0) * (iy1 - iy0)
                val minArea = min(eb.width * eb.height, cand.width * cand.height).coerceAtLeast(1f)
                inter / minArea >= 0.60f
            }
            if (!dup) kept.add(cand)
        }
        return kept
    }
}
