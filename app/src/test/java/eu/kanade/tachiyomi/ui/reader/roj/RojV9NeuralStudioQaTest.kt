package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ROJ Studio v9.0.0 — Full Neural Studio & Bulletproof Inflected Glossary QA Suite (40 Cases).
 */
class RojV9NeuralStudioQaTest {

    // =========================================================================
    // 1. 3-ENGINE COMIC OCR ENSEMBLE (SOLVING CUM vs CHM) (10 CASES)
    // =========================================================================

    @Test
    fun v9_01_comicOcrEnsembleSolvesBoldFontMisreads_10cases() {
        var passed = 0
        val total = 10

        // Case 1: Exact reproduction of user's real screenshot 1000681383.jpg!
        val r1 = RojComicOcrEnsemble.reconcileLineEnsemble(
            mlKitText = "AND I'M REALLY GOING TO CHM!",
            paddleText = "AND I'N REALLY GOING T CUM!",
        )
        if (r1 == "AND I'M REALLY GOING TO CUM!") passed++

        // Case 2: Single line CUM! beats CHM!
        val r2 = RojComicOcrEnsemble.reconcileLineEnsemble("CHM!", "CUM!")
        if (r2 == "CUM!") passed++

        // Case 3: Majority vote across 3 engines (ML Kit + Tesseract agree over Paddle)
        val r3 = RojComicOcrEnsemble.reconcileLineEnsemble("WAIT FOR ME!", "WATT FOR ME!", "WAIT FOR ME!")
        if (r3 == "WAIT FOR ME!") passed++

        // Case 4: Valid contraction I'M beats broken I'N
        if (RojComicOcrEnsemble.wordPlausibility("I'M") > RojComicOcrEnsemble.wordPlausibility("I'N")) passed++

        // Case 5: Valid vowel word CUM! beats consonant-only CHM!
        if (RojComicOcrEnsemble.wordPlausibility("CUM!") > RojComicOcrEnsemble.wordPlausibility("CHM!")) passed++

        // Case 6: Valid preposition TO beats stray single letter T
        if (RojComicOcrEnsemble.wordPlausibility("TO") > RojComicOcrEnsemble.wordPlausibility("T")) passed++

        // Case 7: Legitimate consonant SFX (SHHH / HMM) stays plausible
        if (RojComicOcrEnsemble.wordPlausibility("SHHH") >= 0.6f && RojComicOcrEnsemble.wordPlausibility("HMM") >= 0.6f) passed++

        // Case 8: Single engine fallback returns clean text
        if (RojComicOcrEnsemble.reconcileLineEnsemble("HELLO WORLD", "") == "HELLO WORLD") passed++

        // Case 9: Empty inputs safely return empty string
        if (RojComicOcrEnsemble.reconcileLineEnsemble("", "", "").isEmpty()) passed++

        // Case 10: Different word counts picks higher quality complete sentence
        val r10 = RojComicOcrEnsemble.reconcileLineEnsemble("CHM", "I AM GOING TO CUM!")
        if (r10 == "I AM GOING TO CUM!") passed++

        println("[ROJ v9 QA 01] 3-Engine Comic OCR Ensemble: $passed/$total passed")
        assertEquals(total, passed, "All 10 Comic OCR Ensemble cases must pass")
    }

    // =========================================================================
    // 2. BULLETPROOF INFLECTED CONTEXT-AWARE GLOSSARY (20 CASES)
    // =========================================================================

