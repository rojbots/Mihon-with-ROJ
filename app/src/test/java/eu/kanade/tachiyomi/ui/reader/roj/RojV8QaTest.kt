package eu.kanade.tachiyomi.ui.reader.roj

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ROJ v8.0.0 — Exhaustive 50-Case QA Regression & Feature Test Suite.
 *
 * Tests all v8.0.0 pillars thoroughly to ensure zero regressions and zero conflicts:
 * 1. Smart Non-AI Morphological Arabic Glossary (15 cases)
 * 2. Advanced Search Boolean OR, -exclude & N% Tag Overlap (15 cases)
 * 3. 3-Way SFW|ALL|NSFW Source Filter + Author/Artist/Series Specialization (10 cases)
 * 4. Customizable Reader Panel & Manga Page Display Settings Enums/Invariants (10 cases)
 */
class RojV8QaTest {

    // =========================================================================
    // 1. SMART NON-AI MORPHOLOGICAL ARABIC GLOSSARY (15 CASES)
    // =========================================================================

    @Test
    fun v8_01_smartMorphologicalGlossary_15cases() {
        var passed = 0
        val total = 15

        val entries = listOf(
            RojGlossaryEntry(source = "cultivation", target = "صقل الطاقة"),
            RojGlossaryEntry(source = "sect", target = "الطائفة"),
            RojGlossaryEntry(source = "Mount Hua Sect", target = "طائفة جبل هوا"),
            RojGlossaryEntry(source = "guild", target = "النقابة|الجمعية|الاتحاد"),
            RojGlossaryEntry(source = "dungeon", target = "الزنزانة"),
            RojGlossaryEntry(source = "master", target = "المعلم"),
            RojGlossaryEntry(source = "Yukirin", target = "يوكيرين"),
        )

        // 1. Built-in alias replacement: الزراعة -> صقل الطاقة
        val r1 = RojSmartGlossaryEngine.applySmartGlossary("His cultivation is strong.", "الزراعة لديه قوية.", entries)
        if (r1.contains("صقل الطاقة") && !r1.contains("الزراعة")) passed++

        // 2. Source-verified trigger: if "cultivation" NOT in English source, NEVER touch "الزراعة" (real farming!)
        val r2 = RojSmartGlossaryEngine.applySmartGlossary("Farming vegetables is peaceful.", "الزراعة للخضروات هادئة.", entries)
        if (r2 == "الزراعة للخضروات هادئة.") passed++

        // 3. Longest-phrase-first: "Mount Hua Sect" wins over "Sect"
        val r3 = RojSmartGlossaryEngine.applySmartGlossary("Welcome to Mount Hua Sect!", "أهلاً بك في Mount Hua Sect!", entries)
        if (r3.contains("طائفة جبل هوا")) passed++

        // 4. Custom pipe alias replacement: الجمعية -> النقابة
        val r4 = RojSmartGlossaryEngine.applySmartGlossary("Join the guild now.", "انضم إلى الجمعية الآن.", entries)
        if (r4.contains("النقابة") && !r4.contains("الجمعية")) passed++

        // 5. Arabic preposition clitic `ب` preserved cleanly: بالفرقة -> بالطائفة (no double الال)
        val r5 = RojSmartGlossaryEngine.applySmartGlossary("Proud of the sect.", "فخور بالفرقة.", entries)
        if (r5.contains("بالطائفة") && !r5.contains("الال")) passed++

        // 6. Arabic preposition clitic `ل` + `ال` contracts cleanly to `لل`: للفرقة -> للطائفة
        val r6 = RojSmartGlossaryEngine.applySmartGlossary("Loyal to the sect.", "مخلص للفرقة.", entries)
        if (r6.contains("للطائفة") && !r6.contains("لالطائفة")) passed++

        // 7. Arabic conjunction `و` preserved cleanly: والقبو -> والزنزانة
        val r7 = RojSmartGlossaryEngine.applySmartGlossary("The monster and dungeon.", "الوحش والقبو.", entries)
        if (r7.contains("والزنزانة") && !r7.contains("الال")) passed++

        // 8. Possessive suffix `ي` with `ة` -> `ت`: فرقتي -> طائفتي
        val r8 = RojSmartGlossaryEngine.applySmartGlossary("Save my sect!", "أنقذ فرقتي!", entries)
        if (r8.contains("طائفتي")) passed++

        // 9. Possessive suffix `ها`: فرقتها -> طائفتها
        val r9 = RojSmartGlossaryEngine.applySmartGlossary("She leads her sect.", "هي تقود فرقتها.", entries)
        if (r9.contains("طائفتها")) passed++

        // 10. Leaked untranslated English name replaced cleanly: Yukirin -> يوكيرين
        val r10 = RojSmartGlossaryEngine.applySmartGlossary("Hey Yukirin!", "مرحباً Yukirin!", entries)
        if (r10 == "مرحباً يوكيرين!") passed++

        // 11. Already-correct Arabic target stays untouched without double prefix
        val r11 = RojSmartGlossaryEngine.applySmartGlossary("Enter the dungeon.", "ادخل الزنزانة.", entries)
        if (r11 == "ادخل الزنزانة.") passed++

        // 12. Possessive helper converts ة -> ت and strips ال
        if (RojSmartGlossaryEngine.attachPossessiveArabic("الطائفة", "نا") == "طائفتنا") passed++

        // 13. Whole-word boundary check prevents partial English match ("insect" != "sect")
        if (!RojSmartGlossaryEngine.containsWholeEnglishTerm("That insect is huge", "sect")) passed++

        // 14. Empty glossary returns original translation unchanged
        if (RojSmartGlossaryEngine.applySmartGlossary("Hello", "مرحباً", emptyList()) == "مرحباً") passed++

        // 15. Multiple terms in one sentence apply coherently together
        val r15 = RojSmartGlossaryEngine.applySmartGlossary("The guild entered the dungeon.", "الجمعية دخلت القبو.", entries)
        if (r15.contains("النقابة") && r15.contains("الزنزانة")) passed++

        println("[ROJ v8 QA 01] Smart Non-AI Morphological Glossary: $passed/$total passed")
        assertEquals(total, passed, "All 15 Smart Glossary cases must pass")
    }

