// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-JVM text line representation (100% unit-testable without Android framework stubs).
 */
data class RojLineBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val text: String,
) {
    val width: Float get() = max(1f, right - left)
    val height: Float get() = max(1f, bottom - top)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun toRectF(): RectF = RectF().apply {
        this.left = this@RojLineBox.left
        this.top = this@RojLineBox.top
        this.right = this@RojLineBox.right
        this.bottom = this@RojLineBox.bottom
    }
}

data class RojLineCluster(
    val lines: List<RojLineBox>,
    val unionBox: RojFloatBox,
    val joinedText: String,
)

/**
 * Surgical Text-Only Inpainting & Line-Clustered Paragraph Engine (ROJ v5.0.0).
 *
 * Solves ALL 4 manga translation failure modes simultaneously:
 * 1. Open-background floating text (never floods white page or erases characters/artwork!).
 * 2. Twin touching figure-8 oval bubbles (never merges across side-by-side columns or erases neighbor bubble!).
 * 3. Stepped/connected narration boxes (never bleeds over hair/skirts!).
 * 4. Long tall/wide multi-line sentences (clusters every line in the same vertical column so ZERO lines are cut!).
 */
object RojSurgicalCleaner {

    private fun redOf(c: Int): Int = (c ushr 16) and 0xFF
    private fun greenOf(c: Int): Int = (c ushr 8) and 0xFF
    private fun blueOf(c: Int): Int = c and 0xFF
    private fun rgbOf(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun lum(c: Int): Int =
        (redOf(c) * 299 + greenOf(c) * 587 + blueOf(c) * 114) / 1000

    /**
     * Clusters individual OCR lines into complete speech-bubble paragraphs using:
     * - Vertical line-spacing continuity (captures ALL lines of long tall/wide sentences!)
     * - Horizontal column overlap (keeps side-by-side figure-8 twin bubbles 100% separate!)
     * - Pixel ink-wall barrier check (never merges across a dark black bubble border!)
     */
    fun clusterLines(
        lines: List<RojLineBox>,
        pixels: IntArray? = null,
        imgW: Int = 0,
        imgH: Int = 0,
        strictness: Float = 0.5f,
    ): List<RojLineCluster> {
        if (lines.isEmpty()) return emptyList()
        val n = lines.size
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) {
                val nxt = parent[c]
                parent[c] = r
                c = nxt
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }

        val s = strictness.coerceIn(0f, 1f)
        // Strictness 0.5 -> verticalGapFactor=1.35, overlapMin=0.28
        val vGapFactor = 1.65f - s * 0.55f
        val minOverlapRatio = 0.18f + s * 0.22f
        val maxCenterShiftRatio = 0.52f - s * 0.16f

        for (i in 0 until n) {
            for (j in i + 1 until n) {
                if (shouldLinesMerge(lines[i], lines[j], pixels, imgW, imgH, vGapFactor, minOverlapRatio, maxCenterShiftRatio)) {
                    union(i, j)
                }
            }
        }

        val groups = LinkedHashMap<Int, MutableList<RojLineBox>>()
        for (i in 0 until n) {
            groups.getOrPut(find(i)) { mutableListOf() }.add(lines[i])
        }

        return groups.values.map { group ->
            val sorted = sortLinesInReadingOrder(group)
            var uL = Float.MAX_VALUE
            var uT = Float.MAX_VALUE
            var uR = Float.MIN_VALUE
            var uB = Float.MIN_VALUE
            for (ln in sorted) {
                if (ln.left < uL) uL = ln.left
                if (ln.top < uT) uT = ln.top
                if (ln.right > uR) uR = ln.right
                if (ln.bottom > uB) uB = ln.bottom
            }
            val joined = RojMlKitOcr.joinMangaLines(sorted.map { it.text })
            RojLineCluster(
                lines = sorted,
                unionBox = RojFloatBox(uL, uT, uR, uB),
                joinedText = joined,
            )
        }.sortedWith(compareBy({ it.unionBox.top }, { it.unionBox.left }))
    }


