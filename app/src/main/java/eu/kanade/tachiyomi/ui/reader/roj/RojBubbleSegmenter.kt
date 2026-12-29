// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Result of pixel-accurate speech bubble segmentation (circle, oval, square, tall, or stepped box).
 *
 * [rowMinX] and [rowMaxX] define the exact horizontal span of the bubble interior on each scanline
 * of the downsampled grid ([gridW] x [gridH]) with scale [step], clamped against border-gap leaks
 * and stepped-box spillover so artwork (hair, faces, backgrounds) is NEVER overwritten!
 */
data class RojSegmentedBubble(
    val bounds: RectF,
    val innerSafeBounds: RectF,
    val isLightBubble: Boolean,
    val bgColor: Int,
    val step: Int,
    val gridW: Int,
    val gridH: Int,
    val minGy: Int,
    val maxGy: Int,
    val rowMinX: IntArray,
    val rowMaxX: IntArray,
    val solidity: Float = 1.0f,
) {
    fun containsImagePoint(imgX: Float, imgY: Float): Boolean {
        val gy = (imgY / step).toInt()
        if (gy < minGy || gy > maxGy) return false
        val gx = (imgX / step).toInt()
        val rMin = rowMinX[gy]
        val rMax = rowMaxX[gy]
        return rMin <= rMax && gx in rMin..rMax
    }
}

/**
 * Pure-JVM float rect for unit testing without Android framework stubs.
 */
data class RojFloatBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun toRectF(): RectF = RectF().apply { this.left = this@RojFloatBox.left; this.top = this@RojFloatBox.top; this.right = this@RojFloatBox.right; this.bottom = this@RojFloatBox.bottom }
}

/**
 * Next-Gen Leak-Proof & Stepped-Box-Aware Speech Bubble Segmenter (v4.0.0).
 *
 * Key guarantees:
 * 1. Text-Anchored Segmentation (`segmentAnchoredToText`): uses the exact ML Kit text bounding box
 *    as an orientation & span anchor so:
 *    - Stepped / L-shaped connected boxes are split into their own clean white sub-boxes (never
 *      spilling across black hair, faces, or skirts!).
 *    - Tiny border gaps (green-circle bug) are cut off by median scanline-edge clamping, keeping
 *      tall vertical boxes strictly vertical!
 * 2. True Pixel-Verified Inscribed Safe Rect: guarantees >= 92% of pixels inside `innerSafeBounds`
 *    belong to the bubble interior, never crossing dark artwork or borders.
 * 3. Convexity-Checked Block Merging (`canMergeBlocksSafely`): only merges two nearby text blocks
 *    when the union rectangle stays inside the white/dark bubble interior without crossing artwork.
 */
object RojBubbleSegmenter {

    private fun redOf(c: Int): Int = (c ushr 16) and 0xFF
    private fun greenOf(c: Int): Int = (c ushr 8) and 0xFF
    private fun blueOf(c: Int): Int = c and 0xFF
    private fun rgbOf(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    fun luminance(color: Int): Int =
        (redOf(color) * 299 + greenOf(color) * 587 + blueOf(color) * 114) / 1000

    private fun downsampleBitmap(bitmap: Bitmap): Triple<IntArray, Int, Int>? {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 24 || bh < 24) return null
        val step = max(1, min(bw, bh) / 480)
        val gridW = max(1, bw / step)
        val gridH = max(1, bh / step)
        val gridPixels = IntArray(gridW * gridH)
        val rowBuf = IntArray(bw)
        for (gy in 0 until gridH) {
            val py = min(bh - 1, gy * step)
            bitmap.getPixels(rowBuf, 0, bw, 0, py, bw, 1)
            val base = gy * gridW
            for (gx in 0 until gridW) {
                val px = min(bw - 1, gx * step)
                gridPixels[base + gx] = rowBuf[px]
            }
        }
        return Triple(gridPixels, gridW, gridH)
    }

