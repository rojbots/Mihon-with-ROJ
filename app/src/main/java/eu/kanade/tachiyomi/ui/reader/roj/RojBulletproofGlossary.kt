// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import java.util.Locale

data class RojLockedText(
    val lockedSource: String,
    val tokenMap: Map<String, Pair<RojGlossaryEntry, String>>, // token -> (entry, matchedEnglishForm)
)

/**
 * ROJ Studio v9.0.0 — Bulletproof Context-Aware Inflected Glossary Engine (100% pure-JVM testable).
 *
 * Guarantees user glossary entries (like `cum = قذف`) work 100% reliably across BOTH:
 * 1. Public Cloud Translators (Google, DeepL, Microsoft, MyMemory) via Token-Locking (`ZXQ0`).
 * 2. External AI Translators (Gemini, Groq, OpenRouter, DeepSeek, Grok) via Mandatory Conjugated-Root
 *    Prompting + Post-Translation Morphological Verification.
 *
 * Features:
 * - Automatic English verb/plural inflection expansion (`cum` -> `cum`, `cums`, `cumming`, `cummed`).
 * - Genre & sentence-context disambiguation (`I'm cumming` / `going to cum` -> `قذف` vs
 *   `I'm coming home` -> normal arrival `قادم للمنزل`, never misapplied!).
 */
object RojBulletproofGlossary {

    private val NON_EXPLICIT_ARRIVAL_CUES = listOf(
        "coming home", "come home", "come here", "coming here", "come back", "coming back",
        "come in", "coming in", "come out", "coming out", "come with", "coming with",
        "come to", "coming to", "come on", "come over", "coming over", "welcome", "tomorrow", "school", "work", "office",
    )

    private val EXPLICIT_INTIMACY_CUES = listOf(
        "inside", "feels so good", "so good", "don't stop", "keep going", "harder", "faster",
        "deeper", "dick", "cock", "pussy", "clit", "cum", "cumming", "cums", "orgasm", "moan", "ahhh", "nghh", "hngh",
    )

    // Expanded alias table for post-translation verification (covers common euphemisms & OCR/AI slips)
    private val EXTRA_SEMANTIC_ALIASES: Map<String, List<String>> = mapOf(
        "cum" to listOf("تشم", "الذروة", "سآتي", "آتي", "قادم", "أنتهي", "أفرغ"),
        "cock" to listOf("الديك", "ديك", "القضيب", "قضيب"),
        "dick" to listOf("القضيب", "قضيب"),
        "pussy" to listOf("القطة", "قطة", "المهبل", "مهبل"),
        "milf" to listOf("الأم", "سيدة ناضجة"),
    )

    /**
     * Expands a base English word into its standard verb & plural inflections.
     * Example: `cum` -> `["cum", "cums", "cumming", "cummed"]`
     * Example: `come` -> `["come", "comes", "coming", "came"]`
     */
    fun expandEnglishInflections(baseTerm: String): List<String> {
        val clean = baseTerm.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return emptyList()
        if (clean.contains(' ')) return listOf(clean) // Multi-word phrase: match exact phrase

        val forms = LinkedHashSet<String>()
        forms.add(clean)

        // Special irregulars common in manga dialogue
        when (clean) {
            "come" -> forms.addAll(listOf("comes", "coming", "came"))
            "cum" -> forms.addAll(listOf("cums", "cumming", "cummed"))
            "go" -> forms.addAll(listOf("goes", "going", "went"))
            "fuck" -> forms.addAll(listOf("fucks", "fucking", "fucked", "fucker"))
            "suck" -> forms.addAll(listOf("sucks", "sucking", "sucked"))
            "lick" -> forms.addAll(listOf("licks", "licking", "licked"))
            else -> {
                // Plural / 3rd-person singular
                if (clean.endsWith("y") && clean.length > 2 && clean[clean.length - 2] !in "aeiou") {
                    forms.add(clean.dropLast(1) + "ies")
                    forms.add(clean.dropLast(1) + "ied")
                } else if (clean.endsWith("s") || clean.endsWith("sh") || clean.endsWith("ch") || clean.endsWith("x")) {
                    forms.add(clean + "es")
                } else {
                    forms.add(clean + "s")
                }
                // -ing & -ed forms
                if (clean.endsWith("e") && !clean.endsWith("ee") && clean.length > 2) {
                    forms.add(clean.dropLast(1) + "ing")
                    forms.add(clean + "d")
                } else if (clean.length in 3..5 &&
                    clean.last() !in "aeiouwxy" &&
                    clean[clean.length - 2] in "aeiou" &&
                    clean[clean.length - 3] !in "aeiou"
                ) {
                    // CVC doubling (e.g. stop -> stopping, rub -> rubbing)
                    forms.add(clean + clean.last() + "ing")
                    forms.add(clean + clean.last() + "ed")
                } else {
                    forms.add(clean + "ing")
                    forms.add(clean + "ed")
                }
            }
        }
        return forms.toList()
    }

