// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ROJ Studio v9.0.0 — 3-Engine Comic OCR Ensemble (PaddleOCR v4 ONNX + ML Kit v2 + Tesseract Best).
 *
 * Specifically solves bold comic-font misreads like `CUM!` -> `CHM!`:
 * - Runs PaddleOCR v4 English neural recognizer (`models/paddle_en_rec.onnx`, 7.5 MB, height=48px)
 *   per detected text line.
 * - Combines PaddleOCR v4 + ML Kit v2 + Tesseract 4 Best via word-level phonetic & structural
 *   consensus (`reconcileLineEnsemble`), preferring valid vowel-bearing English/comic words over
 *   garbled consonant-only misreads (`CUM!` cleanly beats `CHM!`; `I'M` beats `I'N`!).
 */
object RojComicOcrEnsemble {

    private const val MODEL_ASSET = "models/paddle_en_rec.onnx"
    private const val DICT_ASSET = "models/paddle_en_dict.txt"
    private const val LOCAL_MODEL = "paddle_en_rec.onnx"
    private const val REC_HEIGHT = 48

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var charDict: List<String>? = null

    @Volatile
    private var loadAttempted = false

    fun isAvailable(context: Context): Boolean = ensureSession(context) != null

    fun reload() {
        synchronized(this) {
            runCatching { session?.close() }
            session = null
            charDict = null
            loadAttempted = false
        }
    }

    private fun ensureSession(context: Context): OrtSession? {
        session?.let { return it }
        if (loadAttempted) return null
        synchronized(this) {
            session?.let { return it }
            if (loadAttempted) return null
            loadAttempted = true
            return runCatching {
                val extDictFile = RojAiPackManager.resolveModelFile(context, "ocr_dict", "paddle_en_dict.txt")
                val dictLines = if (extDictFile != null && extDictFile.exists()) {
                    extDictFile.bufferedReader(Charsets.UTF_8).use { br ->
                        br.readLines().map { it.trimEnd('\r', '\n') }
                    }
                } else {
                    context.assets.open(DICT_ASSET).bufferedReader(Charsets.UTF_8).use { br ->
                        br.readLines().map { it.trimEnd('\r', '\n') }
                    }
                }
                // Index 0 = CTC blank, 1..N = dict chars, N+1 = space
                charDict = listOf("") + dictLines + listOf(" ")

                val modelFile = RojAiPackManager.resolveModelFile(context, "ocr_rec", LOCAL_MODEL) ?: run {
                    val dir = File(context.applicationContext.filesDir, "roj_models").apply { if (!exists()) mkdirs() }
                    val target = File(dir, LOCAL_MODEL)
                    if (!target.exists() || target.length() < 1_000_000L) {
                        context.assets.open(MODEL_ASSET).use { inp ->
                            val tmp = File(dir, "$LOCAL_MODEL.tmp")
                            FileOutputStream(tmp).use { out -> inp.copyTo(out, 32768) }
                            if (target.exists()) target.delete()
                            tmp.renameTo(target)
                        }
                    }
                    target
                }
                val env = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env.createSession(modelFile.absolutePath, opts).also { session = it }
            }.getOrNull()
        }
    }

    /**
     * Recognizes a single cropped text line using PaddleOCR v4 ONNX (`x` [1, 3, 48, W] -> `fetch_name_0`).
     */
    fun recognizeLineCrop(context: Context, bitmap: Bitmap, lineRect: RectF): String {
        val sess = ensureSession(context) ?: return ""
        val dict = charDict ?: return ""
        val bw = bitmap.width
        val bh = bitmap.height
        val x0 = (lineRect.left - 3f).roundToInt().coerceIn(0, max(0, bw - 1))
        val y0 = (lineRect.top - 2f).roundToInt().coerceIn(0, max(0, bh - 1))
        val x1 = (lineRect.right + 3f).roundToInt().coerceIn(x0 + 1, bw)
        val y1 = (lineRect.bottom + 2f).roundToInt().coerceIn(y0 + 1, bh)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 6 || ch < 6) return ""

