// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import app.harf.OverlayTextFitter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ROJ Studio Renderer v7.0.0 — Adaptive Restoration + Professional Arabic Lettering.
 *
 * Default mode ([RojCleaningMode.SURGICAL_LINES]):
 * 1. Restores the manga background via [RojRestorationEngine.restoreOnCanvas]:
 *    - Uniform bubbles -> crisp border-preserving fill.
 *    - Gradient/shaded bubbles -> 2D bilinear gradient reconstruction.
 *    - Complex artwork / screentones / hair -> stroke-selective Telea-style diffusion inpainting.
 * 2. Typesets Arabic via [RojArabicLetteringEngine]:
 *    - Scene-adaptive styling (Dialogue, Shout, Whisper/Thought, Narration, SFX).
 *    - Arabic RTL punctuation normalization & readability floor protection.
 *    - Crisp contrast halo outline when lettering floats over complex artwork or SFX.
 */
object RojBubbleRenderer {

    @Volatile
    private var notoKufiBold: Typeface? = null

    @Volatile
    private var notoKufiRegular: Typeface? = null

    private fun resolveTypeface(context: Context, style: RojFontStyle): Typeface {
        return when (style) {
            RojFontStyle.NOTO_KUFI_BOLD -> {
                notoKufiBold ?: synchronized(this) {
                    notoKufiBold ?: try {
                        Typeface.createFromAsset(context.assets, "fonts/NotoKufiArabic-Bold.ttf")
                    } catch (_: Exception) {
                        Typeface.DEFAULT_BOLD
                    }.also { notoKufiBold = it }
                }
            }
            RojFontStyle.NOTO_KUFI_REGULAR -> {
                notoKufiRegular ?: synchronized(this) {
                    notoKufiRegular ?: try {
                        Typeface.createFromAsset(context.assets, "fonts/NotoKufiArabic-Regular.ttf")
                    } catch (_: Exception) {
                        Typeface.DEFAULT
                    }.also { notoKufiRegular = it }
                }
            }
            RojFontStyle.SYSTEM_BOLD -> Typeface.DEFAULT_BOLD
        }
    }

    private data class PatchKey(
        val generation: Int, val box: RectF, val lines: List<RectF>, val tint: Int?,
        val quality: String, val neural: Boolean, val neighbors: List<RectF>,
    )
    private data class Patch(val image: Bitmap, val x: Float, val y: Float, val bg: RojBackgroundAnalysis)
    private val previews = object : android.util.LruCache<PatchKey, Patch>(8 * 1024 * 1024) {
        override fun sizeOf(key: PatchKey, value: Patch) = value.image.byteCount
    }

    fun bakePage(
        context: Context,
        original: Bitmap,
        bubbles: List<RojBubbleState>,
        config: RojTranslatorConfig = RojTranslatorPreferences.config.value,
        preview: Boolean = false,
        warmOnly: Boolean = false,
    ): Bitmap {
        val activeBubbles = bubbles.filter { it.isTranslated && (it.cleanOnly || it.translatedText.isNotBlank()) }
        val mutable = if (warmOnly) Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888) else original.copy(Bitmap.Config.ARGB_8888, true)
        if (activeBubbles.isEmpty()) return mutable

        val canvas = Canvas(mutable)
        val defaultTypeface = resolveTypeface(context, config.fontStyle)
        val regularTypeface = resolveTypeface(context, RojFontStyle.NOTO_KUFI_REGULAR)
        val boldTypeface = resolveTypeface(context, RojFontStyle.NOTO_KUFI_BOLD)

        val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val featherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        val bw = original.width
        val bh = original.height

