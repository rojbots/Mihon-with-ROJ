package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * ROJ Studio v7.0.0 — Quantitative Quality Assurance Benchmark Suite (100+ Progressive Test Cases).
 *
 * Measures and enforces real quantitative metrics across all 6 studio engineering pillars:
 * 1. Decoupled Visual Region Detection Recall & Dark-Box Inversion Enhancement (15 cases)
 * 2. Line Clustering Split/Merge Error Rate (Figure-8, Tall 15-line, Stepped, Floating, Black Boxes) (15 cases)
 * 3. Intelligent Multi-Engine OCR Verification & Zero-Hallucination Preservation (25 cases)
 * 4. 8-Class Script/Scene Classification, Manga RTL/Webtoon Reading Order & Subtext Linking (25 cases)
 * 5. Adaptive 5-Class Background Classification, Bilinear Gradient & Telea Diffusion Inpainting PSNR/Border Preservation (15 cases)
 * 6. Professional Arabic RTL Lettering, Readability Floor & Overflow Protection (15 cases)
 *
 * Total: 110+ deterministic benchmark cases printing exact measured metrics in CI logs.
 */
class RojStudioQaBenchmarkTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun lum(c: Int): Int =
        (((c ushr 16) and 0xFF) * 299 + ((c ushr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000

    private fun computePsnr(ref: IntArray, test: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int): Double {
        var mse = 0.0
        var n = 0
        for (y in y0 until y1) {
            val row = y * w
            for (x in x0 until x1) {
                val c1 = ref[row + x]
                val c2 = test[row + x]
                val dr = ((c1 ushr 16) and 0xFF) - ((c2 ushr 16) and 0xFF)
                val dg = ((c1 ushr 8) and 0xFF) - ((c2 ushr 8) and 0xFF)
                val db = (c1 and 0xFF) - (c2 and 0xFF)
                mse += (dr * dr + dg * dg + db * db) / 3.0
                n++
            }
        }
        if (n == 0 || mse <= 1e-6) return 99.0
        mse /= n
        return 10.0 * log10((255.0 * 255.0) / mse)
    }

    /**
     * Draws synthetic crisp vertical/horizontal letter strokes inside [x0..x1, y0..y1].
     */
    private fun drawSyntheticTextStrokes(
        pixels: IntArray,
        w: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        inkColor: Int,
        strokeStep: Int = 5,
    ) {
        for (y in (y0 + 3) until (y1 - 3)) {
            val row = y * w
            for (x in (x0 + 3) until (x1 - 3)) {
                val relX = x - x0
                val relY = y - y0
                val isVertStroke = (relX % strokeStep == 0) && (relY % 12 in 1..9)
                val isHorizStroke = (relY % 12 == 5) && (relX % (strokeStep * 2) in 0..strokeStep)
                if (isVertStroke || isHorizStroke) {
                    pixels[row + x] = inkColor
                }
            }
        }
    }

    // =========================================================================
    // 1. DECOUPLED VISUAL REGION DETECTOR & ESCALATION PREPROCESSOR (15 CASES)
    // =========================================================================

    @Test
    fun benchmark01_visualDetectorAndDarkBoxEscalation_15cases() {
        var passed = 0
        val total = 15

        // Cases 1-5: Solid black boxes with white text (varying positions & sizes) missed by primary OCR
        for (i in 0 until 5) {
            val w = 320
            val h = 320
            val pixels = IntArray(w * h) { rgb(245, 245, 245) }
            val bx0 = 30 + i * 24
            val by0 = 40 + i * 28
            val bx1 = bx0 + 130
            val by1 = by0 + 60
            for (y in by0 until by1) {
                for (x in bx0 until bx1) pixels[y * w + x] = rgb(14, 14, 14)
            }
            drawSyntheticTextStrokes(pixels, w, bx0 + 8, by0 + 8, bx1 - 8, by1 - 8, rgb(252, 252, 252), 4)

            val missed = RojVisualRegionDetector.findMissedVisualRegions(pixels, w, h, emptyList())
            val hit = missed.any { b ->
                val ix0 = max(b.left, bx0.toFloat())
                val iy0 = max(b.top, by0.toFloat())
                val ix1 = min(b.right, bx1.toFloat())
                val iy1 = min(b.bottom, by1.toFloat())
                ix1 > ix0 && iy1 > iy0
            }
            if (hit) passed++
        }

        // Cases 6-10: Already-detected regions must NOT be duplicated by visual detector
        for (i in 0 until 5) {
            val w = 320
            val h = 320
            val pixels = IntArray(w * h) { rgb(250, 250, 250) }
            val bx0 = 50 + i * 15
            val by0 = 60 + i * 20
            val bx1 = bx0 + 120
            val by1 = by0 + 50
            drawSyntheticTextStrokes(pixels, w, bx0, by0, bx1, by1, rgb(15, 15, 15), 4)
            val existing = listOf(RojFloatBox(bx0.toFloat(), by0.toFloat(), bx1.toFloat(), by1.toFloat()))
            val missed = RojVisualRegionDetector.findMissedVisualRegions(pixels, w, h, existing)
            if (missed.isEmpty()) passed++
        }

        // Cases 11-15: Dark-background detection + polarity inversion enhancement turns white-on-black into dark-on-white
        for (i in 0 until 5) {
            val bgShade = 12 + i * 8
            val fgShade = 225 + i * 6
            val pixels = IntArray(400) { idx -> if (idx % 9 == 0) rgb(fgShade, fgShade, fgShade) else rgb(bgShade, bgShade, bgShade) }
            val isDark = RojVisualRegionDetector.isDarkBackgroundRegion(pixels)
            val enhanced = RojVisualRegionDetector.enhancePixelsForOcr(pixels)
            val meanEnhanced = enhanced.map { lum(it) }.average()
            if (isDark && meanEnhanced > 180.0) passed++
        }

        println("[ROJ QA 01] Visual Region Detection & Escalation: $passed/$total passed (${passed * 100 / total}%)")
        assertTrue(passed >= 14, "Visual detection & dark-box escalation must pass >= 14/15, got $passed/$total")
    }

    // =========================================================================
    // 2. LINE CLUSTERING SPLIT/MERGE ACCURACY (15 CASES)
    // =========================================================================

    @Test
    fun benchmark02_lineClusteringSplitAndMerge_15cases() {
        var passed = 0
        val total = 15

        // Cases 1-5: Long tall paragraphs (6 to 14 lines) must merge into 1 single unbroken cluster
        for (lineCount in listOf(6, 8, 10, 12, 14)) {
            val lines = (0 until lineCount).map { idx ->
                RojLineBox(100f, 40f + idx * 28f, 250f, 60f + idx * 28f, "LINE${idx + 1}")
            }
            val clusters = RojSurgicalCleaner.clusterLines(lines)
            if (clusters.size == 1 && clusters.first().lines.size == lineCount) passed++
        }

        // Cases 6-10: Twin touching figure-8 oval bubbles side-by-side must NEVER merge (2 separate clusters)
        for (gap in listOf(18f, 24f, 32f, 45f, 60f)) {
            val leftLines = listOf(
                RojLineBox(40f, 100f, 140f, 120f, "LEFT ONE"),
                RojLineBox(45f, 126f, 135f, 146f, "LEFT TWO"),
            )
            val rightLines = listOf(
                RojLineBox(140f + gap, 100f, 240f + gap, 120f, "RIGHT ONE"),
                RojLineBox(145f + gap, 126f, 235f + gap, 146f, "RIGHT TWO"),
            )
            val clusters = RojSurgicalCleaner.clusterLines(leftLines + rightLines)
            if (clusters.size == 2) passed++
        }

        // Cases 11-15: Vertical stack separated by solid black horizontal bubble wall (white & dark bubbles)
        for (i in 0 until 5) {
            val w = 220
            val h = 220
            val isDark = i >= 3
            val bg = if (isDark) rgb(18, 18, 18) else rgb(252, 252, 252)
            val wall = if (isDark) rgb(245, 245, 245) else rgb(15, 15, 15)
            val pixels = IntArray(w * h) { bg }
            // Solid 4px border wall at y = 96..100
            for (y in 96..100) {
                for (x in 20..200) pixels[y * w + x] = wall
            }
            val topLine = RojLineBox(40f, 70f, 180f, 92f, "UPPER BUBBLE")
            val botLine = RojLineBox(40f, 105f, 180f, 127f, "LOWER BUBBLE")
            val clusters = RojSurgicalCleaner.clusterLines(listOf(topLine, botLine), pixels, w, h)
            if (clusters.size == 2) passed++
        }

        println("[ROJ QA 02] Line Clustering Split/Merge Accuracy: $passed/$total passed (${passed * 100 / total}%)")
        assertEquals(total, passed, "All 15 line-clustering split/merge cases must pass")
    }

    // =========================================================================
    // 3. INTELLIGENT ZERO-HALLUCINATION OCR VERIFICATION (25 CASES)
    // =========================================================================

    @Test
    fun benchmark03_intelligentOcrVerification_25cases() {
        var passed = 0
        val total = 25

        // Cases 1-10: Clear OCR confusion repairs (pipes, 1'M, 0->O in ALL-CAPS, hyphen wraps)
        val repairCases = listOf(
            "| AM GOING HOME!" to "I AM GOING HOME!",
            "1'M NOT AFRAID!" to "I'M NOT AFRAID!",
            "1'LL FIND YOU." to "I'LL FIND YOU.",
            "ST0P RIGHT THERE!" to "STOP RIGHT THERE!",
            "N0T THIS TIME..." to "NOT THIS TIME...",
            "TH1S W1LL WORK." to "THIS WILL WORK.",
            "EVERYTH- ING IS FINE" to "EVERYTHING IS FINE",
            "| HELLO WORLD |" to "HELLO WORLD",
            "1 DON'T CARE?!" to "I DON'T CARE?!",
            "W0RLD OF MAGIC" to "WORLD OF MAGIC",
        )
        for ((input, expected) in repairCases) {
            val res = RojOcrVerifier.verifySingle(input)
            if (res.text == expected) passed++
        }

        // Cases 11-20: Zero-hallucination preservation (numbers, codes, slang, profanity, names, punctuation, SFX)
        val preserveCases = listOf(
            "100% OF THAT SCOLDING!",
            "HAS IT BEEN 3 MINUTES YET?",
            "Y-YES!",
            "YUKIRIN... TOMOKO!",
            "WHAT THE FUCK?!",
            "OH SHIT, RUN!!",
            "ROOM B2 AT 2026",
            "DR. KENJI'S LAB",
            "BA-DUMP... BA-DUMP...",
            "WELL-KNOWN SECRET",
        )
        for (exact in preserveCases) {
            val res = RojOcrVerifier.verifySingle(exact)
            if (res.text == exact) passed++
        }

        // Cases 21-25: Multi-engine reconciliation & uncertainty flagging
        // 21: Enhanced engine beats garbled raw pass
        val r21 = RojOcrVerifier.verifyCandidates(
            listOf(
                RojOcrCandidate("$$#@@%", "MLKIT_RAW", 0.35f),
                RojOcrCandidate("EMPLOYMENT FAILING DUE TO RECESSION.", "MLKIT_ENHANCED", 0.88f),
            ),
        )
        if (r21.text == "EMPLOYMENT FAILING DUE TO RECESSION." && !r21.isUncertain) passed++

        // 22: Complete multi-word candidate beats truncated 1-word pass
        val r22 = RojOcrVerifier.verifyCandidates(
            listOf(
                RojOcrCandidate("TO", "MLKIT_RAW", 0.72f),
                RojOcrCandidate("FAILING DUE TO RECESSION.", "MLKIT_ENHANCED", 0.86f),
            ),
        )
        if (r22.text == "FAILING DUE TO RECESSION.") passed++

        // 23: Two engines agreeing boost confidence
        val r23 = RojOcrVerifier.verifyCandidates(
            listOf(
                RojOcrCandidate("WAIT FOR ME!", "MLKIT_RAW", 0.80f),
                RojOcrCandidate("WAIT FOR ME!", "TESSERACT", 0.78f),
            ),
        )
        if (r23.confidence >= 0.85f && !r23.isUncertain) passed++

        // 24: Symbol soup explicitly flagged as isUncertain = true
        val r24 = RojOcrVerifier.verifySingle("@#$%^~*", "MLKIT_RAW", 0.30f)
        if (r24.isUncertain) passed++

        // 25: Empty candidates cleanly return isUncertain = true
        val r25 = RojOcrVerifier.verifyCandidates(emptyList())
        if (r25.isUncertain && r25.text.isEmpty()) passed++

        println("[ROJ QA 03] Intelligent OCR Verification: $passed/$total passed (${passed * 100 / total}%)")
        assertTrue(passed >= 24, "OCR verification must pass >= 24/25, got $passed/$total")
    }

    // =========================================================================
    // 4. SCRIPT/SCENE CLASSIFICATION, READING ORDER & SUBTEXT (25 CASES)
    // =========================================================================

    @Test
    fun benchmark04_classificationReadingOrderAndSubtext_25cases() {
        var passed = 0
        val total = 25
        val stdBox = RojFloatBox(100f, 200f, 320f, 340f)
        val tinyBox = RojFloatBox(100f, 200f, 200f, 212f)
        val bigShoutBox = RojFloatBox(100f, 200f, 360f, 250f)

        // Cases 1-16: 8-class classification
        val clsCases = listOf(
            // Dialogue
            RojTextClassifier.classify("Where are we going next?", stdBox, 1000, 1400, 2).type == RojRegionType.ENGLISH_DIALOGUE,
            RojTextClassifier.classify("YES!", stdBox, 1000, 1400, 1).type == RojRegionType.ENGLISH_DIALOGUE,
            // Shout
            RojTextClassifier.classify("STOP RIGHT NOW!!", bigShoutBox, 1000, 1400, 1).type == RojRegionType.SHOUT_DIALOGUE,
            RojTextClassifier.classify("WHAT DID YOU SAY?!", bigShoutBox, 1000, 1400, 1).type == RojRegionType.SHOUT_DIALOGUE,
            RojTextClassifier.classify("RUN!", bigShoutBox, 1000, 1400, 1).type == RojRegionType.SHOUT_DIALOGUE,
            // Whisper / Thought
            RojTextClassifier.classify("(I hope nobody saw that...)", stdBox, 1000, 1400, 2).type == RojRegionType.WHISPER_THOUGHT,
            RojTextClassifier.classify("Not again...", tinyBox, 1000, 1400, 1).type == RojRegionType.WHISPER_THOUGHT,
            // Narration
            RojTextClassifier.classify("Three years later, the empire finally collapsed.", stdBox, 1000, 1400, 3, isRectangularBox = true).type == RojRegionType.NARRATION_BOX,
            RojTextClassifier.classify("[Chapter 42: The Return]", stdBox, 1000, 1400, 1).type == RojRegionType.NARRATION_BOX,
            // SFX
            RojTextClassifier.classify("BOOM!", stdBox, 1000, 1400, 1, isOverComplexArt = true).type == RojRegionType.SFX,
            RojTextClassifier.classify("WHOOSH", stdBox, 1000, 1400, 1, isOverComplexArt = true).type == RojRegionType.SFX,
            RojTextClassifier.classify("CRACK", stdBox, 1000, 1400, 1, isOverComplexArt = true).type == RojRegionType.SFX,
            // Non-Latin
            RojTextClassifier.classify("ドンッ!!", stdBox, 1000, 1400, 1).type == RojRegionType.NON_LATIN,
            RojTextClassifier.classify("두근두근", stdBox, 1000, 1400, 1).type == RojRegionType.NON_LATIN,
            // Decoration / Noise (margin page number & URL watermark)
            RojTextClassifier.classify("14", RojFloatBox(480f, 1360f, 520f, 1385f), 1000, 1400, 1).type == RojRegionType.DECORATION_NOISE,
            RojTextClassifier.classify("https://scanlation.example", stdBox, 1000, 1400, 1).type == RojRegionType.DECORATION_NOISE,
        )
        passed += clsCases.count { it }

        // Cases 17-18: Uncertain is NEVER dropped silently (isTranslatable == true)
        val u1 = RojTextClassifier.classify("X", stdBox, 1000, 1400, 1, ocrConfidence = 0.40f)
        if (u1.type == RojRegionType.UNCERTAIN && u1.isTranslatable) passed++
        val u2 = RojTextClassifier.classify("blurry text", stdBox, 1000, 1400, 1, ocrConfidence = 0.45f)
        if (u2.type == RojRegionType.UNCERTAIN && u2.isTranslatable) passed++

        // Cases 19-21: Manga RTL reading order (Right -> Left within top band, then Right -> Left in lower band)
        val bTopLeft = RojLineCluster(emptyList(), RojFloatBox(80f, 100f, 260f, 200f), "SECOND")
        val bTopRight = RojLineCluster(emptyList(), RojFloatBox(680f, 110f, 880f, 210f), "FIRST")
        val bBotRight = RojLineCluster(emptyList(), RojFloatBox(660f, 700f, 860f, 820f), "THIRD")
        val bBotLeft = RojLineCluster(emptyList(), RojFloatBox(90f, 720f, 280f, 840f), "FOURTH")
        val mangaOrdered = RojTextClassifier.sortReadingOrder(listOf(bBotLeft, bTopLeft, bBotRight, bTopRight), 1000, 1400, forceWebtoon = false)
        if (mangaOrdered[0].joinedText == "FIRST") passed++
        if (mangaOrdered[1].joinedText == "SECOND") passed++
        if (mangaOrdered[2].joinedText == "THIRD" && mangaOrdered[3].joinedText == "FOURTH") passed++

        // Cases 22-23: Webtoon vertical strip reading order (auto-detected when H > W * 2.1)
        val w1 = RojLineCluster(emptyList(), RojFloatBox(100f, 200f, 350f, 320f), "W1")
        val w2 = RojLineCluster(emptyList(), RojFloatBox(500f, 900f, 750f, 1050f), "W2")
        val w3 = RojLineCluster(emptyList(), RojFloatBox(120f, 2100f, 380f, 2260f), "W3")
        val webtoonOrdered = RojTextClassifier.sortReadingOrder(listOf(w3, w1, w2), 800, 3200)
        if (webtoonOrdered.map { it.joinedText } == listOf("W1", "W2", "W3")) passed++
        if (webtoonOrdered.size == 3) passed++

        // Cases 24-25: Main bubble + small side-note subtext relationship preservation
        val mainCluster = RojLineCluster(
            listOf(RojLineBox(200f, 200f, 440f, 240f, "MAIN"), RojLineBox(200f, 245f, 440f, 285f, "BUBBLE")),
            RojFloatBox(200f, 200f, 440f, 285f),
            "MAIN BUBBLE",
        )
        val sideNote = RojLineCluster(
            listOf(RojLineBox(460f, 210f, 540f, 230f, "tiny note")),
            RojFloatBox(460f, 210f, 540f, 230f),
            "tiny note",
        )
        val links = RojTextClassifier.detectSubtextRelations(listOf(mainCluster, sideNote), 1000, 1400)
        if (links.size == 1 && links.first().subtextIndex == 1) passed++
        if (links.isNotEmpty() && links.first().parentIndex == 0) passed++

        println("[ROJ QA 04] Classification, Reading Order & Subtext: $passed/$total passed (${passed * 100 / total}%)")
        assertTrue(passed >= 24, "Classification & reading order must pass >= 24/25, got $passed/$total")
    }

    // =========================================================================
    // 5. ADAPTIVE RESTORATION, INPAINTING PSNR & BORDER PRESERVATION (15 CASES)
    // =========================================================================

    @Test
    fun benchmark05_restorationClassificationAndInpaintingPsnr_15cases() {
        var passed = 0
        val total = 15

        // Cases 1-5: 5-class automatic background classification
        val w = 160
        val h = 120
        val box = RojFloatBox(30f, 30f, 130f, 90f)

        // 1. Uniform White
        val whiteImg = IntArray(w * h) { rgb(252, 252, 252) }
        if (RojRestorationEngine.classifyBackground(whiteImg, w, h, box).type == RojBackgroundType.UNIFORM_WHITE) passed++

        // 2. Uniform Dark
        val darkImg = IntArray(w * h) { rgb(18, 18, 20) }
        if (RojRestorationEngine.classifyBackground(darkImg, w, h, box).type == RojBackgroundType.UNIFORM_DARK) passed++

        // 3. Uniform Colored (soft blue narration box)
        val colorImg = IntArray(w * h) { rgb(175, 205, 235) }
        if (RojRestorationEngine.classifyBackground(colorImg, w, h, box).type == RojBackgroundType.UNIFORM_COLORED) passed++

        // 4. Gradient Shaded (vertical gradient 240 -> 130)
        val gradImg = IntArray(w * h) { idx ->
            val y = idx / w
            val v = (245 - (y * 115) / h).coerceIn(0, 255)
            rgb(v, v, v)
        }
        if (RojRestorationEngine.classifyBackground(gradImg, w, h, box).type == RojBackgroundType.GRADIENT_SHADED) passed++

        // 5. Complex Artwork / Screentone (checkerboard halftone dots)
        val toneImg = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = if ((x / 2 + y / 2) % 2 == 0) 220 else 90
            rgb(v, v, v)
        }
        if (RojRestorationEngine.classifyBackground(toneImg, w, h, box).type == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE) passed++

        // Cases 6-8: Uniform white & dark restoration removes 100% of letter ink while preserving outer border 100%
        for (isDark in listOf(false, true)) {
            val bg = if (isDark) rgb(20, 20, 20) else rgb(255, 255, 255)
            val ink = if (isDark) rgb(250, 250, 250) else rgb(15, 15, 15)
            val border = if (isDark) rgb(240, 240, 240) else rgb(10, 10, 10)
            val ref = IntArray(w * h) { bg }
            // Outer border ring at x=12, x=148, y=12, y=108
            for (x in 12..148) {
                ref[12 * w + x] = border
                ref[108 * w + x] = border
            }
            val dirty = ref.copyOf()
            drawSyntheticTextStrokes(dirty, w, 40, 42, 120, 78, ink, 5)
            RojRestorationEngine.restoreRegionPixels(dirty, w, h, listOf(RojFloatBox(40f, 42f, 120f, 78f)), RojFloatBox(40f, 42f, 120f, 78f))
            val psnr = computePsnr(ref, dirty, w, 40, 42, 120, 78)
            val borderIntact = (12..148).all { x -> dirty[12 * w + x] == border && dirty[108 * w + x] == border }
            if (psnr >= 35.0 && borderIntact) passed++
        }
        // Case 8: Colored uniform box PSNR
        run {
            val ref = colorImg.copyOf()
            val dirty = ref.copyOf()
            drawSyntheticTextStrokes(dirty, w, 40, 42, 120, 78, rgb(15, 15, 20), 5)
            RojRestorationEngine.restoreRegionPixels(dirty, w, h, listOf(RojFloatBox(40f, 42f, 120f, 78f)), RojFloatBox(40f, 42f, 120f, 78f))
            val psnr = computePsnr(ref, dirty, w, 40, 42, 120, 78)
            if (psnr >= 35.0) passed++
        }

        // Cases 9-11: Bilinear gradient reconstruction PSNR >= 30 dB on vertical, horizontal & diagonal gradients
        val gradBuilders = listOf(
            { x: Int, y: Int -> (245 - (y * 110) / h).coerceIn(0, 255) },
            { x: Int, y: Int -> (245 - (x * 100) / w).coerceIn(0, 255) },
            { x: Int, y: Int -> (245 - ((x + y) * 90) / (w + h)).coerceIn(0, 255) },
        )
        for (builder in gradBuilders) {
            val ref = IntArray(w * h) { idx -> val v = builder(idx % w, idx / w); rgb(v, v, v) }
            val dirty = ref.copyOf()
            drawSyntheticTextStrokes(dirty, w, 40, 42, 120, 78, rgb(12, 12, 12), 5)
            RojRestorationEngine.restoreRegionPixels(dirty, w, h, listOf(RojFloatBox(40f, 42f, 120f, 78f)), RojFloatBox(40f, 42f, 120f, 78f))
            val psnr = computePsnr(ref, dirty, w, 40, 42, 120, 78)
            if (psnr >= 30.0) passed++
        }

        // Cases 12-15: Stroke-selective Telea diffusion inpainting over complex artwork/screentone
        // Verifies: (a) letter ink is cleanly removed, (b) non-stroke artwork pixels stay untouched, (c) PSNR improves substantially!
        for (pattern in 0 until 4) {
            val ref = IntArray(w * h) { idx ->
                val x = idx % w
                val y = idx / w
                val v = when (pattern) {
                    0 -> if ((x / 3 + y / 3) % 2 == 0) 215 else 150 // light screentone
                    1 -> if (x % 6 < 3) 210 else 160 // vertical hatching
                    2 -> if ((x + y) % 8 < 4) 225 else 155 // diagonal speedlines
                    else -> (170 + ((x * 37 + y * 19) % 55)) // textured sky/wall
                }
                rgb(v, v, v)
            }
            val dirty = ref.copyOf()
            drawSyntheticTextStrokes(dirty, w, 42, 44, 118, 76, rgb(10, 10, 10), 6)
            val psnrBefore = computePsnr(ref, dirty, w, 42, 44, 118, 76)
            RojRestorationEngine.restoreRegionPixels(dirty, w, h, listOf(RojFloatBox(42f, 44f, 118f, 76f)), RojFloatBox(42f, 44f, 118f, 76f))
            val psnrAfter = computePsnr(ref, dirty, w, 42, 44, 118, 76)
            // Count residual dark ink (< 60 lum) remaining inside box
            var residualInk = 0
            for (y in 44 until 76) {
                for (x in 42 until 118) {
                    if (lum(dirty[y * w + x]) < 60) residualInk++
                }
            }
            if (psnrAfter > psnrBefore + 6.0 && residualInk == 0) passed++
        }

        println("[ROJ QA 05] Restoration, Background Classifier & Diffusion Inpainting: $passed/$total passed (${passed * 100 / total}%)")
        assertTrue(passed >= 14, "Restoration & inpainting benchmark must pass >= 14/15, got $passed/$total")
    }

    // =========================================================================
    // 6. PROFESSIONAL ARABIC RTL LETTERING & READABILITY FLOOR (15 CASES)
    // =========================================================================

    @Test
    fun benchmark06_arabicLetteringReadabilityAndRtl_15cases() {
        var passed = 0
        val total = 15

        // Cases 1-5: Arabic RTL punctuation & cleanup
        if (RojArabicLetteringEngine.prepareArabicForTypesetting("هل أنت بخير ?") == "هل أنت بخير؟") passed++
        if (RojArabicLetteringEngine.prepareArabicForTypesetting("ماذا قلت?!") == "ماذا قلت؟!") passed++
        if (RojArabicLetteringEngine.prepareArabicForTypesetting("نعم, هذا صحيح.") == "نعم، هذا صحيح.") passed++
        if (RojArabicLetteringEngine.prepareArabicForTypesetting("بوم.", RojRegionType.SFX) == "بوم") passed++
        if (RojArabicLetteringEngine.prepareArabicForTypesetting("  انتظر   لحظة  ! ") == "انتظر لحظة!") passed++

        // Cases 6-10: Scene-adaptive styling specs (Shout, Whisper, SFX, Complex Art Halo, Uniform Dialogue)
        val box = RojFloatBox(100f, 100f, 300f, 260f)
        val shoutSpec = RojArabicLetteringEngine.resolveLetteringSpec(
            RojRegionType.SHOUT_DIALOGUE, RojBackgroundType.UNIFORM_WHITE, true, box, 1000, 1400,
        )
        if (shoutSpec.preferBold && shoutSpec.fakeBold) passed++

        val whisperSpec = RojArabicLetteringEngine.resolveLetteringSpec(
            RojRegionType.WHISPER_THOUGHT, RojBackgroundType.UNIFORM_WHITE, true, box, 1000, 1400,
        )
        if (!whisperSpec.preferBold && whisperSpec.skewX < 0f) passed++

        val sfxSpec = RojArabicLetteringEngine.resolveLetteringSpec(
            RojRegionType.SFX, RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE, true, box, 1000, 1400,
        )
        if (sfxSpec.preferBold && sfxSpec.needsOutlineHalo) passed++

        val artSpec = RojArabicLetteringEngine.resolveLetteringSpec(
            RojRegionType.ENGLISH_DIALOGUE, RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE, false, box, 1000, 1400,
        )
        if (artSpec.needsOutlineHalo) passed++

        val uniformSpec = RojArabicLetteringEngine.resolveLetteringSpec(
            RojRegionType.ENGLISH_DIALOGUE, RojBackgroundType.UNIFORM_WHITE, true, box, 1000, 1400,
        )
        if (!uniformSpec.needsOutlineHalo && uniformSpec.readabilityFloorPx >= 11f) passed++

        // Cases 11-15: Readability floor & overflow detection + safe expansion suggestion
        val samples = listOf(
            "مرحباً بك!" to RojFloatBox(100f, 100f, 260f, 180f),
            "هل يعني ذلك أنني رُفضت للتو؟ لكن عادة لا تبقى فتاة هنا!" to RojFloatBox(100f, 100f, 340f, 360f),
            "توقف حالاً!" to RojFloatBox(100f, 100f, 240f, 170f),
            "لم أتوقع أن يحدث هذا أبداً في حياتي كلها." to RojFloatBox(100f, 100f, 320f, 300f),
        )
        for ((ar, rect) in samples) {
            val plan = RojArabicLetteringEngine.computeBalancedLayoutPlan(ar, rect, uniformSpec)
            if (!plan.overflowsBox && plan.respectsReadabilityFloor && plan.lines.isNotEmpty()) passed++
        }

        // Case 15: Tight cramped box triggers overflow flag and suggests safe expansion > original box
        val cramped = RojFloatBox(200f, 200f, 270f, 240f)
        val crampedPlan = RojArabicLetteringEngine.computeBalancedLayoutPlan(
            "هذه جملة عربية طويلة جداً داخل فقاعة ضيقة للغاية يجب توسيعها بأمان.",
            cramped,
            uniformSpec,
        )
        val expanded = RojArabicLetteringEngine.suggestSafeExpansion(cramped, crampedPlan, 1000, 1400)
        if (crampedPlan.overflowsBox && crampedPlan.respectsReadabilityFloor && expanded.width > cramped.width && expanded.height > cramped.height) {
            passed++
        }

        println("[ROJ QA 06] Arabic Lettering, Readability & RTL: $passed/$total passed (${passed * 100 / total}%)")
        assertEquals(total, passed, "All 15 Arabic lettering & RTL cases must pass")
    }

    // =========================================================================
    // 7. v7.1.0 REGRESSION: DEEP-PAGE LINE ORDER, OUTLINED TEXT & 2-TIER TAGS (15 CASES)
    // =========================================================================

    @Test
    fun benchmark07_v710LineOrderOutlinedTextAndTwoTierTagEncyclopedia_15cases() {
        var passed = 0
        val total = 15

        // Case 1: Exact reproduction of y=1000 6-line bubble with varying line heights (26..30px)
        val deepLines = listOf(
            RojLineBox(620f, 1000f, 820f, 1026f, "REALLY?"),
            RojLineBox(600f, 1028f, 840f, 1056f, "OK THEN, I'LL"),
            RojLineBox(605f, 1056f, 835f, 1083f, "WRAP UP YOUR"),
            RojLineBox(610f, 1084f, 830f, 1113f, "FOOD SO YOU"),
            RojLineBox(615f, 1112f, 825f, 1140f, "CAN EAT IT"),
            RojLineBox(650f, 1140f, 790f, 1170f, "LATER."),
        )
        val deepClusters = RojSurgicalCleaner.clusterLines(deepLines.reversed())
        if (deepClusters.size == 1 && deepClusters.first().joinedText == "REALLY? OK THEN, I'LL WRAP UP YOUR FOOD SO YOU CAN EAT IT LATER.") {
            passed++
        }

        // Case 2: Webtoon deep y=12000 multi-line bubble with height jitter never scrambles
        val webtoonLines = listOf(
            RojLineBox(200f, 12000f, 400f, 12024f, "LET'S HAVE"),
            RojLineBox(190f, 12027f, 410f, 12056f, "A \"WELCOME"),
            RojLineBox(195f, 12058f, 405f, 12088f, "HOME\" HUG."),
        )
        val wtClusters = RojSurgicalCleaner.clusterLines(webtoonLines.shuffled())
        if (wtClusters.size == 1 && wtClusters.first().joinedText == "LET'S HAVE A \"WELCOME HOME\" HUG.") {
            passed++
        }

        // Case 3: Dual-polarity white-outlined black text on mid-grey background (lum=155)
        run {
            val w = 140
            val h = 100
            val grey = rgb(155, 155, 155)
            val img = IntArray(w * h) { grey }
            // Draw black stroke + white 1px outline inside box (35..105, 30..70)
            for (y in 40..60) {
                for (x in 45..95 step 6) {
                    img[y * w + x] = rgb(12, 12, 12)
                    img[y * w + x - 1] = rgb(250, 250, 250)
                    img[y * w + x + 1] = rgb(250, 250, 250)
                }
            }
            val box = RojFloatBox(35f, 30f, 105f, 70f)
            val bg = RojBackgroundAnalysis(RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE, grey, true, 50f, 0.3f, 0f)
            RojRestorationEngine.inpaintStrokeMaskDiffusion(img, w, h, 35, 30, 105, 70, bg)
            var residualDark = 0
            var residualWhite = 0
            for (y in 32 until 68) {
                for (x in 37 until 103) {
                    val l = lum(img[y * w + x])
                    if (l < 80) residualDark++
                    if (l > 220) residualWhite++
                }
            }
            if (residualDark == 0 && residualWhite == 0) passed++
        }

        // Cases 4-7: Tier 1 count string parsing
        if (RojSiteTagFetcher.parseCountString("8938") == 8938) passed++
        if (RojSiteTagFetcher.parseCountString("8,938") == 8938) passed++
        if (RojSiteTagFetcher.parseCountString("(8.9K)") == 8900) passed++
        if (RojSiteTagFetcher.parseCountString("1.2M") == 1_200_000) passed++

        // Cases 8-9: Tier 1 HTML scraping (NHentai-style spans & generic tag links)
        val nhHtml = "<span class=\"name\">big ass</span><span class=\"count\">8,938</span>" +
            "<span class=\"name\">big car</span><span class=\"count\">838</span>"
        val nhParsed = RojSiteTagFetcher.parseTagHtml(nhHtml)
        if (nhParsed.size == 2 && nhParsed[0].tag == "big ass" && nhParsed[0].count == 8938) passed++

        val genHtml = "<a href=\"/tag/school-life/\">school life (1,450)</a><a href=\"/tag/fantasy/\">fantasy</a>"
        val genParsed = RojSiteTagFetcher.parseTagHtml(genHtml)
        if (genParsed.size == 2 && genParsed.any { it.tag == "school life" && it.count == 1450 } && genParsed.any { it.tag == "fantasy" && it.count == null }) {
            passed++
        }

        // Cases 10-15: 2-Tier merge, strict user-translation-only, popularity ranking & AR/EN reverse search
        val userDict = listOf(
            RojTagEntry(tag = "big ass", translation = "مؤخرة كبيرة"),
            RojTagEntry(tag = "big car", translation = "سيارة كبيرة"),
            RojTagEntry(tag = "school life", translation = "حياة مدرسية"),
        )
        val siteItems = listOf(
            RojSiteTagItem("big car", 838),
            RojSiteTagItem("big ass", 8938),
            RojSiteTagItem("big sword", 420),
        )
        val pool = RojFuzzyTagMatcher.mergeTier1AndTier2(
            siteItems = siteItems,
            userDictEntries = userDict,
            libraryTags = listOf("isekai", "big sword"),
            userDictionaryResolver = { t -> userDict.firstOrNull { it.tag.equals(t, ignoreCase = true) }?.translation },
        )

        // 10: Query "bi" ranks (8938) big ass FIRST, (838) big car SECOND, (420) big sword THIRD
        val biResults = RojFuzzyTagMatcher.search("bi", pool)
        if (biResults.size >= 3 && biResults[0].canonicalTag == "big ass" && biResults[1].canonicalTag == "big car" && biResults[2].canonicalTag == "big sword") passed++

        // 11: User-translated tag carries saved Arabic translation
        if (biResults.firstOrNull { it.canonicalTag == "big ass" }?.arabicLabel == "مؤخرة كبيرة") passed++

        // 12: Untranslated tag ("big sword") has BLANK arabicLabel (never auto-translated!)
        if (biResults.firstOrNull { it.canonicalTag == "big sword" }?.arabicLabel?.isEmpty() == true) passed++

        // 13: Arabic reverse search ("مؤخرة") finds canonical English tag "big ass"
        val arRes1 = RojFuzzyTagMatcher.search("مؤخرة", pool)
        if (arRes1.firstOrNull()?.canonicalTag == "big ass") passed++

        // 14: Arabic reverse search ("مدرسية") finds Tier 2 encyclopedia tag "school life"
        val arRes2 = RojFuzzyTagMatcher.search("مدرسية", pool)
        if (arRes2.firstOrNull()?.canonicalTag == "school life") passed++

        // 15: Append tag with comma & exclude mode works cleanly
        val appended = RojFuzzyTagMatcher.appendTagWithComma("big ass", "big car", exclude = true)
        if (appended == "big ass, -big car") passed++

        println("[ROJ QA 07] v7.1.0 Line Order, Outlined Text & 2-Tier Tag Encyclopedia: $passed/$total passed (${passed * 100 / total}%)")
        assertEquals(total, passed, "All 15 v7.1.0 regression & tag encyclopedia tests must pass")
    }
}
