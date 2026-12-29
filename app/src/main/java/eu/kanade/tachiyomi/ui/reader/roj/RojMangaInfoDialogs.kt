// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.manga.components.MangaCover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.ContentCopy
import mihon.icons.materialsymbols.rounded.Delete
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Parses AI semantic color tokens `[#RRGGBB:word]` into a richly colored [AnnotatedString]
 * while keeping plain text clean and selectable!
 */
fun parseRojColoredText(raw: String): AnnotatedString {
    val regex = Regex("\\[#([0-9A-Fa-f]{6}):([^\\]]+)\\]")
    return buildAnnotatedString {
        var cursor = 0
        for (match in regex.findAll(raw)) {
            if (match.range.first > cursor) {
                append(raw.substring(cursor, match.range.first))
            }
            val hex = match.groupValues[1]
            val word = match.groupValues[2]
            val parsedColor = runCatching { Color(android.graphics.Color.parseColor("#$hex")) }.getOrNull()
            if (parsedColor != null) {
                withStyle(SpanStyle(color = parsedColor, fontWeight = FontWeight.Bold)) {
                    append(word)
                }
            } else {
                append(word)
            }
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) {
            append(raw.substring(cursor))
        }
    }
}

fun stripRojColorTags(raw: String): String =
    raw.replace(Regex("\\[#[0-9A-Fa-f]{6}:([^\\]]+)\\]"), "$1")

/**
 * Rich Selectable & AI-Colored Explanation Card Dialog (for Brief or Detailed explanations).
 * Supports free text selection & copying via [SelectionContainer] + full copy button!
 */
@Composable
fun RojExplanationDialog(
    headerTitle: String,
    subtitle: String,
    loading: Boolean,
    explanationText: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val annotated = remember(explanationText) { parseRojColoredText(explanationText) }
    val plainCopy = remember(explanationText) { stripRojColorTags(explanationText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(headerTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            if (loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري التحليل والشرح الدقيق...")))
                }
            } else {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Text(
                            text = if (explanationText.isBlank()) AnnotatedString((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم تتوفر نتيجة."))) else annotated,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 23.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يمكنك تحديد أي نص أعلاه ونسخه مباشرة")),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق"))) }
        },
        dismissButton = {
            if (!loading && plainCopy.isNotBlank()) {
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("explanation", plainCopy))
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم نسخ الشرح")), Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Icon(MaterialSymbols.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخ الكل")))
                }
            }
        },
    )
}

/**
 * Long-Press Action Dialog for Manga Title:
 * Brief Summary, Detailed Explanation, AI Re-generate/Rewrite, Full Translate, Manual Edit, Copy.
 */
@Composable
fun RojTitleActionsDialog(
    originalTitle: String,
    currentDisplayTitle: String,
    preserveBrackets: Boolean,
    onExplainBrief: () -> Unit,
    onExplainDetailed: () -> Unit,
    onSmartRewrite: () -> Unit,
    onTranslateAll: (preserveBrackets: Boolean) -> Unit,
    onSaveCustomTitle: (String) -> Unit,
    onCopyTitle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var editingManual by remember { mutableStateOf(false) }
    var editedText by remember(currentDisplayTitle) { mutableStateOf(currentDisplayTitle) }
    var keepBrackets by remember(preserveBrackets) { mutableStateOf(preserveBrackets) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خيارات العنوان الذكية")), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (editingManual) {
                    OutlinedTextField(
                        value = editedText,
                        onValueChange = { editedText = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل العنوان (يُحفظ دائماً)"))) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                    Button(
                        onClick = {
                            onSaveCustomTitle(editedText)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ العنوان")))
                    }
                } else {
                    Button(
                        onClick = {
                            onDismiss()
                            onExplainBrief()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشرح المختصر للعنوان (الزبدة)")))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onExplainDetailed()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشرح المفصّل (تفكيك كل الأجزاء)")))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onSmartRewrite()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة صياغة / توليد العنوان بالـ AI")))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الإبقاء على الأقواس (الرسام/المجموعة)")), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = keepBrackets, onCheckedChange = { keepBrackets = it })
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onTranslateAll(keepBrackets)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (keepBrackets) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة العنوان الأساسي فقط")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة العنوان بالكامل مع الأقواس")))
                    }
                    OutlinedButton(
                        onClick = { editingManual = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل وحفظ العنوان يدوياً")))
                    }
                    OutlinedButton(
                        onClick = {
                            onCopyTitle(currentDisplayTitle)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخ العنوان")))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق"))) }
        },
    )
}