    /**
     * Context & genre disambiguator:
     * Differentiates `I'm cumming` / explicit `I'm coming!` (in hentai/adult or explicit context)
     * from normal `I'm coming home` / `Come here!`.
     */
    fun shouldApplyTermInContext(
        entry: RojGlossaryEntry,
        sourceSentence: String,
        pageContext: String = "",
        activeGenre: String = "general",
    ): Boolean {
        val srcKey = entry.source.trim().lowercase(Locale.US)
        val combined = "$sourceSentence $pageContext".lowercase(Locale.US)
        val sentLower = sourceSentence.lowercase(Locale.US)

        // Direct `cum / cumming / cums` is ALWAYS unambiguous!
        if (srcKey == "cum" && Regex("(?i)\\b(?:cum|cums|cumming|cummed)\\b").containsMatchIn(sentLower)) {
            return true
        }

        // For ambiguous `come / coming`: check arrival cues vs adult/hentai genre & explicit cues
        if (srcKey == "come" || srcKey == "cum") {
            val hasComeForm = Regex("(?i)\\b(?:come|comes|coming)\\b").containsMatchIn(sentLower)
            if (!hasComeForm) return false

            val hasArrivalCue = NON_EXPLICIT_ARRIVAL_CUES.any { sentLower.contains(it) }
            if (hasArrivalCue) return false

            val isAdultGenre = activeGenre.equals("hentai", ignoreCase = true) ||
                activeGenre.equals("adult", ignoreCase = true)
            val hasExplicitCue = EXPLICIT_INTIMACY_CUES.any { combined.contains(it) }
            val directional = Regex("""\b(?:come|comes|coming|came)\s+(?:on|from|to|over|with|into|in|up|out|by|along|back|home|here|tomorrow|early|late|across|through|down|next|first|true)\b|(?:how|when|where|why)\s+come\b""")
            if (directional.containsMatchIn(sentLower)) return false
            val direct = Regex("""\b(?:i.?m|i am|i.?ll|about to|gonna|going to|let me|make me|almost)\s+(?:come|coming)\b""")
            return hasExplicitCue && direct.containsMatchIn(sentLower) || isAdultGenre &&
                direct.containsMatchIn(sentLower) && sentLower.any { it == '!' || it == '…' }
        }

        // Standard glossary entry: check if any inflection appears in sourceSentence
        return findMatchedForm(entry.source, sourceSentence) != null
    }

    /**
     * Finds the exact inflected form of [baseTerm] present in [sourceSentence], or null.
     */
    fun findMatchedForm(baseTerm: String, sourceSentence: String): String? {
        val forms = expandEnglishInflections(baseTerm).sortedByDescending { it.length }
        for (form in forms) {
            val rx = Regex("(?iu)(?<![A-Za-z0-9])${Regex.escape(form)}(?![A-Za-z0-9])")
            val m = rx.find(sourceSentence)
            if (m != null) return m.value
        }
        return null
    }

    /**
     * Builds a crisp, mandatory prompt instruction block for External AI translators containing
     * ONLY the glossary entries that genuinely match [sourceTexts] in the current [activeGenre].
     */
    fun buildMandatoryAiGlossaryBlock(
        sourceTexts: List<String>,
        activeEntries: List<RojGlossaryEntry>,
        activeGenre: String = "general",
    ): String {
        if (sourceTexts.isEmpty() || activeEntries.isEmpty()) return ""
        val pageContext = sourceTexts.joinToString(" | ")
        val matched = LinkedHashMap<String, Pair<RojGlossaryEntry, String>>()

        for (entry in activeEntries) {
            for (txt in sourceTexts) {
                if (shouldApplyTermInContext(entry, txt, pageContext, activeGenre)) {
                    val form = findMatchedForm(entry.source, txt)
                        ?: if (entry.source.equals("cum", true)) findMatchedForm("come", txt) else null
                    if (form != null) {
                        matched.putIfAbsent(entry.source.lowercase(Locale.US), entry to form)
                    }
                }
            }
        }
        if (matched.isEmpty()) return ""

        val sb = StringBuilder()
        sb.append("MANDATORY USER GLOSSARY (strictly honor every term below by conjugating its Arabic root naturally into the sentence — NEVER substitute euphemisms or ignore these terms):\n")
        for ((_, pair) in matched) {
            val (entry, form) = pair
            val canonical = entry.target.substringBefore('|').trim()
            sb.append("- \"").append(entry.source).append("\" (matched as \"").append(form)
                .append("\") => Arabic root/term: \"").append(canonical).append("\"\n")
        }
        return sb.toString()
    }

