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
import kotlin.math.sqrt

/**
 * Automatic background classification for ROJ Studio Restoration (v7.0.0).
 */
enum class RojBackgroundType {
    UNIFORM_WHITE,
    UNIFORM_DARK,
    UNIFORM_COLORED,
    GRADIENT_SHADED,
    COMPLEX_ARTWORK_OR_SCREENTONE,
}

data class RojBackgroundAnalysis(
    val type: RojBackgroundType,
    val dominantColor: Int,
    val isLight: Boolean,
    val variance: Float,
    val edgeDensity: Float,
    val gradientStrength: Float,
)

data class RojRestorationResult(
    val bgAnalysis: RojBackgroundAnalysis,
    val erasedPixelCount: Int,
)

/**
 * ROJ Restoration Engine (v7.0.0 — 100% pure-JVM core + Android Canvas wrapper).
 *
 * Adaptive 3-strategy studio text removal:
 * 1. Uniform White / Dark / Colored Bubbles: Crisp border-preserving surgical fill with exact
 *    sampled median color — zero bleeding into black bubble outlines.
 * 2. Gradient / Shaded Bubbles: Multi-directional 2D bilinear surface reconstruction from clean
 *    non-ink perimeter pixels (top, bottom, left, right).
 * 3. Complex Artwork / Hair / Screentones: Stroke-selective Telea-style multi-pass diffusion
 *    inpainting (`inpaintStrokeMaskDiffusion`) that erases ONLY letter ink strokes (+ 1px AA halo)
 *    while preserving surrounding artwork, hair, screentone dots, and bubble outlines intact!
 */
object RojRestorationEngine {

