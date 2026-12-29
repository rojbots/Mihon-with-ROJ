// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Pixel coordinates are always native page coordinates, never model-space. */
class RojInkMask private constructor(
    val left: Int, val top: Int, val width: Int, val height: Int,
    private val ink: BooleanArray,
) {
    fun contains(x: Int, y: Int): Boolean =
        x in left until left + width && y in top until top + height && ink[(y - top) * width + x - left]

    companion object {
        fun build(original: Bitmap, lines: List<RectF>, background: Int, detector: RojNeuralDetectionResult?, quality: String): RojInkMask? {
            if (lines.isEmpty()) return null
            val left = (lines.minOf { it.left }.toInt() - 6).coerceAtLeast(0)
            val top = (lines.minOf { it.top }.toInt() - 6).coerceAtLeast(0)
            val width = min(original.width, lines.maxOf { it.right }.toInt() + 7) - left
            val height = min(original.height, lines.maxOf { it.bottom }.toInt() + 7) - top
            if (width <= 0 || height <= 0 || width.toLong() * height > 5000000) return null
            val pixels = IntArray(width * height)
            original.getPixels(pixels, 0, width, left, top, width, height)
            val mask = BooleanArray(pixels.size)
            val protected = BooleanArray(pixels.size)
            fun lum(c: Int) = ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000
            val bg = lum(background)
            for (r in lines) {
                val x0 = max(0, r.left.toInt() - left - 2)
                val y0 = max(0, r.top.toInt() - top - 2)
                val x1 = min(width, r.right.toInt() - left + 3)
                val y1 = min(height, r.bottom.toInt() - top + 3)
                val start = BooleanArray((x1-x0).coerceAtLeast(0) * (y1-y0).coerceAtLeast(0))
                var count = 0
                for (y in y0 until y1) for (x in x0 until x1) {
                    val l = lum(pixels[y * width + x])
                    val positive = detector?.isTextStrokeAt((left+x).toFloat(), (top+y).toFloat(), 0.32f) == true
                    val contrast = if (bg > 185) bg - l else if (bg < 70) l - bg else abs(l-bg)
                    if (positive || contrast > if (quality == "fast") 55 else 38) {
                        start[(y-y0)*(x1-x0)+x-x0] = true
                        count++
                    }
                }
                if (count == 0) continue
                val radius = if (quality == "ultra" || quality == "studio") 2 else 1
                for (y in y0 until y1) for (x in x0 until x1) {
                    if (!start[(y-y0)*(x1-x0)+x-x0]) continue
                    val strong = detector?.isTextStrokeAt((left+x).toFloat(), (top+y).toFloat(), 0.55f) == true
                    if (!strong && quality != "fast") {
                        val l = lum(pixels[y * width + x])
                        // Preserve long lines passing through the OCR boundary.
                        val vertical = y0 > 0 && y1 < height && abs(lum(pixels[(y0-1)*width+x])-l) < 24 &&
                            abs(lum(pixels[y1*width+x])-l) < 24 && (y0 until y1 step 2).all { abs(lum(pixels[it*width+x])-l) < 32 }
                        val horizontal = x0 > 0 && x1 < width && abs(lum(pixels[y*width+x0-1])-l) < 24 &&
                            abs(lum(pixels[y*width+x1])-l) < 24 && (x0 until x1 step 2).all { abs(lum(pixels[y*width+it])-l) < 32 }
                        if (vertical || horizontal) { protected[y*width+x] = true; continue }
                    }
                    for (yy in max(y0,y-radius)..min(y1-1,y+radius)) for (xx in max(x0,x-radius)..min(x1-1,x+radius)) {
                        mask[yy*width+xx] = true
                    }
                }
            }
            for (i in mask.indices) if (protected[i]) mask[i] = false
            return RojInkMask(left, top, width, height, mask)
        }
    }
}
