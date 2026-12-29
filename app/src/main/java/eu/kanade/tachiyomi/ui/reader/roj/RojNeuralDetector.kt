// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Output of neural manga detection (`comic-text-detector` ONNX):
 * - [boxes]: detected speech bubble / text block bounding boxes in original image coordinates.
 * - [segMask]: optional 1024x1024 neural text-stroke probability mask + letterbox mapping parameters.
 */
data class RojNeuralDetectionResult(
    val boxes: List<RojFloatBox>,
    val segMask: FloatArray?,
    val scale: Float,
    val padX: Int,
    val padY: Int,
) {
    /**
     * Samples whether original-image pixel (origX, origY) belongs to neural text stroke ink.
     */
    fun isTextStrokeAt(origX: Float, origY: Float, threshold: Float = 0.35f): Boolean {
        val mask = segMask ?: return false
        val mx = (origX * scale + padX).roundToInt().coerceIn(0, 1023)
        val my = (origY * scale + padY).roundToInt().coerceIn(0, 1023)
        return mask[my * 1024 + mx] >= threshold
    }
}

/**
 * ROJ Studio v9.0.0 — Neural Manga Text & Bubble Detector (`comictextdetector.onnx`, 90.3 MB).
 *
 * - Lazy-loaded via file-backed ONNX Runtime session (copies asset once to `filesDir/roj_models/`
 *   so 90 MB is NEVER allocated on the Java heap).
 * - Exact verified tensor specs:
 *   * Input: `images` [1, 3, 1024, 1024] float32 in [0..1]
 *   * Outputs: `blk` [1, 64512, 7], `seg` [1, 1, 1024, 1024], `det` [1, 2, 1024, 1024]
 * - Fails gracefully to `null` if model asset is unavailable or memory is tight.
 */
object RojNeuralDetector {

    private const val ASSET_PATH = "models/comictextdetector.onnx"
    private const val LOCAL_NAME = "comictextdetector.onnx"
    private const val INPUT_SIZE = 1024

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var loadAttempted = false

    fun isAvailable(context: Context): Boolean = ensureSession(context) != null

    fun reload() {
        synchronized(this) {
            runCatching { session?.close() }
            session = null
            loadAttempted = false
        }
    }

    private fun ensureModelFile(context: Context): File? {
        RojAiPackManager.resolveModelFile(context, "detector", LOCAL_NAME)?.let { return it }
        val dir = File(context.applicationContext.filesDir, "roj_models").apply { if (!exists()) mkdirs() }
        val target = File(dir, LOCAL_NAME)
        if (target.exists() && target.length() > 10_000_000L) return target
        return runCatching {
            context.assets.open(ASSET_PATH).use { input ->
                val tmp = File(dir, "$LOCAL_NAME.tmp")
                FileOutputStream(tmp).use { out -> input.copyTo(out, 65536) }
                if (target.exists()) target.delete()
                tmp.renameTo(target)
                target
            }
        }.getOrNull()
    }

    private fun ensureSession(context: Context): OrtSession? {
        session?.let { return it }
        if (loadAttempted) return null
        synchronized(this) {
            session?.let { return it }
            if (loadAttempted) return null
            loadAttempted = true
            val file = ensureModelFile(context) ?: return null
            return runCatching {
                val env = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(4)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env.createSession(file.absolutePath, opts).also { session = it }
            }.getOrNull()
        }
    }

    /**
     * Runs neural bubble detection + pixel-accurate text-stroke mask prediction on [bitmap].
     */
    fun detect(context: Context, bitmap: Bitmap, confThreshold: Float = 0.35f): RojNeuralDetectionResult? {
        val sess = ensureSession(context) ?: return null
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 24 || bh < 24) return null

        val scale = min(INPUT_SIZE.toFloat() / bw, INPUT_SIZE.toFloat() / bh)
        val newW = max(1, (bw * scale).roundToInt())
        val newH = max(1, (bh * scale).roundToInt())
        val padX = (INPUT_SIZE - newW) / 2
        val padY = (INPUT_SIZE - newH) / 2