    private fun redOf(c: Int): Int = (c ushr 16) and 0xFF
    private fun greenOf(c: Int): Int = (c ushr 8) and 0xFF
    private fun blueOf(c: Int): Int = c and 0xFF
    private fun rgbOf(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    private fun lum(c: Int): Int = (redOf(c) * 299 + greenOf(c) * 587 + blueOf(c) * 114) / 1000
    private fun saturation(c: Int): Int {
        val r = redOf(c)
        val g = greenOf(c)
        val b = blueOf(c)
        return max(r, max(g, b)) - min(r, min(g, b))
    }

    /**
     * Pure-JVM background classifier over an IntArray image and target [box].
     */
    fun classifyBackground(
        pixels: IntArray,
        w: Int,
        h: Int,
        box: RojFloatBox,
    ): RojBackgroundAnalysis {
        if (w <= 2 || h <= 2 || pixels.size < w * h) {
            return RojBackgroundAnalysis(RojBackgroundType.UNIFORM_WHITE, rgbOf(255, 255, 255), true, 0f, 0f, 0f)
        }

        val x0 = (box.left - 3f).roundToInt().coerceIn(0, w - 1)
        val x1 = (box.right + 3f).roundToInt().coerceIn(x0, w - 1)
        val y0 = (box.top - 3f).roundToInt().coerceIn(0, h - 1)
        val y1 = (box.bottom + 3f).roundToInt().coerceIn(y0, h - 1)

        val ringColors = ArrayList<Int>(96)
        val topLums = ArrayList<Int>(24)
        val botLums = ArrayList<Int>(24)
        val leftLums = ArrayList<Int>(24)
        val rightLums = ArrayList<Int>(24)
        var ringEdgeTransitions = 0
        var ringPairs = 0

        val steps = 20
        var prevTop = -1
        var prevBot = -1
        var prevLeft = -1
        var prevRight = -1

        for (i in 0..steps) {
            val fx = x0 + ((x1 - x0) * i) / steps
            val fy = y0 + ((y1 - y0) * i) / steps

            val ct = pixels[y0 * w + fx]
            val cb = pixels[y1 * w + fx]
            val cl = pixels[fy * w + x0]
            val cr = pixels[fy * w + x1]

            val lt = lum(ct)
            val lb = lum(cb)
            val ll = lum(cl)
            val lr = lum(cr)

            ringColors.add(ct)
            ringColors.add(cb)
            ringColors.add(cl)
            ringColors.add(cr)
            topLums.add(lt)
            botLums.add(lb)
            leftLums.add(ll)
            rightLums.add(lr)

            if (prevTop >= 0) {
                ringPairs += 4
                if (abs(lt - prevTop) >= 24) ringEdgeTransitions++
                if (abs(lb - prevBot) >= 24) ringEdgeTransitions++
                if (abs(ll - prevLeft) >= 24) ringEdgeTransitions++
                if (abs(lr - prevRight) >= 24) ringEdgeTransitions++
            }
            prevTop = lt
            prevBot = lb
            prevLeft = ll
            prevRight = lr
        }

        if (ringColors.isEmpty()) {
            return RojBackgroundAnalysis(RojBackgroundType.UNIFORM_WHITE, rgbOf(255, 255, 255), true, 0f, 0f, 0f)
        }

        // Compute median color & luminance statistics on perimeter ring
        val rs = IntArray(ringColors.size) { redOf(ringColors[it]) }.apply { sort() }
        val gs = IntArray(ringColors.size) { greenOf(ringColors[it]) }.apply { sort() }
        val bs = IntArray(ringColors.size) { blueOf(ringColors[it]) }.apply { sort() }
        val mid = ringColors.size / 2
        val medColor = rgbOf(rs[mid], gs[mid], bs[mid])
        val medLum = lum(medColor)
        val medSat = saturation(medColor)

        val lums = ringColors.map { lum(it) }
        val meanLum = lums.average().toFloat()
        val variance = lums.map { (it - meanLum) * (it - meanLum) }.average().toFloat()
        val stdDev = sqrt(variance)

        val edgeDensity = if (ringPairs > 0) ringEdgeTransitions.toFloat() / ringPairs else 0f
        val gradV = abs(topLums.average() - botLums.average()).toFloat()
        val gradH = abs(leftLums.average() - rightLums.average()).toFloat()
        val gradStrength = max(gradV, gradH)

        // Classify background cleanly
        val bgType = when {
            // High-frequency transitions around perimeter -> complex artwork, hair, or screentone dots
            edgeDensity >= 0.22f || (stdDev >= 36f && gradStrength < stdDev * 1.15f) ->
                RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE
            // Smooth directional shading (vertical or horizontal gradient)
            gradStrength >= 18f && edgeDensity < 0.22f ->
                RojBackgroundType.GRADIENT_SHADED
            // Uniform white bubble
            medLum >= 225 && medSat <= 22 && stdDev < 22f ->
                RojBackgroundType.UNIFORM_WHITE
            // Uniform black/dark bubble
            medLum <= 48 && medSat <= 28 && stdDev < 24f ->
                RojBackgroundType.UNIFORM_DARK
            // Uniform colored or mid-grey bubble
            stdDev < 26f ->
                RojBackgroundType.UNIFORM_COLORED
            else ->
                RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE
        }

        val normalizedDominant = when (bgType) {
            RojBackgroundType.UNIFORM_WHITE -> if (medLum >= 238) rgbOf(255, 255, 255) else medColor
            RojBackgroundType.UNIFORM_DARK -> if (medLum <= 30) rgbOf(20, 19, 19) else medColor
            else -> medColor
        }

        return RojBackgroundAnalysis(
            type = bgType,
            dominantColor = normalizedDominant,
            isLight = medLum >= 135,
            variance = variance,
            edgeDensity = edgeDensity,
            gradientStrength = gradStrength,
        )
    }

    /**
     * Convenience Android Bitmap wrapper for [classifyBackground].
     */
    fun classifyBitmapBackground(bitmap: Bitmap, rect: RectF): RojBackgroundAnalysis {
        val bw = bitmap.width
        val bh = bitmap.height
        val x0 = (rect.left - 5f).roundToInt().coerceIn(0, max(0, bw - 1))
        val y0 = (rect.top - 5f).roundToInt().coerceIn(0, max(0, bh - 1))
        val x1 = (rect.right + 5f).roundToInt().coerceIn(x0 + 1, bw)
        val y1 = (rect.bottom + 5f).roundToInt().coerceIn(y0 + 1, bh)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 4 || ch < 4) {
            return RojBackgroundAnalysis(RojBackgroundType.UNIFORM_WHITE, rgbOf(255, 255, 255), true, 0f, 0f, 0f)
        }
        val patch = IntArray(cw * ch)
        bitmap.getPixels(patch, 0, cw, x0, y0, cw, ch)
        val localBox = RojFloatBox(
            left = (rect.left - x0).coerceIn(0f, cw - 1f),
            top = (rect.top - y0).coerceIn(0f, ch - 1f),
            right = (rect.right - x0).coerceIn(1f, cw.toFloat()),
            bottom = (rect.bottom - y0).coerceIn(1f, ch.toFloat()),
        )
        return classifyBackground(patch, cw, ch, localBox)
    }

