// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A single OCR reading candidate produced by one engine/preprocessing pass.
 */
data class RojOcrCandidate(
    val text: String,
    val engine: String,
    val rawConfidence: Float = 0.80f,
)

/**
 * Output of intelligent zero-hallucination OCR verification.
 */
data class RojVerifiedOcr(
    val text: String,
    val rawBest: String,
    val confidence: Float,
    val isUncertain: Boolean,
    val appliedRepairs: List<String>,
    val winningEngine: String,
)

/**
 * ROJ Intelligent OCR Verifier (v7.0.0 — 100% pure-JVM testable).
 *
 * Design principles:
 * 1. Compares multiple OCR candidates (ML Kit raw, contrast/inverted ML Kit, Tesseract) and selects
 *    the most complete, coherent reading rather than blindly trusting the first pass.
 * 2. Repairs ONLY unambiguous OCR glyph confusions (e.g., `|` -> `I`, `1'M` -> `I'M`, `0` -> `O`
 *    inside ALL-CAPS words, hyphenated line-wraps, stray border pipes).
 * 3. ZERO hallucination: NEVER guesses/rewrites words from a dictionary; strictly preserves
 *    character/place names, slang, profanity, abbreviations, punctuation (`?!`, `...`), and SFX.
 * 4. Explicitly flags uncertain/low-confidence readings (`isUncertain = true`) instead of masking them.
 */
object RojOcrVerifier {

    private val LEADING_BORDER_PIPE = Regex("^[|\\[\\]]+\\s+")
    private val TRAILING_BORDER_PIPE = Regex("\\s+[|\\[\\]]+$")
    private val HYPHEN_WRAP_SPACE = Regex("([A-Za-z]{2,})-\\s+([A-Za-z]{2,})")
    private val STANDALONE_PIPE_I = Regex("(?<=^|[\\s(\"'—\\-])\\|(?=$|[\\s.,!?;:'\")\\-])")
    private val CONTRACTION_ONE_I = Regex("(?<=^|[\\s(\"'—\\-])[1|](?='(?:M|LL|VE|D|m|ll|ve|d)(?:\\b|$))")
    private val STANDALONE_ONE_BEFORE_VERB = Regex("(?<=^|[\\s(\"'—\\-])1(?=\\s+(?:AM|WAS|WILL|WOULD|CAN|CAN'T|CANT|DON'T|DONT|DIDN'T|HAVE|HAD|NEED|WANT|THINK|KNOW|JUST|NEVER|ALWAYS|REALLY|GUESS|MEAN|GOT)\\b)", RegexOption.IGNORE_CASE)
    private val ALL_CAPS_ZERO_WORD = Regex("\\b([A-Z]*0[A-Z]+|[A-Z]+0[A-Z]*)\\b")
    private val ALL_CAPS_ONE_WORD = Regex("\\b([A-Z]{2,}1[A-Z]+|[A-Z]+1[A-Z]{2,})\\b")
    private val MULTI_SPACE = Regex("\\s{2,}")

    // Preserve real alphanumeric codes / dimensions like 3D, B2, F1, A0, 007, 100%
    private val REAL_ALNUM_CODE = Regex("^[A-Z]{1,2}\\d{1,3}$|^\\d+[A-Z]{1,2}$")

