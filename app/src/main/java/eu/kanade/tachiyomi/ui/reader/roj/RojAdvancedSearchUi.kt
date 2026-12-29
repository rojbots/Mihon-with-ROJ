// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * ROJ v8.0.0 — New «البحث المتقدم» (Advanced Search) Modal.
 *
 * Lets the user search by ANY combination of:
 * - Title, Author, Artist, Studio/Circle, and/or Tags-only (with 2-Tier Smart Tag Picker!)
 * - Boolean `(tagA OR tagB)` groups + `-exclude` tags
 * - Adjustable Tag Match Percentage slider (e.g. 80% or 70% across 20 tags)
 * - 3-way Source Safety Toggle: `SFW` | `ALL` | `NSFW (+18)`
 */
@Composable
fun RojAdvancedSearchDialog(
    initialQuery: RojAdvancedSearchQuery,
    onRunSearch: (RojAdvancedSearchQuery) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(initialQuery.title) }
    var author by remember { mutableStateOf(initialQuery.author) }
    var artist by remember { mutableStateOf(initialQuery.artist) }
    var studio by remember { mutableStateOf(initialQuery.studio) }
    var tagsExpr by remember { mutableStateOf(initialQuery.rawTagsExpression) }
    var matchPct by remember { mutableFloatStateOf(initialQuery.minTagMatchPct.toFloat()) }
    var safety by remember { mutableStateOf(initialQuery.safetyFilter) }
    var showTagPicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("البحث المتقدم (ROJ v8)")), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 3-Way Source Safety Toggle: SFW - ALL - NSFW
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نطاق المصادر:")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RojSourceSafetyFilter.entries.forEach { sf ->
                        FilterChip(
                            selected = safety == sf,
                            onClick = { safety = sf },
                            label = { Text(sf.labelAr, fontSize = 11.sp, maxLines = 1) },
                        )
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("العنوان (اختياري)"))) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المؤلف"))) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الرسام"))) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = studio,
                    onValueChange = { studio = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الاستوديو / الفريق (اختياري)"))) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("التاغات (يدعم OR و -للاستبعاد):")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { showTagPicker = true }) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ موسوعة التاغات")), fontSize = 11.sp)
                    }
                }

                OutlinedTextField(
                    value = tagsExpr,
                    onValueChange = { tagsExpr = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مثال: (fantasy OR isekai), action, -horror"))) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            tagsExpr = if (tagsExpr.isBlank()) "( OR )" else "$tagsExpr, ( OR )"
                        },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ إضافة ( OR )")), fontSize = 11.sp) },
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            tagsExpr = if (tagsExpr.isBlank()) "-" else "$tagsExpr, -"
                        },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ استبعاد (-)")), fontSize = 11.sp) },
                    )
                }

                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسبة مطابقة التاغات المطلوبة:") + " " + "${matchPct.roundToInt()}" + "%"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Slider(
                    value = matchPct,
                    onValueChange = { matchPct = it },
                    valueRange = 30f..100f,
                    steps = 13,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val q = RojAdvancedSearchQuery(
                        title = title.trim(),
                        author = author.trim(),
                        artist = artist.trim(),
                        studio = studio.trim(),
                        rawTagsExpression = tagsExpr.trim(),
                        minTagMatchPct = matchPct.roundToInt(),
                        safetyFilter = safety,
                    )
                    onRunSearch(q)
                    onDismiss()
                },
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بحث الآن")))
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        onClear()
                        onDismiss()
                    },
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة تعيين")))
                }
                TextButton(onClick = onDismiss) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء")))
                }
            }
        },
    )

    if (showTagPicker) {
        RojSmartTagPickerDialog(
            fieldLabel = "Tags",
            currentValue = tagsExpr,
            onAppendTag = { updated -> tagsExpr = updated },
            onDismiss = { showTagPicker = false },
        )
    }
}

/**
 * ROJ v8.0.0 — Manga Details «إعدادات عرض الصفحة» Dialog (triggered from the top AppBar).
 */
@Composable
fun RojMangaPageSettingsDialog(
    config: RojTranslatorConfig,
    onOpenTagDictionary: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات عرض صفحة المانغا")), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة التلقائية عند فتح المانغا:")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                RojMangaAutoTranslateMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.mangaAutoTranslateMode == mode,
                        onClick = { RojTranslatorPreferences.setMangaAutoTranslateMode(mode) },
                        label = { Text(mode.labelAr, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider()

                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مكان زر «مشاهدة / إعادة المشاهدة» الدائم:")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                RojWatchButtonPosition.entries.forEach { pos ->
                    FilterChip(
                        selected = config.watchButtonPosition == pos,
                        onClick = { RojTranslatorPreferences.setWatchButtonPosition(pos) },
                        label = { Text(pos.labelAr, fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار الزر العائم الأصلي (ابدأ/استئناف)")), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = config.showOriginalFab,
                        onClick = { RojTranslatorPreferences.setShowOriginalFab(!config.showOriginalFab) },
                        label = { Text(if (config.showOriginalFab) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مُفعّل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مخفي")), fontSize = 11.sp) },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار أيقونة ترجمة الفصل (文A)")), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = config.showChapterTranslateIcon,
                        onClick = { RojTranslatorPreferences.setShowChapterTranslateIcon(!config.showChapterTranslateIcon) },
                        label = { Text(if (config.showChapterTranslateIcon) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مُفعّل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مخفي")), fontSize = 11.sp) },
                    )
                }

                HorizontalDivider()

                Button(
                    onClick = {
                        onDismiss()
                        onOpenTagDictionary()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح قاموس وموسوعة التاغات")))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم"))) }
        },
    )
}