/**
 * Long-Press Action Dialog for Manga Description:
 * Brief Summary, Detailed Explanation, AI Re-generate Description, Free Full Editor + Restore Original, Copy.
 */
@Composable
fun RojDescriptionActionsDialog(
    currentDescription: String,
    hasCustomDescription: Boolean,
    onExplainBrief: () -> Unit,
    onExplainDetailed: () -> Unit,
    onRegenerateAi: () -> Unit,
    onSaveCustomDescription: (String) -> Unit,
    onRestoreOriginal: () -> Unit,
    onCopyDescription: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(currentDescription) { mutableStateOf(currentDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محرر الوصف الحر")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خيارات الوصف الذكية")), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (editing) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رتّب واكتب الوصف كما تريد بحرية — يُحفظ دائماً لهذه المانغا.")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الوصف المخصص"))) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 6,
                        maxLines = 14,
                    )
                    Button(
                        onClick = {
                            onSaveCustomDescription(draft)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ الوصف دائماً")))
                    }
                    if (hasCustomDescription) {
                        OutlinedButton(
                            onClick = {
                                onRestoreOriginal()
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استعادة الوصف الأصلي")))
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            onDismiss()
                            onExplainBrief()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشرح المختصر للوصف (الزبدة)")))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onExplainDetailed()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشرح المفصّل للوصف")))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onRegenerateAi()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة صياغة / توليد الوصف بالـ AI")))
                    }
                    OutlinedButton(
                        onClick = { editing = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل وترتيب الوصف بحرية وحفظه")))
                    }
                    OutlinedButton(
                        onClick = {
                            onCopyDescription(currentDescription)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخ الوصف")))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق"))) }
        },
    )
}

/**
 * Search My Library / Favorites by Tag Dialog ("البحث في مفضلتي بهذا التاغ"):
 * Displays the exact count and clickable list of all favorited manga/manhwa containing [rawTag].
 */
