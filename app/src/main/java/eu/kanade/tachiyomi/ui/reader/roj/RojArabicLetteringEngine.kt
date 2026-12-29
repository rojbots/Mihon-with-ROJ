// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scene-adaptive Arabic typography & outline specification produced by [RojArabicLetteringEngine].
 */
data class RojLetteringSpec(
    val preferBold: Boolean,
    val fakeBold: Boolean,
    val skewX: Float,
    val readabilityFloorPx: Float,
    val maxFontPx: Float,
    val lineSpacingMult: Float,
    val innerPadX: Float,
    val innerPadY: Float,
    val needsOutlineHalo: Boolean,
    val outlineColor: Int,
    val outlineWidthRatio: Float,
)

/**
 * Pure-JVM layout fit evaluation (used for line-balance verification and QA benchmarking).
 */
data class RojArabicLayoutPlan(
    val lines: List<String>,
    val fontSizePx: Float,
    val totalHeightPx: Float,
    val overflowsBox: Boolean,
    val respectsReadabilityFloor: Boolean,
)

/**
 * ROJ Professional Arabic Lettering Engine (v7.0.0 — 100% pure-JVM testable).
 *
 * - Normalizes Arabic RTL punctuation (`?` -> `؟`, `,` -> `،`, tightens stray spaces).
 * - Adapts typography, weight, slant, scale, and contrast halo stroke to the detected
 *   [RojRegionType] (Dialogue, Shout, Whisper/Thought, Narration, SFX) and [RojBackgroundType].
 * - Enforces a readability floor so Arabic text is never crushed into microscopic glyphs.
 * - Balances multi-line Arabic wrapping cleanly inside narrow, wide, and oval speech bubbles.
 */
object RojArabicLetteringEngine {

    private val ARABIC_CHAR_REGEX = Regex("[\\u0600-\\u06FF]")
    private val SPACE_BEFORE_PUNCT = Regex("\\s+([؟!,،.:;])")
    private val MULTI_SPACE = Regex("\\s{2,}")

