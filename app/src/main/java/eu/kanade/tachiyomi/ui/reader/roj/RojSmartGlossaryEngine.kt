// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import java.util.Locale

/**
 * ROJ v8.0.0 — Smart Deterministic Non-AI Arabic Morphological Glossary Engine (100% pure-JVM testable).
 *
 * Applies the user's scoped glossary (`Per-Manga > Genre > Global`) reliably WITHOUT depending on AI
 * compliance, while keeping Arabic sentences smooth, grammatical, and contradiction-free:
 * 1. Verifies the English source term actually occurs as a whole word/phrase in [sourceEnglish].
 * 2. Applies longest-phrase-first so multi-word titles/terms never get partially overwritten.
 * 3. Preserves Arabic prefixes (`و`, `ف`, `ب`, `ل`, `ك`, `ال`) and possessive suffixes (`ي`, `ك`, `ه`, `ها`, `نا`, `هم`)
 *    without ever producing double definite articles (`الالـ`) or breaking surrounding words.
 * 4. Supports optional pipe-separated Arabic aliases in `target` or `aliases` (e.g. `صقل الطاقة|الزراعة|زراعة`
 *    where the FIRST segment is the preferred canonical Arabic term and the rest are unwanted variants to replace!).
 */
object RojSmartGlossaryEngine {

    // Common English->Arabic literal mistranslation pairs that users frequently override in manga/manhwa
    private val BUILTIN_KNOWN_ALIASES: Map<String, List<String>> = mapOf(
        "cultivation" to listOf("الزراعة", "زراعة", "الاستزراع"),
        "sect" to listOf("الفرقة", "فرقة", "القطاع", "قطاع"),
        "qi" to listOf("تشى", "كي"),
        "senior" to listOf("كبير السن", "الأكبر سناً", "السينباي"),
        "junior" to listOf("الأصغر سناً", "المبتدئ"),
        "master" to listOf("السيد", "سيد", "المعلم", "معلم"),
        "guild" to listOf("الجمعية", "جمعية", "الاتحاد"),
        "dungeon" to listOf("القبو", "قبو", "السجن", "سجن"),
        "hunter" to listOf("الصياد", "صياد"),
        "awakened" to listOf("المستيقظ", "مستيقظ"),
        "mana" to listOf("السحر", "المانا"),
        "system" to listOf("النظام", "نظام"),
    )

