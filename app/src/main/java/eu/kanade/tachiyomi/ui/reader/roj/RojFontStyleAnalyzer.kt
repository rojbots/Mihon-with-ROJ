// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class RojDetectedFontWeight {
    LIGHT,
    REGULAR,
    BOLD,
    SHOUT,
}

data class RojDetectedFontStyle(
    val isItalic: Boolean = false,
    val weight: RojDetectedFontWeight = RojDetectedFontWeight.REGULAR,
    val skewX: Float = 0f,
    val scaleBoost: Float = 1.0f,
)

/**
 * Analyzes original manga lettering inside a bubble crop to match the target Arabic typography:
 * - Detects slanted/italic lettering (thoughts, flashbacks, emphasis) -> applies Arabic oblique skew.
 * - Detects heavy/thick shout ink + exclamation punctuation -> applies Bold/Shout Arabic styling.
 * - Detects thin/delicate whisper ink -> applies Regular/Light Arabic styling.
 */
object RojFontStyleAnalyzer {

    private fun luminance(color: Int): Int =
        (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000

    /**
     * Pure-math classifier (JVM-testable) given measured ink density, slant ratio, and source text.
     */
    fun classifyFromMetrics(
        inkDensity: Float,
        slantRatio: Float,
        originalText: String,
    ): RojDetectedFontStyle {
        val trimmed = originalText.trim()
        val hasExclaim = trimmed.contains('!') || trimmed.contains('؟') || trimmed.contains("?!")
        val letters = trimmed.filter { it.isLetter() }
        val upperRatio = if (letters.isNotEmpty()) {
            letters.count { it.isUpperCase() }.toFloat() / letters.length
        } else {
            0f
        }

        val isItalic = abs(slantRatio) >= 0.14f
        val weight = when {
            inkDensity >= 0.27f || (inkDensity >= 0.21f && hasExclaim && upperRatio >= 0.7f) ->
                RojDetectedFontWeight.SHOUT
            inkDensity >= 0.16f ->
                RojDetectedFontWeight.BOLD
            inkDensity <= 0.085f ->
                RojDetectedFontWeight.LIGHT
            else ->
                RojDetectedFontWeight.REGULAR
        }

        val skew = if (isItalic) -0.22f else 0f
        val boost = when (weight) {
            RojDetectedFontWeight.SHOUT -> 1.12f
            RojDetectedFontWeight.BOLD -> 1.03f
            RojDetectedFontWeight.LIGHT -> 0.92f
            RojDetectedFontWeight.REGULAR -> 1.0f
        }
        return RojDetectedFontStyle(
            isItalic = isItalic,
            weight = weight,
            skewX = skew,
            scaleBoost = boost,
        )
    }

    fun analyze(
        bitmap: Bitmap,
        bounds: RectF,
        originalText: String,
        bgLuminance: Int,
    ): RojDetectedFontStyle {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return RojDetectedFontStyle()

        val l = bounds.left.roundToInt().coerceIn(0, bw - 1)
        val t = bounds.top.roundToInt().coerceIn(0, bh - 1)
        val r = bounds.right.roundToInt().coerceIn(l + 1, bw)
        val b = bounds.bottom.roundToInt().coerceIn(t + 1, bh)
        val w = r - l
        val h = b - t
        if (w < 8 || h < 8) return RojDetectedFontStyle()

        val isLightBg = bgLuminance >= 135
        val xStep = max(1, w / 48)
        val yStep = max(1, h / 48)

        var totalSamples = 0
        var inkSamples = 0
        // Track average ink X in upper half vs lower half of horizontal text bands to estimate slant
        var topSumX = 0.0
        var topCount = 0
        var botSumX = 0.0
        var botCount = 0
        val midY = t + h / 2

        var y = t
        while (y < b) {
            var x = l
            while (x < r) {
                val lum = luminance(bitmap.getPixel(x, y))
                val isInk = if (isLightBg) lum < 125 else lum > 155
                totalSamples++
                if (isInk) {
                    inkSamples++
                    if (y < midY) {
                        topSumX += (x - l)
                        topCount++
                    } else {
                        botSumX += (x - l)
                        botCount++
                    }
                }
                x += xStep
            }
            y += yStep
        }

        val inkDensity = if (totalSamples > 0) inkSamples.toFloat() / totalSamples else 0.14f
        val slantRatio = if (topCount >= 8 && botCount >= 8 && h > 0) {
            val meanTopX = (topSumX / topCount).toFloat()
            val meanBotX = (botSumX / botCount).toFloat()
            // Positive slant = top leans right relative to bottom (standard Latin italic)
            (meanTopX - meanBotX) / max(1f, min(w, h).toFloat())
        } else {
            0f
        }

        return classifyFromMetrics(inkDensity, slantRatio, originalText)
    }
}