        val detector by lazy {
            if (config.enableNeuralModels && config.cleaningQuality == "studio")
                runCatching { RojNeuralDetector.detect(context, original) }.getOrNull() else null
        }
        val lettering = mutableListOf<() -> Unit>()
        for (bubble in activeBubbles) {
            val bgAnalysis: RojBackgroundAnalysis
            val autoBgColor: Int
            val baseTargetRect: RectF

            val useSurgical = (bubble.customShape == "AUTO") &&
                (config.cleaningMode == RojCleaningMode.SURGICAL_LINES)
            val useContour = (bubble.customShape == "AUTO") &&
                (config.cleaningMode == RojCleaningMode.CONTOUR_BUBBLE) &&
                !bubble.isFreeText

            if (useSurgical) {
                // ROJ RESTORATION v7.0.0: Adaptive Uniform / Bilinear Gradient / Diffusion Inpainting!
                val previewBg = RojRestorationEngine.classifyBitmapBackground(original, bubble.bounds)
                val key = PatchKey(original.generationId, bubble.bounds, bubble.lineRects, bubble.customBgColor,
                    config.cleaningQuality + bubble.repairScale, config.enableNeuralModels,
                    bubbles.filter { it !== bubble }.map { it.bounds })
                val cached = if (preview) previews.get(key) else null
                if (cached != null) {
                    canvas.drawBitmap(cached.image, cached.x, cached.y, null)
                    bgAnalysis = cached.bg
                } else {
                    val region = RectF(bubble.bounds)
                    bubble.lineRects.forEach { region.union(it) }
                    if (bubble.repairScale >= 100 && region.height() in 12f..196f) {
                        val pad = (region.height()*1.5f).roundToInt()
                        val x = max(0,region.left.toInt()-pad)
                        val y = max(0,region.top.toInt()-pad/2)
                        val w = min(bw,region.right.roundToInt()+pad)-x
                        val h = min(bh,region.bottom.roundToInt()+pad/2)-y
                        if (w>0 && h>0 && w.toLong()*h <= 650000) {
                            val raw=IntArray(w*h)
                            original.getPixels(raw,0,w,x,y,w,h)
                            val ext=RojSurfaceRepair.extend(raw,w,h,intArrayOf(region.left.toInt()-x,region.top.toInt()-y,
                                region.right.roundToInt()-x,region.bottom.roundToInt()-y))
                            val expanded=RectF((x+ext[0]).toFloat(),(y+ext[1]).toFloat(),(x+ext[2]).toFloat(),(y+ext[3]).toFloat())
                            if (key.neighbors.none { RectF.intersects(it,expanded) }) region.union(expanded)
                        }
                    }
                    val extra = (min(region.width(), region.height()) * 0.0095f * bubble.repairScale).roundToInt().coerceIn(12, 180)
                    region.inset(-extra.toFloat(), -extra.toFloat())
                    val left = max(0, region.left.toInt()).toFloat()
                    val top = max(0, region.top.toInt()).toFloat()
                    val width = max(1, min(bw,region.right.roundToInt()) - left.toInt())
                    val height = max(1, min(bh,region.bottom.roundToInt()) - top.toInt())
                    val patch = if (preview && width.toLong() * height <= 1800000) Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888) else null
                    if (warmOnly && patch == null) continue
                    val patchCanvas = if (patch != null) Canvas(patch).apply { translate(-left,-top) } else canvas
                    val smooth = bubble.repairScale > 0 && bubble.customBgColor == null && region.width()*region.height()<2400000f &&
                        listOf(extra, extra*2/3, extra/3, extra/6).distinct().any { m ->
                            if (m < 5) return@any false
                            val area = RectF(region).apply { inset((extra-m).toFloat(), (extra-m).toFloat()) }
                            val x = area.left.toInt()
                            val y = area.top.toInt()
                            val w = area.right.roundToInt()-x
                            val h = area.bottom.roundToInt()-y
                            if (x<0 || y<0 || x+w>bw || y+h>bh || w<=0 || h<=0 ||
                                bubbles.any { it !== bubble && RectF.intersects(area,it.bounds) }) return@any false
                            val data = IntArray(w*h)
                            original.getPixels(data,0,w,x,y,w,h)
                            if (!RojSurfaceRepair.reconstruct(data,w,h,m)) return@any false
                            val tile=Bitmap.createBitmap(data,w,h,Bitmap.Config.ARGB_8888)
                            patchCanvas.drawBitmap(tile,x.toFloat(),y.toFloat(),null)
                            true
                        }
                    val ink = if (smooth) null else RojInkMask.build(original, bubble.lineRects.ifEmpty { listOf(bubble.bounds) },
                        previewBg.dominantColor, detector, config.cleaningQuality)
                    val usedLama = config.enableNeuralModels && config.cleaningQuality != "fast" && ink != null &&
                        bubble.customBgColor == null &&
                        (previewBg.type == RojBackgroundType.COMPLEX_ARTWORK_OR_SCREENTONE ||
                            previewBg.type == RojBackgroundType.GRADIENT_SHADED) &&
                        RojNeuralInpainter.inpaintOnCanvas(
                            context = context,
                            canvas = patchCanvas,
                            original = original,
                            lineRects = bubble.lineRects,
                            fallbackBounds = bubble.bounds,
                            ink = ink,
                        )
                    val analysis = if (smooth || usedLama) {
                        previewBg
                    } else {
                        RojRestorationEngine.restoreOnCanvas(
                            canvas = patchCanvas,
                            original = original,
                            lineRects = bubble.lineRects,
                            fallbackBounds = bubble.bounds,
                            ink = ink,
                            overrideBgColor = bubble.customBgColor,
                        )
                    }
                    if (patch != null) {
                        previews.put(key, Patch(patch, left, top, analysis))
                        canvas.drawBitmap(patch, left, top, null)
                    }
                    bgAnalysis = analysis
                }
                if (warmOnly) continue
                autoBgColor = bgAnalysis.dominantColor
                baseTargetRect = RojSurgicalCleaner.computePixelSafeFootprint(
                    original = original,
                    unionBox = bubble.bounds,
                    expandPct = config.footprintExpandPct,
                )
            } else if (useContour) {
                val seg = RojBubbleSegmenter.segmentAnchoredToText(original, bubble.bounds)
                if (seg != null && seg.solidity >= 0.65f) {
                    autoBgColor = seg.bgColor
                    bgAnalysis = RojBackgroundAnalysis(
                        type = if (seg.isLightBubble) RojBackgroundType.UNIFORM_WHITE else RojBackgroundType.UNIFORM_DARK,
                        dominantColor = seg.bgColor,
                        isLight = seg.isLightBubble,
                        variance = 0f,
                        edgeDensity = 0f,
                        gradientStrength = 0f,
                    )
                    val fillColor = bubble.customBgColor ?: autoBgColor
                    val segWithColor = if (fillColor != seg.bgColor) seg.copy(bgColor = fillColor) else seg
                    RojBubbleSegmenter.eraseBubbleContour(canvas, segWithColor, erasePaint)
                    baseTargetRect = RectF(seg.innerSafeBounds)
                } else {
                    bgAnalysis = RojRestorationEngine.restoreOnCanvas(
                        canvas = canvas,
                        original = original,
                        lineRects = bubble.lineRects,
                        fallbackBounds = bubble.bounds,
                        overrideBgColor = bubble.customBgColor,
                    )
                    autoBgColor = bgAnalysis.dominantColor
                    baseTargetRect = RojSurgicalCleaner.computePixelSafeFootprint(
                        original = original,
                        unionBox = bubble.bounds,
                        expandPct = config.footprintExpandPct,
                    )
                }
            } else {
                val baseRect = if (bubble.displayBounds.width() > 4f && bubble.displayBounds.height() > 4f) {
                    RectF(bubble.displayBounds)
                } else {
                    RectF(bubble.bounds)
                }
                bgAnalysis = RojRestorationEngine.classifyBitmapBackground(original, baseRect)
                autoBgColor = bgAnalysis.dominantColor
                val fillColor = bubble.customBgColor ?: autoBgColor
                val padFactor = config.erasePaddingScale.coerceIn(0.7f, 1.4f)
                val aspect = baseRect.width() / max(1f, baseRect.height())
                val padX = max(3f, baseRect.width() * 0.05f * padFactor)
                val padY = max(3f, baseRect.height() * 0.05f * padFactor)
                val eraseRect = RectF(
                    (baseRect.left - padX).coerceIn(0f, bw.toFloat()),
                    (baseRect.top - padY).coerceIn(0f, bh.toFloat()),
                    (baseRect.right + padX).coerceIn(0f, bw.toFloat()),
                    (baseRect.bottom + padY).coerceIn(0f, bh.toFloat()),
                )

                if (bubble.customShape != "TRANSPARENT") {
                    erasePaint.color = fillColor
                    when (bubble.customShape) {
                        "RECT" -> canvas.drawRect(eraseRect, erasePaint)
                        "OVAL" -> canvas.drawOval(eraseRect, erasePaint)
                        else -> {
                            val cornerRadius = if (bubble.customShape == "ROUNDED") {
                                min(eraseRect.width(), eraseRect.height()) * 0.22f
                            } else if (aspect in 0.42f..1.85f) {
                                min(eraseRect.width(), eraseRect.height()) * 0.28f
                            } else {
                                min(eraseRect.width(), eraseRect.height()) * 0.14f
                            }
                            val blurRadius = (min(eraseRect.width(), eraseRect.height()) * 0.04f).coerceIn(1.5f, 6f)
                            featherPaint.color = fillColor
                            featherPaint.maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
                            canvas.drawRoundRect(eraseRect, cornerRadius, cornerRadius, featherPaint)
                            canvas.drawRoundRect(eraseRect, cornerRadius, cornerRadius, erasePaint)
                        }
                    }
                }
                baseTargetRect = eraseRect
            }