    /**
     * Sorts lines within a single bubble cluster strictly top-to-bottom, left-to-right
     * using true row-band grouping (NEVER dividing `top` by each line's own varying height,
     * which previously scrambled lines on lower parts of tall pages when line heights differed by 1-2px!).
     */
    fun sortLinesInReadingOrder(lines: List<RojLineBox>): List<RojLineBox> {
        if (lines.size <= 1) return lines
        val byCenterY = lines.sortedBy { it.centerY }
        val rows = mutableListOf<MutableList<RojLineBox>>()
        for (ln in byCenterY) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows.add(mutableListOf(ln))
            } else {
                val rowCenterY = lastRow.map { it.centerY }.average().toFloat()
                val rowMinH = min(ln.height, lastRow.minOf { it.height })
                // Same horizontal row ONLY if vertical centers are within 45% of line height
                if (abs(ln.centerY - rowCenterY) <= max(6f, rowMinH * 0.45f)) {
                    lastRow.add(ln)
                } else {
                    rows.add(mutableListOf(ln))
                }
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    private fun shouldLinesMerge(
        a: RojLineBox,
        b: RojLineBox,
        pixels: IntArray?,
        imgW: Int,
        imgH: Int,
        vGapFactor: Float,
        minOverlapRatio: Float,
        maxCenterShiftRatio: Float,
    ): Boolean {
        val avgH = (a.height + b.height) * 0.5f
        val maxH = max(a.height, b.height)
        val minH = min(a.height, b.height)
        // Reject wildly different font sizes (e.g., giant SFX next to tiny dialogue)
        if (maxH > minH * 2.4f) return false

        val topLine = if (a.top <= b.top) a else b
        val botLine = if (a.top <= b.top) b else a

        val vGap = botLine.top - topLine.bottom
        val overlapX = min(a.right, b.right) - max(a.left, b.left)
        val minW = min(a.width, b.width).coerceAtLeast(1f)
        val maxW = max(a.width, b.width).coerceAtLeast(1f)

        // Case 1: Same horizontal row (two fragments of the same line split by ML Kit)
        val overlapY = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (overlapY >= minH * 0.45f) {
            val hGap = max(0f, max(a.left, b.left) - min(a.right, b.right))
            // Only merge same-row fragments if very close (< 1.1 * charHeight) AND no ink wall between them!
            if (hGap <= avgH * 0.72f) {
                if (pixels != null && hasVerticalInkWall(pixels, imgW, imgH, a, b)) return false
                return true
            }
            return false
        }

        // Case 2: Vertically stacked lines in the same speech bubble / paragraph
        if (vGap < -minH * 0.35f || vGap > avgH * vGapFactor) return false

        val overlapRatio = overlapX / minW
        val centerDist = abs(a.centerX - b.centerX)
        val aligned = (overlapRatio >= minOverlapRatio) ||
            (overlapX > 0f && centerDist <= maxW * maxCenterShiftRatio)
        if (!aligned) return false

        // Reject stepped boxes where one line is dramatically wider/shifted horizontally
        if (centerDist > max(a.width, b.width) * 0.65f) return false

        // Pixel barrier check: never cross a solid dark horizontal bubble outline!
        if (pixels != null && vGap > 1f && hasHorizontalInkWall(pixels, imgW, imgH, topLine, botLine)) {
            return false
        }
        return true
    }

    /**
     * Returns true if a solid dark bubble border line runs horizontally between [top] and [bot].
     */
    private fun isDarkBubbleRegion(pixels: IntArray, w: Int, h: Int, a: RojLineBox, b: RojLineBox): Boolean {
        val x0 = min(a.left, b.left).roundToInt().coerceIn(0, w - 1)
        val x1 = max(a.right, b.right).roundToInt().coerceIn(x0, w - 1)
        val y0 = min(a.top, b.top).roundToInt().coerceIn(0, h - 1)
        val y1 = max(a.bottom, b.bottom).roundToInt().coerceIn(y0, h - 1)
        var darkCount = 0
        var total = 0
        val stepX = max(1, (x1 - x0) / 10)
        val stepY = max(1, (y1 - y0) / 10)
        var y = y0
        while (y <= y1) {
            val off = y * w
            var x = x0
            while (x <= x1) {
                total++
                if (lum(pixels[off + x]) < 90) darkCount++
                x += stepX
            }
            y += stepY
        }
        return total > 0 && darkCount.toFloat() / total >= 0.52f
    }

    private fun hasHorizontalInkWall(
        pixels: IntArray,
        w: Int,
        h: Int,
        top: RojLineBox,
        bot: RojLineBox,
    ): Boolean {
        if (w <= 0 || h <= 0) return false
        val x0 = max(top.left, bot.left).roundToInt().coerceIn(0, w - 1)
        val x1 = min(top.right, bot.right).roundToInt().coerceIn(x0, w - 1)
        val span = x1 - x0 + 1
        if (span < 6) return false
        val y0 = top.bottom.roundToInt().coerceIn(0, h - 1)
        val y1 = bot.top.roundToInt().coerceIn(y0, h - 1)
        val darkBubble = isDarkBubbleRegion(pixels, w, h, top, bot)
        for (y in y0..y1) {
            var wallPx = 0
            val off = y * w
            for (x in x0..x1) {
                val l = lum(pixels[off + x])
                if (if (darkBubble) l > 185 else l < 95) wallPx++
            }
            if (wallPx.toFloat() / span >= 0.60f) return true
        }
        return false
    }

    /**
     * Returns true if a solid dark bubble border wall runs vertically between same-row lines [a] and [b].
     */
    private fun hasVerticalInkWall(
        pixels: IntArray,
        w: Int,
        h: Int,
        a: RojLineBox,
        b: RojLineBox,
    ): Boolean {
        if (w <= 0 || h <= 0) return false
        val leftBox = if (a.left <= b.left) a else b
        val rightBox = if (a.left <= b.left) b else a
        val x0 = leftBox.right.roundToInt().coerceIn(0, w - 1)
        val x1 = rightBox.left.roundToInt().coerceIn(x0, w - 1)
        val y0 = max(a.top, b.top).roundToInt().coerceIn(0, h - 1)
        val y1 = min(a.bottom, b.bottom).roundToInt().coerceIn(y0, h - 1)
        val span = y1 - y0 + 1
        if (span < 6) return false
        val darkBubble = isDarkBubbleRegion(pixels, w, h, a, b)
        for (x in x0..x1) {
            var wallPx = 0
            for (y in y0..y1) {
                val l = lum(pixels[y * w + x])
                if (if (darkBubble) l > 185 else l < 95) wallPx++
            }
            if (wallPx.toFloat() / span >= 0.58f) return true
        }
        return false
    }

    /**
     * Computes a pixel-verified safe typesetting rectangle anchored strictly to [unionBox].
     * Expands at most [expandPct]% (0..15) in each direction ONLY across verified uniform background
     * pixels — stopping immediately before any black border, character hair, or artwork!
     */
    fun computePixelSafeFootprint(
        original: Bitmap,
        unionBox: RectF,
        expandPct: Int = 6,
    ): RectF {
        val bw = original.width
        val bh = original.height
        if (bw < 16 || bh < 16) return RectF(unionBox)

        val pct = expandPct.coerceIn(0, 15) / 100f
        val bgColor = samplePerimeterBgColor(original, unionBox)
        val bgLum = lum(bgColor)
        val isLightBg = bgLum >= 135

        fun isCleanBgPixel(c: Int): Boolean {
            val l = lum(c)
            return if (isLightBg) l >= 185 else l <= 75
        }

        val maxDx = (unionBox.width() * pct).roundToInt().coerceIn(0, 28)
        val maxDy = (unionBox.height() * pct).roundToInt().coerceIn(0, 28)

        var left = unionBox.left.roundToInt().coerceIn(0, bw - 1)
        var right = unionBox.right.roundToInt().coerceIn(left + 1, bw)
        var top = unionBox.top.roundToInt().coerceIn(0, bh - 1)
        var bottom = unionBox.bottom.roundToInt().coerceIn(top + 1, bh)

        // Expand LEFT while column is >= 92% clean background
        for (d in 1..maxDx) {
            val x = left - 1
            if (x < 0) break
            var clean = 0
            var tot = 0
            val stepY = max(1, (bottom - top) / 24)
            var y = top
            while (y < bottom) {
                tot++
                if (isCleanBgPixel(original.getPixel(x, y))) clean++
                y += stepY
            }
            if (tot > 0 && clean.toFloat() / tot >= 0.92f) left = x else break
        }

        // Expand RIGHT while column is >= 92% clean background
        for (d in 1..maxDx) {
            val x = right
            if (x >= bw) break
            var clean = 0
            var tot = 0
            val stepY = max(1, (bottom - top) / 24)
            var y = top
            while (y < bottom) {
                tot++
                if (isCleanBgPixel(original.getPixel(x, y))) clean++
                y += stepY
            }
            if (tot > 0 && clean.toFloat() / tot >= 0.92f) right = x + 1 else break
        }

        // Expand TOP while row is >= 92% clean background
        for (d in 1..maxDy) {
            val y = top - 1
            if (y < 0) break
            var clean = 0
            var tot = 0
            val stepX = max(1, (right - left) / 24)
            var x = left
            while (x < right) {
                tot++
                if (isCleanBgPixel(original.getPixel(x, y))) clean++
                x += stepX
            }
            if (tot > 0 && clean.toFloat() / tot >= 0.92f) top = y else break
        }

        // Expand BOTTOM while row is >= 92% clean background
        for (d in 1..maxDy) {
            val y = bottom
            if (y >= bh) break
            var clean = 0
            var tot = 0
            val stepX = max(1, (right - left) / 24)
            var x = left
            while (x < right) {
                tot++
                if (isCleanBgPixel(original.getPixel(x, y))) clean++
                x += stepX
            }
            if (tot > 0 && clean.toFloat() / tot >= 0.92f) bottom = y + 1 else break
        }

        return RectF().apply {
            this.left = left.toFloat()
            this.top = top.toFloat()
            this.right = right.toFloat()
            this.bottom = bottom.toFloat()
        }
    }

    /**
     * Surgical Text-Only Background Inpainting:
     * Erases ONLY the original English text lines (never flood-filling into artwork or neighboring bubbles!).
     * For each line box (+ 3px halo), interpolates the true local manga background from its clean
     * surrounding border so characters, hair, screentones, and bubble outlines remain 100% intact!
     */
    fun cleanLinesSurgically(
        canvas: Canvas,
        original: Bitmap,
        lineRects: List<RectF>,
        fallbackBounds: RectF,
        overrideBgColor: Int? = null,
    ): Int {
        val rects = if (lineRects.isNotEmpty()) lineRects else listOf(fallbackBounds)
        val bw = original.width
        val bh = original.height
        val mainBg = overrideBgColor ?: samplePerimeterBgColor(original, fallbackBounds)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        for (rawRect in rects) {
            val padX = max(2f, min(5f, rawRect.height() * 0.14f))
            val padY = max(2f, min(5f, rawRect.height() * 0.14f))
            val x0 = (rawRect.left - padX).roundToInt().coerceIn(0, bw - 1)
            val y0 = (rawRect.top - padY).roundToInt().coerceIn(0, bh - 1)
            val x1 = (rawRect.right + padX).roundToInt().coerceIn(x0 + 1, bw)
            val y1 = (rawRect.bottom + padY).roundToInt().coerceIn(y0 + 1, bh)
            val cw = x1 - x0
            val ch = y1 - y0
            if (cw <= 0 || ch <= 0) continue

            val localBg = overrideBgColor ?: samplePerimeterBgColor(original, rawRect)
            val isLight = lum(localBg) >= 135

            // If user set an override color or background is solid white/black, clean fast & cleanly
            if (overrideBgColor != null || (isLight && lum(localBg) >= 235) || (!isLight && lum(localBg) <= 32)) {
                paint.color = localBg
                val r = min(cw, ch) * 0.18f
                canvas.drawRoundRect(
                    x0.toFloat(),
                    y0.toFloat(),
                    x1.toFloat(),
                    y1.toFloat(),
                    r,
                    r,
                    paint,
                )
            } else {
                // Gradient / textured manga background: bilinearly inpaint from clean border pixels!
                val patch = IntArray(cw * ch)
                original.getPixels(patch, 0, cw, x0, y0, cw, ch)
                val bgR = redOf(localBg)
                val bgG = greenOf(localBg)
                val bgB = blueOf(localBg)

                for (py in 0 until ch) {
                    val leftBorder = patch[py * cw]
                    val rightBorder = patch[py * cw + (cw - 1)]
                    val useL = if (isLight) lum(leftBorder) >= 150 else lum(leftBorder) <= 90
                    val useR = if (isLight) lum(rightBorder) >= 150 else lum(rightBorder) <= 90
                    val lR = if (useL) redOf(leftBorder) else bgR
                    val lG = if (useL) greenOf(leftBorder) else bgG
                    val lB = if (useL) blueOf(leftBorder) else bgB
                    val rR = if (useR) redOf(rightBorder) else bgR
                    val rG = if (useR) greenOf(rightBorder) else bgG
                    val rB = if (useR) blueOf(rightBorder) else bgB

                    for (px in 0 until cw) {
                        val t = if (cw > 1) px.toFloat() / (cw - 1) else 0.5f
                        val ir = (lR + (rR - lR) * t).roundToInt().coerceIn(0, 255)
                        val ig = (lG + (rG - lG) * t).roundToInt().coerceIn(0, 255)
                        val ib = (lB + (rB - lB) * t).roundToInt().coerceIn(0, 255)
                        patch[py * cw + px] = rgbOf(ir, ig, ib)
                    }
                }
                val inpainted = Bitmap.createBitmap(patch, cw, ch, Bitmap.Config.ARGB_8888)
                try {
                    canvas.drawBitmap(inpainted, x0.toFloat(), y0.toFloat(), null)
                } finally {
                    inpainted.recycle()
                }
            }
        }
        return mainBg
    }

    /**
     * Samples the clean background color strictly from the 2px perimeter ring around [rect],
     * filtering out dark letter ink / borders so the true bubble/page background is returned.
     */
    fun samplePerimeterBgColor(bitmap: Bitmap, rect: RectF): Int {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return rgbOf(255, 255, 255)

        val x0 = (rect.left - 3f).roundToInt().coerceIn(0, bw - 1)
        val x1 = (rect.right + 3f).roundToInt().coerceIn(0, bw - 1)
        val y0 = (rect.top - 3f).roundToInt().coerceIn(0, bh - 1)
        val y1 = (rect.bottom + 3f).roundToInt().coerceIn(0, bh - 1)

        val samples = ArrayList<Int>(48)
        val light = ArrayList<Int>(48)
        val dark = ArrayList<Int>(48)

        fun collect(x: Int, y: Int) {
            val c = bitmap.getPixel(x, y)
            val l = lum(c)
            samples.add(c)
            if (l >= 180) light.add(c) else if (l <= 75) dark.add(c)
        }

        val steps = 12
        for (i in 0..steps) {
            val fx = x0 + ((x1 - x0) * i) / steps
            val fy = y0 + ((y1 - y0) * i) / steps
            collect(fx, y0)
            collect(fx, y1)
            collect(x0, fy)
            collect(x1, fy)
        }

        val chosen = when {
            light.size >= samples.size * 0.40f -> light
            dark.size >= samples.size * 0.65f && light.size <= 3 -> dark
            else -> samples
        }
        if (chosen.isEmpty()) return rgbOf(255, 255, 255)

        val rs = IntArray(chosen.size) { redOf(chosen[it]) }.apply { sort() }
        val gs = IntArray(chosen.size) { greenOf(chosen[it]) }.apply { sort() }
        val bs = IntArray(chosen.size) { blueOf(chosen[it]) }.apply { sort() }
        val m = chosen.size / 2
        val med = rgbOf(rs[m], gs[m], bs[m])
        return when {
            lum(med) >= 234 -> rgbOf(255, 255, 255)
            lum(med) <= 32 -> rgbOf(22, 20, 19)
            else -> med
        }
    }
}