    /**
     * Verifies and reconciles one or more OCR candidates from multiple engines/passes.
     */
    fun verifyCandidates(candidates: List<RojOcrCandidate>): RojVerifiedOcr {
        val nonBlank = candidates
            .map { it.copy(text = it.text.trim()) }
            .filter { it.text.isNotEmpty() }

        if (nonBlank.isEmpty()) {
            return RojVerifiedOcr(
                text = "",
                rawBest = "",
                confidence = 0f,
                isUncertain = true,
                appliedRepairs = emptyList(),
                winningEngine = "NONE",
            )
        }

        // Score every candidate on intrinsic readability + inter-engine consensus
        val scored = nonBlank.map { cand ->
            val intrinsic = scoreCandidateQuality(cand.text, cand.rawConfidence)
            val consensusBonus = if (nonBlank.size > 1) {
                val others = nonBlank.filter { it !== cand }
                val avgSim = others.map { normalizedSimilarity(cand.text, it.text) }.average().toFloat()
                avgSim * 0.22f
            } else {
                0f
            }
            Triple(cand, intrinsic + consensusBonus, intrinsic)
        }

        val bestTriple = scored.maxBy { it.second }
        val bestCand = bestTriple.first
        val (repaired, repairs) = repairClearConfusions(bestCand.text)

        // Compute calibrated final confidence
        var finalConf = bestTriple.third.coerceIn(0.05f, 0.99f)
        if (nonBlank.size >= 2) {
            val secondBest = scored.sortedByDescending { it.second }[1].first
            val agreement = normalizedSimilarity(bestCand.text, secondBest.text)
            if (agreement >= 0.85f) {
                finalConf = min(0.99f, finalConf + 0.08f)
            } else if (agreement < 0.45f) {
                // Strong engine disagreement -> lower confidence unless winner is clearly much cleaner
                val gap = bestTriple.third - scoreCandidateQuality(secondBest.text, secondBest.rawConfidence)
                if (gap < 0.22f) {
                    finalConf = min(finalConf, 0.54f)
                }
            }
        }

        // Penalty for suspicious garbage/symbol soup
        val garbageRatio = computeGarbageRatio(repaired)
        if (garbageRatio > 0.28f) {
            finalConf = min(finalConf, 0.45f)
        }

        val isUncertain = finalConf < 0.58f || (repaired.length == 1 && repaired !in setOf("I", "A", "?", "!"))
        return RojVerifiedOcr(
            text = repaired,
            rawBest = bestCand.text,
            confidence = finalConf,
            isUncertain = isUncertain,
            appliedRepairs = repairs,
            winningEngine = bestCand.engine,
        )
    }

    /**
     * Convenience single-pass verification.
     */
    fun verifySingle(text: String, engine: String = "MLKIT_RAW", rawConfidence: Float = 0.82f): RojVerifiedOcr {
        return verifyCandidates(listOf(RojOcrCandidate(text, engine, rawConfidence)))
    }

    /**
     * Repairs ONLY unambiguous OCR glyph confusions without inventing or substituting words.
     */
    fun repairClearConfusions(raw: String): Pair<String, List<String>> {
        var cur = raw.trim()
        val repairs = mutableListOf<String>()
        if (cur.isEmpty()) return "" to repairs

        // 1. Strip stray bubble-border vertical bars at very start/end (e.g., "| HELLO |" -> "HELLO")
        val strippedLead = LEADING_BORDER_PIPE.replace(cur, "")
        if (strippedLead != cur) {
            cur = strippedLead
            repairs.add("strip_leading_border_pipe")
        }
        val strippedTrail = TRAILING_BORDER_PIPE.replace(cur, "")
        if (strippedTrail != cur) {
            cur = strippedTrail
            repairs.add("strip_trailing_border_pipe")
        }

        // 2. Rejoin hyphen-wrapped words separated by whitespace ("EVERYTH- ING" -> "EVERYTHING")
        //    Only when left side has >= 3 letters and right side is not a known standalone word like "UP"/"IN"/"OUT"
        val rejoined = HYPHEN_WRAP_SPACE.replace(cur) { m ->
            val left = m.groupValues[1]
            val right = m.groupValues[2]
            if (left.length >= 3 && right.length >= 2 && right.uppercase() !in setOf("UP", "IN", "ON", "OUT", "OFF", "TO", "YES", "NO")) {
                repairs.add("rejoin_hyphen_wrap")
                left + right
            } else {
                m.value
            }
        }
        cur = rejoined

        // 3. Fix standalone pipe "|" -> "I"
        val pipeFixed = STANDALONE_PIPE_I.replace(cur, "I")
        if (pipeFixed != cur) {
            cur = pipeFixed
            repairs.add("pipe_to_I")
        }

        // 4. Fix "1'M", "|'M", "1'LL", "1'VE", "1'D" -> "I'M", "I'LL", "I'VE", "I'D"
        val contrFixed = CONTRACTION_ONE_I.replace(cur, "I")
        if (contrFixed != cur) {
            cur = contrFixed
            repairs.add("contraction_1_to_I")
        }

        // 5. Fix standalone "1" right before common English first-person verbs ("1 AM", "1 DON'T")
        val pronFixed = STANDALONE_ONE_BEFORE_VERB.replace(cur, "I")
        if (pronFixed != cur) {
            cur = pronFixed
            repairs.add("pronoun_1_to_I")
        }

        // 6. Fix digit '0' inside ALL-CAPS alphabetic words ("ST0P" -> "STOP", "N0T" -> "NOT")
        //    Preserves pure numbers ("100%", "2026") and short codes ("B0", "007", "A0")
        val zeroFixed = ALL_CAPS_ZERO_WORD.replace(cur) { m ->
            val token = m.value
            val letterCount = token.count { it in 'A'..'Z' }
            if (letterCount >= 2 && !REAL_ALNUM_CODE.matches(token) && token.length >= 3) {
                repairs.add("zero_to_O:$token")
                token.replace('0', 'O')
            } else {
                token
            }
        }
        cur = zeroFixed

        // 7. Fix digit '1' embedded inside ALL-CAPS alphabetic words ("TH1S" -> "THIS", "W1LL" -> "WILL")
        val oneFixed = ALL_CAPS_ONE_WORD.replace(cur) { m ->
            val token = m.value
            val letterCount = token.count { it in 'A'..'Z' }
            if (letterCount >= 3 && !REAL_ALNUM_CODE.matches(token)) {
                repairs.add("one_to_I:$token")
                token.replace('1', 'I')
            } else {
                token
            }
        }
        cur = oneFixed

        // 8. Collapse multiple internal spaces cleanly
        cur = MULTI_SPACE.replace(cur, " ").trim()
        return cur to repairs
    }