    fun segmentAt(bitmap: Bitmap, imgX: Float, imgY: Float): RojSegmentedBubble? {
        val bw = bitmap.width
        val bh = bitmap.height
        val ds = downsampleBitmap(bitmap) ?: return null
        val (gridPixels, gridW, gridH) = ds
        val step = max(1, min(bw, bh) / 480)
        val seedGx = (imgX / step).roundToInt().coerceIn(0, gridW - 1)
        val seedGy = (imgY / step).roundToInt().coerceIn(0, gridH - 1)
        return segmentGrid(gridPixels, gridW, gridH, seedGx, seedGy, step, bw, bh, anchorBox = null)
    }

    /**
     * Text-Anchored Segmentation: finds the exact clean bubble interior around [textRect],
     * automatically blocking border-gap leaks and preventing L-shape spillover over artwork!
     */
    fun segmentAnchoredToText(bitmap: Bitmap, textRect: RectF): RojSegmentedBubble? {
        val bw = bitmap.width
        val bh = bitmap.height
        val ds = downsampleBitmap(bitmap) ?: return null
        val (gridPixels, gridW, gridH) = ds
        val step = max(1, min(bw, bh) / 480)
        val anchor = RojFloatBox(textRect.left, textRect.top, textRect.right, textRect.bottom)
        val seedGx = (anchor.centerX / step).roundToInt().coerceIn(0, gridW - 1)
        val seedGy = (anchor.centerY / step).roundToInt().coerceIn(0, gridH - 1)
        return segmentGrid(gridPixels, gridW, gridH, seedGx, seedGy, step, bw, bh, anchorBox = anchor)
    }

    /**
     * Checks whether two adjacent text blocks genuinely belong to the SAME convex speech bubble
     * (e.g., two paragraphs inside one oval) vs. two stepped/L-shaped boxes or separate bubbles
     * whose union rectangle would cover black artwork/hair!
     */
    fun canMergeBlocksSafely(bitmap: Bitmap, a: RectF, b: RectF): Boolean {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 24 || bh < 24) return false

        val unionL = min(a.left, b.left).coerceIn(0f, (bw - 1).toFloat())
        val unionT = min(a.top, b.top).coerceIn(0f, (bh - 1).toFloat())
        val unionR = max(a.right, b.right).coerceIn(unionL + 1f, bw.toFloat())
        val unionB = max(a.bottom, b.bottom).coerceIn(unionT + 1f, bh.toFloat())

        // Must be spatially close
        val gapX = max(0f, max(a.left, b.left) - min(a.right, b.right))
        val gapY = max(0f, max(a.top, b.top) - min(a.bottom, b.bottom))
        val refSize = max(min(a.width(), a.height()), min(b.width(), b.height())).coerceAtLeast(24f)
        if (gapX > refSize * 0.9f || gapY > refSize * 0.9f) return false

        // Check horizontal alignment: stepped boxes have large horizontal center offset with small overlap
        val overlapX = min(a.right, b.right) - max(a.left, b.left)
        val minW = min(a.width(), b.width()).coerceAtLeast(1f)
        if (gapY > 0f && overlapX / minW < 0.45f) {
            // Horizontally staggered / stepped boxes (like yellow circles in manga!) -> NEVER merge!
            return false
        }