@Composable
fun RojLibraryTagFilterDialog(
    rawTag: String,
    displayTag: String,
    onOpenManga: (mangaId: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var loading by remember(rawTag) { mutableStateOf(true) }
    var matches by remember(rawTag) { mutableStateOf<List<LibraryManga>>(emptyList()) }

    LaunchedEffect(rawTag) {
        loading = true
        matches = withContext(Dispatchers.IO) {
            runCatching {
                val all = Injekt.get<GetLibraryManga>().await()
                val needle = rawTag.trim().lowercase()
                all.filter { lm ->
                    lm.manga.genre.orEmpty().any { g -> g.trim().equals(needle, ignoreCase = true) }
                }.distinctBy { it.manga.id }
            }.getOrDefault(emptyList())
        }
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.82f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("في مفضلتك بتاغ:") + " " + "$displayTag"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (loading) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري البحث في مكتبتك...")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("العدد الإجمالي:") + " " + "${matches.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عمل محفوظ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(MaterialSymbols.Rounded.Close, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق")))
                    }
                }

                HorizontalDivider()

                if (loading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري فحص المفضلة...")))
                    }
                } else if (matches.isEmpty()) {
                    Text(
                        text = rojLabel("لا توجد أعمال في مفضلتك تحمل هذا الوسم") + " «$rawTag»",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(matches, key = { it.manga.id }) { lm ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onDismiss()
                                        onOpenManga(lm.manga.id)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MangaCover.Book(
                                        data = lm.manga,
                                        modifier = Modifier.width(48.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = lm.manga.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = ("${lm.totalChapters}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل · غير مقروء:") + " " + "${lm.unreadCount}"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
}

/**
 * Quick Editor for a single Tag -> Arabic mapping with Scope selector (ALL / SFW / NSFW / SOURCE).
 */
@Composable
fun RojTagTranslationEditDialog(
    rawTag: String,
    currentTranslation: String,
    sourceName: String,
    onSave: (translation: String, scope: RojTagScope) -> Unit,
    onDismiss: () -> Unit,
) {
    var translation by remember(rawTag, currentTranslation) { mutableStateOf(currentTranslation) }
    var scope by remember {
        mutableStateOf(
            if (RojTagDictionaryStore.isAdultSource(sourceName)) RojTagScope.NSFW else RojTagScope.ALL,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل ترجمة التاغ:") + " " + "$rawTag"), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = translation,
                    onValueChange = { translation = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ماذا يساوي بالعربية؟"))) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نطاق الحفظ:")), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RojTagScope.entries.forEach { s ->
                        val label = if (s == RojTagScope.SOURCE && sourceName.isNotBlank()) {
                            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هذا المصدر (") + "$sourceName" + ")")
                        } else {
                            s.labelAr
                        }
                        FilterChip(
                            selected = scope == s,
                            onClick = { scope = s },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (translation.isNotBlank()) {
                        onSave(translation.trim(), scope)
                        onDismiss()
                    }
                },
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ في قاموس التاغات")))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
        },
    )
}

/**
 * Full Tag Dictionary Manager ("قاموس التاغات المحفوظة").
 */
@Composable
fun RojTagDictionaryManagerDialog(
    currentSourceName: String = "",
    onDismiss: () -> Unit,
) {
    val entries by RojTagDictionaryStore.entries.collectAsState()
    var query by remember { mutableStateOf("") }
    var filterScope by remember { mutableStateOf<RojTagScope?>(null) }
    var newTag by remember { mutableStateOf("") }
    var newTr by remember { mutableStateOf("") }
    var newScope by remember {
        mutableStateOf(
            if (RojTagDictionaryStore.isAdultSource(currentSourceName)) RojTagScope.NSFW else RojTagScope.ALL,
        )
    }

    val filtered = remember(entries, query, filterScope) {
        val q = query.trim().lowercase()
        entries.filter { e ->
            (filterScope == null || e.scope == filterScope) &&
                (q.isEmpty() || e.tag.lowercase().contains(q) || e.translation.lowercase().contains(q))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قاموس التاغات المحفوظة (") + "${entries.size}" + ")"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("كل تاغ يترجمه الذكاء الاصطناعي أو تضيفه يدوياً يُحفظ هنا تلقائياً")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(MaterialSymbols.Rounded.Close, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق")))
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = newTag,
                                onValueChange = { newTag = it },
                                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("التاغ (مثل milf)"))) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = newTr,
                                onValueChange = { newTr = it },
                                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("= الترجمة"))) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                RojTagScope.entries.forEach { s ->
                                    FilterChip(
                                        selected = newScope == s,
                                        onClick = { newScope = s },
                                        label = { Text(s.labelAr, fontSize = 11.sp) },
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    if (newTag.isNotBlank() && newTr.isNotBlank()) {
                                        RojTagDictionaryStore.upsert(
                                            tag = newTag,
                                            translation = newTr,
                                            scope = newScope,
                                            sourceName = currentSourceName,
                                            isManual = true,
                                        )
                                        newTag = ""
                                        newTr = ""
                                    }
                                },
                            ) {
                                Icon(MaterialSymbols.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(2.dp))
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة")), fontSize = 12.sp)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بحث في التاغات..."))) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = filterScope == null,
                        onClick = { filterScope = null },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الجميع")), fontSize = 11.sp) },
                    )
                    RojTagScope.entries.forEach { s ->
                        FilterChip(
                            selected = filterScope == s,
                            onClick = { filterScope = s },
                            label = { Text(s.labelAr, fontSize = 11.sp) },
                        )
                    }
                }

                HorizontalDivider()

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { "${it.normalizedTag()}_${it.scope.id}_${it.sourceName}" }) { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.tag}  =  ${item.translation}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val scopeText = if (item.scope == RojTagScope.SOURCE && item.sourceName.isNotBlank()) {
                                        (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصدر:") + " " + "${item.sourceName}")
                                    } else {
                                        item.scope.labelAr
                                    }
                                    Text(
                                        text = "$scopeText · ${if (item.isManual) "يدوي" else "تلقائي AI"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { RojTagDictionaryStore.delete(item) }) {
                                    Icon(MaterialSymbols.Rounded.Delete, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
