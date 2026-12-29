// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.presentation.more

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.roj.RojUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun LogoHeader(iconPadding: PaddingValues = PaddingValues()) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        ReadingCompanion(Modifier.padding(iconPadding))
        HorizontalDivider()
    }
}

@Composable
private fun ReadingCompanion(modifier: Modifier) {
    val sprites = ImageBitmap.imageResource(R.drawable.roj_mascot)
    val colors = MaterialTheme.colorScheme
    val accent by animateColorAsState(colors.primary)
    val gold by animateColorAsState(lerp(colors.tertiary, Color(0xFFFFBD58), .38f))
    val life = LocalLifecycleOwner.current.lifecycle
    var frame by remember { mutableIntStateOf(0) }
    var treat by remember { mutableIntStateOf(0) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(life, treat) {
        var play = treat != 0
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!ValueAnimator.areAnimatorsEnabled()) {
                frame = if (treat % 2 == 1) 14 else 0
                return@repeatOnLifecycle
            }
            suspend fun pose(index: Int, ms: Long) {
                frame = index
                delay(ms)
            }
            burst.snapTo(1f)
            if (play) {
                play = false
                pose(3, 120)
                pose(4, 125)
                // Each reaction has its own hand-drawn poses and timing.
                if (treat % 3 != 0) {
                    pose(5, 210)
                    pose(6, 100)
                    pose(7, 145)
                    pose(8, 150)
                    pose(9, 155)
                    pose(10, 130)
                    pose(9, 115)
                    pose(11, 190)
                    pose(12, 120)
                }
                launch {
                    burst.snapTo(0f)
                    burst.animateTo(1f, tween(850, easing = LinearEasing))
                }
                pose(13, 155)
                pose(14, 510)
                pose(15, 400)
            }
            while (true) {
                pose(0, 3800)
                pose(1, 85)
                pose(2, 105)
                pose(1, 70)
                pose(0, 2900)
                pose(3, 680)
                pose(15, 550)
            }
        }
    }
    val action = RojUi.translate("أطعم قارئة روج", "Feed the ROJ reader")
    Box(
        modifier.size(width = 178.dp, height = 128.dp).clip(CircleShape)
            .semantics { contentDescription = action }
            .clickable(role = Role.Button, onClickLabel = action) { treat++ },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val h = size.height
            val c = Offset(size.width / 2f, h * .47f)
            drawCircle(Brush.radialGradient(listOf(accent.copy(.38f), accent.copy(0f)), c, h * .52f), h * .52f, c)
            drawCircle(accent.copy(.32f), h * .418f, c, style = Stroke(1.dp.toPx()))
            fun sparkle(at: Offset, r: Float, ink: Color) {
                val path = Path()
                for (i in 0..7) {
                    val a = PI * i / 4
                    val d = if (i % 2 == 0) r else r * .33f
                    val x = at.x + cos(a).toFloat() * d
                    val y = at.y + sin(a).toFloat() * d
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, ink)
            }
            val t = burst.value
            repeat(10) { i ->
                val angle = PI * (i * .2 + .06 + .08 * t)
                val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                val at = c + direction * (h * (.29f + t * .27f))
                val ink = if (i % 2 == 0) accent else gold
                if (t < 1f) sparkle(at, h * .065f * sin(PI * t).toFloat(), ink)
                if (i % 5 == 0 || i % 5 == 4) sparkle(c + direction * (h * .447f), h * .036f, ink)
            }
            val cell = sprites.width / 4
            val side = (h * .94f).roundToInt()
            drawImage(
                sprites,
                srcOffset = IntOffset(frame % 4 * cell, frame / 4 * cell),
                srcSize = IntSize(cell, cell),
                dstOffset = IntOffset((c.x - side / 2).roundToInt(), 0),
                dstSize = IntSize(side, side),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
            )
        }
        Surface(shape = CircleShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
            Text(
                "ROJ",
                Modifier.padding(horizontal = 10.dp, vertical = 1.dp),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                letterSpacing = 2.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}