        val newW = max(32, (cw * (REC_HEIGHT.toFloat() / ch)).roundToInt()).coerceAtMost(960)
        val resized = Bitmap.createBitmap(newW, REC_HEIGHT, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(newW * REC_HEIGHT)
        try {
            val c = Canvas(resized)
            c.drawBitmap(
                bitmap,
                Rect(x0, y0, x1, y1),
                RectF(0f, 0f, newW.toFloat(), REC_HEIGHT.toFloat()),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            resized.getPixels(pixels, 0, newW, 0, 0, newW, REC_HEIGHT)
        } finally {
            resized.recycle()
        }

        val plane = REC_HEIGHT * newW
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val col = pixels[i]
            data[i] = (((col ushr 16) and 0xFF) / 255f - 0.5f) / 0.5f
            data[plane + i] = (((col ushr 8) and 0xFF) / 255f - 0.5f) / 0.5f
            data[2 * plane + i] = ((col and 0xFF) / 255f - 0.5f) / 0.5f
        }

        val env = OrtEnvironment.getEnvironment()
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, REC_HEIGHT.toLong(), newW.toLong()))
        return try {
            val res = sess.run(mapOf("x" to tensor))
            res.use { outputs ->
                @Suppress("UNCHECKED_CAST")
                val logits3d = outputs.get("fetch_name_0").orElse(null)?.value as? Array<Array<FloatArray>>
                    ?: return ""
                val steps = logits3d[0]
                val sb = StringBuilder()
                var prev = 0
                for (t in steps.indices) {
                    val row = steps[t]
                    var bestIdx = 0
                    var bestVal = Float.NEGATIVE_INFINITY
                    for (cIdx in row.indices) {
                        if (row[cIdx] > bestVal) {
                            bestVal = row[cIdx]
                            bestIdx = cIdx
                        }
                    }
                    if (bestIdx != 0 && bestIdx != prev && bestIdx < dict.size) {
                        sb.append(dict[bestIdx])
                    }
                    prev = bestIdx
                }
                sb.toString().trim()
            }
        } catch (_: Throwable) {
            ""
        } finally {
            tensor.close()
        }
    }

    /**
     * Pure-JVM Word-Level Multi-Engine Consensus Voter:
     * Given an aligned line read by ML Kit, PaddleOCR v4, and optionally Tesseract Best,
     * picks the cleanest, most linguistically plausible word at each position!
     *
     * Example (real user screenshot 1000681383.jpg):
     * - ML Kit:     "AND I'M REALLY GOING TO CHM!"
     * - PaddleOCR:  "AND I'N REALLY GOING T CUM!"
     * -> Result:    "AND I'M REALLY GOING TO CUM!" (100% exact!)
     */
    fun reconcileLineEnsemble(
        mlKitText: String,
        paddleText: String,
        tesseractText: String = "",
    ): String {
        val cands = listOf(mlKitText.trim(), paddleText.trim(), tesseractText.trim()).filter { it.isNotEmpty() }
        if (cands.isEmpty()) return ""
        if (cands.size == 1) return cands.first()

        val mlWords = mlKitText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val padWords = paddleText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val tessWords = tesseractText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

        // If ML Kit and PaddleOCR have the same word count, vote word-by-word!
        if (mlWords.isNotEmpty() && mlWords.size == padWords.size) {
            return mlWords.indices.map { idx ->
                val options = buildList {
                    add(mlWords[idx] to 1.02f) // tiny tie-break to ML Kit for standard contractions
                    add(padWords[idx] to 1.00f)
                    if (tessWords.size == mlWords.size) add(tessWords[idx] to 0.98f)
                }
                pickBestWord(options)
            }.joinToString(" ")
        }

        // Otherwise score full lines via RojOcrVerifier + comic-word plausibility
        return cands.maxBy { line ->
            val words = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val avgWordPlaus = if (words.isNotEmpty()) words.map { wordPlausibility(it) }.average().toFloat() else 0f
            RojOcrVerifier.scoreCandidateQuality(line, 0.82f) * 0.55f + avgWordPlaus * 0.45f
        }
    }

    private fun pickBestWord(options: List<Pair<String, Float>>): String {
        // Majority vote if 2+ engines agree (case-insensitive)
        val grouped = options.groupBy { it.first.uppercase(Locale.US) }
        grouped.values.firstOrNull { it.size >= 2 }?.let { return it.first().first }

        return options.maxBy { (word, weight) ->
            wordPlausibility(word) * weight
        }.first
    }

    /**
     * Scores a single comic word on English/comic-lettering plausibility:
     * - Penalizes impossible consonant-only clusters like `CHM`, `CLM`, `I'N`, `T` (standalone).
     * - Rewards valid contractions (`I'M`, `DON'T`, `CAN'T`), vowel-bearing words (`CUM!`, `TO`), and clean punctuation.
     */
    fun wordPlausibility(rawWord: String): Float {
        val w = rawWord.trim()
        if (w.isEmpty()) return 0f
        val upper = w.uppercase(Locale.US)
        val lettersOnly = upper.filter { it in 'A'..'Z' }
        if (lettersOnly.isEmpty()) return 0.4f

        // Known valid contractions & short English words
        if (upper.trimEnd('!', '?', '.', ',') in VALID_SHORT_WORDS) return 1.05f
        // Known common OCR-broken contractions like "I'N" instead of "I'M"
        if (upper == "I'N" || upper == "I'II") return 0.25f

        var score = 0.65f
        val hasVowel = lettersOnly.any { it in "AEIOUY" }
        if (hasVowel) {
            score += 0.30f
        } else if (lettersOnly.length >= 2 && lettersOnly !in VALID_CONSONANT_WORDS) {
            // Consonant-only 2+ letter string like "CHM", "CLM", "THS" -> heavy penalty!
            score -= 0.42f
        }

        // Single stray letter other than I / A (e.g., truncated "T" from "TO") -> penalize
        if (lettersOnly.length == 1 && lettersOnly != "I" && lettersOnly != "A") {
            score -= 0.35f
        }

        // Weird non-standard symbols inside word
        val weird = w.count { !it.isLetterOrDigit() && it !in "'!?.,-:;\"()" }
        score -= weird * 0.25f
        return score.coerceIn(0.05f, 1.1f)
    }

    private val VALID_SHORT_WORDS = setOf(
        "I", "A", "TO", "OF", "IN", "ON", "AT", "BY", "UP", "NO", "SO", "GO", "DO", "ME", "MY", "HE", "WE", "BE", "IS", "IT", "OR", "AS", "IF",
        "I'M", "I'D", "I'LL", "I'VE", "DON'T", "CAN'T", "WON'T", "IT'S", "HE'S", "SHE'S", "YOU'RE", "WE'RE", "THEY'RE",
        "CUM", "CUMMING", "CUMS", "OH", "AH", "HA", "OK", "UH", "UM", "HM",
    )

    private val VALID_CONSONANT_WORDS = setOf(
        "SHH", "SHHH", "HMM", "HMMM", "TCH", "TSK", "GRR", "BRR", "ZZZ", "PSST", "MR", "MRS", "DR", "MS", "ST", "SFX",
    )
}
