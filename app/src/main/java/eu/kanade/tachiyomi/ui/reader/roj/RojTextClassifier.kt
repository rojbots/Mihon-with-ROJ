// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Studio-grade semantic & script classification for detected manga/manhwa text regions (ROJ v7.0.0).
 */
enum class RojRegionType(private val labelKey: String, val isTranslatableByDefault: Boolean) {
    ENGLISH_DIALOGUE("حوار", true),
    SHOUT_DIALOGUE("صراخ / انفعال", true),
    WHISPER_THOUGHT("همس / أفكار", true),
    NARRATION_BOX("سرد / صندوق", true),
    SFX("مؤثر صوتي", true),
    NON_LATIN("نص غير لاتيني", false),
    DECORATION_NOISE("زخرفة / ضوضاء", false),
    UNCERTAIN("غير مؤكد", true),
    ;

    val labelAr get() = rojLabel(labelKey)

}

data class RojClassificationResult(
    val type: RojRegionType,
    val confidence: Float,
    val isTranslatable: Boolean,
    val reason: String,
)

data class RojSubtextLink(
    val subtextIndex: Int,
    val parentIndex: Int,
    val distancePx: Float,
)

/**
 * ROJ Vision — Script, Scene & Reading-Order Classifier (100% pure-JVM testable).
 *
 * Classifies extracted regions into dialogue, shout, whisper/thought, narration, SFX,
 * non-Latin scripts, decoration/noise, or uncertain (never silently dropping uncertain text).
 * Also orders bubbles in authentic Manga RTL or Webtoon vertical reading flow and links
 * small side-notes to their parent speech bubbles.
 */
object RojTextClassifier {

    private val KNOWN_SFX = setOf(
        "BAM", "BOOM", "BANG", "CRASH", "CRACK", "SMASH", "SLAM", "THUD", "THUMP",
        "WHOOSH", "SWOOSH", "SWISH", "SLASH", "ZAP", "ZIP", "BZZT", "BUZZ", "CLICK",
        "CLACK", "CLANK", "CLANG", "SNAP", "POP", "POW", "WHAM", "WHACK", "SLAP",
        "PUNCH", "KICK", "STOMP", "STEP", "TAP", "DRIP", "DROP", "SPLASH", "SPLOOSH",
        "RUMBLE", "ROAR", "GROWL", "HISS", "GASP", "SIGH", "HUFF", "PUFF", "PANT",
        "GULP", "CHOMP", "CRUNCH", "RUSTLE", "CREAK", "SQUEAK", "RING", "DING", "BEEP",
        "SHING", "FWIP", "FWOOSH", "BA-DUMP", "BADUMP", "DOOM", "MENACING", "GLARE",
        "STARE", "BLUSH", "TREMBLE", "SHAKE", "SHIVER", "FLINCH", "TWITCH", "JOLT",
        "BONK", "BOING", "POOF", "KABOOM", "KRAKOOM", "VROOM", "SCREECH", "SKID",
    )

    private val PURE_NOISE_REGEX = Regex("^[\\s\\p{Punct}_~`^|\\\\/+=*<>\\-\\.·•]+$")
    private val PAGE_NUMBER_REGEX = Regex("^\\s*(?:p\\.?\\s*)?\\d{1,3}(?:\\s*/\\s*\\d{1,3})?\\s*$", RegexOption.IGNORE_CASE)
    private val REPEATED_CHAR_SFX_REGEX = Regex("^[A-Za-z]{1,4}([A-Za-z])\\1{2,}[!?.~\\-]*$")
    private val WATERMARK_REGEX = Regex("^(?:https?://|www\\.|discord\\.gg/|t\\.me/)\\S+$", RegexOption.IGNORE_CASE)