        val letterboxed = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        try {
            val canvas = Canvas(letterboxed)
            canvas.drawColor(Color.rgb(114, 114, 114))
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(padX.toFloat(), padY.toFloat(), (padX + newW).toFloat(), (padY + newH).toFloat()),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            letterboxed.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        } finally {
            letterboxed.recycle()
        }

        val plane = INPUT_SIZE * INPUT_SIZE
        val floatData = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = pixels[i]
            floatData[i] = ((c ushr 16) and 0xFF) / 255f
            floatData[plane + i] = ((c ushr 8) and 0xFF) / 255f
            floatData[2 * plane + i] = (c and 0xFF) / 255f
        }

        val env = OrtEnvironment.getEnvironment()
        val tensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(floatData),
            longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong()),
        )
        return try {
            val res = sess.run(mapOf("images" to tensor))
            res.use { outputs ->
                val blkVal = outputs.get("blk").orElse(null)?.value
                val segVal = outputs.get("seg").orElse(null)?.value

                val rawBoxes = mutableListOf<Pair<RojFloatBox, Float>>()
                if (blkVal is Array<*>) {
                    @Suppress("UNCHECKED_CAST")
                    val rows = (blkVal[0] as? Array<FloatArray>) ?: emptyArray()
                    for (row in rows) {
                        if (row.size < 7) continue
                        val objConf = row[4]
                        if (objConf < confThreshold) continue
                        val clsConf = max(row[5], row[6])
                        val score = objConf * clsConf
                        if (score < confThreshold) continue
                        val cx = (row[0] - padX) / scale
                        val cy = (row[1] - padY) / scale
                        val w = row[2] / scale
                        val h = row[3] / scale
                        val l = (cx - w * 0.5f).coerceIn(0f, bw.toFloat())
                        val t = (cy - h * 0.5f).coerceIn(0f, bh.toFloat())
                        val r = (cx + w * 0.5f).coerceIn(l + 1f, bw.toFloat())
                        val b = (cy + h * 0.5f).coerceIn(t + 1f, bh.toFloat())
                        if (r - l >= 12f && b - t >= 10f) {
                            rawBoxes.add(RojFloatBox(l, t, r, b) to score)
                        }
                    }
                }

                val segFlat: FloatArray? = runCatching {
                    @Suppress("UNCHECKED_CAST")
                    val arr4 = segVal as? Array<Array<Array<FloatArray>>>
                    val grid = arr4?.get(0)?.get(0) ?: return@runCatching null
                    FloatArray(INPUT_SIZE * INPUT_SIZE).also { flat ->
                        for (y in 0 until INPUT_SIZE) {
                            System.arraycopy(grid[y], 0, flat, y * INPUT_SIZE, INPUT_SIZE)
                        }
                    }
                }.getOrNull()

                val nmsBoxes = applyNms(rawBoxes, iouThreshold = 0.45f)
                RojNeuralDetectionResult(nmsBoxes, segFlat, scale, padX, padY)
            }
        } catch (_: Throwable) {
            null
        } finally {
            tensor.close()
        }
    }

    /**
     * Pure-JVM Non-Maximum Suppression for neural bubble bounding boxes.
     */
    fun applyNms(candidates: List<Pair<RojFloatBox, Float>>, iouThreshold: Float = 0.45f): List<RojFloatBox> {
        if (candidates.isEmpty()) return emptyList()
        val sorted = candidates.sortedByDescending { it.second }
        val kept = mutableListOf<RojFloatBox>()
        for ((box, _) in sorted) {
            val overlaps = kept.any { k -> computeIoU(box, k) >= iouThreshold }
            if (!overlaps) kept.add(box)
        }
        return kept
    }

    fun computeIoU(a: RojFloatBox, b: RojFloatBox): Float {
        val ix0 = max(a.left, b.left)
        val iy0 = max(a.top, b.top)
        val ix1 = min(a.right, b.right)
        val iy1 = min(a.bottom, b.bottom)
        if (ix1 <= ix0 || iy1 <= iy0) return 0f
        val inter = (ix1 - ix0) * (iy1 - iy0)
        val union = a.width * a.height + b.width * b.height - inter
        return if (union > 0f) inter / union else 0f
    }
}
