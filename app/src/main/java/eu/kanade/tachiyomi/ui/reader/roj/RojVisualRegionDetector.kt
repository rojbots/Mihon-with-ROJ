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
 * ROJ Vision — Decoupled Visual Text Region Detector & Escalation Preprocessor (v7.0.0).
 *
 * Solves cases where a single OCR pass misses difficult manga text:
 * - Solid black boxes with white text (polarity inversion).
 * - Low-contrast / grey / shaded / blurry text (percentile contrast normalization + unsharp boost).
 * - Stylized SFX, tiny side notes, or floating text over artwork missed by primary OCR.
 *
 * All core geometry & pixel algorithms operate on pure IntArray buffers (100% JVM-testable).
 */
object RojVisualRegionDetector {

    private fun redOf(c: Int): Int = (c ushr 16) and 0xFF
    private fun greenOf(c: Int): Int = (c ushr 8) and 0xFF
    private fun blueOf(c: Int): Int = c and 0xFF
    private fun rgbOf(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    private fun lum(c: Int): Int = (redOf(c) * 299 + greenOf(c) * 587 + blueOf(c) * 114) / 1000

    /**
     * Detects candidate text-like regions purely from visual stroke-edge density and local contrast
     * (completely decoupled from ML Kit) and returns boxes that do NOT overlap [existingBoxes].
     *
     * Designed specifically to catch:
     * - Dark/black narration boxes with white lettering.
     * - Isolated floating text / SFX missed by the first OCR pass.
     */
    fun findMissedVisualRegions(
        pixels: IntArray,
        imgW: Int,
        imgH: Int,
        existingBoxes: List<RojFloatBox>,
        maxCandidates: Int = 6,
    ): List<RojFloatBox> {
        if (imgW < 24 || imgH < 24 || pixels.size < imgW * imgH) return emptyList()

        // Block-based stroke-density grid (each cell = 8x8 pixels)
        val cell = max(4, min(12, min(imgW, imgH) / 48))
        val gw = max(1, imgW / cell)
        val gh = max(1, imgH / cell)

        val cellActive = BooleanArray(gw * gh)
        val cellDarkBg = BooleanArray(gw * gh)

        for (gy in 0 until gh) {
            val y0 = gy * cell
            val y1 = min(imgH - 1, y0 + cell - 1)
            for (gx in 0 until gw) {
                val x0 = gx * cell
                val x1 = min(imgW - 1, x0 + cell - 1)
                var sumLum = 0
                var edgeCount = 0
                var count = 0
                var darkPx = 0
                var brightPx = 0

                for (y in y0..y1) {
                    val row = y * imgW
                    for (x in x0..x1) {
                        val l = lum(pixels[row + x])
                        sumLum += l
                        count++
                        if (l < 70) darkPx++ else if (l > 195) brightPx++
                        if (x < x1) {
                            val lr = lum(pixels[row + x + 1])
                            if (abs(l - lr) >= 58) edgeCount++
                        }
                        if (y < y1) {
                            val ld = lum(pixels[row + imgW + x])
                            if (abs(l - ld) >= 58) edgeCount++
                        }
                    }
                }
                if (count == 0) continue
                val meanLum = sumLum / count
                val edgeDensity = edgeCount.toFloat() / (count * 2f)
                val darkRatio = darkPx.toFloat() / count
                val brightRatio = brightPx.toFloat() / count

                // Text signature: crisp high-contrast transitions + bimodal ink/background mix
                val isTextLike = edgeDensity in 0.10f..0.62f &&
                    ((darkRatio >= 0.08f && brightRatio >= 0.22f) || (brightRatio >= 0.08f && darkRatio >= 0.22f))
                val idx = gy * gw + gx
                cellActive[idx] = isTextLike
                cellDarkBg[idx] = meanLum < 95 && brightRatio >= 0.07f
            }
        }

        // Connected components on active cells (8-connected, bridged across 1-cell gaps for word spacing)
        val visited = BooleanArray(gw * gh)
        val candidates = mutableListOf<Pair<RojFloatBox, Float>>()
        val queue = ArrayDeque<Int>()

        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                val start = gy * gw + gx
                if (!cellActive[start] || visited[start]) continue

                visited[start] = true
                queue.add(start)
                var minGx = gx
                var maxGx = gx
                var minGy = gy
                var maxGy = gy
                var activeCount = 0
                var darkBgCount = 0

                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    val cx = cur % gw
                    val cy = cur / gw
                    activeCount++
                    if (cellDarkBg[cur]) darkBgCount++
                    if (cx < minGx) minGx = cx
                    if (cx > maxGx) maxGx = cx
                    if (cy < minGy) minGy = cy
                    if (cy > maxGy) maxGy = cy

                    for (dy in -1..1) {
                        val ny = cy + dy
                        if (ny < 0 || ny >= gh) continue
                        for (dx in -1..1) {
                            val nx = cx + dx
                            if (nx < 0 || nx >= gw) continue
                            val nIdx = ny * gw + nx
                            if (cellActive[nIdx] && !visited[nIdx]) {
                                visited[nIdx] = true
                                queue.add(nIdx)
                            }
                        }
                    }
                }

                // Filter out tiny speckle noise and giant full-page artwork panels
                val boxW = (maxGx - minGx + 1) * cell
                val boxH = (maxGy - minGy + 1) * cell
                val areaRatio = (boxW.toFloat() * boxH.toFloat()) / (imgW.toFloat() * imgH.toFloat())
                val fillRatio = activeCount.toFloat() / max(1, (maxGx - minGx + 1) * (maxGy - minGy + 1))

                if (activeCount < 3) continue
                if (boxW < 18 || boxH < 12) continue
                if (areaRatio > 0.35f) continue
                if (fillRatio < 0.28f) continue

                val pad = cell.toFloat()
                val box = RojFloatBox(
                    left = max(0f, minGx * cell - pad),
                    top = max(0f, minGy * cell - pad),
                    right = min(imgW.toFloat(), (maxGx + 1) * cell + pad),
                    bottom = min(imgH.toFloat(), (maxGy + 1) * cell + pad),
                )

                // Skip if already covered by an existing ML Kit detection
                val alreadyCovered = existingBoxes.any { eb ->
                    val ix0 = max(eb.left, box.left)
                    val iy0 = max(eb.top, box.top)
                    val ix1 = min(eb.right, box.right)
                    val iy1 = min(eb.bottom, box.bottom)
                    if (ix1 <= ix0 || iy1 <= iy0) return@any false
                    val inter = (ix1 - ix0) * (iy1 - iy0)
                    val minArea = min(eb.width * eb.height, box.width * box.height).coerceAtLeast(1f)
                    inter / minArea >= 0.35f
                }
                if (alreadyCovered) continue

                // Prioritize dark-background regions (white-on-black bubbles) & compact high-fill text blocks
                val darkBonus = if (darkBgCount >= activeCount * 0.40f) 0.50f else 0f
                val priority = fillRatio + darkBonus
                candidates.add(box to priority)
            }
        }

        return candidates
            .sortedByDescending { it.second }
            .take(maxCandidates)
            .map { it.first }
    }

    /**
     * Checks whether a pixel region has a dark background with lighter lettering (white-on-black box).
     */
    fun isDarkBackgroundRegion(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return false
        var dark = 0
        var bright = 0
        val step = max(1, pixels.size / 400)
        var i = 0
        var total = 0
        while (i < pixels.size) {
            val l = lum(pixels[i])
            if (l < 85) dark++ else if (l > 175) bright++
            total++
            i += step
        }
        return total > 0 && dark.toFloat() / total >= 0.50f && bright.toFloat() / total >= 0.04f
    }

    /**
     * Pure-JVM contrast normalization + optional polarity inversion for difficult OCR crops.
     * Stretches 2nd..98th luminance percentiles to [0..255] and inverts dark-background boxes
     * into crisp dark-ink-on-white so both ML Kit and Tesseract read them reliably.
     */
    fun enhancePixelsForOcr(
        pixels: IntArray,
        forceInvert: Boolean? = null,
    ): IntArray {
        if (pixels.isEmpty()) return IntArray(0)
        val hist = IntArray(256)
        val lums = IntArray(pixels.size)
        for (i in pixels.indices) {
            val l = lum(pixels[i]).coerceIn(0, 255)
            lums[i] = l
            hist[l]++
        }

        val lowTarget = (pixels.size * 0.02f).roundToInt()
        val highTarget = (pixels.size * 0.98f).roundToInt()
        var acc = 0
        var pLow = 0
        var pHigh = 255
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= lowTarget) {
                pLow = v
                break
            }
        }
        acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= highTarget) {
                pHigh = v
                break
            }
        }
        val span = max(16, pHigh - pLow)
        val shouldInvert = forceInvert ?: isDarkBackgroundRegion(pixels)

        val out = IntArray(pixels.size)
        for (i in pixels.indices) {
            var stretched = ((lums[i] - pLow) * 255) / span
            stretched = stretched.coerceIn(0, 255)
            if (shouldInvert) stretched = 255 - stretched
            // Gentle S-curve contrast boost around midtones to crisp up blurry/anti-aliased text
            val boosted = when {
                stretched < 95 -> max(0, (stretched * 0.80f).roundToInt())
                stretched > 165 -> min(255, 165 + ((stretched - 165) * 1.15f).roundToInt())
                else -> stretched
            }
            out[i] = rgbOf(boosted, boosted, boosted)
        }
        return out
    }

    /**
     * Extracts an upscaled, contrast-normalized (and auto-inverted if dark-bg) Bitmap crop
     * for smart OCR escalation on difficult or missed regions. Caller MUST recycle returned Bitmap!
     */
    fun prepareEscalatedCrop(
        source: Bitmap,
        box: RojFloatBox,
        forceInvert: Boolean? = null,
    ): Bitmap? {
        val bw = source.width
        val bh = source.height
        val x0 = box.left.roundToInt().coerceIn(0, max(0, bw - 1))
        val y0 = box.top.roundToInt().coerceIn(0, max(0, bh - 1))
        val x1 = box.right.roundToInt().coerceIn(x0 + 1, bw)
        val y1 = box.bottom.roundToInt().coerceIn(y0 + 1, bh)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 8 || ch < 8) return null

        val pixels = IntArray(cw * ch)
        source.getPixels(pixels, 0, cw, x0, y0, cw, ch)
        val enhanced = enhancePixelsForOcr(pixels, forceInvert)

        val baseBmp = Bitmap.createBitmap(enhanced, cw, ch, Bitmap.Config.ARGB_8888)
        val scale = when {
            min(cw, ch) < 80 -> 2.4f
            min(cw, ch) < 180 -> 1.8f
            else -> 1.35f
        }
        val upW = (cw * scale).roundToInt().coerceIn(cw, max(cw, 1200))
        val upH = (ch * scale).roundToInt().coerceIn(ch, max(ch, 1200))
        if (upW == cw && upH == ch) return baseBmp

        val scaled = Bitmap.createBitmap(upW, upH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(scaled)
            canvas.drawBitmap(baseBmp, null, RectF(0f, 0f, upW.toFloat(), upH.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        } finally {
            baseBmp.recycle()
        }
        return scaled
    }
}