    // =========================================================================
    // 2. ADVANCED SEARCH BOOLEAN OR, -EXCLUDE & N% TAG OVERLAP (15 CASES)
    // =========================================================================

    @Test
    fun v8_02_advancedSearchBooleanOrAndTagPercentage_15cases() {
        var passed = 0
        val total = 15

        // Cases 1-5: Boolean (A OR B), required, and -exclude
        val clauses = RojAdvancedSearchEngine.parseTagExpression("(fantasy OR isekai), action, -horror")
        if (clauses.size == 3 && clauses[0].alternatives == listOf("fantasy", "isekai") && clauses[2].excluded) passed++

        // 2: Has A (fantasy) + action -> PASS
        if (RojAdvancedSearchEngine.evaluateTagClauses(listOf("fantasy", "action", "comedy"), clauses, 100).passed) passed++

        // 3: Has B (isekai) + action -> PASS
        if (RojAdvancedSearchEngine.evaluateTagClauses(listOf("isekai", "action"), clauses, 100).passed) passed++

        // 4: Has BOTH A & B + action -> PASS
        if (RojAdvancedSearchEngine.evaluateTagClauses(listOf("fantasy", "isekai", "action"), clauses, 100).passed) passed++

        // 5: Has excluded tag (horror) -> REJECT immediately even if all positives match!
        val exclEval = RojAdvancedSearchEngine.evaluateTagClauses(listOf("fantasy", "action", "horror"), clauses, 50)
        if (!exclEval.passed && exclEval.excludedHit) passed++

        // Cases 6-9: 10-tag 80% similarity overlap (8/10 passes, 7/10 fails)
        val tenTags = (1..10).map { "tag$it" }
        val eightMatch = (1..8).map { "tag$it" } + listOf("extra1", "extra2")
        val sevenMatch = (1..7).map { "tag$it" } + listOf("extra1", "extra2", "extra3")

        val ev8 = RojAdvancedSearchEngine.computeTagOverlap(tenTags, eightMatch, minMatchPct = 80)
        if (ev8.passed && ev8.matchPercent == 80 && ev8.matchedClauses == 8) passed++

        val ev7 = RojAdvancedSearchEngine.computeTagOverlap(tenTags, sevenMatch, minMatchPct = 80)
        if (!ev7.passed && ev7.matchPercent == 70) passed++

        // 8: Lowering threshold to 70% allows 7/10!
        if (RojAdvancedSearchEngine.computeTagOverlap(tenTags, sevenMatch, minMatchPct = 70).passed) passed++

        // 9: 20-tag 70% threshold (14/20 passes, 13/20 fails)
        val twentyTags = (1..20).map { "t$it" }
        val fourteen = (1..14).map { "t$it" }
        val thirteen = (1..13).map { "t$it" }
        if (RojAdvancedSearchEngine.computeTagOverlap(twentyTags, fourteen, 70).passed &&
            !RojAdvancedSearchEngine.computeTagOverlap(twentyTags, thirteen, 70).passed
        ) passed++

        // Cases 10-12: Multiple OR groups + Arabic comma separator
        val multiOr = RojAdvancedSearchEngine.parseTagExpression("(big breasts OR milf)، (school life OR office)")
        if (multiOr.size == 2) passed++
        if (RojAdvancedSearchEngine.evaluateTagClauses(listOf("milf", "office"), multiOr, 100).passed) passed++
        if (!RojAdvancedSearchEngine.evaluateTagClauses(listOf("milf", "fantasy"), multiOr, 100).passed) passed++

        // Cases 13-15: Dispatch query builder for tags-only, author-only, and combined queries
        val qTagsOnly = RojAdvancedSearchQuery(rawTagsExpression = "(fantasy OR isekai), murim")
        if (RojAdvancedSearchEngine.buildDispatchQuery(qTagsOnly) == "fantasy murim") passed++

        val qAuthorOnly = RojAdvancedSearchQuery(author = "Oda Eiichiro")
        if (RojAdvancedSearchEngine.buildDispatchQuery(qAuthorOnly) == "Oda Eiichiro") passed++

        val qCombined = RojAdvancedSearchQuery(title = "Solo Leveling", artist = "DUBU")
        if (RojAdvancedSearchEngine.buildDispatchQuery(qCombined) == "Solo Leveling DUBU") passed++

        println("[ROJ v8 QA 02] Advanced Search OR & Tag-Match %: $passed/$total passed")
        assertEquals(total, passed, "All 15 Advanced Search cases must pass")
    }

