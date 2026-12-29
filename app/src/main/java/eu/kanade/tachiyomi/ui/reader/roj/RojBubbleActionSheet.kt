// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Autorenew
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.ContentCopy
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Settings
import java.util.Locale

/**
 * Compact floating control pill shown when ROJ Translator is active in the reader (v2.0.0).
 * Includes 1-tap access to: Translate Page, Batch Chapter, Quick Glossary, Floating Hover Bubble,
 * Revert to Original, and Quick Settings.
 */
@Composable
fun RojReaderQuickBar(
    uiState: RojTranslatorUiState,
    config: RojTranslatorConfig,
    menuVisible: Boolean,
    onTranslatePage: () -> Unit,
    onTranslateChapter: () -> Unit,
    onCancelBatch: () -> Unit,
    onOpenQuickGlossary: () -> Unit,
    onOpenChapterTranslations: () -> Unit,
    onSaveTranslatedVersion: () -> Unit,
    onRevertPage: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    onTurnOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!uiState.active) return
    var expanded by remember(config.panelStyle, menuVisible) { mutableStateOf(config.panelStyle == "tools") }
    var recent by remember { mutableStateOf(false) }
    var seenSelection by remember { androidx.compose.runtime.mutableLongStateOf(uiState.selection) }
    androidx.compose.runtime.LaunchedEffect(uiState.busy, uiState.statusText, uiState.revision, uiState.selection) {
        // A cached translation can finish within one frame, before Compose observes the busy state.
        if (uiState.busy || seenSelection != uiState.selection) recent = true
        seenSelection = uiState.selection
        if (!uiState.busy && recent) {
            kotlinx.coroutines.delay(if (uiState.lastError == null) 1700L else 4500L)
            recent = false
        }
    }
    val working = recent || uiState.busy || uiState.batchProgress != null
    val shouldShow = config.panelVisible(uiState.active, menuVisible, working)
    val padV = when (config.panelSize) {
        RojPanelSize.COMPACT -> 4.dp
        RojPanelSize.NORMAL -> 6.dp
        RojPanelSize.LARGE -> 10.dp
    }
    val activeButtons = config.orderedPanelButtons()
    val (background, foreground) = config.panelColors()
    val status = uiState.statusText.ifBlank { RojUi.translate("مترجم روج جاهز") }
    val full = expanded || uiState.batchProgress != null
    val iconOnly = !full && config.panelStyle == "dot"
    val symbolSize = 12.dp + padV * 1.5f
    AnimatedVisibility(visible = shouldShow, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(if (full) 18.dp else 28.dp),
            color = background,
            contentColor = foreground,
            modifier = if (full) Modifier.widthIn(max = 540.dp).fillMaxWidth() else Modifier.widthIn(max = 265.dp),
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.combinedClickable(
                        onClick = { expanded = !expanded },
                        onLongClick = onOpenQuickSettings,
                        onClickLabel = RojUi.translate("أدوات"),
                    ).heightIn(min = 48.dp).padding(horizontal = if (iconOnly) (48.dp - symbolSize) / 2 else 12.dp),
                ) {
                    if (uiState.busy) {
                        CircularProgressIndicator(
                            Modifier.size(symbolSize).semantics { contentDescription = status },
                            color = foreground, strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            androidx.compose.ui.graphics.vector.ImageVector.vectorResource(R.drawable.ic_roj_translate),
                            if (iconOnly) status else null, tint = if (uiState.lastError != null) MaterialTheme.colorScheme.error else foreground,
                            modifier = Modifier.size(symbolSize),
                        )
                    }
                    if (!iconOnly) {
                        Text(
                            status,
                            style = if (config.panelSize == RojPanelSize.LARGE) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelMedium,
                            maxLines = if (full) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = full),
                        )
                    }
                    if (uiState.batchProgress != null) {
                        TextButton(onClick = onCancelBatch) { Text(RojUi.translate("إيقاف"), color = foreground) }
                    } else if (full) {
                        TextButton(onClick = { expanded = false }) { Text(RojUi.translate("إخفاء"), color = foreground) }
                        IconButton(onClick = onTurnOff) {
                            Icon(MaterialSymbols.Rounded.Close, contentDescription = RojUi.translate("إغلاق المترجم"))
                        }
                    }
                }
                if (expanded && uiState.batchProgress == null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(start = 10.dp, end = 10.dp, bottom = padV),
                    ) {
                        activeButtons.forEach { btnId ->
                            val chipColors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                labelColor = foreground, leadingIconContentColor = foreground,
                            )
                            when (btnId) {
                                "auto" -> {
                                    val following = config.mode == RojTranslationMode.AUTO_PAGE
                                    AssistChip(
                                        colors = chipColors,
                                        onClick = { RojTranslatorPreferences.followReading(!following) },
                                        label = { Text(if (following) RojUi.translate("إيقاف التلقائي") else RojUi.translate("ترجمة تلقائية")) },
                                    )
                                }
                                "page" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onTranslatePage,
                                    enabled = !uiState.busy,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الصفحة")), maxLines = 1, softWrap = false) },
                                )
                                "chapter" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onTranslateChapter,
                                    enabled = !uiState.busy,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الفصل")), maxLines = 1, softWrap = false) },
                                )
                                "glossary" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onOpenQuickGlossary,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المسرد")), maxLines = 1, softWrap = false) },
                                )
                                "list" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onOpenChapterTranslations,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحرير ومراجعة")), maxLines = 1, softWrap = false) },
                                )
                                "save" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onSaveTranslatedVersion,
                                    enabled = !uiState.busy,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ النسخة المترجمة")), maxLines = 1, softWrap = false) },
                                )
                                "revert" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onRevertPage,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الأصل")), maxLines = 1, softWrap = false) },
                                    leadingIcon = {
                                        Icon(MaterialSymbols.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                )
                                "settings" -> AssistChip(
                                    colors = chipColors,
                                    onClick = onOpenQuickSettings,
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات")), maxLines = 1, softWrap = false) },
                                    leadingIcon = {
                                        Icon(MaterialSymbols.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dismissible gesture-conflict notice explaining which Mihon gesture is temporarily paused
 * while ROJ Translator is active (with "Don't show again" checkbox).
 */
@Composable
fun RojGestureConflictDialog(
    trigger: RojTapTrigger,
    onDismiss: (dontShowAgain: Boolean) -> Unit,
) {
    var dontShow by remember { mutableStateOf(false) }
    val message = when (trigger) {
        RojTapTrigger.DOUBLE_TAP ->
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لتعمل الترجمة بالضغطتين بدون تعارض، تم إيقاف التكبير بالضغطتين مؤقتاً أثناء تفعيل مترجم روج.") + "\n" + "\n" + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بمجرد إيقاف وضع الترجمة سيعود التكبير بالضغطتين للعمل تلقائياً بشكل طبيعي. يمكنك أيضاً التكبير والتصغير بإصبعين (Pinch) في أي وقت."))
        RojTapTrigger.AIM, RojTapTrigger.TWO_TAP -> trigger.labelAr
        RojTapTrigger.LONG_PRESS ->
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لتعمل الترجمة بالضغطة المطوّلة بدون تعارض، تم إعطاء الأولوية للترجمة على فقاعات النص بدلاً من قائمة حفظ الصورة.") + "\n" + "\n" + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بمجرد إيقاف وضع الترجمة ستعود قائمة الإجراءات بالضغطة المطوّلة للعمل بشكل طبيعي."))
        RojTapTrigger.SINGLE_TAP ->
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الضغط على أي فقاعة نصية سيترجمها أو يرجعها للأصل مباشرةً دون فتح قوائم القارئ، بينما الضغط في المساحات الفارغة يستمر بالتصفّح العادي."))
    }

    AlertDialog(
        onDismissRequest = { onDismiss(dontShow) },
        title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تنبيه تفعيل إيماءة الترجمة"))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Checkbox(checked = dontShow, onCheckedChange = { dontShow = it })
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عدم الإظهار مرة أخرى")), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onDismiss(dontShow) }) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فهمت")))
            }
        },
    )
}

