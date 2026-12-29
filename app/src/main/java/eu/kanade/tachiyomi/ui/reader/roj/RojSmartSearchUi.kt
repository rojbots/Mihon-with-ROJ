// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import tachiyomi.domain.manga.model.Manga

/**
 * Organized 7-tier Global Search results view ("البحث الدقيق") with collapsible empty & failed sections.
 */
@Composable
fun RojSmartSearchContent(
    searchQuery: String,
    items: Map<Source, SearchItemResult>,
    config: RojSmartSearchConfig,
    contentPadding: PaddingValues,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
) {
    val organized = remember(searchQuery, items, config) {
        RojSmartSearchEngine.organizeResults(searchQuery, items, config)
    }
    var emptyExpanded by remember(config.collapseNoResultsByDefault) { mutableStateOf(!config.collapseNoResultsByDefault) }
    var failedExpanded by remember(config.collapseFailedByDefault) { mutableStateOf(!config.collapseFailedByDefault) }

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // Decomposed query summary banner
        if (organized.decomposed.primaryCleanTitle.isNotBlank()) {
            item(key = "roj_smart_banner") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = rojLabel("البحث الدقيق · الاسم المُنظّف") + ": ${organized.decomposed.cleanTitles.joinToString(" | ")}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (organized.decomposed.extractedArtists.isNotEmpty() || organized.decomposed.extractedGroups.isNotEmpty()) {
                            val meta = (organized.decomposed.extractedArtists + organized.decomposed.extractedGroups).joinToString(" · ")
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الرسام/المجموعة المكتشفة:") + " " + "$meta"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (organized.loadingSources.isNotEmpty()) {
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري البحث في") + " " + "${organized.loadingSources.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصدر...")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }
            }
        }

        // Section 1: Exact Matches
        if (config.showExactSection && organized.exactMatches.isNotEmpty()) {
            item(key = "sec_exact") {
                RojSmartResultSection(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("1. مطابقة تامة للاسم (") + "${organized.exactMatches.size}" + ")"),
                    results = organized.exactMatches,
                    getManga = getManga,
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                )
            }
        }

        // Section 2: Close & Variant Matches (Chapters / Parts / Colored / Extras)
        if (config.showCloseSection && organized.closeAndVariantMatches.isNotEmpty()) {
            item(key = "sec_close") {
                RojSmartResultSection(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("2. عناوين مشابهة / أجزاء ومُلوّنة (") + "${organized.closeAndVariantMatches.size}" + ")"),
                    results = organized.closeAndVariantMatches,
                    getManga = getManga,
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                )
            }
        }

        // Section 3: Same Artist / Circle
        if (config.showArtistSection && organized.sameArtistMatches.isNotEmpty()) {
            item(key = "sec_artist") {
                RojSmartResultSection(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("3. أعمال من نفس الرسام / المجموعة (") + "${organized.sameArtistMatches.size}" + ")"),
                    results = organized.sameArtistMatches,
                    getManga = getManga,
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                )
            }
        }

        // Section 4: Same Author
        if (config.showAuthorSection && organized.sameAuthorMatches.isNotEmpty()) {
            item(key = "sec_author") {
                RojSmartResultSection(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("4. أعمال من نفس المؤلف (") + "${organized.sameAuthorMatches.size}" + ")"),
                    results = organized.sameAuthorMatches,
                    getManga = getManga,
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                )
            }
        }

        // Section 5: Similar Content / Tags
        if (config.showSimilarTagsSection && organized.similarContentMatches.isNotEmpty()) {
            item(key = "sec_similar") {
                RojSmartResultSection(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("5. نتائج مشابهة بالمحتوى والتاغات (") + "${organized.similarContentMatches.size}" + ")"),
                    results = organized.similarContentMatches,
                    getManga = getManga,
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                )
            }
        }

        // Section 6: Sources with No Results (Collapsed by default!)
        if (organized.emptySources.isNotEmpty()) {
            item(key = "sec_empty") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { emptyExpanded = !emptyExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصادر لم تُظهر نتائج (") + "${organized.emptySources.size}" + ")"),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (emptyExpanded) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إخفاء ▲")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض ▼")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (emptyExpanded) {
                            Spacer(Modifier.height(6.dp))
                            organized.emptySources.forEach { src ->
                                Text(
                                    text = "• ${src.name} (${src.lang})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onClickSource(src) }
                                        .padding(vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 7: Failed Sources (Collapsed by default!)
        if (organized.failedSources.isNotEmpty()) {
            item(key = "sec_failed") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { failedExpanded = !failedExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصادر فشلت عملية البحث فيها (") + "${organized.failedSources.size}" + ")"),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = if (failedExpanded) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إخفاء ▲")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض ▼")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (failedExpanded) {
                            Spacer(Modifier.height(6.dp))
                            organized.failedSources.forEach { (src, errMsg) ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onClickSource(src) }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "• ${src.name} (${src.lang})",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = errMsg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RojSmartResultSection(
    title: String,
    results: List<RojRankedMangaResult>,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { "${it.source.id}_${it.manga.url}" }) { entry ->
                val liveManga by getManga(entry.manga)
                Surface(
                    modifier = Modifier
                        .width(106.dp)
                        .combinedClickable(
                            onClick = { onClickItem(liveManga) },
                            onLongClick = { onLongClickItem(liveManga) },
                        ),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                ) {
                    Column(modifier = Modifier.padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MangaCover.Book(
                            data = liveManga,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = liveManga.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = entry.source.name,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Long-Press Settings Dialog for "البحث الدقيق" (customize cleaning, artist search, and sections).
 */
@Composable
fun RojSmartSearchSettingsDialog(
    config: RojSmartSearchConfig,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات البحث الدقيق")), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SmartToggleRow(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تنظيف العناوين المعقدة تلقائياً")),
                    subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يحذف الأقواس وكلمات Chapter / Part / Colored ويفصل عند |")),
                    checked = config.autoCleanComplexQuery,
                    onChange = { c -> RojSmartSearchEngine.updateConfig { it.copy(autoCleanComplexQuery = c) } },
                )
                SmartToggleRow(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بحث متوازٍ باسم الرسام (إن وُجد)")),
                    subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يجلب أعمال نفس الرسام من المصادر تلقائياً")),
                    checked = config.parallelArtistSearch,
                    onChange = { c -> RojSmartSearchEngine.updateConfig { it.copy(parallelArtistSearch = c) } },
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض قسم المطابقة التامة")), "", config.showExactSection) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(showExactSection = c) }
                }
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض قسم العناوين المشابهة والأجزاء")), "", config.showCloseSection) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(showCloseSection = c) }
                }
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض قسم نفس الرسام / المجموعة")), "", config.showArtistSection) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(showArtistSection = c) }
                }
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض قسم نفس المؤلف")), "", config.showAuthorSection) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(showAuthorSection = c) }
                }
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسبة تطابق التاغات للأعمال المشابهة:") + " " + "${config.similarTagThresholdPct}" + "%"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                androidx.compose.material3.Slider(
                    value = config.similarTagThresholdPct.toFloat(),
                    onValueChange = { v -> RojSmartSearchEngine.updateConfig { it.copy(similarTagThresholdPct = v.toInt()) } },
                    valueRange = 40f..100f,
                    steps = 11,
                )
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض قسم التشابه بالمحتوى والتاغات")), "", config.showSimilarTagsSection) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(showSimilarTagsSection = c) }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("طي المصادر بلا نتائج افتراضياً")), "", config.collapseNoResultsByDefault) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(collapseNoResultsByDefault = c) }
                }
                SmartToggleRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("طي المصادر الفاشلة افتراضياً")), "", config.collapseFailedByDefault) { c ->
                    RojSmartSearchEngine.updateConfig { it.copy(collapseFailedByDefault = c) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم"))) }
        },
    )
}

@Composable
private fun SmartToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