    // =========================================================================
    // 3. 3-WAY SFW|ALL|NSFW SOURCE FILTER & AUTHOR/ARTIST/SERIES (10 CASES)
    // =========================================================================

    @Test
    fun v8_03_safetyFilterAndSpecializedMetadata_10cases() {
        var passed = 0
        val total = 10

        // Cases 1-4: 3-way SFW | ALL | NSFW source filtering
        if (RojAdvancedSearchEngine.sourceMatchesSafety("Azora", false, RojSourceSafetyFilter.SFW)) passed++
        if (!RojAdvancedSearchEngine.sourceMatchesSafety("NHentai", true, RojSourceSafetyFilter.SFW)) passed++
        if (RojAdvancedSearchEngine.sourceMatchesSafety("NHentai", true, RojSourceSafetyFilter.NSFW)) passed++
        if (!RojAdvancedSearchEngine.sourceMatchesSafety("Azora", false, RojSourceSafetyFilter.NSFW) &&
            RojAdvancedSearchEngine.sourceMatchesSafety("Azora", false, RojSourceSafetyFilter.ALL) &&
            RojAdvancedSearchEngine.sourceMatchesSafety("NHentai", true, RojSourceSafetyFilter.ALL)
        ) passed++

        // Cases 5-7: Author/Artist metadata verification (rejects unknown placeholders!)
        if (!RojAdvancedSearchEngine.isValidPersonField("مؤلف غير معروف") && !RojAdvancedSearchEngine.isValidPersonField("Unknown")) passed++
        if (RojAdvancedSearchEngine.matchesPersonMetadata("Chugong", "Chugong, Redice Studio")) passed++
        if (!RojAdvancedSearchEngine.matchesPersonMetadata("Chugong", "Eiichiro Oda")) passed++

        // Cases 8-10: Series root extractor strips noise cleanly
        val s1 = RojAdvancedSearchEngine.extractSeriesRootQuery("[TeamX] Solo Leveling Chapter 45 (English) Full Color")
        if (s1.equals("Solo Leveling", ignoreCase = true)) passed++

        val s2 = RojAdvancedSearchEngine.extractSeriesRootQuery("[Amagami Honpo] My Hero Part 2 + Extras [Uncensored]")
        if (s2.equals("My Hero", ignoreCase = true)) passed++

        val s3 = RojAdvancedSearchEngine.extractSeriesRootQuery("Return of the Mount Hua Sect Vol. 3 | حكاية جبل هوا")
        if (s3.equals("Return of the Mount Hua Sect", ignoreCase = true)) passed++

        println("[ROJ v8 QA 03] Safety Filter & Specialized Metadata: $passed/$total passed")
        assertEquals(total, passed, "All 10 Safety & Metadata cases must pass")
    }