    @Test
    fun v9_02_bulletproofInflectedContextGlossary_20cases() {
        var passed = 0
        val total = 20

        val cumEntry = RojGlossaryEntry(source = "cum", target = "قذف", scopeType = RojGlossaryScopeType.GLOBAL)
        val sectEntry = RojGlossaryEntry(source = "sect", target = "الطائفة", scopeType = RojGlossaryScopeType.GLOBAL)
        val entries = listOf(cumEntry, sectEntry)

        // Cases 1-4: English inflection expansion
        val cumForms = RojBulletproofGlossary.expandEnglishInflections("cum")
        if (cumForms.containsAll(listOf("cum", "cums", "cumming", "cummed"))) passed++

        val comeForms = RojBulletproofGlossary.expandEnglishInflections("come")
        if (comeForms.containsAll(listOf("come", "comes", "coming", "came"))) passed++

        val stopForms = RojBulletproofGlossary.expandEnglishInflections("stop")
        if (stopForms.contains("stopping")) passed++

        val sectForms = RojBulletproofGlossary.expandEnglishInflections("sect")
        if (sectForms.containsAll(listOf("sect", "sects"))) passed++

        // Cases 5-10: Context & genre disambiguation (I'm cumming vs I'm coming home!)
        // 5: Direct "I'm cumming!" ALWAYS matches cumEntry even in general genre
        if (RojBulletproofGlossary.shouldApplyTermInContext(cumEntry, "I'm cumming!", "", "general")) passed++

        // 6: "AND I'M REALLY GOING TO CUM!" ALWAYS matches cumEntry
        if (RojBulletproofGlossary.shouldApplyTermInContext(cumEntry, "AND I'M REALLY GOING TO CUM!", "", "general")) passed++

        // 7: "I'm coming!" in hentai genre matches cumEntry
        if (RojBulletproofGlossary.shouldApplyTermInContext(cumEntry, "Ah... I'm coming!", "", "hentai")) passed++

        // 8: "I'm coming!" with explicit context ("feels so good inside") matches even in general genre
        if (RojBulletproofGlossary.shouldApplyTermInContext(cumEntry, "I'm coming!", "It feels so good inside!", "general")) passed++

        // 9: "I'm coming home!" in general genre MUST NOT trigger قذف!
        if (!RojBulletproofGlossary.shouldApplyTermInContext(cumEntry, "I'm coming home!", "", "general")) passed++

        // 10: "Come here right now!" even in hentai genre MUST NOT trigger قذف!
        if (!RojBulletproofGlossary.shouldApplyTermInContext(cumEntry, "Come here right now!", "", "hentai")) passed++

        // Cases 11-14: Token-Locking round-trip for Public Cloud Translators (Google / DeepL / MyMemory)
        val locked1 = RojBulletproofGlossary.lockTermsForCloudTranslator(
            sourceText = "I'm cumming!",
            activeEntries = entries,
            activeGenre = "hentai",
        )
        if (locked1.lockedSource.contains("ZXQ0Q") && locked1.tokenMap.size == 1) passed++

        val unlocked1 = RojBulletproofGlossary.unlockTermsFromCloudTranslator(
            translatedText = "أنا ZXQ0Q!",
            locked = locked1,
            originalEnglish = "I'm cumming!",
        )
        if (unlocked1 == "أنا أقذف!") passed++

        // 13: Non-explicit sentence is NOT locked for cumEntry
        val lockedNormal = RojBulletproofGlossary.lockTermsForCloudTranslator(
            sourceText = "I'm coming home soon!",
            activeEntries = entries,
            activeGenre = "general",
        )
        if (lockedNormal.tokenMap.isEmpty() && lockedNormal.lockedSource == "I'm coming home soon!") passed++

        // 14: Plural inflection "sects" locks & unlocks cleanly
        val lockedSect = RojBulletproofGlossary.lockTermsForCloudTranslator("The two sects clashed.", entries)
        if (lockedSect.tokenMap.size == 1 && RojBulletproofGlossary.unlockTermsFromCloudTranslator("اشتبكت ZXQ0Q.", lockedSect, "The two sects clashed.").contains("الطائفة")) passed++

        // Cases 15-18: Mandatory AI Glossary Prompt Block & Post-Translation Euphemism Repair
        val aiBlock = RojBulletproofGlossary.buildMandatoryAiGlossaryBlock(
            listOf("AND I'M REALLY GOING TO CUM!"),
            entries,
            "hentai",
        )
        if (aiBlock.contains("MANDATORY USER GLOSSARY") && aiBlock.contains("قذف")) passed++

        // 16: AI block is empty when no terms match in context
        val aiBlockEmpty = RojBulletproofGlossary.buildMandatoryAiGlossaryBlock(
            listOf("I'm coming home tomorrow."),
            entries,
            "general",
        )
        if (aiBlockEmpty.isEmpty()) passed++

        // 17: Post-translation repair catches euphemism "سآتي" when source has "cum"
        val repaired1 = RojBulletproofGlossary.verifyAndRepairPostTranslation(
            sourceEnglish = "I'm really going to cum!",
            translatedArabic = "سآتي حقاً!",
            activeEntries = entries,
            activeGenre = "hentai",
        )
        if (repaired1.contains("قذف")) passed++

        // 18: Post-translation repair catches OCR/transliteration slip "تشم" when source has "cum"
        val repaired2 = RojBulletproofGlossary.verifyAndRepairPostTranslation(
            sourceEnglish = "Going to cum!",
            translatedArabic = "إلى تشم!",
            activeEntries = entries,
            activeGenre = "hentai",
        )
        if (repaired2.contains("قذف")) passed++

        // Cases 19-20: Default global glossary resolution applies across ANY mangaId
        val resolvedAnyManga = RojGlossaryStore.resolveFor(entries, mangaId = 999999L, activeGenre = "general")
        if (resolvedAnyManga.any { it.source == "cum" && it.target == "قذف" }) passed++
        if (resolvedAnyManga.size == 2) passed++

        println("[ROJ v9 QA 02] Bulletproof Inflected Context Glossary: $passed/$total passed")
        assertEquals(total, passed, "All 20 Bulletproof Glossary cases must pass")
    }

