// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

internal val LocalWallDesign = compositionLocalOf<Int?> { null }
internal val LocalUnderlay = compositionLocalOf { false }

// The sheets live in drawable-nodpi. Share one decode across all visible items.
private val sheets = mutableMapOf<Int, WeakReference<ImageBitmap>>()

@Composable
internal fun wallSheet(resource: Int): ImageBitmap {
    val resources = LocalContext.current.resources
    return remember(resource, resources) {
        sheets[resource]?.get() ?: ImageBitmap.imageResource(resources, resource).also {
            sheets[resource] = WeakReference(it)
        }
    }
}

internal fun DrawScope.charm(
    sheet: ImageBitmap,
    theme: Int,
    row: Int,
    at: Offset,
    side: Float,
    opacity: Float = 1f,
) {
    val length = side.roundToInt().coerceAtLeast(1)
    val top = when (row) {
        0 -> 12
        1 -> 332
        2 -> 608
        else -> 904
    }
    val height = when (row) {
        0 -> 310
        1 -> 270
        2 -> 290
        else -> 318
    }
    val width = if (row == 0) 312 else 304
    val left = when (row) {
        0 -> 2
        1 -> 16
        else -> 10
    } + width * theme
    val h = (length * height / width).coerceAtLeast(1)
    drawImage(
        sheet,
        srcOffset = IntOffset(left, top),
        srcSize = IntSize(width, height),
        dstOffset = IntOffset(at.x.roundToInt() - length / 2, at.y.roundToInt() - h / 2),
        dstSize = IntSize(length, h),
        alpha = opacity,
        filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
    )
}

@Composable
internal fun WallIcon(
    row: Int,
    description: String,
    modifier: Modifier = Modifier.size(28.dp),
    fallback: @Composable () -> Unit,
) {
    val design = LocalWallDesign.current
    if (design == null) {
        fallback()
        return
    }
    val sheet = wallSheet(R.drawable.roj_charms)
    Canvas(modifier.semantics { contentDescription = description }) {
        charm(sheet, design, row, center, size.minDimension * .95f)
    }
}

// Keep translucent favourite covers and animated placeholders opaque to the moving layer.
@Composable
internal fun Modifier.coverBacking(): Modifier =
    if (LocalUnderlay.current) background(MaterialTheme.colorScheme.surfaceContainerHighest) else this

@Composable
internal fun Modifier.wallCard(): Modifier {
    val design = LocalWallDesign.current ?: return this
    val shape = MaterialTheme.shapes.medium
    val ink = MaterialTheme.colorScheme.primary
    val dark = MaterialTheme.colorScheme.surface
    val gold = lerp(ink, Color(0xFFE4B565), .5f)
    val sheet = wallSheet(R.drawable.roj_charms)
    return clip(shape).background(lerp(dark, ink, .12f)).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val trim = Brush.linearGradient(listOf(gold, ink, dark, ink, gold))
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx())
        val emblem = minOf(20.dp.toPx(), size.minDimension * .21f)
        onDrawWithContent {
            drawContent()
            drawOutline(outline, trim, style = stroke)
            charm(sheet, design, 3, Offset(size.width / 2, emblem * .54f), emblem)
        }
    }
}