    /**
     * Classifies a text region using textual, script, and geometric signals.
     */
    fun classify(
        text: String,
        box: RojFloatBox,
        pageWidth: Int,
        pageHeight: Int,
        lineCount: Int = 1,
        ocrConfidence: Float = 0.85f,
        isRectangularBox: Boolean = false,
        isOverComplexArt: Boolean = false,
    ): RojClassificationResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return RojClassificationResult(RojRegionType.DECORATION_NOISE, 0.99f, false, "empty")
        }

        // 1. Script analysis (Latin vs CJK / Hangul / Arabic / Cyrillic)
        var latinLetters = 0
        var nonLatinLetters = 0
        var digits = 0
        var puncts = 0
        var upperLatin = 0

        for (ch in trimmed) {
            when {
                ch in 'A'..'Z' -> {
                    latinLetters++
                    upperLatin++
                }
                ch in 'a'..'z' -> latinLetters++
                ch in '0'..'9' -> digits++
                isNonLatinScriptChar(ch) -> nonLatinLetters++
                !ch.isWhitespace() -> puncts++
            }
        }

        val totalLetters = latinLetters + nonLatinLetters

        // Pure punctuation / line-art noise / isolated page number / watermark
        if (PURE_NOISE_REGEX.matches(trimmed)) {
            // Preserve meaningful comic punctuation like "?!", "!!", "..." as dialogue/reaction
            if (trimmed == "?!" || trimmed == "!?" || trimmed == "!" || trimmed == "!!" || trimmed == "!!!" || trimmed == "?" || trimmed == "??" || trimmed == "...") {
                return RojClassificationResult(RojRegionType.ENGLISH_DIALOGUE, 0.80f, true, "expressive_punctuation")
            }
            return RojClassificationResult(RojRegionType.DECORATION_NOISE, 0.95f, false, "pure_punctuation_noise")
        }

        if (WATERMARK_REGEX.matches(trimmed)) {
            return RojClassificationResult(RojRegionType.DECORATION_NOISE, 0.92f, false, "url_watermark")
        }

        // Page numbers near very top or bottom margin
        val relY = if (pageHeight > 0) box.centerY / pageHeight.toFloat() else 0.5f
        if (PAGE_NUMBER_REGEX.matches(trimmed) && (relY < 0.06f || relY > 0.94f)) {
            return RojClassificationResult(RojRegionType.DECORATION_NOISE, 0.90f, false, "margin_page_number")
        }

        // Non-Latin script (Japanese SFX / Korean / Chinese / Cyrillic left untranslated in raw scans)
        if (nonLatinLetters > 0 && nonLatinLetters >= latinLetters) {
            return RojClassificationResult(RojRegionType.NON_LATIN, 0.94f, false, "non_latin_script")
        }

        // Single stray character with low OCR confidence -> UNCERTAIN (never drop silently if it might be "I" or "?")
        if (totalLetters == 0 && digits == 0) {
            return RojClassificationResult(RojRegionType.DECORATION_NOISE, 0.85f, false, "no_alnum")
        }
        if (trimmed.length == 1 && latinLetters == 1 && trimmed.uppercase() !in setOf("I", "A") && ocrConfidence < 0.70f) {
            return RojClassificationResult(RojRegionType.UNCERTAIN, ocrConfidence.coerceAtMost(0.45f), true, "single_char_low_conf")
        }

        // Low OCR confidence -> explicitly flag UNCERTAIN so pipeline escalates or preserves with warning
        if (ocrConfidence < 0.52f) {
            return RojClassificationResult(RojRegionType.UNCERTAIN, ocrConfidence, true, "low_ocr_confidence")
        }

        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        val normalizedToken = trimmed.uppercase().replace(Regex("[^A-Z\\-]"), "")
        val upperRatio = if (latinLetters > 0) upperLatin.toFloat() / latinLetters else 0f
        val exclaimCount = trimmed.count { it == '!' }
        val hasQuestionExclaim = trimmed.contains("?!") || trimmed.contains("!?")
        val hasEllipsis = trimmed.contains("...") || trimmed.contains("…")

        // 2. SFX detection (onomatopoeia, repeated sound letters, short stylized text over artwork)
        val firstWordClean = words.firstOrNull()?.uppercase()?.replace(Regex("[^A-Z\\-]"), "").orEmpty()
        if (words.size <= 2 && (normalizedToken in KNOWN_SFX || firstWordClean in KNOWN_SFX)) {
            return RojClassificationResult(RojRegionType.SFX, 0.91f, true, "known_sfx_lexicon")
        }
        if (words.size == 1 && REPEATED_CHAR_SFX_REGEX.matches(trimmed) && trimmed.length >= 4 && isOverComplexArt) {
            return RojClassificationResult(RojRegionType.SFX, 0.82f, true, "repeated_letter_sfx_on_art")
        }
        if (isOverComplexArt && words.size <= 2 && lineCount == 1 && normalizedToken.length in 2..10 && !trimmed.contains('?')) {
            // Short floating sound effect over artwork (e.g. "THWACK", "FSHHH")
            val vowelCount = normalizedToken.count { it in "AEIOUY" }
            if (vowelCount == 0 || exclaimCount >= 1 || normalizedToken.endsWith("SH") || normalizedToken.endsWith("MP")) {
                return RojClassificationResult(RojRegionType.SFX, 0.78f, true, "art_overlay_sfx")
            }
        }

        // 3. Narration box detection (rectangular box, multi-line narrative prose, or bracketed/boxed captions)
        val aspect = box.width / max(1f, box.height)
        if (isRectangularBox && (lineCount >= 2 || words.size >= 4) && exclaimCount == 0) {
            return RojClassificationResult(RojRegionType.NARRATION_BOX, 0.86f, true, "rectangular_narration")
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            return RojClassificationResult(RojRegionType.NARRATION_BOX, 0.84f, true, "bracketed_caption")
        }

        // 4. Shout / high-emotion dialogue
        val pageMinDim = max(1, min(pageWidth, pageHeight)).toFloat()
        val avgLineH = box.height / max(1, lineCount)
        val isLargeFont = avgLineH / pageMinDim >= 0.036f
        if (exclaimCount >= 2 || hasQuestionExclaim || (exclaimCount == 1 && isLargeFont && upperRatio >= 0.75f)) {
            return RojClassificationResult(RojRegionType.SHOUT_DIALOGUE, 0.88f, true, "shout_emphasis")
        }

        // 5. Whisper / internal thought
        val isTinyFont = avgLineH / pageMinDim <= 0.015f
        if ((trimmed.startsWith("(") && trimmed.endsWith(")")) ||
            (hasEllipsis && exclaimCount == 0 && (isTinyFont || words.size <= 4))
        ) {
            return RojClassificationResult(RojRegionType.WHISPER_THOUGHT, 0.80f, true, "whisper_or_thought")
        }

        // Default: standard English dialogue (even if slightly narrow/wide or single word like "YES", "NO", "WAIT")
        val conf = if (ocrConfidence >= 0.70f && aspect in 0.12f..12f) 0.90f else ocrConfidence
        return RojClassificationResult(RojRegionType.ENGLISH_DIALOGUE, conf, true, "standard_dialogue")
    }

    private fun isNonLatinScriptChar(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x3040..0x30FF) || // Hiragana & Katakana
            (code in 0x4E00..0x9FFF) || // CJK Unified Ideographs
            (code in 0xAC00..0xD7AF) || // Hangul Syllables
            (code in 0x0600..0x06FF) || // Arabic
            (code in 0x0400..0x04FF) // Cyrillic
    }

    /**
     * Sorts detected clusters in authentic reading order:
     * - Webtoon/Manhwa long vertical strips (`pageHeight > pageWidth * 2.1f`): strictly top-to-bottom,
     *   with left-to-right tie-breaking inside the same horizontal band.
     * - Standard Manga pages: panel-band top-to-bottom, RIGHT-TO-LEFT within each band.
     */
    fun sortReadingOrder(
        clusters: List<RojLineCluster>,
        pageWidth: Int,
        pageHeight: Int,
        forceWebtoon: Boolean? = null,
    ): List<RojLineCluster> {
        if (clusters.size <= 1) return clusters
        val isWebtoon = forceWebtoon ?: (pageHeight > pageWidth * 2.1f)
        val bandTolerance = if (isWebtoon) {
            max(40f, pageWidth * 0.08f)
        } else {
            max(60f, pageHeight * 0.11f)
        }

        // Group into horizontal panel bands based on vertical overlap or bandTolerance
        val byTop = clusters.sortedBy { it.unionBox.top }
        val bands = mutableListOf<MutableList<RojLineCluster>>()
        for (cl in byTop) {
            val lastBand = bands.lastOrNull()
            if (lastBand == null) {
                bands.add(mutableListOf(cl))
            } else {
                val bandTop = lastBand.minOf { it.unionBox.top }
                val bandBottom = lastBand.maxOf { it.unionBox.bottom }
                val verticallyOverlaps = cl.unionBox.top <= bandBottom - min(cl.unionBox.height, bandBottom - bandTop) * 0.20f
                val closeTop = abs(cl.unionBox.top - bandTop) <= bandTolerance
                if (verticallyOverlaps || closeTop) {
                    lastBand.add(cl)
                } else {
                    bands.add(mutableListOf(cl))
                }
            }
        }

        return buildList(clusters.size) {
            for (band in bands) {
                if (isWebtoon) {
                    // Webtoon: top-to-bottom, left-to-right
                    addAll(band.sortedWith(compareBy({ it.unionBox.top }, { it.unionBox.left })))
                } else {
                    // Manga: right-to-left within band, then top-to-bottom
                    addAll(band.sortedWith(compareByDescending<RojLineCluster> { it.unionBox.centerX }.thenBy { it.unionBox.top }))
                }
            }
        }
    }

    /**
     * Identifies small side-notes / outside-bubble annotations linked to a nearby main bubble,
     * preserving their relationship without erroneously merging their text boxes.
     */
    fun detectSubtextRelations(
        clusters: List<RojLineCluster>,
        pageWidth: Int,
        pageHeight: Int,
    ): List<RojSubtextLink> {
        if (clusters.size < 2) return emptyList()
        val maxLinkDist = max(60f, min(pageWidth, pageHeight) * 0.16f)
        val links = mutableListOf<RojSubtextLink>()

        for (i in clusters.indices) {
            val sub = clusters[i]
            val subArea = sub.unionBox.width * sub.unionBox.height
            val subAvgH = sub.lines.map { it.height }.average().toFloat()
            var bestParent = -1
            var bestDist = Float.MAX_VALUE

            for (j in clusters.indices) {
                if (i == j) continue
                val parent = clusters[j]
                val parentArea = parent.unionBox.width * parent.unionBox.height
                val parentAvgH = parent.lines.map { it.height }.average().toFloat()

                // Subtext must be noticeably smaller than parent bubble
                if (subArea >= parentArea * 0.42f) continue
                if (subAvgH >= parentAvgH * 0.82f) continue

                val dist = boxGapDistance(sub.unionBox, parent.unionBox)
                if (dist <= maxLinkDist && dist < bestDist) {
                    bestDist = dist
                    bestParent = j
                }
            }

            if (bestParent >= 0) {
                links.add(RojSubtextLink(subtextIndex = i, parentIndex = bestParent, distancePx = bestDist))
            }
        }
        return links
    }

    private fun boxGapDistance(a: RojFloatBox, b: RojFloatBox): Float {
        val dx = max(0f, max(a.left - b.right, b.left - a.right))
        val dy = max(0f, max(a.top - b.bottom, b.top - a.bottom))
        return kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }
}