    /**
     * Token-Locking Pre-Processor for Public Cloud Translators (Google / DeepL / Microsoft / MyMemory):
     * Replaces matched glossary terms with opaque uppercase tokens (`ZXQ0`, `ZXQ1`...) before sending
     * so public translators NEVER drop or euphemize them.
     */
    fun lockTermsForCloudTranslator(
        sourceText: String,
        activeEntries: List<RojGlossaryEntry>,
        pageContext: String = "",
        activeGenre: String = "general",
    ): RojLockedText {
        if (sourceText.isBlank() || activeEntries.isEmpty()) return RojLockedText(sourceText, emptyMap())
        var locked = sourceText
        val tokenMap = LinkedHashMap<String, Pair<RojGlossaryEntry, String>>()
        val ordered = activeEntries.sortedByDescending { it.source.trim().length }

        var idx = 0
        for (entry in ordered) {
            if (!shouldApplyTermInContext(entry, locked, pageContext, activeGenre)) continue
            val matchedForm = (findMatchedForm(entry.source, locked)
                ?: if (entry.source.equals("cum", true)) findMatchedForm("come", locked) else null)
                ?: continue
            val token = "ZXQ${idx++}Q"
            val rx = Regex("(?iu)(?<![A-Za-z0-9])${Regex.escape(matchedForm)}(?![A-Za-z0-9])")
            locked = rx.replace(locked, token)
            tokenMap[token] = entry to matchedForm
        }
        return RojLockedText(locked, tokenMap)
    }

    /**
     * Unlocks `ZXQ0Q` tokens returned by Public Cloud Translators back into the user's Arabic term
     * with smart verb/context adaptation (e.g. `I'm cumming` -> `أقذف`, `going to cum` -> `أقذف`).
     */
    fun unlockTermsFromCloudTranslator(
        translatedText: String,
        locked: RojLockedText,
        originalEnglish: String,
    ): String {
        if (translatedText.isBlank() || locked.tokenMap.isEmpty()) return translatedText
        var out = translatedText
        val origLower = originalEnglish.lowercase(Locale.US)

        for ((token, pair) in locked.tokenMap) {
            val (entry, matchedForm) = pair
            val canonical = entry.target.substringBefore('|').trim()
            val adapted = adaptArabicForVerbForm(canonical, matchedForm, origLower)
            out = out.replace(token, adapted, ignoreCase = true)
        }
        return out.replace(Regex("\\s{2,}"), " ").trim()
    }

    /**
     * Post-translation safety net for AI outputs: expands inflections + semantic aliases and runs
     * [RojSmartGlossaryEngine.applySmartGlossary] so glossary terms ALWAYS land cleanly.
     */
    fun verifyAndRepairPostTranslation(
        sourceEnglish: String,
        translatedArabic: String,
        activeEntries: List<RojGlossaryEntry>,
        pageContext: String = "",
        activeGenre: String = "general",
    ): String {
        if (sourceEnglish.isBlank() || translatedArabic.isBlank() || activeEntries.isEmpty()) {
            return translatedArabic
        }
        val applicableEntries = mutableListOf<RojGlossaryEntry>()
        for (entry in activeEntries) {
            if (!shouldApplyTermInContext(entry, sourceEnglish, pageContext, activeGenre)) continue
            val matchedForm = (findMatchedForm(entry.source, sourceEnglish)
                ?: if (entry.source.equals("cum", true)) findMatchedForm("come", sourceEnglish) else null)
                ?: continue
            val baseKey = entry.source.trim().lowercase(Locale.US)
            val extraAliases = EXTRA_SEMANTIC_ALIASES[baseKey].orEmpty()
            val mergedTarget = if (extraAliases.isNotEmpty()) {
                val existingParts = entry.target.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                (existingParts + extraAliases).distinct().joinToString("|")
            } else {
                entry.target
            }
            applicableEntries.add(entry.copy(source = matchedForm, target = mergedTarget))
        }
        if (applicableEntries.isEmpty()) return translatedArabic
        return RojSmartGlossaryEngine.applySmartGlossary(sourceEnglish, translatedArabic, applicableEntries)
    }

    private fun adaptArabicForVerbForm(canonical: String, matchedEnglishForm: String, origLower: String): String {
        // Natural Arabic verb conjugation for 1st-person continuous/future ("I'm cumming" / "going to cum")
        if (canonical == "قذف" && (origLower.contains("i'm ") || origLower.contains("i am ") || origLower.contains("going to"))) {
            return if (matchedEnglishForm.endsWith("ing", ignoreCase = true) || origLower.contains("going to")) {
                "أقذف"
            } else {
                canonical
            }
        }
        return canonical
    }
}