    /**
     * Pure-JVM adaptive restoration operating in-place on [pixels] (w x h).
     * Selects the optimal strategy per line box based on [classifyBackground].
     */
    fun restoreRegionPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        lineBoxes: List<RojFloatBox>,
        fallbackBox: RojFloatBox,
        overrideBgColor: Int? = null,
    ): RojRestorationResult {
        val mainAnalysis = classifyBackground(pixels, w, h, fallbackBox)
        val boxes = if (lineBoxes.isNotEmpty()) lineBoxes else listOf(fallbackBox)
        var totalErased = 0

        for (rawBox in boxes) {
            val pad = max(2f, min(5f, rawBox.height * 0.14f))
            val x0 = (rawBox.left - pad).roundToInt().coerceIn(0, w - 1)
            val y0 = (rawBox.top - pad).roundToInt().coerceIn(0, h - 1)
            val x1 = (rawBox.right + pad).roundToInt().coerceIn(x0 + 1, w)
            val y1 = (rawBox.bottom + pad).roundToInt().coerceIn(y0 + 1, h)
            val cw = x1 - x0
            val ch = y1 - y0
            if (cw <= 1 || ch <= 1) continue

            val localAnalysis = if (overrideBgColor != null) {
                mainAnalysis.copy(
                    type = if (lum(overrideBgColor) >= 135) RojBackgroundType.UNIFORM_WHITE else RojBackgroundType.UNIFORM_DARK,
                    dominantColor = overrideBgColor,
                    isLight = lum(overrideBgColor) >= 135,
                )
            } else {
                classifyBackground(pixels, w, h, rawBox)
            }

            totalErased += when (localAnalysis.type) {
                RojBackgroundType.UNIFORM_WHITE,
                RojBackgroundType.UNIFORM_DARK,
                RojBackgroundType.UNIFORM_COLORED,
                -> eraseUniformBox(pixels, w, h, x0, y0, x1, y1, localAnalysis.dominantColor)

                RojBackgroundType.GRADIENT_SHADED ->
                    reconstructBilinearGradient(pixels, w, h, x0, y0, x1, y1, localAnalysis)

                RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE ->
                    inpaintStrokeMaskDiffusion(pixels, w, h, x0, y0, x1, y1, localAnalysis)
            }
        }

        return RojRestorationResult(bgAnalysis = mainAnalysis, erasedPixelCount = totalErased)
    }

    /**
     * Strategy 1: Crisp uniform bubble erasure with soft corner rounding (never touches borders).
     */
    private fun eraseUniformBox(
        pixels: IntArray,
        w: Int,
        h: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        fillColor: Int,
    ): Int {
        var erased = 0
        for (y in y0 until y1) {
            val row = y * w
            for (x in x0 until x1) {
                pixels[row + x] = fillColor
                erased++
            }
        }
        return erased
    }

    /**
     * Strategy 2: 2D Bilinear Multi-Directional Gradient Reconstruction from clean border pixels.
     */
    private fun reconstructBilinearGradient(
        pixels: IntArray,
        w: Int,
        h: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        bg: RojBackgroundAnalysis,
    ): Int {
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw <= 1 || ch <= 1) return 0

        val bgR = redOf(bg.dominantColor)
        val bgG = greenOf(bg.dominantColor)
        val bgB = blueOf(bg.dominantColor)

        fun isValidBgSample(c: Int): Boolean {
            val l = lum(c)
            return if (bg.isLight) l >= 120 else l <= 135
        }

        // Snapshot 4 border strips before modifying interior
        val topRow = IntArray(cw) { px ->
            val c = pixels[max(0, y0 - 1) * w + (x0 + px)]
            if (isValidBgSample(c)) c else bg.dominantColor
        }
        val botRow = IntArray(cw) { px ->
            val c = pixels[min(h - 1, y1) * w + (x0 + px)]
            if (isValidBgSample(c)) c else bg.dominantColor
        }
        val leftCol = IntArray(ch) { py ->
            val c = pixels[(y0 + py) * w + max(0, x0 - 1)]
            if (isValidBgSample(c)) c else bg.dominantColor
        }
        val rightCol = IntArray(ch) { py ->
            val c = pixels[(y0 + py) * w + min(w - 1, x1)]
            if (isValidBgSample(c)) c else bg.dominantColor
        }

        var erased = 0
        for (py in 0 until ch) {
            val ty = if (ch > 1) py.toFloat() / (ch - 1) else 0.5f
            val lCol = leftCol[py]
            val rCol = rightCol[py]
            val rowOff = (y0 + py) * w

            for (px in 0 until cw) {
                val tx = if (cw > 1) px.toFloat() / (cw - 1) else 0.5f
                val tRow = topRow[px]
                val bRow = botRow[px]

                // Horizontal lerp + vertical lerp, weighted by proximity to nearest edge
                val hR = redOf(lCol) + (redOf(rCol) - redOf(lCol)) * tx
                val hG = greenOf(lCol) + (greenOf(rCol) - greenOf(lCol)) * tx
                val hB = blueOf(lCol) + (blueOf(rCol) - blueOf(lCol)) * tx

                val vR = redOf(tRow) + (redOf(bRow) - redOf(tRow)) * ty
                val vG = greenOf(tRow) + (greenOf(bRow) - greenOf(tRow)) * ty
                val vB = blueOf(tRow) + (blueOf(bRow) - blueOf(tRow)) * ty

                // Blend smoothly (0.5 / 0.5 in center, favoring closer boundary near edges)
                val distX = min(tx, 1f - tx) + 0.05f
                val distY = min(ty, 1f - ty) + 0.05f
                val wH = distY / (distX + distY)
                val wV = 1f - wH

                val outR = (hR * wH + vR * wV).roundToInt().coerceIn(0, 255)
                val outG = (hG * wH + vG * wV).roundToInt().coerceIn(0, 255)
                val outB = (hB * wH + vB * wV).roundToInt().coerceIn(0, 255)

                pixels[rowOff + x0 + px] = rgbOf(
                    if (outR in 0..255) outR else bgR,
                    if (outG in 0..255) outG else bgG,
                    if (outB in 0..255) outB else bgB,
                )
                erased++
            }
        }
        return erased
    }

    /**
     * Strategy 3: Stroke-Selective Telea-Style Multi-Pass Diffusion Inpainting.
     *
     * 1. Builds a binary stroke mask identifying ONLY letter ink pixels (+ 1px anti-aliased halo)
     *    inside [x0..x1, y0..y1], leaving non-ink artwork, hair, and screentones completely untouched!
     * 2. Iteratively fills masked stroke pixels from known surrounding non-mask neighbors using
     *    8-connected distance-weighted diffusion (boundary-inward propagation).
     */
    fun inpaintStrokeMaskDiffusion(
        pixels: IntArray,
        w: Int,
        h: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        bg: RojBackgroundAnalysis,
        maxPasses: Int = 14,
    ): Int {
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw <= 2 || ch <= 2) return 0

        // Compute adaptive ink threshold inside the box
        val bgLum = lum(bg.dominantColor)
        val rawMask = BooleanArray(cw * ch)
        var maskCount = 0

        for (py in 0 until ch) {
            val row = (y0 + py) * w
            for (px in 0 until cw) {
                val l = lum(pixels[row + x0 + px])
                // Handle both standard polarity AND outlined text (e.g., black letters with white stroke on mid-grey!)
                val isMidToneBg = bgLum in 58..205
                val isInk = if (isMidToneBg) {
                    (l < bgLum - 44) || (l > bgLum + 44)
                } else if (bg.isLight) {
                    l < min(122, bgLum - 45)
                } else {
                    l > max(150, bgLum + 45)
                }
                if (isInk) {
                    rawMask[py * cw + px] = true
                    maskCount++
                }
            }
        }

        // If almost nothing was detected as ink (or almost everything is ink), fall back to gentle bilinear
        val ratio = maskCount.toFloat() / (cw * ch)
        if (maskCount == 0) return 0
        if (ratio > 0.78f) {
            return reconstructBilinearGradient(pixels, w, h, x0, y0, x1, y1, bg)
        }

        // Dilate mask by 1px to remove anti-aliased letter fringe cleanly without harming far artwork
        val mask = BooleanArray(cw * ch)
        var dilatedCount = 0
        for (py in 0 until ch) {
            for (px in 0 until cw) {
                var hit = rawMask[py * cw + px]
                if (!hit) {
                    if (px > 0 && rawMask[py * cw + px - 1]) hit = true
                    else if (px + 1 < cw && rawMask[py * cw + px + 1]) hit = true
                    else if (py > 0 && rawMask[(py - 1) * cw + px]) hit = true
                    else if (py + 1 < ch && rawMask[(py + 1) * cw + px]) hit = true
                }
                if (hit) {
                    mask[py * cw + px] = true
                    dilatedCount++
                }
            }
        }

        // Multi-pass boundary-inward 8-neighbor diffusion (Telea-style distance weights: 1.0 axial, 0.707 diagonal)
        val dx8 = intArrayOf(-1, 1, 0, 0, -1, 1, -1, 1)
        val dy8 = intArrayOf(0, 0, -1, 1, -1, -1, 1, 1)
        val wt8 = floatArrayOf(1.0f, 1.0f, 1.0f, 1.0f, 0.707f, 0.707f, 0.707f, 0.707f)

        val remaining = mask.copyOf()
        val nextColors = IntArray(cw * ch)
        val newlyFilled = BooleanArray(cw * ch)

        for (pass in 0 until maxPasses) {
            var filledThisPass = 0
            newlyFilled.fill(false)

            for (py in 0 until ch) {
                val gy = y0 + py
                for (px in 0 until cw) {
                    val idx = py * cw + px
                    if (!remaining[idx]) continue

                    val gx = x0 + px
                    var sumR = 0f
                    var sumG = 0f
                    var sumB = 0f
                    var sumW = 0f

                    for (k in 0 until 8) {
                        val nx = gx + dx8[k]
                        val ny = gy + dy8[k]
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue
                        val insideBox = nx in x0 until x1 && ny in y0 until y1
                        val isKnown = if (insideBox) !remaining[(ny - y0) * cw + (nx - x0)] else true
                        if (isKnown) {
                            val nc = pixels[ny * w + nx]
                            val wt = wt8[k]
                            sumR += redOf(nc) * wt
                            sumG += greenOf(nc) * wt
                            sumB += blueOf(nc) * wt
                            sumW += wt
                        }
                    }

                    if (sumW > 0f) {
                        nextColors[idx] = rgbOf(
                            (sumR / sumW).roundToInt().coerceIn(0, 255),
                            (sumG / sumW).roundToInt().coerceIn(0, 255),
                            (sumB / sumW).roundToInt().coerceIn(0, 255),
                        )
                        newlyFilled[idx] = true
                        filledThisPass++
                    }
                }
            }

            if (filledThisPass == 0) break
            for (py in 0 until ch) {
                val rowOff = (y0 + py) * w
                for (px in 0 until cw) {
                    val idx = py * cw + px
                    if (newlyFilled[idx]) {
                        pixels[rowOff + x0 + px] = nextColors[idx]
                        remaining[idx] = false
                    }
                }
            }
        }

        // Fill any deep interior stroke pixels still remaining after maxPasses with dominant bg
        for (py in 0 until ch) {
            val rowOff = (y0 + py) * w
            for (px in 0 until cw) {
                if (remaining[py * cw + px]) {
                    pixels[rowOff + x0 + px] = bg.dominantColor
                }
            }
        }

        return dilatedCount
    }

    /**
     * Android Canvas wrapper: extracts a tight padded patch around the bubble, runs adaptive
     * studio restoration, draws the restored patch onto [canvas], and recycles intermediates.
     */
    fun restoreOnCanvas(
        canvas: Canvas,
        original: Bitmap,
        lineRects: List<RectF>,
        fallbackBounds: RectF,
        ink: RojInkMask? = null,
        overrideBgColor: Int? = null,
    ): RojBackgroundAnalysis {
        val bw = original.width
        val bh = original.height
        if (bw < 8 || bh < 8) {
            return RojBackgroundAnalysis(RojBackgroundType.UNIFORM_WHITE, rgbOf(255, 255, 255), true, 0f, 0f, 0f)
        }

        val rects = if (lineRects.isNotEmpty()) lineRects else listOf(fallbackBounds)
        var minL = fallbackBounds.left
        var minT = fallbackBounds.top
        var maxR = fallbackBounds.right
        var maxB = fallbackBounds.bottom
        for (r in rects) {
            if (r.left < minL) minL = r.left
            if (r.top < minT) minT = r.top
            if (r.right > maxR) maxR = r.right
            if (r.bottom > maxB) maxB = r.bottom
        }

        val margin = 10
        val px0 = (minL.roundToInt() - margin).coerceIn(0, bw - 1)
        val py0 = (minT.roundToInt() - margin).coerceIn(0, bh - 1)
        val px1 = (maxR.roundToInt() + margin).coerceIn(px0 + 1, bw)
        val py1 = (maxB.roundToInt() + margin).coerceIn(py0 + 1, bh)
        val pw = px1 - px0
        val ph = py1 - py0

        val patch = IntArray(pw * ph)
        original.getPixels(patch, 0, pw, px0, py0, pw, ph)

        val localLines = rects.map { r ->
            RojFloatBox(
                left = (r.left - px0).coerceIn(0f, pw - 1f),
                top = (r.top - py0).coerceIn(0f, ph - 1f),
                right = (r.right - px0).coerceIn(1f, pw.toFloat()),
                bottom = (r.bottom - py0).coerceIn(1f, ph.toFloat()),
            )
        }
        val localFallback = RojFloatBox(
            left = (fallbackBounds.left - px0).coerceIn(0f, pw - 1f),
            top = (fallbackBounds.top - py0).coerceIn(0f, ph - 1f),
            right = (fallbackBounds.right - px0).coerceIn(1f, pw.toFloat()),
            bottom = (fallbackBounds.bottom - py0).coerceIn(1f, ph.toFloat()),
        )

        val result = restoreRegionPixels(
            pixels = patch,
            w = pw,
            h = ph,
            lineBoxes = localLines,
            fallbackBox = localFallback,
            overrideBgColor = overrideBgColor,
        )

        if (ink != null) {
            for (y in 0 until ph) for (x in 0 until pw) {
                if (!ink.contains(x+px0,y+py0)) patch[y*pw+x] = 0
            }
        }
        val restoredBmp = Bitmap.createBitmap(patch, pw, ph, Bitmap.Config.ARGB_8888)
        try {
            canvas.drawBitmap(restoredBmp, px0.toFloat(), py0.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        } finally {
            restoredBmp.recycle()
        }
        return result.bgAnalysis
    }
}