            // Apply optional manual position nudge (offsetX, offsetY)
            drawCorrections(canvas, original, bubble, autoBgColor)
            if (bubble.cleanOnly) continue
            lettering.add {
            val w = (baseTargetRect.width() * bubble.widthScale).coerceIn(1f, bw.toFloat())
            val h = (baseTargetRect.height() * bubble.heightScale).coerceIn(1f, bh.toFloat())
            val x = (baseTargetRect.centerX() + bubble.offsetX - w / 2f).coerceIn(0f, bw - w)
            val y = (baseTargetRect.centerY() + bubble.offsetY - h / 2f).coerceIn(0f, bh - h)
            val textTargetRect = RectF(x, y, x + w, y + h)
            val effectiveBg = bubble.customBgColor ?: autoBgColor
            val bgLum = luminance(effectiveBg)
            val bgIsLight = bgLum >= 135
            val inkColor = bubble.customTextColor
                ?: if (bgIsLight) Color.rgb(18, 18, 20) else Color.rgb(250, 250, 252)

            val detectedStyle = if (config.matchOriginalFontStyle) {
                RojFontStyleAnalyzer.analyze(original, bubble.bounds, bubble.originalText, bgLum)
            } else {
                RojDetectedFontStyle()
            }

            val regionType = bubble.resolvedRegionType()
            val targetFloatBox = RojFloatBox(
                textTargetRect.left,
                textTargetRect.top,
                textTargetRect.right,
                textTargetRect.bottom,
            )
            val spec = RojArabicLetteringEngine.resolveLetteringSpec(
                regionType = regionType,
                bgType = bgAnalysis.type,
                bgIsLight = bgIsLight,
                box = targetFloatBox,
                pageWidth = bw,
                pageHeight = bh,
                userFontScale = config.fontScale,
                bubbleFontScale = bubble.customFontScale,
                detectedStyle = detectedStyle,
            )

            val styleOverride = bubble.customFontStyle?.uppercase()
            textPaint.typeface = when (styleOverride) {
                "REGULAR", "ITALIC" -> regularTypeface
                "BOLD", "SHOUT" -> boldTypeface
                else -> when {
                    !config.matchOriginalFontStyle -> defaultTypeface
                    spec.preferBold -> boldTypeface
                    regionType == RojRegionType.WHISPER_THOUGHT ||
                        detectedStyle.weight == RojDetectedFontWeight.LIGHT -> regularTypeface
                    else -> defaultTypeface
                }
            }
            textPaint.isFakeBoldText = when (styleOverride) {
                "SHOUT" -> true
                "REGULAR", "ITALIC" -> false
                else -> (config.fontStyle == RojFontStyle.SYSTEM_BOLD) ||
                    (config.matchOriginalFontStyle && spec.fakeBold)
            }
            textPaint.textSkewX = when (styleOverride) {
                "ITALIC" -> -0.22f
                "BOLD", "REGULAR", "SHOUT" -> 0f
                else -> if (config.matchOriginalFontStyle) spec.skewX else 0f
            }
            textPaint.color = inkColor

            val textWidth = max(16, (textTargetRect.width() - spec.innerPadX * 2f).roundToInt())
            val textHeight = max(16, (textTargetRect.height() - spec.innerPadY * 2f).roundToInt())
            val latin = bubble.translatedText.none { it in '\u0600'..'\u06ff' }
            if (latin) textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, textPaint.typeface?.style ?: 0)
            val preparedArabic = if (latin) bubble.translatedText else RojArabicLetteringEngine.prepareArabicForTypesetting(
                rawText = bubble.translatedText,
                regionType = regionType,
            )

