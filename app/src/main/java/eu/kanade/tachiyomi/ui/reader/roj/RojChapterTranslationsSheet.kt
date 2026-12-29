// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Full-screen Interactive Chapter Translations Editor ("إظهار كل الترجمات لهذا الفصل") (v4.0.0).
 *
 * Displays every translated/detected bubble as paired cards:
 *   [Original Text Card + clickable words for instant meaning & 1-tap Glossary add]
 *   =
 *   [Arabic Translation Card + manual edit, AI re-translate, color, font, shape, size, & position nudge]
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RojChapterTranslationsDialog(
    chapterKey: String,
    currentPageKey: String,
    mangaId: Long?,
    mangaTitle: String,
    onVisual: (String, RojBubbleState) -> Unit,
    onSaveBubble: (pageKey: String, updated: RojBubbleState) -> Unit,
    onRegenerateBubble: (pageKey: String, bubbleId: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pages by remember(chapterKey) { mutableStateOf<List<RojPageState>>(emptyList()) }
    var selectedPageKey by remember(currentPageKey) { mutableStateOf(currentPageKey) }


    val progress by RojPageTranslationManager.uiState.collectAsState()
    LaunchedEffect(chapterKey, progress.revision) {
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { RojPageCache.getStatesForChapter(chapterKey, context) }
            .filter { it.bubbles.isNotEmpty() }
        pages = loaded.sortedBy { it.pageKey.substringAfterLast('_').toIntOrNull() ?: Int.MAX_VALUE }
        if (loaded.none { it.pageKey == selectedPageKey } && loaded.isNotEmpty()) {
            selectedPageKey = loaded.first().pageKey
        }
    }

    var exporting by remember { mutableStateOf(false) }
    var review by remember(selectedPageKey) { mutableStateOf(false) }
    val export = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"),
    ) { uri ->
        if (uri != null) {
            val selected = pages.filter { it.hasAnyTranslated() }
            exporting = true
            scope.launch {
                val result = runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        check(selected.isNotEmpty())
                        val output = requireNotNull(context.contentResolver.openOutputStream(uri))
                        java.util.zip.ZipOutputStream(output.buffered()).use { zip ->
                            zip.setLevel(0)
                            selected.forEachIndexed { index, state ->
                                val bitmap = requireNotNull(RojPageCache.loadBakedBitmap(state.pageKey, context))
                                try {
                                    zip.putNextEntry(java.util.zip.ZipEntry((index+1).toString().padStart(5, '0') + ".png"))
                                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, zip))
                                    zip.closeEntry()
                                } finally { bitmap.recycle() }
                            }
                        }
                    }
                }
                exporting = false
                android.widget.Toast.makeText(context, if (result.isSuccess) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تصدير") + " ") + selected.size + (" " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم يكتمل التصدير. تحقق من توفر الصفحات والمساحة")), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val activePage = pages.firstOrNull { it.pageKey == selectedPageKey }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محرر ترجمات الفصل")),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = ("${pages.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة مترجمة · اضغط على أي كلمة لمعناها أو أضفها للمسرد")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(enabled = !exporting && pages.any { it.hasAnyTranslated() }, onClick = { export.launch("ROJ-" + chapterKey + ".cbz") }) {
                        Text(if (exporting) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصدير…")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصدير CBZ")))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(MaterialSymbols.Rounded.Close, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق")))
                    }
                }

                if (pages.size > 1) {
                    val position = pages.indexOfFirst { it.pageKey == selectedPageKey }.coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { selectedPageKey = pages.first().pageKey }, enabled = position > 0) { Text("⏮") }
                        TextButton(onClick = { selectedPageKey = pages[position-1].pageKey }, enabled = position > 0) { Text("−1") }
                        Text((position+1).toString()+" / "+pages.size)
                        TextButton(onClick = { selectedPageKey = pages[position+1].pageKey }, enabled = position < pages.lastIndex) { Text("+1") }
                        TextButton(onClick = { selectedPageKey = pages.last().pageKey }, enabled = position < pages.lastIndex) { Text("⏭") }
                    }
                }
                // Page switcher pills
                if (pages.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        pages.forEachIndexed { idx, p ->
                            val pageNum = p.pageKey.substringAfterLast('_').toIntOrNull()?.plus(1) ?: (idx + 1)
                            FilterChip(
                                selected = p.pageKey == selectedPageKey,
                                onClick = { selectedPageKey = p.pageKey },
                                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة") + " " + "$pageNum" + " (" + "${p.bubbles.size}" + ")"), maxLines = 1) },
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                if (activePage == null || activePage.bubbles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد فقاعات مترجمة في هذا الفصل بعد.") + "\n" + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجم صفحة أو فقاعة أولاً لتظهر هنا.")),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    val flagged = activePage.bubbles.filter { it.isUncertain || (!it.cleanOnly && it.translatedText.isBlank()) }
                    if (flagged.isNotEmpty()) {
                        FilterChip(selected = review, onClick = { review = !review }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحتاج المراجعة ·") + " ") + flagged.size) })
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(if (review && flagged.isNotEmpty()) flagged else activePage.bubbles, key = { _, b -> "${activePage.pageKey}_${b.id}" }) { idx, bubble ->
                            OutlinedButton(onClick = { onVisual(activePage.pageKey, bubble) }, modifier = Modifier.fillMaxWidth()) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحرير الفقاعة") + " ") + (idx + 1) + (" " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("على الصورة")))
                            }
                            RojPairedBubbleEditorCard(
                                index = idx + 1,
                                bubble = bubble,
                                mangaId = mangaId,
                                mangaTitle = mangaTitle,
                                onSave = { updated ->
                                    onSaveBubble(activePage.pageKey, updated)

                                },
                                onRegenerate = {
                                    onRegenerateBubble(activePage.pageKey, bubble.id)

                                },
                                onLookupWord = { word ->
                                    RojPageTranslationManager.translateSingleWord(context, word, bubble.originalText)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RojPairedBubbleEditorCard(
    index: Int,
    bubble: RojBubbleState,
    mangaId: Long?,
    mangaTitle: String,
    onSave: (RojBubbleState) -> Unit,
    onRegenerate: () -> Unit,
    onLookupWord: suspend (String) -> String,
) {
    val scope = rememberCoroutineScope()
    var editedText by remember(bubble.id, bubble.translatedText) { mutableStateOf(bubble.translatedText) }
    var fontScale by remember(bubble.id, bubble.customFontScale) { mutableFloatStateOf(bubble.customFontScale) }
    var textColor by remember(bubble.id, bubble.customTextColor) { mutableStateOf(bubble.customTextColor) }
    var bgColor by remember(bubble.id, bubble.customBgColor) { mutableStateOf(bubble.customBgColor) }
    var shape by remember(bubble.id, bubble.customShape) { mutableStateOf(bubble.customShape) }
    var fontStyle by remember(bubble.id, bubble.customFontStyle) { mutableStateOf(bubble.customFontStyle ?: "AUTO") }
    var offsetX by remember(bubble.id, bubble.offsetX) { mutableFloatStateOf(bubble.offsetX) }
    var offsetY by remember(bubble.id, bubble.offsetY) { mutableFloatStateOf(bubble.offsetY) }
    var showStylePanel by remember { mutableStateOf(false) }

    // Word-by-word lookup state
    var selectedWord by remember { mutableStateOf<String?>(null) }
    var wordMeaning by remember { mutableStateOf("") }
    var loadingWord by remember { mutableStateOf(false) }
    var glossaryAddedNote by remember { mutableStateOf("") }

    val words = remember(bubble.originalText) {
        bubble.originalText
            .split(Regex("\\s+"))
            .map { it.trim(',', '.', '!', '?', '"', '\'', '(', ')', ':', ';') }
            .filter { it.length >= 2 }
            .distinct()
            .take(18)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Card 1: Original English text + interactive word-lookup chips
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فقاعة #") + "$index" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("· النص الأصلي")),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (bubble.isFreeText) {
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نص حر")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                    Text(
                        text = bubble.originalText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (words.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            words.forEach { w ->
                                AssistChip(
                                    onClick = {
                                        selectedWord = w
                                        wordMeaning = ""
                                        glossaryAddedNote = ""
                                        loadingWord = true
                                        scope.launch {
                                            wordMeaning = runCatching { onLookupWord(w) }.getOrDefault("")
                                            loadingWord = false
                                        }
                                    },
                                    label = { Text(w, fontSize = 11.sp, maxLines = 1) },
                                )
                            }
                        }
                    }
                    if (selectedWord != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    if (loadingWord) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(6.dp))
                                            Text("🔎 \"$selectedWord\"...", fontSize = 12.sp)
                                        }
                                    } else {
                                        Text(
                                            text = "$selectedWord = ${wordMeaning.ifBlank { eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("غير متوفر") }}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        if (glossaryAddedNote.isNotBlank()) {
                                            Text(glossaryAddedNote, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                                if (!loadingWord && wordMeaning.isNotBlank()) {
                                    TextButton(
                                        onClick = {
                                            RojGlossaryStore.add(
                                                RojGlossaryEntry(
                                                    source = selectedWord!!,
                                                    target = wordMeaning,
                                                    scopeType = if (mangaId != null) RojGlossaryScopeType.MANGA else RojGlossaryScopeType.GLOBAL,
                                                    scopeValue = mangaId?.toString() ?: "*",
                                                    scopeLabel = if (mangaId != null) mangaTitle.ifBlank { (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هذه المانغا")) } else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكل")),
                                                ),
                                            )
                                            glossaryAddedNote = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت الإضافة للمسرد ✓"))
                                        },
                                    ) {
                                        Icon(MaterialSymbols.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(2.dp))
                                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("للمسرد")), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Equals divider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "=",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // Card 2: Arabic Translation Card (Editable + Style & Position Controls)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editedText,
                        onValueChange = { editedText = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة العربية"))) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showStylePanel = !showStylePanel },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(MaterialSymbols.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشكل والمكان")), maxLines = 1, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onRegenerate,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(MaterialSymbols.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة ترجمة")), maxLines = 1, fontSize = 12.sp)
                        }
                    }

                    AnimatedVisibility(visible = showStylePanel) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Font Scale
                            Text(
                                text = eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حجم الخط") + " · ${String.format(Locale.US, "%.2fx", fontScale)}",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Slider(
                                value = fontScale,
                                onValueChange = { fontScale = it },
                                valueRange = 0.65f..1.75f,
                            )

                            // Text Color swatches
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لون النص:")), style = MaterialTheme.typography.labelMedium)
                            val textSwatches = listOf(
                                null to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")),
                                AndroidColor.rgb(18, 18, 20) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أسود")),
                                AndroidColor.WHITE to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أبيض")),
                                AndroidColor.rgb(210, 30, 30) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أحمر")),
                                AndroidColor.rgb(25, 95, 210) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أزرق")),
                                AndroidColor.rgb(215, 160, 20) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ذهبي")),
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                textSwatches.forEach { (col, label) ->
                                    FilterChip(
                                        selected = textColor == col,
                                        onClick = { textColor = col },
                                        label = { Text(label, fontSize = 11.sp) },
                                        leadingIcon = col?.let { c ->
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(c)),
                                                )
                                            }
                                        },
                                    )
                                }
                            }

                            // Background Color swatches
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لون الخلفية:")), style = MaterialTheme.typography.labelMedium)
                            val bgSwatches = listOf(
                                null to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")),
                                AndroidColor.WHITE to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أبيض")),
                                AndroidColor.rgb(22, 20, 19) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أسود")),
                                AndroidColor.rgb(252, 246, 232) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("كريمي")),
                                AndroidColor.rgb(232, 235, 240) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رمادي")),
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                bgSwatches.forEach { (col, label) ->
                                    FilterChip(
                                        selected = bgColor == col,
                                        onClick = { bgColor = col },
                                        label = { Text(label, fontSize = 11.sp) },
                                    )
                                }
                            }

                            // Shape selector
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شكل الفقاعة:")), style = MaterialTheme.typography.labelMedium)
                            val shapes = listOf(
                                "AUTO" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")),
                                "RECT" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مستطيل")),
                                "ROUNDED" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دائري الحواف")),
                                "OVAL" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بيضاوي")),
                                "TRANSPARENT" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شفاف")),
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                shapes.forEach { (code, label) ->
                                    FilterChip(
                                        selected = shape == code,
                                        onClick = { shape = code },
                                        label = { Text(label, fontSize = 11.sp) },
                                    )
                                }
                            }

                            // Font Style selector
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نمط الخط:")), style = MaterialTheme.typography.labelMedium)
                            val styles = listOf(
                                "AUTO" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")),
                                "BOLD" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عريض")),
                                "REGULAR" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عادي")),
                                "SHOUT" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صراخ")),
                                "ITALIC" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مائل")),
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                styles.forEach { (code, label) ->
                                    FilterChip(
                                        selected = fontStyle == code,
                                        onClick = { fontStyle = code },
                                        label = { Text(label, fontSize = 11.sp) },
                                    )
                                }
                            }

                            // Position Nudge controls
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل المكان (X:") + " " + "${offsetX.toInt()}" + "px, Y: " + "${offsetY.toInt()}" + "px):"),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                IconButton(onClick = { offsetX -= 8f }) {
                                    Text("←", fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { offsetY -= 8f }) {
                                    Text("↑", fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { offsetY += 8f }) {
                                    Text("↓", fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { offsetX += 8f }) {
                                    Text("→", fontWeight = FontWeight.Bold)
                                }
                                TextButton(onClick = { offsetX = 0f; offsetY = 0f }) {
                                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصفير")), fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onSave(
                                bubble.copy(
                                    translatedText = editedText.trim(),
                                    customFontScale = fontScale,
                                    customTextColor = textColor,
                                    customBgColor = bgColor,
                                    customShape = shape,
                                    customFontStyle = if (fontStyle == "AUTO") null else fontStyle,
                                    offsetX = offsetX,
                                    offsetY = offsetY,
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ وتطبيق على الصفحة")))
                    }
                }
            }
        }
    }
}