    // =========================================================================
    // 4. READER PANEL CUSTOMIZATION & MANGA PAGE SETTINGS (10 CASES)
    // =========================================================================

    @Test
    fun v8_04_panelAndMangaPageConfigInvariants_10cases() {
        var passed = 0
        val total = 10

        val def = RojTranslatorConfig()
        // 1: Default placement is ABOVE_BOTTOM_BAR (thumb-friendly above reader bottom bar!)
        if (def.panelPlacement == RojPanelPlacement.ABOVE_BOTTOM_BAR) passed++
        // 2: Centre, side and four corner placements
        if (RojPanelPlacement.entries.size == 7) passed++
        // 3: 3 panel sizes exist
        if (RojPanelSize.entries.size == 3) passed++
        // 4: Include the optional automatic translation toggle
        if (def.orderedPanelButtons().size == 8) passed++
        // 5: Default watch button position is CHAPTER_HEADER
        if (def.watchButtonPosition == RojWatchButtonPosition.CHAPTER_HEADER) passed++
        // 6: Original FAB remains visible by default
        if (def.showOriginalFab) passed++
        // 7: Manga auto-translate enum resolves safely on unknown IDs
        if (RojMangaAutoTranslateMode.fromId("invalid") == RojMangaAutoTranslateMode.MANUAL) passed++
        // 8: Panel placement enum resolves safely on unknown IDs
        if (RojPanelPlacement.fromId("unknown") == RojPanelPlacement.ABOVE_BOTTOM_BAR) passed++
        // 9: Watch button position enum resolves safely
        if (RojWatchButtonPosition.fromId("below_tags") == RojWatchButtonPosition.BELOW_TAGS) passed++
        // 10: Smart search default tag overlap threshold is 80%
        if (RojSmartSearchConfig().similarTagThresholdPct == 80 && RojSmartSearchConfig().safetyFilter == RojSourceSafetyFilter.ALL) passed++

        println("[ROJ v8 QA 04] Panel & Manga Page Settings Invariants: $passed/$total passed")
        assertEquals(total, passed, "All 10 Panel & Page Settings cases must pass")
    }
}