            var fit = OverlayTextFitter.fit(
                preparedArabic,
                textPaint,
                textWidth,
                textHeight,
                spec.readabilityFloorPx,
                spec.maxFontPx,
                spec.lineSpacingMult,
            )

            if (!fit.fits) {
                fit = OverlayTextFitter.fit(preparedArabic, textPaint, textWidth, textHeight, 4f, spec.readabilityFloorPx, 1f)
            }
            val layout = requireNotNull(fit.layout)
            val reduction = min(1f, min(textHeight.toFloat()/max(1,layout.height),
                textWidth.toFloat()/max(1f,(0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 1f)))
            val drawX = textTargetRect.left + spec.innerPadX
            val drawY = textTargetRect.top + (textTargetRect.height() - layout.height) / 2f

            canvas.save()
            canvas.rotate(bubble.rotation, textTargetRect.centerX(), textTargetRect.centerY())
            canvas.scale(reduction, reduction, textTargetRect.centerX(), textTargetRect.centerY())
            canvas.translate(drawX, drawY)

            // Draw crisp contrast outline halo over complex artwork / SFX so Arabic pops cleanly
            if (spec.needsOutlineHalo && bubble.customBgColor == null) {
                strokePaint.set(textPaint)
                strokePaint.style = Paint.Style.STROKE
                strokePaint.strokeJoin = Paint.Join.ROUND
                strokePaint.strokeCap = Paint.Cap.ROUND
                strokePaint.strokeWidth = max(2.4f, textPaint.textSize * spec.outlineWidthRatio)
                strokePaint.color = spec.outlineColor
                val strokeFit = OverlayTextFitter.fit(
                    preparedArabic,
                    strokePaint,
                    textWidth,
                    textHeight,
                    textPaint.textSize,
                    textPaint.textSize,
                    spec.lineSpacingMult,
                )
                strokeFit.layout?.draw(canvas)
            }

            layout.draw(canvas)
            canvas.restore()
            }
        }
        lettering.forEach { it() }

        return mutable
    }

    private fun drawCorrections(canvas: Canvas, original: Bitmap, bubble: RojBubbleState, background: Int) {
        if (bubble.paintMarks.isBlank()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shader = android.graphics.BitmapShader(original, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        bubble.paintMarks.split(';').forEach { item ->
            val data = item.split(',')
            if (data.size != 4) return@forEach
            val x = data[1].toFloatOrNull() ?: return@forEach
            val y = data[2].toFloatOrNull() ?: return@forEach
            val r = data[3].toFloatOrNull() ?: return@forEach
            paint.shader = if (data[0] == "restore") shader else null
            paint.color = data[0].toIntOrNull() ?: bubble.customBgColor ?: background
            canvas.drawCircle(x, y, r, paint)
        }
    }

    private fun luminance(color: Int): Int =
        (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000
}