    private val DOUBLE_AL_REGEX = Regex("(?<![\\u0621-\\u064A])الال")
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}")

    /**
     * Applies resolved glossary entries deterministically to [translatedArabic] given [sourceEnglish].
     */
    fun applySmartGlossary(
        sourceEnglish: String,
        translatedArabic: String,
        activeEntries: List<RojGlossaryEntry>,
    ): String {
        if (sourceEnglish.isBlank() || translatedArabic.isBlank() || activeEntries.isEmpty()) {
            return translatedArabic
        }

        // Longest English phrase first so "Mount Hua Sect" wins over "Sect"
        val ordered = activeEntries
            .filter { it.source.isNotBlank() && it.target.isNotBlank() }
            .sortedByDescending { it.source.trim().length }

        var result = translatedArabic

        for (entry in ordered) {
            val srcTerm = entry.source.trim()
            if (!containsWholeEnglishTerm(sourceEnglish, srcTerm)) continue

            // Support optional `canonical | alias1 | alias2` syntax in entry.target
            val parts = entry.target.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            val canonicalTarget = parts.first()
            val explicitAliases = parts.drop(1)
            val builtinAliases = BUILTIN_KNOWN_ALIASES[srcTerm.lowercase(Locale.US)].orEmpty()

            // Determine if source English has a possessive pronoun right before the term (e.g. "my master", "her sect")
            val possessiveSuffix = detectEnglishPossessiveSuffix(sourceEnglish, srcTerm)
            val inflectedTarget = if (possessiveSuffix.isNotEmpty() && !canonicalTarget.contains(' ')) {
                attachPossessiveArabic(canonicalTarget, possessiveSuffix)
            } else {
                canonicalTarget
            }

            // 1. Replace any leaked untranslated English term inside the Arabic output
            val engLeakRegex = Regex("(?iu)(?<![A-Za-z0-9])${Regex.escape(srcTerm)}(?![A-Za-z0-9])")
            if (engLeakRegex.containsMatchIn(result)) {
                result = engLeakRegex.replace(result, Regex.escapeReplacement(inflectedTarget))
            }

            // 2. If canonicalTarget is not already present, replace any explicit or known unwanted Arabic aliases
            if (!result.contains(canonicalTarget)) {
                val aliasesToTry = (explicitAliases + builtinAliases)
                    .distinct()
                    .filter { !it.equals(canonicalTarget, ignoreCase = true) }
                    .sortedByDescending { it.length }

                for (alias in aliasesToTry) {
                    val replaced = replaceArabicAliasMorphologically(result, alias, canonicalTarget, possessiveSuffix)
                    if (replaced != result) {
                        result = replaced
                        break
                    }
                }
            }
        }

        // Zero-contradiction cleanup: remove accidental double definite article "الال" & extra spaces
        result = DOUBLE_AL_REGEX.replace(result, "ال")
        result = MULTI_SPACE_REGEX.replace(result, " ").trim()
        return result
    }

    fun containsWholeEnglishTerm(source: String, term: String): Boolean {
        val escaped = Regex.escape(term.trim())
        val regex = Regex("(?iu)(?<![A-Za-z0-9])$escaped(?![A-Za-z0-9])")
        return regex.containsMatchIn(source)
    }

    private fun detectEnglishPossessiveSuffix(source: String, term: String): String {
        val pairs = listOf(
            "my" to "ي",
            "your" to "ك",
            "his" to "ه",
            "her" to "ها",
            "our" to "نا",
            "their" to "هم",
        )
        val escaped = Regex.escape(term.trim())
        for ((en, arSuffix) in pairs) {
            val rx = Regex("(?iu)\\b$en\\s+$escaped\\b")
            if (rx.containsMatchIn(source)) return arSuffix
        }
        return ""
    }

    /**
     * Attaches an Arabic possessive suffix cleanly (strips leading `ال` and converts trailing `ة` -> `ت`).
     */
    fun attachPossessiveArabic(baseArabic: String, suffix: String): String {
        if (suffix.isEmpty()) return baseArabic
        var stem = baseArabic.trim()
        if (stem.startsWith("ال") && stem.length > 3) {
            stem = stem.substring(2)
        }
        if (stem.endsWith("ة")) {
            stem = stem.dropLast(1) + "ت"
        }
        return stem + suffix
    }

    /**
     * Replaces an Arabic alias while preserving valid leading clitic prefixes (`و`, `ف`, `ب`, `ل`, `ك`, `ال`)
     * so the surrounding Arabic grammar remains completely natural.
     */
    private fun replaceArabicAliasMorphologically(
        text: String,
        alias: String,
        canonicalTarget: String,
        possessiveSuffix: String,
    ): String {
        val cleanAlias = alias.trim()
        if (cleanAlias.isEmpty()) return text
        val bareAlias = if (cleanAlias.startsWith("ال") && cleanAlias.length > 3) cleanAlias.substring(2) else cleanAlias
        val targetHasAl = canonicalTarget.startsWith("ال")
        val bareTarget = if (targetHasAl && canonicalTarget.length > 3) canonicalTarget.substring(2) else canonicalTarget

        // Handle Arabic ة -> ت stem change before possessive suffixes (e.g. فرقة -> فرقتي / فرقتها)
        val stemPattern = if (bareAlias.endsWith("ة") && bareAlias.length > 2) {
            "${Regex.escape(bareAlias.dropLast(1))}[ةت]"
        } else {
            Regex.escape(bareAlias)
        }
        // Match optional clitic + definite article (including contracted `لل` = `ل` + `ال`) + stem + optional possessive suffix
        val pattern = Regex("(?<![\\u0621-\\u064A])(لل|[وفبلك]?ال|[وفبلك]?)$stemPattern(ي|ك|ه|ها|نا|هم)?(?![\\u0621-\\u064A])")
        return pattern.replace(text) { m ->
            val prefix = m.groupValues[1]
            val matchedSuffix = m.groupValues[2]
            val effSuffix = matchedSuffix.ifEmpty { possessiveSuffix }

            val hadLil = (prefix == "لل")
            val hadAl = hadLil || prefix.endsWith("ال")
            val clitic = when {
                hadLil -> "ل"
                prefix.endsWith("ال") -> prefix.dropLast(2)
                else -> prefix
            }

            val core = when {
                effSuffix.isNotEmpty() && !bareTarget.contains(' ') ->
                    attachPossessiveArabic(bareTarget, effSuffix)
                hadAl ->
                    if (targetHasAl) canonicalTarget else "ال$bareTarget"
                else ->
                    canonicalTarget
            }
            // Contract Arabic preposition `ل` + `ال` -> `لل` cleanly
            if (clitic == "ل" && core.startsWith("ال")) {
                "لل" + core.substring(2)
            } else {
                clitic + core
            }
        }
    }
}
