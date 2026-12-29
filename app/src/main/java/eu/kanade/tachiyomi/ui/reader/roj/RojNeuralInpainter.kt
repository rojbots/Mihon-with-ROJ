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
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ROJ Studio v15.0.0 — Schema-Driven Hot-Swappable Neural Inpainting Engine.
 *
 * Dynamically adapts to any ONNX inpainter declared in `ai-pack-manifest.json`
 * (LaMa FP32, MI-GAN, LaMa-v2, custom fine-tunes) via [RojInpainterSpec]:
 * - Dynamic inputSize, tensor names (`imageInputName`, `maskInputName`, `outputName`),
 *   input normalization (`ZERO_ONE`, `MINUS_ONE_ONE`, `ZERO_255`), output scale,
 *   and mask polarity (`invertMask`, `maskThreshold`).
 * - Supports live hot-reload via [reload] immediately after external pack download/update.
 * - Strictly blends ONLY masked pixels back onto the original artwork so unmasked lines,
 *   faces, and bubble outlines stay 100% pixel-identical.
 */
object RojNeuralInpainter {

    private const val ASSET_PATH = "models/lama_fp32.onnx"
    private const val LOCAL_NAME = "lama_fp32.onnx"
    const val MODEL_SIZE = 512

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var activeSpec: RojInpainterSpec = RojInpainterSpec.DEFAULT_LAMA

    @Volatile
    private var loadAttempted = false

    fun isAvailable(context: Context): Boolean = ensureSession(context) != null

    fun reload() {
        synchronized(this) {
            runCatching { session?.close() }
            session = null
            loadAttempted = false
            activeSpec = RojInpainterSpec.DEFAULT_LAMA
        }
    }

