// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as label

@Composable
private fun choices(title: String, selected: String, values: List<Pair<String, String>>, select: (String) -> Unit) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { (key, name) ->
            FilterChip(selected == key, { select(key) }, label = { Text(name) })
        }
    }
}

@Composable
private fun setting(name: String, checked: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, toggle)
    }
}

@Composable
internal fun SelectionSettings(config: RojTranslatorConfig) {
    val prefs = RojTranslatorPreferences
    choices(
        label("طريقة الاختيار", "Selection gesture"),
        config.tapTrigger.id,
        RojTapTrigger.entries.map { it.id to it.labelAr },
    ) { prefs.setTapTrigger(RojTapTrigger.fromId(it)) }
    Text(
        when (config.tapTrigger) {
            RojTapTrigger.LONG_PRESS -> label(
                "ثبّت إصبعك على النص حتى الاهتزاز.",
                "Hold on the text until you feel a vibration.",
            )
            RojTapTrigger.AIM -> label(
                "ثبّت إصبعك أسفل النص، ثم حرّك المؤشر وارفع إصبعك للترجمة.",
                "Hold below the text, drag the target and release.",
            )
            RojTapTrigger.TWO_TAP -> label(
                "المس جانبي النص بإصبعين معًا ثم ارفعهما بسرعة.",
                "Briefly tap with two fingers on opposite sides of the text.",
            )
            RojTapTrigger.SINGLE_TAP -> label("انقر على النص مرة واحدة.", "Tap the text once.")
            RojTapTrigger.DOUBLE_TAP -> label(
                "انقر مرتين على النص. يبقى التكبير بإصبعين متاحًا.",
                "Double tap the text. Pinch to zoom.",
            )
        },
        style = MaterialTheme.typography.bodySmall,
    )
    if (config.tapTrigger.hold) {
        Text(label("مدة التثبيت", "Hold time") + " · ${config.pressMs} ms")
        Slider(config.pressMs.toFloat(), { prefs.press(it.toLong()) }, valueRange = 250f..900f, steps = 12)
    }
    choices(
        label("التقاط النص القريب", "Nearby text"),
        config.tolerance.toString(),
        listOf("0" to label("دقيق", "Precise"), "1" to label("متوازن", "Balanced"), "2" to label("واسع", "Wide")),
    ) { prefs.tolerance(it.toInt()) }
    setting(
        label("إبقاء الترجمة عند تكرار اللمس", "Keep translations on repeat taps"),
        config.onlyTranslate,
        prefs::onlyTranslate,
    )
    setting(
        label("استخدام إيماءة القارئ عند غياب النص", "Reader action on empty areas"),
        config.autoFallbackTapToNav,
        prefs::setAutoFallbackTapToNav,
    )
    Text(label("تثبيت إصبعين للتحرير", "Two-finger hold to edit") + " · ${config.twoFingerHoldMs} ms")
    Slider(config.twoFingerHoldMs.toFloat(), {
        prefs.setTwoFingerHoldMs(it.toLong())
    }, valueRange = 800f..3000f, steps = 10)
}

@Composable
internal fun RojTranslatorConfig.panelColors(): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val (background, content) = when (panelTone) {
        "dark" -> Color(0xFF101318) to Color.White
        "light" -> Color(0xFFFFF9F2) to Color(0xFF1E1815)
        "accent" -> scheme.primaryContainer to scheme.onPrimaryContainer
        else -> scheme.surfaceContainerHigh to scheme.onSurface
    }
    return background.copy(alpha = panelAlpha) to content
}

internal fun RojTranslatorConfig.panelVisible(active: Boolean, menu: Boolean, working: Boolean): Boolean {
    if (!active || !showQuickBar) return false
    return when (panelVisibility) {
        "work" -> working
        "menu" -> menu
        "smart" -> menu || working
        else -> true
    }
}

@Composable
internal fun PanelSettings(config: RojTranslatorConfig) {
    val prefs = RojTranslatorPreferences
    setting(label("إظهار مؤشر المترجم", "Translator overlay"), config.showQuickBar, prefs::setShowQuickBar)
    Text(
        label(
            "اضغط مطولًا على زر الترجمة في القارئ لفتح الإعدادات حتى عند إخفاء المؤشر.",
            "Hold the reader's translation button to open settings, even when hidden.",
        ),
        style = MaterialTheme.typography.bodySmall,
    )
    if (!config.showQuickBar) return
    val visibility = if (config.panelVisibility == "dot") "always" else config.panelVisibility
    choices(
        label("متى يظهر؟", "Show"),
        visibility,
        listOf(
            "work" to label("أثناء العمل", "While working"),
            "smart" to label("العمل والقوائم", "Work and menus"),
            "menu" to label("مع قوائم القارئ", "Reader menus"),
            "always" to label("دائمًا", "Always"),
        ),
        prefs::setVisibilityMode,
    )
    choices(
        label("الشكل", "Style"),
        config.panelStyle,
        listOf(
            "dot" to label("رمز فقط", "Icon"),
            "status" to label("حالة مختصرة", "Status"),
            "tools" to label("لوحة الأدوات", "Toolbar"),
        ),
        prefs::style,
    )
    val (bg, fg) = config.panelColors()
    Surface(color = bg, contentColor = fg, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(ImageVector.vectorResource(R.drawable.ic_roj_translate), null, Modifier.size(20.dp))
                if (config.panelStyle !=
                    "dot"
                ) {
                    Text(
                        label("جارٍ التعرف على النص…", "Reading text…"),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (config.panelStyle == "tools") {
                val names = RojTranslatorConfig.ALL_PANEL_BUTTON_LABELS.toMap()
                Text(
                    config.orderedPanelButtons().take(3).mapNotNull {
                        names[it]
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
    choices(
        label("الموضع", "Position"),
        config.panelPlacement.id,
        RojPanelPlacement.entries.map { it.id to it.labelAr },
    ) { prefs.setPanelPlacement(RojPanelPlacement.fromId(it)) }
    choices(label("الحجم", "Size"), config.panelSize.id, RojPanelSize.entries.map { it.id to it.labelAr }) {
        prefs.setPanelSize(RojPanelSize.fromId(it))
    }
    choices(
        label("اللون", "Colour"),
        config.panelTone,
        listOf(
            "theme" to label("النظام", "Theme"),
            "accent" to label("ملوّن", "Tinted"),
            "light" to label("فاتح", "Light"),
            "dark" to label("داكن", "Dark"),
        ),
        prefs::tone,
    )
    Text(label("عتامة الخلفية", "Opacity") + " · ${(config.panelAlpha * 100).toInt()}%")
    Slider(config.panelAlpha, prefs::alpha, valueRange = .25f..1f)
    var reorder by remember { mutableStateOf(false) }
    TextButton({ reorder = !reorder }) {
        Text(label("اختيار الأدوات وترتيبها", "Choose and order tools") + if (reorder) " ▴" else " ▾")
    }
    if (reorder) {
        val names = RojTranslatorConfig.ALL_PANEL_BUTTON_LABELS.toMap()
        val chosen = config.orderedPanelButtons()
        (chosen + names.keys).distinct().forEach { id ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(id in chosen, { prefs.togglePanelButton(id) }, enabled = chosen.size > 1 || id !in chosen)
                Text(names[id] ?: id, Modifier.weight(1f))
                if (id in chosen) {
                    TextButton({ prefs.movePanelButton(id, -1) }, enabled = chosen.first() != id) { Text("↑") }
                    TextButton({ prefs.movePanelButton(id, 1) }, enabled = chosen.last() != id) { Text("↓") }
                }
            }
        }
    }
}