    // =========================================================================
    // 3. NEURAL DETECTOR NMS, LAMA CONTEXT CROP & CONFIG TOGGLES (10 CASES)
    // =========================================================================

    @Test
    fun v9_03_neuralDetectorNmsLamaCropAndConfig_10cases() {
        var passed = 0
        val total = 10

        // Cases 1-3: NMS removes overlapping duplicate detections while preserving distinct bubbles
        val b1 = RojFloatBox(100f, 100f, 250f, 220f)
        val b1Dup = RojFloatBox(104f, 102f, 248f, 218f)
        val b2 = RojFloatBox(400f, 100f, 550f, 220f)
        val kept = RojNeuralDetector.applyNms(listOf(b1 to 0.92f, b1Dup to 0.78f, b2 to 0.88f), 0.45f)
        if (kept.size == 2) passed++
        if (RojNeuralDetector.computeIoU(b1, b1Dup) > 0.85f) passed++
        if (RojNeuralDetector.computeIoU(b1, b2) == 0f) passed++

        // Cases 4-6: LaMa context crop stays strictly inside image bounds and expands >= 1.5x around small boxes
        val smallBox = RojFloatBox(400f, 400f, 500f, 480f)
        val crop = RojNeuralInpainter.computeContextCropBox(smallBox, 1000, 1400)
        if (crop.left >= 0f && crop.top >= 0f && crop.right <= 1000f && crop.bottom <= 1400f) passed++
        if (crop.width >= smallBox.width * 1.5f && crop.height >= smallBox.height * 1.5f) passed++

        val cornerBox = RojFloatBox(5f, 5f, 95f, 75f)
        val cornerCrop = RojNeuralInpainter.computeContextCropBox(cornerBox, 1000, 1400)
        if (cornerCrop.left == 0f && cornerCrop.top == 0f && cornerCrop.right <= 1000f) passed++

        // Cases 7-10: v9.0.0 Preferences defaults (Neural ON by default, Vision-AI Rescue optional OFF by default)
        val cfg = RojTranslatorConfig()
        if (cfg.enableNeuralModels) passed++
        if (!cfg.enableVisionAiRescue) passed++
        if (RojNeuralInpainter.MODEL_SIZE == 512) passed++
        if (RojGlossaryScopeType.GLOBAL.id == "global") passed++

        println("[ROJ v9 QA 03] Neural Detector NMS, LaMa Crop & Config: $passed/$total passed")
        assertEquals(total, passed, "All 10 Neural Studio cases must pass")
    }
}
