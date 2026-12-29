// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Post-OCR manga speech bubble refiner:
 * 1. Prevents half-translated bubbles by expanding detected text bounds cleanly to the inner
 *    wall of white/light speech bubbles without ever crossing black ink outlines.
 * 2. Prevents merging two nearby bubbles by checking for a dark ink border wall between boxes.
 * 3. Handles tall narrow vertical bubbles cleanly by preserving comfortable inner bounds.
 */
object RojBubbleRefiner {

    private fun luminance(color: Int): Int =
        (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000

    /**
     * Refines a list of raw OCR bubbles against the actual manga page bitmap:
     * - Merges fragmented sub-boxes that belong to the SAME white bubble (no dark ink wall between them).
     * - Keeps adjacent bubbles strictly separate when a dark ink border wall separates them.
     * - Expands each bubble's displayBounds cleanly up to the bubble's inner white boundary so
     *   zero original English letters remain untranslated or peeking out at the top/bottom edges.
     */
    fun refineBubbles(bitmap: Bitmap, rawBubbles: List<RojBubbleState>): List<RojBubbleState> {
        if (rawBubbles.isEmpty()) return emptyList()
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return rawBubbles

        // Step 1: Merge fragmented pieces inside the SAME bubble (only when no dark ink wall separates them)
        val merged = mergeSameBubbleFragments(bitmap, rawBubbles)

        // Step 2: Expand displayBounds cleanly inside light speech bubbles up to the inner black border
        return merged.mapIndexed { idx, b ->
            val refinedDisplay = expandToBubbleInterior(bitmap, b.displayBounds, bw, bh)
            b.copy(
                id = idx + 1,
                displayBounds = refinedDisplay,
            )
        }
    }

    /**
     * Checks if there is a dark ink border wall separating box A and box B.
     * Samples along the gap strip between A and B; if a high fraction of pixels are dark ink
     * (lum < 110), a speech-bubble outline separates them and they MUST NOT be merged.
     */
    fun hasDarkInkWallBetween(bitmap: Bitmap, a: RectF, b: RectF): Boolean {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return false

        // Vertical separation (one above the other)
        val overlapX0 = max(a.left, b.left)
        val overlapX1 = min(a.right, b.right)
        if (overlapX1 - overlapX0 > min(a.width(), b.width()) * 0.25f) {
            val topBox = if (a.top <= b.top) a else b
            val botBox = if (a.top <= b.top) b else a
            val gapTop = topBox.bottom.roundToInt().coerceIn(0, bh - 1)
            val gapBot = botBox.top.roundToInt().coerceIn(0, bh - 1)
            if (gapBot > gapTop + 1) {
                val xStart = overlapX0.roundToInt().coerceIn(0, bw - 1)
                val xEnd = overlapX1.roundToInt().coerceIn(0, bw - 1)
                val xStep = max(1, (xEnd - xStart) / 14)
                for (y in gapTop..gapBot step max(1, (gapBot - gapTop) / 12)) {
                    var darkCount = 0
                    var total = 0
                    var x = xStart
                    while (x <= xEnd) {
                        total++
                        if (luminance(bitmap.getPixel(x, y)) < 115) darkCount++
                        x += xStep
                    }
                    // A continuous horizontal dark line across >= 55% of the overlap = bubble wall!
                    if (total > 0 && darkCount.toFloat() / total >= 0.55f) {
                        return true
                    }
                }
            }
        }

        // Horizontal separation (side by side)
        val overlapY0 = max(a.top, b.top)
        val overlapY1 = min(a.bottom, b.bottom)
        if (overlapY1 - overlapY0 > min(a.height(), b.height()) * 0.25f) {
            val leftBox = if (a.left <= b.left) a else b
            val rightBox = if (a.left <= b.left) b else a
            val gapLeft = leftBox.right.roundToInt().coerceIn(0, bw - 1)
            val gapRight = rightBox.left.roundToInt().coerceIn(0, bw - 1)
            if (gapRight > gapLeft + 1) {
                val yStart = overlapY0.roundToInt().coerceIn(0, bh - 1)
                val yEnd = overlapY1.roundToInt().coerceIn(0, bh - 1)
                val yStep = max(1, (yEnd - yStart) / 14)
                for (x in gapLeft..gapRight step max(1, (gapRight - gapLeft) / 12)) {
                    var darkCount = 0
                    var total = 0
                    var y = yStart
                    while (y <= yEnd) {
                        total++
                        if (luminance(bitmap.getPixel(x, y)) < 115) darkCount++
                        y += yStep
                    }
                    if (total > 0 && darkCount.toFloat() / total >= 0.55f) {
                        return true
                    }
                }
            }
        }

        return false
    }

    private fun mergeSameBubbleFragments(
        bitmap: Bitmap,
        raw: List<RojBubbleState>,
    ): List<RojBubbleState> {
        val sorted = raw.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val used = BooleanArray(sorted.size)
        val out = mutableListOf<RojBubbleState>()

        for (i in sorted.indices) {
            if (used[i]) continue
            used[i] = true
            var curBounds = RectF(sorted[i].bounds)
            var curDisplay = RectF(sorted[i].displayBounds)
            val parts = mutableListOf(sorted[i])

            var changed = true
            while (changed) {
                changed = false
                for (j in sorted.indices) {
                    if (used[j]) continue
                    val cand = sorted[j]
                    if (shouldMergeFragments(curBounds, cand.bounds) &&
                        !hasDarkInkWallBetween(bitmap, curBounds, cand.bounds)
                    ) {
                        used[j] = true
                        parts.add(cand)
                        curBounds = unionRect(curBounds, cand.bounds)
                        curDisplay = unionRect(curDisplay, cand.displayBounds)
                        changed = true
                    }
                }
            }

            if (parts.size == 1) {
                out.add(parts[0])
            } else {
                val orderedText = parts
                    .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
                    .joinToString(" ") { it.originalText.trim() }
                    .replace(Regex("\\s+"), " ")
                    .trim()
                out.add(
                    parts[0].copy(
                        bounds = curBounds,
                        displayBounds = curDisplay,
                        originalText = orderedText,
                    ),
                )
            }
        }
        return out
    }

    /**
     * Pure-math fragment proximity rule (JVM-testable):
     * Only merges vertically stacked lines with strong horizontal overlap and small vertical gap
     * (prevents half-translated bubbles while never merging distinct columns).
     */
    fun shouldMergeFragments(a: RectF, b: RectF): Boolean {
        val overlapX = min(a.right, b.right) - max(a.left, b.left)
        val minW = min(a.right - a.left, b.right - b.left)
        if (minW <= 0f || overlapX < minW * 0.42f) return false

        val vGap = max(b.top - a.bottom, a.top - b.bottom)
        val refH = min(a.bottom - a.top, b.bottom - b.top).coerceAtLeast(14f)
        // Small vertical gap (<= 0.55x of line/block height, capped at 38px)
        return vGap <= min(38f, refH * 0.55f)
    }

    private fun unionRect(a: RectF, b: RectF): RectF = RectF().apply {
        left = min(a.left, b.left)
        top = min(a.top, b.top)
        right = max(a.right, b.right)
        bottom = max(a.bottom, b.bottom)
    }

    /**
     * Gently expands displayBounds outward by up to 10% on each side ONLY while pixels remain
     * bright bubble interior (lum >= 200), stopping immediately before any black bubble outline.
     */
    private fun expandToBubbleInterior(bitmap: Bitmap, rect: RectF, bw: Int, bh: Int): RectF {
        val w = rect.right - rect.left
        val h = rect.bottom - rect.top
        if (w < 8f || h < 8f) return RectF(rect)

        val maxExpandX = (w * 0.12f).coerceIn(3f, 22f).roundToInt()
        val maxExpandY = (h * 0.12f).coerceIn(3f, 22f).roundToInt()

        var left = rect.left.roundToInt().coerceIn(0, bw - 1)
        var right = rect.right.roundToInt().coerceIn(0, bw - 1)
        var top = rect.top.roundToInt().coerceIn(0, bh - 1)
        var bottom = rect.bottom.roundToInt().coerceIn(0, bh - 1)

        // Expand top
        for (step in 1..maxExpandY) {
            val y = top - 1
            if (y < 0 || !isRowMostlyBright(bitmap, left, right, y)) break
            top = y
        }
        // Expand bottom
        for (step in 1..maxExpandY) {
            val y = bottom + 1
            if (y >= bh || !isRowMostlyBright(bitmap, left, right, y)) break
            bottom = y
        }
        // Expand left
        for (step in 1..maxExpandX) {
            val x = left - 1
            if (x < 0 || !isColMostlyBright(bitmap, x, top, bottom)) break
            left = x
        }
        // Expand right
        for (step in 1..maxExpandX) {
            val x = right + 1
            if (x >= bw || !isColMostlyBright(bitmap, x, top, bottom)) break
            right = x
        }

        return RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    }

    private fun isRowMostlyBright(bitmap: Bitmap, x0: Int, x1: Int, y: Int): Boolean {
        val span = max(1, x1 - x0)
        val step = max(1, span / 10)
        var bright = 0
        var total = 0
        var x = x0 + span / 6
        val end = x1 - span / 6
        while (x <= end) {
            total++
            if (luminance(bitmap.getPixel(x, y)) >= 200) bright++
            x += step
        }
        return total > 0 && bright.toFloat() / total >= 0.85f
    }

    private fun isColMostlyBright(bitmap: Bitmap, x: Int, y0: Int, y1: Int): Boolean {
        val span = max(1, y1 - y0)
        val step = max(1, span / 10)
        var bright = 0
        var total = 0
        var y = y0 + span / 6
        val end = y1 - span / 6
        while (y <= end) {
            total++
            if (luminance(bitmap.getPixel(x, y)) >= 200) bright++
            y += step
        }
        return total > 0 && bright.toFloat() / total >= 0.85f
    }
}