    private fun ensureModelFile(context: Context, spec: RojInpainterSpec): File? {
        // 1. Prefer hot-swappable external AI pack (or legacy roj_models/)
        RojAiPackManager.resolveModelFile(context, "inpainter", spec.modelFileName)?.let { return it }

        // 2. Fallback to bundled asset if present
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
            val spec = RojAiPackManager.activeInpainterSpec(context)
            val file = ensureModelFile(context, spec) ?: return null
            return runCatching {
                val env = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(4)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env.createSession(file.absolutePath, opts).also {
                    activeSpec = spec
                    session = it
                }
            }.getOrNull()
        }
    }

    /**
     * Pure-JVM helper: computes a square context crop around [targetBox] so the neural inpainter
     * sees rich surrounding artwork/screentone context (at least 1.85x the box size).
     */
    fun computeContextCropBox(
        targetBox: RojFloatBox,
        imgW: Int,
        imgH: Int,
    ): RojFloatBox {
        val cx = targetBox.centerX
        val cy = targetBox.centerY
        val side = max(96f, max(targetBox.width, targetBox.height) * 1.85f)
            .coerceAtMost(min(imgW, imgH).toFloat())
        val half = side * 0.5f
        val x0 = (cx - half).coerceIn(0f, max(0f, imgW - side))
        val y0 = (cy - half).coerceIn(0f, max(0f, imgH - side))
        val x1 = min(imgW.toFloat(), x0 + side)
        val y1 = min(imgH.toFloat(), y0 + side)
        return RojFloatBox(x0, y0, x1, y1)
    }

    /**
     * Runs dynamic neural inpainting on [original] for the given [lineRects] and draws ONLY the
     * reconstructed masked stroke pixels onto [canvas]. Returns true if neural inpainting ran.
     */
    fun inpaintOnCanvas(
        context: Context,
        canvas: Canvas,
        original: Bitmap,
        lineRects: List<RectF>,
        fallbackBounds: RectF,
        ink: RojInkMask? = null,
    ): Boolean {
        val sess = ensureSession(context) ?: return false
        val spec = activeSpec
        val modelSize = spec.inputSize.coerceIn(128, 2048)
        val bw = original.width
        val bh = original.height
        if (bw < 32 || bh < 32) return false

        val rects = if (lineRects.isNotEmpty()) lineRects else listOf(fallbackBounds)
        val targetFloat = RojFloatBox(fallbackBounds.left, fallbackBounds.top, fallbackBounds.right, fallbackBounds.bottom)
        val cropBox = computeContextCropBox(targetFloat, bw, bh)

        val cx0 = cropBox.left.roundToInt().coerceIn(0, bw - 1)
        val cy0 = cropBox.top.roundToInt().coerceIn(0, bh - 1)
        val cw = (cropBox.right.roundToInt() - cx0).coerceIn(16, bw - cx0)
        val ch = (cropBox.bottom.roundToInt() - cy0).coerceIn(16, bh - cy0)

        if (rects.any { it.left < cx0 || it.top < cy0 || it.right > cx0 + cw || it.bottom > cy0 + ch }) return false
        val scaledCrop = Bitmap.createBitmap(modelSize, modelSize, Bitmap.Config.ARGB_8888)
        val cropPixels = IntArray(modelSize * modelSize)
        try {
            val c = Canvas(scaledCrop)
            c.drawBitmap(
                original,
                android.graphics.Rect(cx0, cy0, cx0 + cw, cy0 + ch),
                RectF(0f, 0f, modelSize.toFloat(), modelSize.toFloat()),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            scaledCrop.getPixels(cropPixels, 0, modelSize, 0, 0, modelSize, modelSize)
        } finally {
            scaledCrop.recycle()
        }

        val sx = modelSize.toFloat() / cw
        val sy = modelSize.toFloat() / ch
        val plane = modelSize * modelSize
        val eraseMask = FloatArray(plane)
        var maskedCount = 0

        for (r in rects) {
            val padX = max(3f, r.height() * 0.16f)
            val padY = max(3f, r.height() * 0.16f)
            val mx0 = ((r.left - padX - cx0) * sx).roundToInt().coerceIn(0, modelSize - 1)
            val my0 = ((r.top - padY - cy0) * sy).roundToInt().coerceIn(0, modelSize - 1)
            val mx1 = ((r.right + padX - cx0) * sx).roundToInt().coerceIn(mx0 + 1, modelSize)
            val my1 = ((r.bottom + padY - cy0) * sy).roundToInt().coerceIn(my0 + 1, modelSize)
            for (my in my0 until my1) {
                val off = my * modelSize
                for (mx in mx0 until mx1) {
                    if (ink != null && !ink.contains(cx0 + (mx / sx).toInt(), cy0 + (my / sy).toInt())) continue
                    if (eraseMask[off + mx] == 0f) {
                        eraseMask[off + mx] = 1f
                        maskedCount++
                    }
                }
            }
        }
        if (maskedCount == 0) return false

        val maskTensorData = if (spec.invertMask) {
            FloatArray(plane) { idx -> 1f - eraseMask[idx] }
        } else {
            eraseMask
        }

        val imgData = FloatArray(3 * plane)
        val norm = spec.inputNormalization
        for (i in 0 until plane) {
            val c = cropPixels[i]
            imgData[i] = norm.normalizeChannel((c ushr 16) and 0xFF)
            imgData[plane + i] = norm.normalizeChannel((c ushr 8) and 0xFF)
            imgData[2 * plane + i] = norm.normalizeChannel(c and 0xFF)
        }

        val env = OrtEnvironment.getEnvironment()
        val imgTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(imgData), longArrayOf(1, 3, modelSize.toLong(), modelSize.toLong()))
        val maskTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(maskTensorData), longArrayOf(1, 1, modelSize.toLong(), modelSize.toLong()))

        return try {
            val res = sess.run(mapOf(spec.imageInputName to imgTensor, spec.maskInputName to maskTensor))
            res.use { outputs ->
                @Suppress("UNCHECKED_CAST")
                val out4 = outputs.get(spec.outputName).orElse(null)?.value as? Array<Array<Array<FloatArray>>>
                    ?: return false
                val rGrid = out4[0][0]
                val gGrid = out4[0][1]
                val bGrid = out4[0][2]
                val outScale = spec.outputScale
                val thresh = spec.maskThreshold

                val outPixels = IntArray(plane)
                for (y in 0 until modelSize) {
                    val off = y * modelSize
                    val rRow = rGrid[y]
                    val gRow = gGrid[y]
                    val bRow = bGrid[y]
                    for (x in 0 until modelSize) {
                        val idx = off + x
                        if (eraseMask[idx] >= thresh) {
                            val r = outScale.denormalizeToByte(rRow[x])
                            val g = outScale.denormalizeToByte(gRow[x])
                            val b = outScale.denormalizeToByte(bRow[x])
                            outPixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        } else {
                            outPixels[idx] = 0
                        }
                    }
                }

                val nativePixels = IntArray(cw * ch)
                for (y in 0 until ch) for (x in 0 until cw) {
                    if (ink != null && !ink.contains(cx0 + x, cy0 + y)) continue
                    nativePixels[y*cw+x] = outPixels[(y*sy).toInt().coerceAtMost(modelSize-1)*modelSize + (x*sx).toInt().coerceAtMost(modelSize-1)]
                }
                val restoredBmp = Bitmap.createBitmap(nativePixels, cw, ch, Bitmap.Config.ARGB_8888)
                try {
                    canvas.drawBitmap(restoredBmp, cx0.toFloat(), cy0.toFloat(), null)
                } finally {
                    restoredBmp.recycle()
                }
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            imgTensor.close()
            maskTensor.close()
        }
    }
}