    /**
     * Scores an OCR candidate on alphabetic coherence, completeness, and low symbol noise.
     */
    fun scoreCandidateQuality(text: String, rawConfidence: Float): Float {
        if (text.isBlank()) return 0f
        val trimmed = text.trim()
        var letters = 0
        var digits = 0
        var normalPunct = 0
        var weirdChars = 0

        for (ch in trimmed) {
            when {
                ch.isLetter() -> letters++
                ch.isDigit() -> digits++
                ch.isWhitespace() -> Unit
                ch in ".,!?'\"-:;()…—–/%&" -> normalPunct++
                else -> weirdChars++
            }
        }

        val nonSpace = max(1, letters + digits + normalPunct + weirdChars)
        val validRatio = (letters + digits + normalPunct).toFloat() / nonSpace
        val weirdRatio = weirdChars.toFloat() / nonSpace
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }

        // Reward vowel-bearing English-like words (without penalizing valid short interjections/SFX)
        val vowelWords = words.count { w -> w.any { it.uppercaseChar() in "AEIOUY" } }
        val vowelRatio = if (words.isNotEmpty()) vowelWords.toFloat() / words.size else 0f

        // Mild completeness bonus for multi-word readings vs truncated 1-word fragments
        val lengthBonus = min(0.12f, words.size * 0.02f)

        val score = (rawConfidence * 0.45f) +
            (validRatio * 0.30f) +
            (vowelRatio * 0.18f) +
            lengthBonus -
            (weirdRatio * 0.55f)
        return score.coerceIn(0.05f, 0.99f)
    }

    private fun computeGarbageRatio(text: String): Float {
        if (text.isBlank()) return 1f
        var weird = 0
        var total = 0
        for (ch in text) {
            if (ch.isWhitespace()) continue
            total++
            if (!ch.isLetterOrDigit() && ch !in ".,!?'\"-:;()…—–/%&") {
                weird++
            }
        }
        return if (total > 0) weird.toFloat() / total else 1f
    }

    /**
     * Normalized Levenshtein similarity in [0.0, 1.0] (case-insensitive).
     */
    fun normalizedSimilarity(a: String, b: String): Float {
        val s1 = a.trim().uppercase()
        val s2 = b.trim().uppercase()
        if (s1 == s2) return 1f
        val maxLen = max(s1.length, s2.length)
        if (maxLen == 0) return 1f
        val dist = levenshtein(s1, s2)
        return (1f - dist.toFloat() / maxLen).coerceIn(0f, 1f)
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }
}
