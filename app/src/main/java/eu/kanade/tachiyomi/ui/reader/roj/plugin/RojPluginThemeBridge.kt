// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj.plugin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

/**
 * Generic, data-driven Theme & Visual Identity Bridge for ROJ Plugins.
 *
 * Contains ZERO hardcoded theme presets — every color token, corner radius,
 * ambient gradient, and botanical accent is read dynamically from the currently
 * enabled plugin's `themeSpec` and per-plugin `settings`.
 * Disabling or uninstalling the theme plugin immediately reverts 100% cleanly
 * to the host app's original theme.
 */
object RojPluginThemeBridge {

    fun buildColorScheme(
        spec: RojPluginThemeSpec,
        isDark: Boolean,
        isAmoled: Boolean,
        fallback: ColorScheme,
    ): ColorScheme {
        val p = if (isDark) spec.dark else spec.light
        fun c(hex: String, fb: Color): Color {
            val argb = RojPluginIntegrity.parseHexColorArgb(hex, -1L)
            return if (argb == -1L) fb else Color(argb)
        }

        val bg = if (isDark && isAmoled) Color.Black else c(p.background, fallback.background)
        val surface = if (isDark && isAmoled) Color.Black else c(p.surface, fallback.surface)

        return fallback.copy(
            primary = c(p.primary, fallback.primary),
            onPrimary = c(p.onPrimary, fallback.onPrimary),
            primaryContainer = c(p.primaryContainer, fallback.primaryContainer),
            onPrimaryContainer = c(p.onPrimaryContainer, fallback.onPrimaryContainer),
            secondary = c(p.secondary, fallback.secondary),
            onSecondary = c(p.onSecondary, fallback.onSecondary),
            secondaryContainer = c(p.secondaryContainer, fallback.secondaryContainer),
            onSecondaryContainer = c(p.onSecondaryContainer, fallback.onSecondaryContainer),
            tertiary = c(p.tertiary, fallback.tertiary),
            onTertiary = c(p.onTertiary, fallback.onTertiary),
            tertiaryContainer = c(p.tertiaryContainer, fallback.tertiaryContainer),
            onTertiaryContainer = c(p.onTertiaryContainer, fallback.onTertiaryContainer),
            background = bg,
            onBackground = c(p.onBackground, fallback.onBackground),
            surface = surface,
            onSurface = c(p.onSurface, fallback.onSurface),
            surfaceVariant = c(p.surfaceVariant, fallback.surfaceVariant),
            onSurfaceVariant = c(p.onSurfaceVariant, fallback.onSurfaceVariant),
            surfaceContainerLowest = if (isDark && isAmoled) Color.Black else c(p.surfaceContainerLowest, fallback.surfaceContainerLowest),
            surfaceContainerLow = c(p.surfaceContainerLow, fallback.surfaceContainerLow),
            surfaceContainer = c(p.surfaceContainer, fallback.surfaceContainer),
            surfaceContainerHigh = c(p.surfaceContainerHigh, fallback.surfaceContainerHigh),
            surfaceContainerHighest = c(p.surfaceContainerHighest, fallback.surfaceContainerHighest),
            outline = c(p.outline, fallback.outline),
            outlineVariant = c(p.outlineVariant, fallback.outlineVariant),
        )
    }

    fun buildShapes(
        spec: RojPluginThemeSpec,
        settings: Map<String, String>,
        fallback: Shapes = Shapes(),
    ): Shapes {
        val softCorners = settings["soft_corners"]?.equals("false", ignoreCase = true) != true
        if (!softCorners) return fallback
        val r = spec.cornerRadiusDp.coerceIn(8, 28)
        return Shapes(
            extraSmall = RoundedCornerShape((r * 0.45f).dp),
            small = RoundedCornerShape((r * 0.7f).dp),
            medium = RoundedCornerShape(r.dp),
            large = RoundedCornerShape((r * 1.25f).dp),
            extraLarge = RoundedCornerShape((r * 1.55f).dp),
        )
    }
}

/**
 * Non-intrusive, pointer-transparent visual layer rendered only when an active
 * theme plugin declares an ambient gradient or botanical overlay.
 */
@Composable
fun RojPluginVisualLayer(
    activePlugin: RojInstalledPlugin?,
    isDark: Boolean,
    content: @Composable () -> Unit,
) {
    val spec = activePlugin?.manifest?.themeSpec
    if (activePlugin == null || spec == null) {
        content()
        return
    }

    val palette = if (isDark) spec.dark else spec.light
    val enableGradient = activePlugin.settingBoolean("ambient_gradient", true)
    val petalIntensity = activePlugin.settingString("petal_intensity", "subtle").lowercase()

    val topArgb = RojPluginIntegrity.parseHexColorArgb(palette.gradientTop, -1L)
    val bottomArgb = RojPluginIntegrity.parseHexColorArgb(palette.gradientBottom, -1L)
    val hasGradient = enableGradient && topArgb != -1L && bottomArgb != -1L

    val petalBaseAlpha = if (isDark) spec.petalAlphaDark else spec.petalAlphaLight
    val petalScale = when (petalIntensity) {
        "off", "none" -> 0f
        "medium", "high" -> 1.45f
        else -> 1.0f
    }
    val finalPetalAlpha = (petalBaseAlpha * petalScale).coerceIn(0f, 0.24f)
    val showBotanical = spec.botanicalAccent == "CHERRY_BLOSSOM" && finalPetalAlpha > 0.005f
    val petalColor = Color(RojPluginIntegrity.parseHexColorArgb(spec.petalColorHex, 0xFFF48FB1L))

    Box(
        modifier = if (hasGradient) {
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(topArgb), Color(bottomArgb))))
        } else {
            Modifier.fillMaxSize()
        },
    ) {
        content()

        if (showBotanical) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawDelicateCornerPetals(
                    color = petalColor.copy(alpha = finalPetalAlpha),
                    isMedium = petalIntensity == "medium",
                )
            }
        }
    }
}

private fun DrawScope.drawDelicateCornerPetals(
    color: Color,
    isMedium: Boolean,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    // Subtle decorative cherry-blossom petals tucked gently along top-right & bottom-left corners
    val petals = mutableListOf(
        Triple(Offset(w * 0.92f, h * 0.055f), 26f, -25f),
        Triple(Offset(w * 0.84f, h * 0.085f), 17f, 18f),
        Triple(Offset(w * 0.95f, h * 0.125f), 14f, -45f),
        Triple(Offset(w * 0.08f, h * 0.91f), 24f, 32f),
        Triple(Offset(w * 0.16f, h * 0.945f), 15f, -15f),
    )
    if (isMedium) {
        petals.add(Triple(Offset(w * 0.77f, h * 0.045f), 13f, 40f))
        petals.add(Triple(Offset(w * 0.05f, h * 0.84f), 16f, -20f))
        petals.add(Triple(Offset(w * 0.90f, h * 0.89f), 18f, 22f))
    }

    for ((center, radius, angle) in petals) {
        rotate(degrees = angle, pivot = center) {
            val path = Path().apply {
                moveTo(center.x, center.y - radius)
                cubicTo(
                    center.x + radius * 0.85f,
                    center.y - radius * 0.55f,
                    center.x + radius * 0.75f,
                    center.y + radius * 0.65f,
                    center.x,
                    center.y + radius,
                )
                cubicTo(
                    center.x - radius * 0.75f,
                    center.y + radius * 0.65f,
                    center.x - radius * 0.85f,
                    center.y - radius * 0.55f,
                    center.x,
                    center.y - radius,
                )
                close()
            }
            drawPath(path = path, color = color)
        }
    }
}
