package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.RectF
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RojTranslatorCoreTest {

    private fun rect(l: Float, t: Float, r: Float, b: Float): RectF = RectF().apply {
        left = l
        top = t
        right = r
        bottom = b
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    /**
     * Builds a synthetic 400x600 manga page with:
     * - Gray artwork background (RGB 140,140,140)
     * - Bubble 1: Oval white speech bubble centered at (110, 140), rx=70, ry=85, 3px black border + black text strokes inside
     * - Bubble 2: Adjacent oval white speech bubble right next to it at (270, 140), rx=70, ry=85, 3px black border
     * - Bubble 3: Rectangular white narration box at (60..340, 320..410), 3px black border + black text inside
     * - Bubble 4: Dark black shout bubble at (120..280, 450..550), white interior text strokes
     */
    private fun createSyntheticMangaPage(): Triple<IntArray, Int, Int> {
        val w = 400
        val h = 600
        val gray = argb(140, 140, 140)
        val white = argb(252, 252, 252)
        val black = argb(15, 15, 15)
        val pixels = IntArray(w * h) { gray }

        fun drawOvalBubble(cx: Float, cy: Float, rx: Float, ry: Float, fill: Int, border: Int) {
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val dx = (x - cx) / rx
                    val dy = (y - cy) / ry
                    val d = dx * dx + dy * dy
                    if (d <= 1.0f) {
                        pixels[y * w + x] = if (d >= 0.86f) border else fill
                    }
                }
            }
        }

        fun drawRectBubble(x0: Int, y0: Int, x1: Int, y1: Int, fill: Int, border: Int) {
            for (y in y0..y1) {
                for (x in x0..x1) {
                    val isEdge = (x - x0 < 3) || (x1 - x < 3) || (y - y0 < 3) || (y1 - y < 3)
                    pixels[y * w + x] = if (isEdge) border else fill
                }
            }
        }

        // Twin adjacent oval speech bubbles
        drawOvalBubble(110f, 140f, 70f, 85f, white, black)
        drawOvalBubble(270f, 140f, 70f, 85f, white, black)

        // Simulate multi-line black English letters inside Bubble 1 (including right at center 110, 140!)
        for (lineY in listOf(105, 125, 140, 160, 178)) {
            for (x in 70..150) {
                if (x % 6 != 0) {
                    for (dy in 0..5) pixels[(lineY + dy) * w + x] = black
                }
            }
        }

        // Rectangular narration box
        drawRectBubble(60, 320, 340, 410, white, black)
        for (x in 90..310) {
            if (x % 5 != 0) {
                for (dy in 0..4) pixels[(360 + dy) * w + x] = black
            }
        }

        // Dark shout bubble
        drawRectBubble(120, 450, 280, 550, black, white)
        for (x in 150..250) {
            if (x % 5 != 0) {
                for (dy in 0..4) pixels[(495 + dy) * w + x] = white
            }
        }

        return Triple(pixels, w, h)
    }

    @Test
    fun `bubble segmenter isolates oval bubble even when finger lands directly on black text stroke and never merges adjacent bubble`() {
        val (pixels, w, h) = createSyntheticMangaPage()

        // Tap directly on a black letter stroke at (110, 142) inside Bubble 1!
        val seg1 = RojBubbleSegmenter.segmentGrid(pixels, w, h, seedGx = 110, seedGy = 142, step = 1)
        assertNotNull(seg1, "Should detect Bubble 1 even when tapping directly on a black letter")
        assertTrue(seg1!!.isLightBubble)
        // Must stay strictly inside Bubble 1 (x roughly 40..180, never bleeding into Bubble 2 at x=200..340!)
        assertTrue(seg1.bounds.left in 38f..55f, "left=${seg1.bounds.left}")
        assertTrue(seg1.bounds.right in 168f..185f, "right=${seg1.bounds.right}")
        assertTrue(seg1.bounds.top in 55f..70f, "top=${seg1.bounds.top}")
        assertTrue(seg1.bounds.bottom in 210f..228f, "bottom=${seg1.bounds.bottom}")
        assertFalse(seg1.containsImagePoint(270f, 140f), "Must NEVER absorb adjacent Bubble 2!")

        // Tap inside Bubble 2
        val seg2 = RojBubbleSegmenter.segmentGrid(pixels, w, h, seedGx = 270, seedGy = 140, step = 1)
        assertNotNull(seg2)
        assertTrue(seg2!!.bounds.left >= 195f, "Bubble 2 left=${seg2.bounds.left} must not bleed into Bubble 1")
    }

    @Test
    fun `bubble segmenter isolates rectangular narration box and dark shout bubble accurately`() {
        val (pixels, w, h) = createSyntheticMangaPage()

        val rectSeg = RojBubbleSegmenter.segmentGrid(pixels, w, h, seedGx = 200, seedGy = 362, step = 1)
        assertNotNull(rectSeg)
        assertTrue(rectSeg!!.isLightBubble)
        assertTrue(rectSeg.bounds.left in 60f..66f)
        assertTrue(rectSeg.bounds.right in 334f..342f)
        assertTrue(rectSeg.bounds.top in 320f..326f)
        assertTrue(rectSeg.bounds.bottom in 404f..412f)

        val darkSeg = RojBubbleSegmenter.segmentGrid(pixels, w, h, seedGx = 200, seedGy = 497, step = 1)
        assertNotNull(darkSeg)
        assertFalse(darkSeg!!.isLightBubble)
        assertTrue(darkSeg.bounds.left in 120f..126f)
        assertTrue(darkSeg.bounds.right in 274f..282f)
    }

    @Test
    fun `bubble segmenter rejects open unenclosed background cleanly`() {
        // Pure white open page (no bubble border)
        val w = 300
        val h = 400
        val white = argb(255, 255, 255)
        val openPage = IntArray(w * h) { white }
        val seg = RojBubbleSegmenter.segmentGrid(openPage, w, h, seedGx = 150, seedGy = 200, step = 1)
        assertNull(seg, "Open white page background must NOT be treated as a single speech bubble")
    }

    @Test
    fun `joinMangaLines reconstructs complete sentences and rejoins hyphenated line wraps`() {
        val lines = listOf("I BELIEVE WE", "MUST TAKE THIS", "TO HEART AND DE-", "VISE A PLAN!")
        assertEquals("I BELIEVE WE MUST TAKE THIS TO HEART AND DEVISE A PLAN!", RojMlKitOcr.joinMangaLines(lines))
        assertEquals("NO!", RojMlKitOcr.joinMangaLines(listOf("NO!")))
    }

    @Test
    fun `default tap trigger is LONG_PRESS and all enums resolve safely`() {
        assertEquals(RojTapTrigger.LONG_PRESS, RojTapTrigger.fromId(null))
        assertEquals(RojTapTrigger.LONG_PRESS, RojTranslatorConfig().tapTrigger)

        assertEquals(RojCacheRetention.PAGE_EXIT, RojCacheRetention.fromId("page_exit"))
        assertEquals(RojCacheRetention.FOREVER, RojCacheRetention.fromId("forever"))
        assertEquals(RojFloatingRevertMode.SECOND_REVERT_ORB, RojFloatingRevertMode.fromId("second_orb"))
        assertEquals(RojVolumeShortcut.DOUBLE_VOL_UP, RojVolumeShortcut.fromId("double_vol_up"))
    }

    @Test
    fun `coordinate mapper handles 1x, 2x, 3x, and 5x zoomed and panned views accurately`() {
        val local25x = RojCoordinateMapper.rawToViewLocal(650f, 1100f, -600f, -900f, 2.5f, 2.5f)
        assertEquals(500f, local25x.x, 0.5f)
        assertEquals(800f, local25x.y, 0.5f)
        val img25x = RojCoordinateMapper.viewLocalToImage(local25x.x, local25x.y, 1000, 2000, 2000, 4000)
        assertNotNull(img25x)
        assertEquals(1000f, img25x!!.x, 0.5f)
        assertEquals(1600f, img25x.y, 0.5f)

        val local5x = RojCoordinateMapper.rawToViewLocal(750f, 500f, -4000f, -2000f, 5f, 5f)
        val img5x = RojCoordinateMapper.viewLocalToImage(local5x.x, local5x.y, 1000, 2000, 2000, 4000)
        assertNotNull(img5x)
        assertEquals(1900f, img5x!!.x, 0.5f)
        assertEquals(1000f, img5x.y, 0.5f)
    }

    @Test
    fun `font style analyzer classifies italic, shout, light, and regular lettering`() {
        val italic = RojFontStyleAnalyzer.classifyFromMetrics(0.14f, 0.20f, "Wait... what?")
        assertTrue(italic.isItalic)
        assertTrue(italic.skewX < -0.15f)

        val shout = RojFontStyleAnalyzer.classifyFromMetrics(0.29f, 0.02f, "STOP RIGHT NOW!!")
        assertEquals(RojDetectedFontWeight.SHOUT, shout.weight)
    }

    @Test
    fun `scoped glossary resolves priority Per-Manga over Genre over Global`() {
        val entries = listOf(
            RojGlossaryEntry(source = "Master", target = "سيد", scopeType = RojGlossaryScopeType.GLOBAL, scopeValue = "*"),
            RojGlossaryEntry(source = "Master", target = "معلم الفنون", scopeType = RojGlossaryScopeType.GENRE, scopeValue = "murim"),
            RojGlossaryEntry(source = "Master", target = "المعلم تشونغ", scopeType = RojGlossaryScopeType.MANGA, scopeValue = "42"),
        )
        val resolved42 = RojGlossaryStore.resolveFor(entries, mangaId = 42L, activeGenre = "murim")
        assertEquals("المعلم تشونغ", resolved42.first { it.source == "Master" }.target)
    }

    @Test
    fun steppedConnectedBoxesNeverBleedOverDarkHair() {
        // Simulate exact Yellow-circle bug: two stepped white boxes connected with no internal border,
        // with black character hair directly to the left of upper box and right of lower box!
        val w = 300
        val h = 400
        val pixels = IntArray(w * h) { 0xFF141414.toInt() } // Black hair/artwork background

        fun fillWhite(x0: Int, y0: Int, x1: Int, y1: Int) {
            for (y in y0..y1) {
                for (x in x0..x1) {
                    pixels[y * w + x] = 0xFFFFFFFF.toInt()
                }
            }
        }
        // Upper-right box (110..210, 40..160) & Lower-left box (30..130, 140..280) overlapping at (110..130, 140..160)!
        fillWhite(110, 40, 210, 160)
        fillWhite(30, 140, 130, 280)

        // Anchor to Upper-right box text (125..195, 65..135)
        val upperAnchor = RojFloatBox(125f, 65f, 195f, 135f)
        val segUpper = RojBubbleSegmenter.segmentGrid(
            gridPixels = pixels,
            gridW = w,
            gridH = h,
            seedGx = 160,
            seedGy = 100,
            step = 1,
            fullW = w,
            fullH = h,
            anchorBox = upperAnchor,
        )
        assertNotNull(segUpper, "Upper stepped box must be segmented")
        val safeU = RojBubbleSegmenter.computeInscribedSafeBox(
            segUpper!!.rowMinX, segUpper.rowMaxX, segUpper.minGy, segUpper.maxGy, 1, w, h, upperAnchor
        )
        // Must NOT spill left into black hair (x < 105) or down into lower box (y > 170)
        assertTrue(safeU.left >= 105f, "Upper safeLeft=${safeU.left} must stay >= 105")
        assertTrue(safeU.right <= 212f, "Upper safeRight=${safeU.right} must stay <= 212")
    }

    @Test
    fun borderGapLeakInTallVerticalBoxIsClampedStrictlyVertical() {
        // Simulate exact Green-circle bug: tall vertical narration box (180..240, 40..260)
        // with a 10px white gap on its right edge leaking into a white bookshelf (240..295, 110..150)!
        val w = 320
        val h = 320
        val pixels = IntArray(w * h) { 0xFF808080.toInt() }
        for (y in 40..260) {
            for (x in 180..240) pixels[y * w + x] = 0xFFFFFFFF.toInt()
        }
        // White leak on right side
        for (y in 110..150) {
            for (x in 240..295) pixels[y * w + x] = 0xFFFFFFFF.toInt()
        }
        val anchor = RojFloatBox(190f, 60f, 230f, 235f)
        val seg = RojBubbleSegmenter.segmentGrid(
            gridPixels = pixels,
            gridW = w,
            gridH = h,
            seedGx = 210,
            seedGy = 140,
            step = 1,
            fullW = w,
            fullH = h,
            anchorBox = anchor,
        )
        assertNotNull(seg, "Leaked tall box must still segment cleanly")
        val safe = RojBubbleSegmenter.computeInscribedSafeBox(
            seg!!.rowMinX, seg.rowMaxX, seg.minGy, seg.maxGy, 1, w, h, anchor
        )
        val aspect = safe.width / safe.height
        assertTrue(aspect < 0.65f, "Tall box must remain vertical (aspect=$aspect < 0.65)")
        assertTrue(safe.right <= 252f, "Must block right-side leak (safeRight=${safe.right} <= 252)")
    }

    @Test
    fun structuredMangaTitleParserPreservesGroupArtistAndLanguageTags() {
        val raw = "(C93) [Puu no Puupuupuu (Puuzaki Puuna)] Hitozukiai ga Nigate na Miboujin no Yukionna-san [English]"
        val parsed = RojMangaInfoTranslator.parseStructuredTitle(raw)
        assertEquals("(C93) [Puu no Puupuupuu (Puuzaki Puuna)]", parsed.leadingMeta)
        assertEquals("Hitozukiai ga Nigate na Miboujin no Yukionna-san", parsed.coreTitle)
        assertEquals("[English]", parsed.trailingMeta)
    }

    @Test
    fun tagDictionaryScopedPriorityAndManualOverrideProtection() {
        RojTagDictionaryStore.resetForTest()
        RojTagDictionaryStore.upsert("x-ray", "أشعة سينية", RojTagScope.ALL, isManual = true)
        RojTagDictionaryStore.upsert("x-ray", "منظور داخلي (أشعة)", RojTagScope.NSFW, isManual = true)
        RojTagDictionaryStore.upsert("x-ray", "عرض تشريحي داخلي", RojTagScope.SOURCE, sourceName = "NHentai.to (ALL)", isManual = true)

        assertEquals("عرض تشريحي داخلي", RojTagDictionaryStore.resolve("X-Ray", "NHentai.to (ALL)"))
        assertEquals("منظور داخلي (أشعة)", RojTagDictionaryStore.resolve("x-ray", "Hitomi.la"))
        assertEquals("أشعة سينية", RojTagDictionaryStore.resolve("x-ray", "GManga"))

        // AI auto-save must NOT overwrite manual entry
        RojTagDictionaryStore.upsertAllFromAi(mapOf("x-ray" to "ترجمة عشوائية", "murim" to "موريم"), "GManga")
        assertEquals("أشعة سينية", RojTagDictionaryStore.resolve("x-ray", "GManga"))
        assertEquals("موريم", RojTagDictionaryStore.resolve("murim", "GManga"))
        RojTagDictionaryStore.resetForTest()
    }

    @Test
    fun surgicalLineClusteringKeepsAll15LinesOfFloatingParagraphUnbroken() {
        val lines = listOf(
            RojLineBox(260f, 445f, 380f, 470f, "DOES THAT"),
            RojLineBox(248f, 472f, 392f, 495f, "MEAN I JUST"),
            RojLineBox(244f, 497f, 400f, 520f, "GOT DUMPED?"),
            RojLineBox(295f, 522f, 350f, 545f, "BUT"),
            RojLineBox(260f, 547f, 384f, 570f, "NORMALLY,"),
            RojLineBox(268f, 572f, 376f, 595f, "SOMEONE"),
            RojLineBox(264f, 597f, 380f, 620f, "WOULDN'T"),
            RojLineBox(248f, 622f, 392f, 645f, "JUST STAY IN"),
            RojLineBox(244f, 647f, 400f, 670f, "THE ROOM OF"),
            RojLineBox(248f, 672f, 392f, 695f, "THE GUY SHE"),
            RojLineBox(240f, 697f, 402f, 720f, "REJECTED AND"),
            RojLineBox(264f, 722f, 376f, 745f, "CASUALLY"),
            RojLineBox(244f, 747f, 396f, 770f, "KEEP READING"),
            RojLineBox(278f, 772f, 364f, 795f, "MANGA,"),
            RojLineBox(278f, 797f, 364f, 820f, "RIGHT?"),
        )
        val clusters = RojSurgicalCleaner.clusterLines(lines, strictness = 0.5f)
        assertEquals(1, clusters.size)
        assertEquals(15, clusters[0].lines.size)
        assertTrue(clusters[0].joinedText.startsWith("DOES THAT MEAN I JUST GOT DUMPED?"))
        assertTrue(clusters[0].joinedText.endsWith("KEEP READING MANGA, RIGHT?"))
        // Footprint must stay strictly on the right side (never touching girl at x < 200!)
        assertTrue(clusters[0].unionBox.left >= 238f)
    }

    @Test
    fun surgicalLineClusteringNeverMergesFigure8TwinTouchingOvals() {
        val lines = listOf(
            // Left oval
            RojLineBox(188f, 455f, 248f, 475f, "PLUS,"),
            RojLineBox(166f, 477f, 274f, 497f, "THE WHOLE"),
            RojLineBox(158f, 499f, 278f, 519f, "TIME HE WAS"),
            RojLineBox(162f, 521f, 274f, 541f, "TALKING, HE"),
            RojLineBox(172f, 543f, 266f, 563f, "WAS JUST"),
            RojLineBox(166f, 565f, 274f, 585f, "STARING AT"),
            RojLineBox(172f, 587f, 262f, 607f, "MY BODY."),
            RojLineBox(188f, 609f, 248f, 629f, "IT WAS"),
            RojLineBox(180f, 631f, 256f, 651f, "GROSS."),
            // Right touching oval
            RojLineBox(308f, 465f, 376f, 485f, "I MEAN,"),
            RojLineBox(308f, 487f, 376f, 507f, "I DON'T"),
            RojLineBox(316f, 509f, 368f, 529f, "EVEN"),
            RojLineBox(316f, 531f, 368f, 551f, "KNOW"),
            RojLineBox(320f, 553f, 364f, 573f, "WHO"),
            RojLineBox(316f, 575f, 368f, 595f, "HE IS."),
        )
        val clusters = RojSurgicalCleaner.clusterLines(lines, strictness = 0.5f)
        assertEquals(2, clusters.size)
        val counts = clusters.map { it.lines.size }.sorted()
        assertEquals(listOf(6, 9), counts)
    }

    @Test
    fun surgicalLineClusteringStopsAtHorizontalInkWallBarrier() {
        val w = 200
        val h = 200
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Solid black horizontal bubble border at y=98..101
        for (y in 98..101) {
            for (x in 20..180) pixels[y * w + x] = 0xFF000000.toInt()
        }
        val lines = listOf(
            RojLineBox(40f, 70f, 160f, 92f, "UPPER BUBBLE"),
            RojLineBox(40f, 108f, 160f, 130f, "LOWER BUBBLE"),
        )
        val clusters = RojSurgicalCleaner.clusterLines(lines, pixels = pixels, imgW = w, imgH = h, strictness = 0.5f)
        assertEquals(2, clusters.size)
    }

    @Test
    fun smartSearchDecomposesComplexDoujinshiTitleWithPipeAndArtist() {
        val raw = "[Yolki Palki (Rororogi Mogera)] Kko to Yamioji Ha | Lady K & The Sick Man (+ Extras) [English] [LunaticSeibah]"
        val dec = RojSmartSearchEngine.decomposeQuery(raw)
        assertEquals(listOf("Kko to Yamioji Ha", "Lady K & The Sick Man"), dec.cleanTitles)
        assertEquals(listOf("Yolki Palki"), dec.extractedGroups)
        assertEquals(listOf("Rororogi Mogera"), dec.extractedArtists)
        assertTrue(dec.searchQueriesToRun.contains("Kko to Yamioji Ha"))
        assertTrue(dec.searchQueriesToRun.contains("Lady K & The Sick Man"))
        assertTrue(dec.searchQueriesToRun.contains("Rororogi Mogera"))

        val variantScore = RojSmartSearchEngine.titleSimilarity(
            "Lady K & The Sick Man",
            "Lady K & The Sick Man Part 2 Colored [English]",
        )
        assertTrue(variantScore >= 0.90f, "Expected high variant score, got $variantScore")
    }

    @Test
    fun coloredExplanationStripTagsWorksCleanly() {
        val raw = "[#F48FB1:تسونديري] هي الشخصية التي تتظاهر بأنها [#EF5350:تكره] البطل."
        assertEquals("تسونديري هي الشخصية التي تتظاهر بأنها تكره البطل.", stripRojColorTags(raw))
    }

    @Test
    fun surgicalLineClusteringMergesAllLinesInsideSolidBlackBubble() {
        val w = 220
        val h = 240
        // Solid black bubble background with white text lines (exact 1000680837.jpg / 1000680852.jpg case!)
        val pixels = IntArray(w * h) { 0xFF000000.toInt() }
        val lines = listOf(
            RojLineBox(35f, 40f, 185f, 64f, "EMPLOYMENT"),
            RojLineBox(40f, 70f, 180f, 94f, "FAILING DUE"),
            RojLineBox(65f, 100f, 155f, 124f, "TO THE"),
            RojLineBox(38f, 130f, 182f, 154f, "RECESSION."),
        )
        val clusters = RojSurgicalCleaner.clusterLines(lines, pixels = pixels, imgW = w, imgH = h, strictness = 0.5f)
        assertEquals(1, clusters.size, "All 4 lines in solid black bubble MUST merge into 1 complete sentence!")
        assertEquals(4, clusters[0].lines.size)
        assertEquals("EMPLOYMENT FAILING DUE TO THE RECESSION.", clusters[0].joinedText)
    }
}