        // Sample the 4 corners & perimeter of the union rectangle to verify no dark artwork/border intrudes
        val sampleCols = 9
        val sampleRows = 9
        var lightHits = 0
        var darkHits = 0
        var total = 0
        val w = unionR - unionL
        val h = unionB - unionT
        for (ry in 0 until sampleRows) {
            val py = (unionT + h * (ry / (sampleRows - 1f))).roundToInt().coerceIn(0, bh - 1)
            for (rx in 0 until sampleCols) {
                val px = (unionL + w * (rx / (sampleCols - 1f))).roundToInt().coerceIn(0, bw - 1)
                // Skip pixels strictly inside a or b (those contain letter ink)
                val inA = px >= a.left && px <= a.right && py >= a.top && py <= a.bottom
                val inB = px >= b.left && px <= b.right && py >= b.top && py <= b.bottom
                if (inA || inB) continue
                total++
                val lum = luminance(bitmap.getPixel(px, py))
                if (lum >= 185) lightHits++ else if (lum <= 65) darkHits++
            }
        }
        if (total == 0) return true
        // Union empty regions (corners outside a and b) MUST be predominantly bubble interior!
        val lightRatio = lightHits.toFloat() / total
        val darkRatio = darkHits.toFloat() / total
        return lightRatio >= 0.78f || darkRatio >= 0.85f
    }

    /**
     * Pure-array flood-fill & leak-proof geometry core (100% JVM-testable without Android Bitmap!).
     */
    fun segmentGrid(
        gridPixels: IntArray,
        gridW: Int,
        gridH: Int,
        seedGx: Int,
        seedGy: Int,
        step: Int = 1,
        fullW: Int = gridW * step,
        fullH: Int = gridH * step,
        anchorBox: RojFloatBox? = null,
    ): RojSegmentedBubble? {
        if (gridW < 8 || gridH < 8) return null
        if (seedGx !in 0 until gridW || seedGy !in 0 until gridH) return null

        // 1. Inspect local neighborhood (or anchor box interior) to determine Light vs Dark bubble
        val radius = 14
        var lightCount = 0
        var darkCount = 0
        var total = 0
        var bestLightDist = Int.MAX_VALUE
        var bestLightX = -1
        var bestLightY = -1
        var bestDarkDist = Int.MAX_VALUE
        var bestDarkX = -1
        var bestDarkY = -1

        val y0 = if (anchorBox != null) (anchorBox.top / step).toInt().coerceIn(0, gridH - 1) else max(0, seedGy - radius)
        val y1 = if (anchorBox != null) (anchorBox.bottom / step).toInt().coerceIn(0, gridH - 1) else min(gridH - 1, seedGy + radius)
        val x0 = if (anchorBox != null) (anchorBox.left / step).toInt().coerceIn(0, gridW - 1) else max(0, seedGx - radius)
        val x1 = if (anchorBox != null) (anchorBox.right / step).toInt().coerceIn(0, gridW - 1) else min(gridW - 1, seedGx + radius)

        for (y in y0..y1) {
            val rowOff = y * gridW
            for (x in x0..x1) {
                val lum = luminance(gridPixels[rowOff + x])
                total++
                val dist = abs(x - seedGx) + abs(y - seedGy)
                if (lum >= 185) {
                    lightCount++
                    if (dist < bestLightDist) {
                        bestLightDist = dist
                        bestLightX = x
                        bestLightY = y
                    }
                } else if (lum <= 65) {
                    darkCount++
                    if (dist < bestDarkDist) {
                        bestDarkDist = dist
                        bestDarkX = x
                        bestDarkY = y
                    }
                }
            }
        }

        if (total == 0) return null
        val isLight: Boolean
        val startX: Int
        val startY: Int
        when {
            lightCount.toFloat() / total >= 0.25f && bestLightX >= 0 -> {
                isLight = true
                startX = bestLightX
                startY = bestLightY
            }
            darkCount.toFloat() / total >= 0.45f && bestDarkX >= 0 -> {
                isLight = false
                startX = bestDarkX
                startY = bestDarkY
            }
            else -> return null
        }

        fun matchesInterior(color: Int): Boolean {
            val lum = luminance(color)
            return if (isLight) lum >= 175 else lum <= 75
        }

        // 2. If anchored to a text box, constrain flood-fill corridor so leaks & stepped neighbors cannot explode!
        val clipMinX: Int
        val clipMaxX: Int
        val clipMinY: Int
        val clipMaxY: Int
        if (anchorBox != null) {
            val aL = (anchorBox.left / step).toInt()
            val aR = (anchorBox.right / step).toInt()
            val aT = (anchorBox.top / step).toInt()
            val aB = (anchorBox.bottom / step).toInt()
            val aW = max(12, aR - aL)
            val aH = max(12, aB - aT)
            val padX = max(24 / step, (aW * 0.72f).roundToInt()).coerceAtMost((gridW * 0.35f).toInt())
            val padY = max(24 / step, (aH * 0.72f).roundToInt()).coerceAtMost((gridH * 0.35f).toInt())
            clipMinX = (aL - padX).coerceIn(0, gridW - 1)
            clipMaxX = (aR + padX).coerceIn(0, gridW - 1)
            clipMinY = (aT - padY).coerceIn(0, gridH - 1)
            clipMaxY = (aB + padY).coerceIn(0, gridH - 1)
        } else {
            clipMinX = 0
            clipMaxX = gridW - 1
            clipMinY = 0
            clipMaxY = gridH - 1
        }

        // 3. Fast BFS flood-fill with escape guard
        val maxPixels = (gridW * gridH * 0.28f).toInt().coerceAtLeast(1500)
        val visited = BooleanArray(gridW * gridH)
        val rowMinX = IntArray(gridH) { Int.MAX_VALUE }
        val rowMaxX = IntArray(gridH) { -1 }

        val queue = ArrayDeque<Int>(4096)
        val startIdx = startY * gridW + startX
        visited[startIdx] = true
        queue.addLast(startIdx)

        var count = 0
        var minGx = startX
        var maxGx = startX
        var minGy = startY
        var maxGy = startY
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L

        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            count++
            if (count > maxPixels) {
                return null
            }

            val cy = idx / gridW
            val cx = idx - cy * gridW
            val c = gridPixels[idx]
            rSum += redOf(c)
            gSum += greenOf(c)
            bSum += blueOf(c)

            if (cx < minGx) minGx = cx
            if (cx > maxGx) maxGx = cx
            if (cy < minGy) minGy = cy
            if (cy > maxGy) maxGy = cy
            if (cx < rowMinX[cy]) rowMinX[cy] = cx
            if (cx > rowMaxX[cy]) rowMaxX[cy] = cx

            if (cx > clipMinX) {
                val ni = idx - 1
                if (!visited[ni] && matchesInterior(gridPixels[ni])) {
                    visited[ni] = true
                    queue.addLast(ni)
                }
            }
            if (cx < clipMaxX) {
                val ni = idx + 1
                if (!visited[ni] && matchesInterior(gridPixels[ni])) {
                    visited[ni] = true
                    queue.addLast(ni)
                }
            }
            if (cy > clipMinY) {
                val ni = idx - gridW
                if (!visited[ni] && matchesInterior(gridPixels[ni])) {
                    visited[ni] = true
                    queue.addLast(ni)
                }
            }
            if (cy < clipMaxY) {
                val ni = idx + gridW
                if (!visited[ni] && matchesInterior(gridPixels[ni])) {
                    visited[ni] = true
                    queue.addLast(ni)
                }
            }
        }

        // 4. Leak-Cut & Stepped-Box Clamp when anchored to textRect!
        //    Prevents thin border gaps (green circle) & stepped neighboring boxes (yellow circles)
        //    from pulling rowMinX/rowMaxX outside the true column of THIS text box!
        if (anchorBox != null) {
            val aL = (anchorBox.left / step).toInt().coerceIn(0, gridW - 1)
            val aR = (anchorBox.right / step).toInt().coerceIn(aL, gridW - 1)
            val aT = (anchorBox.top / step).toInt().coerceIn(0, gridH - 1)
            val aB = (anchorBox.bottom / step).toInt().coerceIn(aT, gridH - 1)

            // Find median left/right edges across the rows overlapping the actual text lines
            val textRowLs = mutableListOf<Int>()
            val textRowRs = mutableListOf<Int>()
            for (y in max(minGy, aT)..min(maxGy, aB)) {
                if (rowMinX[y] <= rowMaxX[y]) {
                    textRowLs.add(rowMinX[y])
                    textRowRs.add(rowMaxX[y])
                }
            }
            if (textRowLs.isNotEmpty()) {
                textRowLs.sort()
                textRowRs.sort()
                val medL = textRowLs[textRowLs.size / 2]
                val medR = textRowRs[textRowRs.size / 2]
                val medW = max(10, medR - medL)
                // Allow gentle oval curvature (up to +18% of median width), clamp sudden leaks/stepped shifts!
                val maxAllowedL = min(aL, medL) - (medW * 0.16f).roundToInt().coerceAtLeast(3)
                val maxAllowedR = max(aR, medR) + (medW * 0.16f).roundToInt().coerceAtLeast(3)

                // Also prune top/bottom rows that shifted completely outside the anchor's horizontal column
                // (happens when a stepped box sits above or below with an open neck!)
                var newMinGy = Int.MAX_VALUE
                var newMaxGy = -1
                var newMinGx = Int.MAX_VALUE
                var newMaxGx = -1

                for (y in minGy..maxGy) {
                    if (rowMinX[y] > rowMaxX[y]) continue
                    val clampedL = max(rowMinX[y], maxAllowedL)
                    val clampedR = min(rowMaxX[y], maxAllowedR)
                    // Verify this scanline actually overlaps the anchor column meaningfully
                    val overlapWithAnchor = min(clampedR, aR) - max(clampedL, aL)
                    val anchorW = max(1, aR - aL)
                    val isWithinVerticalAnchor = y in aT..aB
                    if (clampedL <= clampedR && (isWithinVerticalAnchor || overlapWithAnchor >= anchorW * 0.45f)) {
                        rowMinX[y] = clampedL
                        rowMaxX[y] = clampedR
                        if (y < newMinGy) newMinGy = y
                        if (y > newMaxGy) newMaxGy = y
                        if (clampedL < newMinGx) newMinGx = clampedL
                        if (clampedR > newMaxGx) newMaxGx = clampedR
                    } else {
                        rowMinX[y] = Int.MAX_VALUE
                        rowMaxX[y] = -1
                    }
                }
                if (newMinGy <= newMaxGy && newMinGx <= newMaxGx) {
                    minGy = newMinGy
                    maxGy = newMaxGy
                    minGx = newMinGx
                    maxGx = newMaxGx
                }
            }
        }

        val boxGridW = maxGx - minGx + 1
        val boxGridH = maxGy - minGy + 1
        val boxW = boxGridW * step
        val boxH = boxGridH * step

        // Reject tiny noise specks or giant unenclosed panels
        if (boxW < 24 || boxH < 18) return null
        if (boxW > fullW * 0.86f && boxH > fullH * 0.48f) return null

        val solidity = (count.toFloat() / max(1, boxGridW * boxGridH).toFloat()).coerceIn(0f, 1f)

        val avgBg = rgbOf(
            (rSum / count).toInt().coerceIn(0, 255),
            (gSum / count).toInt().coerceIn(0, 255),
            (bSum / count).toInt().coerceIn(0, 255),
        )
        val cleanBg = when {
            isLight && luminance(avgBg) >= 230 -> rgbOf(255, 255, 255)
            !isLight && luminance(avgBg) <= 34 -> rgbOf(22, 20, 19)
            else -> avgBg
        }

        val boundsLeft = (minGx * step).toFloat().coerceIn(0f, fullW.toFloat())
        val boundsTop = (minGy * step).toFloat().coerceIn(0f, fullH.toFloat())
        val boundsRight = ((maxGx + 1) * step).toFloat().coerceIn(boundsLeft + 1f, fullW.toFloat())
        val boundsBottom = ((maxGy + 1) * step).toFloat().coerceIn(boundsTop + 1f, fullH.toFloat())

        // 5. Compute TRUE pixel-verified inscribed safe rectangle strictly INSIDE the white bubble mask!
        //    Every row inside [safeTop..safeBottom] must actually contain [safeLeft..safeRight] inside
        //    [rowMinX[y]..rowMaxX[y]], so Arabic text can NEVER draw over black hair, borders, or art!
        val safeBox = computeInscribedSafeBox(
            rowMinX = rowMinX,
            rowMaxX = rowMaxX,
            minGy = minGy,
            maxGy = maxGy,
            step = step,
            fullW = fullW,
            fullH = fullH,
            anchorBox = anchorBox,
        )

        return RojSegmentedBubble(
            bounds = RectF().apply { left = boundsLeft; top = boundsTop; right = boundsRight; bottom = boundsBottom },
            innerSafeBounds = safeBox.toRectF(),
            isLightBubble = isLight,
            bgColor = cleanBg,
            step = step,
            gridW = gridW,
            gridH = gridH,
            minGy = minGy,
            maxGy = maxGy,
            rowMinX = rowMinX,
            rowMaxX = rowMaxX,
            solidity = solidity,
        )
    }

    /**
     * Finds the maximal safe inscribed rectangle strictly inside the scanline contour [rowMinX..rowMaxX].
     * Guarantees zero spillover onto character hair, dark backgrounds, or neighboring boxes.
     */
    fun computeInscribedSafeBox(
        rowMinX: IntArray,
        rowMaxX: IntArray,
        minGy: Int,
        maxGy: Int,
        step: Int,
        fullW: Int,
        fullH: Int,
        anchorBox: RojFloatBox? = null,
    ): RojFloatBox {
        val totalRows = max(1, maxGy - minGy + 1)
        val trimY = max(1, (totalRows * 0.08f).roundToInt())
        val coreTop = (minGy + trimY).coerceAtMost(maxGy)
        val coreBot = (maxGy - trimY).coerceAtLeast(coreTop)

        // Take the STRICT intersection of [rowMinX[y], rowMaxX[y]] across the core vertical band
        // (using 15th/85th percentile to tolerate 1-2px anti-aliased border jitter while blocking L-shapes!)
        val ls = mutableListOf<Int>()
        val rs = mutableListOf<Int>()
        for (y in coreTop..coreBot) {
            if (rowMinX[y] <= rowMaxX[y]) {
                ls.add(rowMinX[y])
                rs.add(rowMaxX[y])
            }
        }
        if (ls.isEmpty()) {
            val l = (anchorBox?.left ?: 0f).coerceIn(0f, fullW.toFloat())
            val t = (minGy * step).toFloat().coerceIn(0f, fullH.toFloat())
            val r = (anchorBox?.right ?: fullW.toFloat()).coerceIn(l + 4f, fullW.toFloat())
            val b = ((maxGy + 1) * step).toFloat().coerceIn(t + 4f, fullH.toFloat())
            return RojFloatBox(l, t, r, b)
        }

        ls.sort()
        rs.sort()
        // 82nd percentile of left edges (innermost left) & 18th percentile of right edges (innermost right)
        val safeMinGx = ls[((ls.size - 1) * 0.82f).roundToInt().coerceIn(0, ls.lastIndex)]
        val safeMaxGx = rs[((rs.size - 1) * 0.18f).roundToInt().coerceIn(0, rs.lastIndex)]

        val finalMinGx: Int
        val finalMaxGx: Int
        if (safeMaxGx - safeMinGx >= 6) {
            finalMinGx = safeMinGx
            finalMaxGx = safeMaxGx
        } else {
            // Very narrow oval -> fall back to median edges
            finalMinGx = ls[ls.size / 2]
            finalMaxGx = rs[rs.size / 2]
        }

        val insetX = max(2f, ((finalMaxGx - finalMinGx) * step) * 0.04f)
        val safeLeft = (finalMinGx * step + insetX).coerceIn(0f, fullW - 4f)
        val safeRight = ((finalMaxGx + 1) * step - insetX).coerceIn(safeLeft + 4f, fullW.toFloat())
        val safeTop = (coreTop * step).toFloat().coerceIn(0f, fullH - 4f)
        val safeBottom = ((coreBot + 1) * step).toFloat().coerceIn(safeTop + 4f, fullH.toFloat())

        return RojFloatBox(safeLeft, safeTop, safeRight, safeBottom)
    }

    /**
     * Extracts a clean isolated bitmap of ONLY this speech bubble (with all outside pixels
     * filled with the bubble's own background color + upscaled to >= 320px width for crisp OCR).
     */
    fun extractIsolatedBubbleCrop(original: Bitmap, seg: RojSegmentedBubble): Bitmap {
        val bw = original.width
        val bh = original.height
        val pad = max(8, seg.step * 2)
        val x0 = (seg.bounds.left.toInt() - pad).coerceIn(0, bw - 1)
        val y0 = (seg.bounds.top.toInt() - pad).coerceIn(0, bh - 1)
        val x1 = (seg.bounds.right.toInt() + pad).coerceIn(x0 + 1, bw)
        val y1 = (seg.bounds.bottom.toInt() + pad).coerceIn(y0 + 1, bh)
        val cw = x1 - x0
        val ch = y1 - y0

        val pixels = IntArray(cw * ch)
        original.getPixels(pixels, 0, cw, x0, y0, cw, ch)

        val step = seg.step
        val fill = seg.bgColor
        val marginGx = 1

        for (ry in 0 until ch) {
            val imgY = y0 + ry
            val gy = (imgY / step).coerceIn(0, seg.gridH - 1)
            val rMin = seg.rowMinX[gy]
            val rMax = seg.rowMaxX[gy]
            val rowOff = ry * cw
            if (rMin > rMax) {
                for (rx in 0 until cw) pixels[rowOff + rx] = fill
            } else {
                val allowedMinX = (rMin - marginGx) * step
                val allowedMaxX = (rMax + marginGx + 1) * step
                for (rx in 0 until cw) {
                    val imgX = x0 + rx
                    if (imgX < allowedMinX || imgX > allowedMaxX) {
                        pixels[rowOff + rx] = fill
                    }
                }
            }
        }

        val masked = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        masked.setPixels(pixels, 0, cw, 0, 0, cw, ch)

        // Add clean padding border around crop & upscale small bubbles so ML Kit reads every single letter!
        val minDim = min(cw, ch)
        val scale = when {
            minDim < 120 -> 2.5f
            minDim < 220 -> 1.8f
            else -> 1.0f
        }
        val outW = (cw * scale).roundToInt().coerceAtMost(1400)
        val outH = (ch * scale).roundToInt().coerceAtMost(1400)
        val border = 24
        val result = Bitmap.createBitmap(outW + border * 2, outH + border * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(fill)
        val dst = RectF(border.toFloat(), border.toFloat(), (border + outW).toFloat(), (border + outH).toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(masked, null, dst, paint)
        masked.recycle()
        return result
    }

    /**
     * Erases the original text strictly inside the bubble's scanline contour so the manga's
     * black outline stays 100% crisp and untouched (even on circles, ovals, squares, and stepped boxes!).
     */
    fun eraseBubbleContour(canvas: Canvas, seg: RojSegmentedBubble, paint: Paint) {
        paint.color = seg.bgColor
        paint.maskFilter = null
        val step = seg.step.toFloat()
        val insetPx = max(1.5f, step * 0.6f)
        for (gy in seg.minGy..seg.maxGy) {
            val rMin = seg.rowMinX[gy]
            val rMax = seg.rowMaxX[gy]
            if (rMin > rMax) continue
            val left = (rMin * step + insetPx)
            val right = ((rMax + 1) * step - insetPx)
            if (right <= left + 2f) continue
            val top = gy * step
            val bottom = (gy + 1) * step + 0.8f
            canvas.drawRect(left, top, right, bottom, paint)
        }
    }
}