    private fun rgbOf(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    /**
     * Prepares translated Arabic text for clean RTL manga typesetting:
     * - Converts Latin `?` and `,` inside Arabic prose to `؟` and `،`.
     * - Removes stray whitespace before punctuation and normalizes ellipses/spacing.
     * - Preserves expressive `؟!` and `...`.
     */
    fun prepareArabicForTypesetting(
        rawText: String,
        regionType: RojRegionType = RojRegionType.ENGLISH_DIALOGUE,
    ): String {
        var text = rawText.trim()
        if (text.isEmpty()) return ""

        val hasArabic = ARABIC_CHAR_REGEX.containsMatchIn(text)
        if (hasArabic) {
            text = text.replace("?!", "؟!").replace("!?", "؟!")
            text = text.replace('?', '؟')
            // Replace Latin comma between words with Arabic comma (avoid touching decimal numbers like 3,5)
            text = text.replace(Regex("(?<=[^\\d]),(?=\\s|[^\\d]|$)"), "،")
            text = SPACE_BEFORE_PUNCT.replace(text, "$1")
        }

        // Collapse excessive internal spaces while keeping intentional line breaks clean
        text = text.lines()
            .map { MULTI_SPACE.replace(it.trim(), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

        // For SFX, strip trailing period if translator added one unnecessarily
        if (regionType == RojRegionType.SFX && text.endsWith(".") && !text.endsWith("...")) {
            text = text.dropLast(1).trimEnd()
        }

        return text
    }

    /**
     * Resolves scene-adaptive Arabic typography and halo parameters for a bubble.
     */
    fun resolveLetteringSpec(
        regionType: RojRegionType,
        bgType: RojBackgroundType,
        bgIsLight: Boolean,
        box: RojFloatBox,
        pageWidth: Int,
        pageHeight: Int,
        userFontScale: Float = 1.0f,
        bubbleFontScale: Float = 1.0f,
        detectedStyle: RojDetectedFontStyle = RojDetectedFontStyle(),
    ): RojLetteringSpec {
        val pageMinDim = max(1, min(pageWidth, pageHeight)).toFloat()
        val aspect = box.width / max(1f, box.height)
        val isTallNarrow = aspect < 0.60f

        val sceneScaleBoost = when (regionType) {
            RojRegionType.SHOUT_DIALOGUE -> 1.14f
            RojRegionType.SFX -> 1.18f
            RojRegionType.WHISPER_THOUGHT -> 0.90f
            RojRegionType.NARRATION_BOX -> 0.98f
            else -> detectedStyle.scaleBoost
        }

        val combinedScale = (userFontScale * bubbleFontScale * sceneScaleBoost).coerceIn(0.65f, 1.85f)

        // Readability floor: never shrink below legible mobile reading size
        val baseFloor = (pageMinDim * 0.012f).coerceIn(11f, 18f)
        val readabilityFloor = when (regionType) {
            RojRegionType.WHISPER_THOUGHT -> max(10f, baseFloor * 0.88f)
            RojRegionType.SHOUT_DIALOGUE, RojRegionType.SFX -> baseFloor * 1.08f
            else -> baseFloor
        }

        val maxBase = if (isTallNarrow) {
            min(box.width * 0.34f, pageMinDim * 0.052f)
        } else {
            min(box.height * 0.42f, pageMinDim * 0.056f)
        }
        val maxFontPx = (maxBase * combinedScale).coerceAtLeast(readabilityFloor + 2f)

        val preferBold = when (regionType) {
            RojRegionType.SHOUT_DIALOGUE, RojRegionType.SFX -> true
            RojRegionType.WHISPER_THOUGHT -> false
            RojRegionType.NARRATION_BOX -> detectedStyle.weight == RojDetectedFontWeight.BOLD
            else -> detectedStyle.weight == RojDetectedFontWeight.BOLD ||
                detectedStyle.weight == RojDetectedFontWeight.SHOUT
        }
        val fakeBold = regionType == RojRegionType.SHOUT_DIALOGUE ||
            regionType == RojRegionType.SFX ||
            detectedStyle.weight == RojDetectedFontWeight.SHOUT

        val skewX = when (regionType) {
            RojRegionType.WHISPER_THOUGHT -> -0.18f
            RojRegionType.SHOUT_DIALOGUE -> if (detectedStyle.isItalic) -0.14f else 0f
            else -> detectedStyle.skewX
        }

        val lineSpacing = when {
            regionType == RojRegionType.NARRATION_BOX -> 1.08f
            isTallNarrow -> 0.98f
            else -> 1.05f
        }

        val padXRatio = when {
            regionType == RojRegionType.NARRATION_BOX -> 0.04f
            isTallNarrow -> 0.03f
            else -> 0.05f
        }
        val innerPadX = max(2f, box.width * padXRatio)
        val innerPadY = max(2f, box.height * 0.04f)

        // Enable crisp contrast outline halo over complex artwork, screentones, or SFX
        val needsOutlineHalo = (bgType == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE) ||
            (regionType == RojRegionType.SFX)
        val outlineColor = if (bgIsLight) rgbOf(255, 255, 255) else rgbOf(16, 16, 18)
        val outlineWidthRatio = if (regionType == RojRegionType.SFX) 0.18f else 0.13f

        return RojLetteringSpec(
            preferBold = preferBold,
            fakeBold = fakeBold,
            skewX = skewX,
            readabilityFloorPx = readabilityFloor,
            maxFontPx = maxFontPx,
            lineSpacingMult = lineSpacing,
            innerPadX = innerPadX,
            innerPadY = innerPadY,
            needsOutlineHalo = needsOutlineHalo,
            outlineColor = outlineColor,
            outlineWidthRatio = outlineWidthRatio,
        )
    }

    /**
     * Pure-JVM Arabic balanced line-wrapper & font-size fitter for geometry verification & QA.
     * Uses conservative Arabic glyph advance width (~0.56 * fontSize) and line height (1.28 * fontSize * spacing).
     */
    fun computeBalancedLayoutPlan(
        text: String,
        box: RojFloatBox,
        spec: RojLetteringSpec,
    ): RojArabicLayoutPlan {
        val clean = prepareArabicForTypesetting(text)
        val availW = max(14f, box.width - spec.innerPadX * 2f)
        val availH = max(14f, box.height - spec.innerPadY * 2f)
        if (clean.isEmpty()) {
            return RojArabicLayoutPlan(emptyList(), spec.readabilityFloorPx, 0f, false, true)
        }

        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }

        fun wrapAtSize(fontPx: Float): Pair<List<String>, Float> {
            val charW = fontPx * 0.56f
            val maxCharsPerLine = max(2, (availW / charW).toInt())
            val lines = mutableListOf<String>()
            val cur = StringBuilder()

            for (w in words) {
                if (cur.isEmpty()) {
                    cur.append(w)
                } else if (cur.length + 1 + w.length <= maxCharsPerLine) {
                    cur.append(' ').append(w)
                } else {
                    lines.add(cur.toString())
                    cur.clear()
                    cur.append(w)
                }
            }
            if (cur.isNotEmpty()) lines.add(cur.toString())

            val lineH = fontPx * 1.28f * spec.lineSpacingMult
            val totalH = lines.size * lineH
            return lines to totalH
        }

        // Binary search largest font in [readabilityFloorPx, maxFontPx] that fits inside availH
        var lo = spec.readabilityFloorPx
        var hi = max(lo, spec.maxFontPx)
        var bestSize = lo
        var bestLines = wrapAtSize(lo).first
        var bestH = wrapAtSize(lo).second
        var fitsAtFloor = bestH <= availH * 1.04f

        if (fitsAtFloor) {
            repeat(10) {
                val mid = (lo + hi) * 0.5f
                val (lines, h) = wrapAtSize(mid)
                if (h <= availH) {
                    bestSize = mid
                    bestLines = lines
                    bestH = h
                    lo = mid
                } else {
                    hi = mid
                }
            }
        }

        val maxWordWidthAtBest = words.maxOfOrNull { it.length }?.let { it * bestSize * 0.56f } ?: 0f
        val overflows = bestH > availH * 1.05f || maxWordWidthAtBest > availW * 1.15f
        return RojArabicLayoutPlan(
            lines = bestLines,
            fontSizePx = bestSize,
            totalHeightPx = bestH,
            overflowsBox = overflows,
            respectsReadabilityFloor = bestSize >= spec.readabilityFloorPx - 0.1f,
        )
    }

    /**
     * Suggests a safe expanded box when text would otherwise overflow at the readability floor,
     * expanding only up to [maxExpandPct] (caller verifies against image pixels/borders).
     */
    fun suggestSafeExpansion(
        box: RojFloatBox,
        plan: RojArabicLayoutPlan,
        pageWidth: Int,
        pageHeight: Int,
        maxExpandPct: Float = 0.14f,
    ): RojFloatBox {
        if (!plan.overflowsBox) return box
        val dx = (box.width * maxExpandPct).roundToInt().toFloat()
        val dy = max(
            (box.height * maxExpandPct).roundToInt().toFloat(),
            ceil((plan.totalHeightPx - box.height) * 0.55f).coerceAtMost(box.height * 0.22f),
        )
        return RojFloatBox(
            left = max(0f, box.left - dx),
            top = max(0f, box.top - dy),
            right = min(pageWidth.toFloat(), box.right + dx),
            bottom = min(pageHeight.toFloat(), box.bottom + dy),
        )
    }
}
