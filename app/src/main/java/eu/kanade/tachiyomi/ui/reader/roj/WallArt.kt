// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import eu.kanade.tachiyomi.R
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as Ink

internal val artNames get() = listOf(rojLabel("المشمش"), rojLabel("القمر"), rojLabel("الفارسة"), rojLabel("الفراولة"))
internal val frameNames get() = listOf(rojLabel("بلا إطار"), rojLabel("أقواس"), rojLabel("معيّنات"), rojLabel("زوايا"), rojLabel("دانتيل"))

internal fun accent(index: Int, night: Boolean) = when (index) {
    0 -> if (night) Ink(0xFFFFB790) else Ink(0xFFA04C27)
    1 -> if (night) Ink(0xFF89E4D1) else Ink(0xFF00685C)
    3 -> if (night) Ink(0xFFFFB6CA) else Ink(0xFF942951)
    else -> if (night) Ink(0xFFFF9E92) else Ink(0xFF932A32)
}

@Composable internal fun IllustratedWall(w: Wall, card: Boolean, modifier: Modifier) {
    val index = w.illustration ?: return
    val paper = MaterialTheme.colorScheme.surface
    val ink = accent(index, paper.luminance() < .4f)
    val portraits = wallSheet(if (w.alternate) R.drawable.roj_heroines_alt else R.drawable.roj_heroines)
    val charms = wallSheet(R.drawable.roj_charms)
    Canvas(modifier) {
        if (size.isEmpty()) return@Canvas
        val width = size.width
        val height = size.height
        val radius = minOf(width, height) * (if (card) .56f else .42f)
        val center = Offset(width * (.5f + w.x), height * (.5f + w.y))
        val line = radius * .009f
        drawRect(Brush.linearGradient(listOf(paper, lerp(paper, ink, .24f), paper)), alpha = w.opacity)
        drawCircle(ink, radius, center, alpha = w.opacity * .16f)
        for (i in 1..3) {
            drawCircle(ink, radius * (1f + i * .16f), center, alpha = w.opacity * .32f, style = Stroke(line))
        }
        when (index) {
            0 -> repeat(9) { i ->
                drawCircle(
                    ink,
                    radius * .31f,
                    center + Offset(
                        kotlin.math.cos(i * .698f),
                        kotlin.math.sin(i * .698f),
                    ) * radius,
                    alpha = w.opacity * .27f,
                    style = Stroke(line),
                )
            }
            1 -> {
                drawCircle(ink, radius * .54f, center - Offset(radius * .76f, radius * .46f), alpha = w.opacity * .45f)
                drawCircle(
                    lerp(paper, ink, .12f),
                    radius * .5f,
                    center - Offset(radius * .61f, radius * .55f),
                    alpha = w.opacity,
                )
            }
            3 -> repeat(24) {
                val angle = it * .2617994f
                drawCircle(
                    ink,
                    radius * .145f,
                    center + Offset(kotlin.math.cos(angle), kotlin.math.sin(angle)) * radius,
                    alpha = w.opacity * .5f,
                    style = Stroke(line),
                )
            }
            else -> repeat(3) { i ->
                val r = radius * (1.2f + i * .25f)
                val diamond = Path().apply {
                    moveTo(center.x, center.y - r)
                    lineTo(center.x + r, center.y)
                    lineTo(center.x, center.y + r)
                    lineTo(center.x - r, center.y)
                    close()
                }
                drawPath(diamond, ink, alpha = w.opacity * .55f, style = Stroke(line * 1.5f))
            }
        }
        val left = if (w.alternate) index * 444 else listOf(0, 469, 864, 1360)[index]
        val right = if (w.alternate) minOf(1774, left + 440) else listOf(466, 854, 1350, 1774)[index]
        val tileHeight = if (w.alternate) 764 else 887
        val h = (if (card) height * 2.75f else minOf(width * 1.92f, height)) * w.zoom
        val dw = h * (right - left) / tileHeight
        val top = center.y - h * (if (card) .18f else .50f)
        drawImage(
            portraits,
            srcOffset = IntOffset(left, if (w.alternate) 61 else 0),
            srcSize = IntSize(right - left, tileHeight),
            dstOffset = IntOffset((center.x - dw / 2).roundToInt(), top.roundToInt()),
            dstSize = IntSize(dw.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
            alpha = w.opacity,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
        )
        if (!card) {
            val edge = minOf(width * .13f, height * .09f)
            val ribbonY = height * .90f
            val gloss = lerp(ink, Ink(0xFFF8C165), .55f)
            drawRect(Brush.verticalGradient(listOf(Ink.Transparent, paper), startY = height * .76f), alpha = w.opacity)
            for (side in listOf(-1f, 1f)) {
                val mid = width / 2f
                drawLine(
                    gloss,
                    Offset(mid + side * edge * .6f, ribbonY),
                    Offset(mid + side * width * .39f, ribbonY),
                    line,
                    alpha = w.opacity,
                )
            }
            charm(charms, index, 3, Offset(width / 2f, ribbonY), edge, w.opacity)
        }
    }
}

@Composable internal fun WallFrame(frame: Int, modifier: Modifier) {
    val ink = accent(frame - 1, MaterialTheme.colorScheme.surface.luminance() < .4f).copy(alpha = .82f)
    Canvas(modifier) {
        val side = size.minDimension
        val inset = side * .048f
        val length = side * .16f
        val stroke = side * .009f
        if (frame == 4) {
            drawRoundRect(
                ink,
                Offset(inset, inset),
                Size(size.width - 2 * inset, size.height - 2 * inset),
                CornerRadius(length * .5f),
                style = Stroke(stroke),
            )
            val count = (size.width / (stroke * 4)).toInt().coerceIn(4, 150)
            for (i in 1 until count) {
                val x = inset + length * .5f + (size.width - 2 * inset - length) * i / count
                drawCircle(ink, stroke, Offset(x, inset + stroke * 2.5f))
                drawCircle(ink, stroke, Offset(x, size.height - inset - stroke * 2.5f))
            }
        }
        if (frame == 1) {
            drawRoundRect(
                ink,
                Offset(inset, inset),
                Size(size.width - 2 * inset, size.height - 2 * inset),
                CornerRadius(length),
                style = Stroke(stroke),
            )
        }
        for (sx in listOf(1f, -1f)) {
            for (sy in listOf(1f, -1f)) {
                val x = if (sx > 0) inset else size.width - inset
                val y = if (sy > 0) inset else size.height - inset
                fun point(i: Float, j: Float) = Offset(x + length * sx * i, y + length * sy * j)
                when (frame) {
                    1 -> drawCircle(ink, stroke * 2f, point(.35f, .35f))
                    2 -> {
                        val jewel = Path().apply {
                            moveTo(x, point(0f, .5f).y)
                            lineTo(point(.5f, 0f).x, y)
                            lineTo(point(1f, 0f).x, point(0f, .5f).y)
                            lineTo(point(.5f, 0f).x, point(0f, 1f).y)
                            close()
                        }
                        drawPath(jewel, ink, style = Stroke(stroke))
                        drawCircle(ink, stroke * 2f, point(.5f, .5f))
                    }
                    3 -> {
                        drawLine(ink, point(0f, 1.3f), point(0f, .5f), stroke)
                        drawLine(ink, point(0f, .5f), point(.5f, 0f), stroke)
                        drawLine(ink, point(.5f, 0f), point(1.3f, 0f), stroke)
                        drawLine(ink, point(.3f, .8f), point(.8f, .3f), stroke * 2)
                    }
                }
            }
        }
    }
}

// Keep pre-v24 selections readable without offering the retired swatches.
@Composable internal fun LegacyWall(w: Wall, modifier: Modifier) {
    val palette = colors(w.uri.substringAfter(":").toIntOrNull() ?: 0)
    Box(modifier.background(Brush.linearGradient(palette.map { it.copy(alpha = w.opacity) })))
}

@Composable private fun colors(index: Int): List<Ink> {
    val cs = MaterialTheme.colorScheme
    return when (index) {
        1 -> listOf(Ink(0xFF00766D), Ink(0xFF032036))
        2 -> listOf(Ink(0xFF1A467C), Ink(0xFF101427))
        3 -> listOf(Ink(0xFF734FB0), Ink(0xFF18203A))
        4 -> listOf(Ink(0xFFE48B50), Ink(0xFF732B55))
        5 -> listOf(Ink(0xFF507B49), Ink(0xFF0B2D34))
        6 -> listOf(Ink(0xFF555862), Ink(0xFF555862))
        7 -> listOf(Ink(0xFFC0557D), Ink(0xFFC0557D))
        else -> listOf(cs.primary, cs.tertiaryContainer, cs.surface)
    }
}

// Keep the app's typography, contrast mode and navigation. Scope accents to this destination.
@Composable internal fun WallTheme(id: String?, content: @Composable () -> Unit) {
    WallDesign(if (id != null) wall(id) else null, content)
}

@Composable internal fun WallDesign(selection: Wall?, content: @Composable () -> Unit) {
    val index = selection?.design ?: LocalWallDesign.current
    val underlay = selection?.uri?.isNotBlank() == true || LocalUnderlay.current
    if (index == null) {
        androidx.compose.runtime.CompositionLocalProvider(LocalUnderlay provides underlay, content = content)
        return
    }
    val base = MaterialTheme.colorScheme
    val night = base.surface.luminance() < .4f
    val ink = accent(index, night)
    val contrast = if (night) Ink(0xFF191514) else Ink.White
    val panel = lerp(base.surface, ink, if (night) .18f else .13f)
    val surface = lerp(base.surface, ink, .045f)
    val scheme = base.copy(
        surface = surface, background = surface,
        surfaceVariant = lerp(base.surfaceVariant, ink, .13f),
        surfaceContainerLow = lerp(base.surfaceContainerLow, ink, .07f),
        surfaceContainerHighest = lerp(base.surfaceContainerHighest, ink, .1f),
        tertiary = lerp(ink, if (night) Ink(0xFFFFDA8F) else Ink(0xFF825200), .6f),
        primary = ink, onPrimary = contrast, primaryContainer = panel, onPrimaryContainer = base.onSurface,
        secondary = ink, onSecondary = contrast, secondaryContainer = panel, onSecondaryContainer = base.onSurface,
        surfaceTint = ink, surfaceContainer = lerp(base.surfaceContainer, ink, .06f),
        surfaceContainerHigh = lerp(base.surfaceContainerHigh, ink, .08f),
        outlineVariant = lerp(base.outlineVariant, ink, .25f),
    )
    val corners = when (index) {
        0 -> androidx.compose.foundation.shape.RoundedCornerShape(22)
        1 -> androidx.compose.foundation.shape.RoundedCornerShape(12)
        2 -> androidx.compose.foundation.shape.CutCornerShape(8)
        else -> androidx.compose.foundation.shape.RoundedCornerShape(7, 25, 7, 25)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalWallDesign provides index, LocalUnderlay provides underlay) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = MaterialTheme.shapes.copy(small = corners, medium = corners, large = corners),
            content = content,
        )
    }
}