/**
 * Rich Bubble Context & Editor BottomSheet opened via 2-finger long press (~1.6s) or long-pressing the floating orb.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RojBubbleActionSheet(
    bubble: RojBubbleState,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onApplyManualEdit: (newText: String, fontScale: Float) -> Unit,
    onRegenerate: (overrideRoute: String?) -> Unit,
    onToggleOriginal: () -> Unit,
    onAddToGlossary: (originalText: String) -> Unit,
    onClearBubble: () -> Unit,
    onVisual: (String, Float) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editedText by remember(bubble.id, bubble.translatedText) { mutableStateOf(bubble.translatedText) }
    var fontScale by remember(bubble.id, bubble.customFontScale) { mutableFloatStateOf(bubble.customFontScale) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خيارات الفقاعة الحوارية")),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (bubble.engineUsed.isNotBlank()) {
                    Text(
                        text = bubble.engineUsed,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النص الأصلي")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(bubble.originalText, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(onClick = {
                        copyText(context, bubble.originalText)
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم نسخ النص الأصلي")), Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(MaterialSymbols.Rounded.ContentCopy, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخ الأصلي")))
                    }
                }
            }

            OutlinedTextField(
                value = editedText,
                onValueChange = { editedText = it },
                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة العربية (يمكنك التعديل يدوياً)"))) },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )

            Column {
                Text(
                    text = eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حجم الخط لهذه الفقاعة") + " · ${String.format(Locale.US, "%.0f%%", fontScale * 100)}",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = fontScale,
                    onValueChange = { fontScale = it },
                    valueRange = 0.7f..1.5f,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    enabled = !isBusy && editedText.isNotBlank(),
                    onClick = { onApplyManualEdit(editedText.trim(), fontScale) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تطبيق على الصورة")))
                }
                OutlinedButton(
                    onClick = { onAddToGlossary(bubble.originalText) },
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ مسرد")))
                }
                OutlinedButton(
                    onClick = {
                        copyText(context, editedText.ifBlank { bubble.translatedText })
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم نسخ الترجمة")), Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Icon(MaterialSymbols.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }

            HorizontalDivider()

            OutlinedButton(onClick = { onVisual(editedText, fontScale) }, modifier = Modifier.fillMaxWidth()) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحرير على الصورة · تحريك وتبييض واستعادة")))
            }
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة التوليد السريع")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = false,
                    enabled = !isBusy,
                    onClick = { onRegenerate(null) },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة التوليد (الحالي)"))) },
                    leadingIcon = { Icon(MaterialSymbols.Rounded.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = false,
                    enabled = !isBusy,
                    onClick = { onRegenerate("ai") },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عبر AI"))) },
                )
                FilterChip(
                    selected = false,
                    enabled = !isBusy,
                    onClick = { onRegenerate("online") },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عبر جوجل"))) },
                )
                FilterChip(
                    selected = false,
                    enabled = !isBusy,
                    onClick = { onRegenerate("local") },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عبر المحلي"))) },
                )
            }

            HorizontalDivider()

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = onToggleOriginal,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (bubble.isTranslated) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إرجاع للأصل الإنجليزي")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار الترجمة العربية")))
                }
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = onClearBubble,
                ) {
                    Icon(MaterialSymbols.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مسح")))
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Quick In-Reader Translator Settings Sheet (mode, trigger, floating bubble, font matching, route, cache).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RojQuickSettingsSheet(
    config: RojTranslatorConfig,
    onDismiss: () -> Unit,
    onTranslatePage: () -> Unit,
    onTranslateChapter: () -> Unit,
    onOpenQuickGlossary: () -> Unit,
    onRevertPage: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val harf = app.harf.HarfApp.app
    var route by remember { mutableStateOf(harf?.s("translation_route", "online") ?: "online") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات مترجم روج السريعة")),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            RojSharedControls(config)
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("وضع العمل")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RojTranslationMode.entries.forEach { m ->
                    FilterChip(
                        selected = config.mode == m,
                        onClick = { RojTranslatorPreferences.setMode(m) },
                        label = { Text(m.labelAr) },
                    )
                }
            }

            var editing by remember { mutableStateOf(0) }
            Row {
                TextButton({ editing = if (editing == 1) 0 else 1 }) { Text(RojUi.translate("تحديد النص", "Select text")) }
                TextButton({ editing = if (editing == 2) 0 else 2 }) { Text(RojUi.translate("مؤشر المترجم", "Overlay")) }
            }
            if (editing == 1) SelectionSettings(config)
            if (editing == 2) PanelSettings(config)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مطابقة نمط الخط الأصلي (مائل / عريض)")), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يطبق خطاً مائلاً أو عريضاً بالعربية حسب النص الأصلي")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.matchOriginalFontStyle,
                    onCheckedChange = { RojTranslatorPreferences.setMatchOriginalFontStyle(it) },
                )
            }

            HorizontalDivider()
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محرك الترجمة")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ai" to "AI", "online" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جوجل/سحابي")), "local" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محلي"))).forEach { (id, label) ->
                    FilterChip(
                        selected = route == id,
                        onClick = {
                            route = id
                            harf?.prefs?.edit()?.putString("translation_route", id)?.apply()
                        },
                        label = { Text(label) },
                    )
                }
            }

            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = {
                    onDismiss()
                    onTranslatePage()
                }, modifier = Modifier.weight(1f)) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الصفحة")))
                }
                OutlinedButton(onClick = {
                    onDismiss()
                    onTranslateChapter()
                }, modifier = Modifier.weight(1f)) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الفصل")))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = {
                    onDismiss()
                    onOpenQuickGlossary()
                }, modifier = Modifier.weight(1f)) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المسرد السريع")))
                }
                OutlinedButton(onClick = {
                    onDismiss()
                    onRevertPage()
                }, modifier = Modifier.weight(1f)) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الوضع الطبيعي")))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("ROJ", text))
}

@Composable
fun RojSharedControls(config: RojTranslatorConfig) {
    val follow = config.mode == RojTranslationMode.AUTO_PAGE
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة أثناء القراءة")), fontWeight = FontWeight.Bold)
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الصفحة الحالية ثم التالية عند الوصول إليها. تبقى إيماءة الفقاعة متاحة.")), style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Switch(checked = follow, onCheckedChange = { RojTranslatorPreferences.followReading(it) })
    }
    if (follow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تجهيز صفحة إضافية مسبقاً · يستهلك طلبات")), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.Switch(checked = config.lookaheadPreloadEnabled, onCheckedChange = { RojTranslatorPreferences.setLookaheadPreloadEnabled(it) })
        }
    }
    val running17 by RojPageTranslationManager.uiState.collectAsState()
    val ctx17 = androidx.compose.ui.platform.LocalContext.current
    val harf17 = remember(ctx17) { app.harf.HarfApp.init(ctx17); app.harf.HarfApp.app }
    var dest by remember { mutableStateOf(harf17?.s("translation_target","ar") ?: "ar") }
    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لغة الترجمة المستهدفة")), style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("ar" to "العربية","en" to "English","fr" to "Français","es" to "Español").forEach { (id, label) ->
            FilterChip(selected = dest == id, enabled = !running17.busy, onClick = {
                harf17?.prefs?.edit()?.putString("translation_target",id)?.apply()
                dest = id
                RojPageTranslationManager.targetChanged()
            }, label = { Text(label) })
        }
    }
    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لغة الصورة")), style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("latin" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لاتينية")), "ja" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يابانية")), "ko" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("كورية")), "zh" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صينية"))).forEach { (id, label) ->
            FilterChip(selected = config.ocrScript == id, onClick = {
                RojTranslatorPreferences.setScript(id)
                harf17?.prefs?.edit()?.putString("translation_source",if (id == "latin") "auto" else id)?.apply()
            }, label = { Text(label) })
        }
    }
    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جودة التبييض")), style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("fast" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سريع")), "balanced" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("متوازن")), "ultra" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دقيق")), "studio" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أقصى دقة"))).forEach { (id, label) ->
            FilterChip(selected = config.cleaningQuality == id, onClick = { RojTranslatorPreferences.setQuality(id) }, label = { Text(label) })
        }
    }
    var advanced by remember { mutableStateOf(false) }
    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إخفاء التفاصيل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النماذج والتبييض ▾"))) }
    if (advanced) {
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترميم وقراءة الصور")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النماذج العصبية (CTD + LaMa + PaddleOCR)")), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                FilterChip(
                    selected = config.enableNeuralModels,
                    onClick = { RojTranslatorPreferences.setEnableNeuralModels(!config.enableNeuralModels) },
                    label = { Text(if (config.enableNeuralModels) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مُفعّل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("معطّل")), maxLines = 1) },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("السماح بإرسال قصاصات غير واضحة إلى مزود الرؤية")), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                FilterChip(
                    selected = config.enableVisionAiRescue,
                    onClick = { RojTranslatorPreferences.setEnableVisionAiRescue(!config.enableVisionAiRescue) },
                    label = { Text(if (config.enableVisionAiRescue) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مُفعّل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("معطّل")), maxLines = 1) },
                )
            }
            HorizontalDivider()
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أسلوب التبييض والتنظيف (ذكي)")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RojCleaningMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.cleaningMode == mode,
                        onClick = { RojTranslatorPreferences.setCleaningMode(mode) },
                        label = { Text(mode.labelAr, maxLines = 1, softWrap = false) },
                    )
                }
            }
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هامش التوسعة حول مساحة النص الأصلي:") + " " + "${config.footprintExpandPct}" + "%"),
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = config.footprintExpandPct.toFloat(),
                onValueChange = { RojTranslatorPreferences.setFootprintExpandPct(it.toInt()) },
                valueRange = 0f..15f,
            )
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صرامة فصل الفقاعات المتلاصقة:") + " " + "${(config.lineMergeStrictness * 100).toInt()}" + "%"),
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = config.lineMergeStrictness,
                onValueChange = { RojTranslatorPreferences.setLineMergeStrictness(it) },
                valueRange = 0f..1f,
            )
            HorizontalDivider()
    }
}
