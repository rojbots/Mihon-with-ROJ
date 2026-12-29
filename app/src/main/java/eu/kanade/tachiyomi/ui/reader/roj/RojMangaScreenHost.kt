// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.getNameForMangaInfo
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

data class RojMangaController(
    val mangaId: Long,
    val sourceName: String,
    val translatedInfo: RojMangaTranslatedInfo?,
    val globalEnabled: Boolean,
    val isTranslatingManga: Boolean,
    val chapterProgress: Map<Long, RojChapterTranslateProgress>,
    val chapterVersions: Map<Long, List<RojTranslatedChapterVersion>>,
    val onTranslateMangaClick: () -> Unit,
    val onToggleMangaTranslationVisible: () -> Unit,
    val onToggleGlobalTranslationEnabled: () -> Unit,
    val onOpenTagDictionary: () -> Unit,
    val onTitleLongClick: () -> Unit,
    val onDescriptionLongClick: () -> Unit,
    val onExplainTagBrief: (rawTag: String) -> Unit,
    val onExplainTagDetailed: (rawTag: String) -> Unit,
    val onRegenerateTag: (rawTag: String) -> Unit,
    val onSearchFavoritesByTag: (rawTag: String) -> Unit,
    val onEditTag: (rawTag: String) -> Unit,
    val onTranslateChapterClick: (Chapter) -> Unit,
    val onOpenTranslatedVersion: (Chapter, RojTranslatedChapterVersion) -> Unit,
    val onLongClickTranslatedVersion: (RojTranslatedChapterVersion) -> Unit,
) {
    val isEffectivelyTranslated: Boolean
        get() = globalEnabled && (translatedInfo?.showTranslated == true)

    fun displayTitle(original: String): String =
        if (isEffectivelyTranslated) translatedInfo?.effectiveTitle(original) ?: original else original

    fun displayDescription(original: String?): String? =
        if (isEffectivelyTranslated) translatedInfo?.effectiveDescription(original) ?: original else original

    fun displayTag(rawTag: String): String {
        if (isEffectivelyTranslated) {
            translatedInfo?.translatedTags?.get(rawTag)?.takeIf { it.isNotBlank() }?.let { return it }
            RojTagDictionaryStore.resolve(rawTag, sourceName)?.let { return it }
        }
        return rawTag
    }

    val isShowingTranslated: Boolean
        get() = isEffectivelyTranslated && translatedInfo != null && (
            translatedInfo.translatedTitle.isNotBlank() ||
                translatedInfo.customTitle.isNotBlank() ||
                translatedInfo.translatedDescription.isNotBlank() ||
                translatedInfo.customDescription.isNotBlank() ||
                translatedInfo.translatedTags.isNotEmpty()
            )
}

val LocalRojMangaController = compositionLocalOf<RojMangaController?> { null }

/**
 * Self-contained host for all ROJ v5.0.0 Manga Details features:
 * - Dual Persistent ON/OFF Toggle (Per-Manga + Global)
 * - Native Manga Title / Description / Tags Translation & Per-Element AI Re-generation
 * - Brief & Detailed AI-Colored Selectable Explanations
 * - Free Description Editor + Library Tag Filter (Search My Favorites by Tag)
 * - Scoped Persistent Tag Dictionary Manager
 * - One-Tap Chapter List Batch Translation with Live % Progress & Saved Sub-Versions
 */
@Composable
fun RojMangaScreenHost(
    manga: Manga,
    source: Source,
    onOpenChapter: (Chapter) -> Unit,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val sourceName = remember(source) { source.getNameForMangaInfo() }

    LaunchedEffect(Unit) {
        RojMangaInfoTranslator.init(context)
        RojTranslatedChapterStore.init(context)
    }

    val allMangaCache by RojMangaInfoTranslator.cache.collectAsState()
    val globalEnabled by RojMangaInfoTranslator.globalTranslationEnabled.collectAsState()
    val translatingIds by RojMangaInfoTranslator.translatingIds.collectAsState()
    val batchProgress by RojChapterBatchTranslator.progress.collectAsState()
    val allVersions by RojTranslatedChapterStore.versions.collectAsState()
    val tagDictEntries by RojTagDictionaryStore.entries.collectAsState()

    val translatedInfo = allMangaCache[manga.id]
    val isTranslatingManga = manga.id in translatingIds
    val versionsByChapter = remember(allVersions, manga.id) {
        allVersions.filter { it.mangaId == manga.id }.groupBy { it.chapterId }
    }

    // Dialog states
    var showTitleActions by remember { mutableStateOf(false) }
    var showDescActions by remember { mutableStateOf(false) }
    var showTagManager by remember { mutableStateOf(false) }
    var editingTag by remember { mutableStateOf<String?>(null) }
    var libraryFilterTag by remember { mutableStateOf<String?>(null) }

    var explainOpen by remember { mutableStateOf(false) }
    var explainHeader by remember { mutableStateOf("") }
    var explainSub by remember { mutableStateOf("") }
    var explainLoading by remember { mutableStateOf(false) }
    var explainBody by remember { mutableStateOf("") }

    var managingVersion by remember { mutableStateOf<RojTranslatedChapterVersion?>(null) }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم النسخ")), Toast.LENGTH_SHORT).show()
    }

    fun triggerMangaTranslation(preserveBrackets: Boolean, force: Boolean) {
        scope.launch {
            if (!globalEnabled) {
                RojMangaInfoTranslator.setGlobalTranslationEnabled(context, true)
            }
            Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري ترجمة معلومات المانغا (") + "$sourceName" + ")..."), Toast.LENGTH_SHORT).show()
            val res = RojMangaInfoTranslator.translateMangaDetails(
                context = context,
                mangaId = manga.id,
                title = manga.title,
                description = manga.description,
                tags = manga.genre.orEmpty(),
                sourceName = sourceName,
                preserveBrackets = preserveBrackets,
                forceRetranslate = force,
            )
            res.onSuccess {
                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت ترجمة العنوان والوصف والتاغات ✓")), Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّرت الترجمة:") + " " + "${err.message}"), Toast.LENGTH_LONG).show()
            }
        }
    }

    val controller = remember(
        manga.id,
        sourceName,
        translatedInfo,
        globalEnabled,
        isTranslatingManga,
        batchProgress,
        versionsByChapter,
        tagDictEntries,
    ) {
        RojMangaController(
            mangaId = manga.id,
            sourceName = sourceName,
            translatedInfo = translatedInfo,
            globalEnabled = globalEnabled,
            isTranslatingManga = isTranslatingManga,
            chapterProgress = batchProgress,
            chapterVersions = versionsByChapter,
            onTranslateMangaClick = {
                if (isTranslatingManga) return@RojMangaController
                triggerMangaTranslation(
                    preserveBrackets = translatedInfo?.preserveTitleBrackets ?: true,
                    force = translatedInfo != null,
                )
            },
            onToggleMangaTranslationVisible = {
                val curShow = globalEnabled && (translatedInfo?.showTranslated == true)
                val next = !curShow
                if (next && !globalEnabled) {
                    RojMangaInfoTranslator.setGlobalTranslationEnabled(context, true)
                }
                RojMangaInfoTranslator.setMangaShowTranslated(context, manga.id, next)
                Toast.makeText(
                    context,
                    if (next) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تفعيل عرض الترجمة والتعديلات لهذه المانغا")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم إغلاق الترجمة وعرض الأصل")),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onToggleGlobalTranslationEnabled = {
                val next = !globalEnabled
                RojMangaInfoTranslator.setGlobalTranslationEnabled(context, next)
                Toast.makeText(
                    context,
                    if (next) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تفعيل الترجمة التلقائية لكل المانغات ✓")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم إغلاق الترجمة التلقائية لكل المانغات (عرض الأصل)")),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onOpenTagDictionary = { showTagManager = true },
            onTitleLongClick = { showTitleActions = true },
            onDescriptionLongClick = { showDescActions = true },
            onExplainTagBrief = { rawTag ->
                explainHeader = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الزبدة:") + " " + "$rawTag")
                explainSub = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر:") + " " + "$sourceName")
                explainBody = ""
                explainLoading = true
                explainOpen = true
                scope.launch {
                    explainBody = RojMangaInfoTranslator.explainTagBrief(context, rawTag, sourceName)
                    explainLoading = false
                }
            },
            onExplainTagDetailed = { rawTag ->
                explainHeader = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شرح مفصّل للتاغ:") + " " + "$rawTag")
                explainSub = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر:") + " " + "$sourceName")
                explainBody = ""
                explainLoading = true
                explainOpen = true
                scope.launch {
                    explainBody = RojMangaInfoTranslator.explainTag(context, rawTag, sourceName)
                    explainLoading = false
                }
            },
            onRegenerateTag = { rawTag ->
                scope.launch {
                    Toast.makeText(context, rojLabel("جارٍ الترجمة") + " «$rawTag»…", Toast.LENGTH_SHORT).show()
                    val fresh = RojMangaInfoTranslator.regenerateSingleTag(context, manga.id, rawTag, sourceName)
                    if (fresh.isNotBlank()) {
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة الجديدة:") + " " + "$rawTag" + " = " + "$fresh" + " ✓"), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onSearchFavoritesByTag = { rawTag ->
                libraryFilterTag = rawTag
            },
            onEditTag = { rawTag -> editingTag = rawTag },
            onTranslateChapterClick = { chapter ->
                RojChapterBatchTranslator.startTranslateChapter(context, manga, chapter, source)
            },
            onOpenTranslatedVersion = { chapter, version ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        RojTranslatedChapterStore.activateForReading(context, version.id)
                    }
                    if (ok) {
                        onOpenChapter(chapter)
                    } else {
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّر فتح النسخة المترجمة")), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onLongClickTranslatedVersion = { version ->
                managingVersion = version
            },
        )
    }

    CompositionLocalProvider(LocalRojMangaController provides controller) {
        content()
    }

    // 1. Title Long-Press Dialog
    if (showTitleActions) {
        RojTitleActionsDialog(
            originalTitle = manga.title,
            currentDisplayTitle = controller.displayTitle(manga.title),
            preserveBrackets = translatedInfo?.preserveTitleBrackets ?: true,
            onExplainBrief = {
                explainHeader = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشرح المختصر للعنوان"))
                explainSub = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر:") + " " + "$sourceName")
                explainBody = ""
                explainLoading = true
                explainOpen = true
                scope.launch {
                    explainBody = RojMangaInfoTranslator.explainTitleBrief(context, manga.title, manga.description, sourceName)
                    explainLoading = false
                }
            },
            onExplainDetailed = {
                explainHeader = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شرح العنوان بالكامل"))
                explainSub = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر:") + " " + "$sourceName")
                explainBody = ""
                explainLoading = true
                explainOpen = true
                scope.launch {
                    explainBody = RojMangaInfoTranslator.explainTitle(context, manga.title, manga.description, sourceName)
                    explainLoading = false
                }
            },
            onSmartRewrite = {
                scope.launch {
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري إعادة صياغة العنوان بالـ AI...")), Toast.LENGTH_SHORT).show()
                    val rewritten = RojMangaInfoTranslator.rewriteTitleSmart(context, manga.title, sourceName)
                    if (rewritten.isNotBlank()) {
                        RojMangaInfoTranslator.saveCustomTitle(context, manga.id, rewritten)
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ العنوان الجديد ✓")), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onTranslateAll = { keepBrackets ->
                triggerMangaTranslation(preserveBrackets = keepBrackets, force = true)
            },
            onSaveCustomTitle = { custom ->
                RojMangaInfoTranslator.saveCustomTitle(context, manga.id, custom)
                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ العنوان المخصص ✓")), Toast.LENGTH_SHORT).show()
            },
            onCopyTitle = { copyText("title", it) },
            onDismiss = { showTitleActions = false },
        )
    }

    // 2. Description Long-Press Dialog
    if (showDescActions) {
        val currentDesc = controller.displayDescription(manga.description).orEmpty()
        RojDescriptionActionsDialog(
            currentDescription = currentDesc,
            hasCustomDescription = !translatedInfo?.customDescription.isNullOrBlank(),
            onExplainBrief = {
                explainHeader = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشرح المختصر للوصف (الزبدة)"))
                explainSub = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر:") + " " + "$sourceName")
                explainBody = ""
                explainLoading = true
                explainOpen = true
                scope.launch {
                    explainBody = RojMangaInfoTranslator.explainDescriptionBrief(
                        context,
                        manga.title,
                        manga.description.orEmpty(),
                        sourceName,
                    )
                    explainLoading = false
                }
            },
            onExplainDetailed = {
                explainHeader = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شرح الوصف بالتفصيل"))
                explainSub = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصدر:") + " " + "$sourceName")
                explainBody = ""
                explainLoading = true
                explainOpen = true
                scope.launch {
                    explainBody = RojMangaInfoTranslator.explainDescription(
                        context,
                        manga.title,
                        manga.description.orEmpty(),
                        sourceName,
                    )
                    explainLoading = false
                }
            },
            onRegenerateAi = {
                scope.launch {
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري إعادة توليد الوصف بالـ AI...")), Toast.LENGTH_SHORT).show()
                    val fresh = RojMangaInfoTranslator.regenerateDescriptionOnly(
                        context,
                        manga.id,
                        manga.title,
                        manga.description.orEmpty(),
                        sourceName,
                    )
                    if (fresh.isNotBlank()) {
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تحديث ترجمة الوصف ✓")), Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onSaveCustomDescription = { custom ->
                RojMangaInfoTranslator.saveCustomDescription(context, manga.id, custom)
                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ الوصف المخصص دائماً ✓")), Toast.LENGTH_SHORT).show()
            },
            onRestoreOriginal = {
                RojMangaInfoTranslator.clearCustomDescription(context, manga.id)
                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت استعادة الوصف الأصلي")), Toast.LENGTH_SHORT).show()
            },
            onCopyDescription = { copyText("description", it) },
            onDismiss = { showDescActions = false },
        )
    }

    // 3. AI-Colored Selectable Explanation Dialog
    if (explainOpen) {
        RojExplanationDialog(
            headerTitle = explainHeader,
            subtitle = explainSub,
            loading = explainLoading,
            explanationText = explainBody,
            onDismiss = { explainOpen = false },
        )
    }

    // 4. Single Tag Edit Dialog
    editingTag?.let { rawTag ->
        val curTr = controller.displayTag(rawTag).takeIf { it != rawTag }.orEmpty()
        RojTagTranslationEditDialog(
            rawTag = rawTag,
            currentTranslation = curTr,
            sourceName = sourceName,
            onSave = { newTr, tagScope ->
                RojTagDictionaryStore.upsert(
                    tag = rawTag,
                    translation = newTr,
                    scope = tagScope,
                    sourceName = sourceName,
                    isManual = true,
                )
                RojMangaInfoTranslator.updateCachedTagForManga(context, manga.id, rawTag, newTr)
                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ التاغ:") + " " + "$rawTag" + " = " + "$newTr"), Toast.LENGTH_SHORT).show()
            },
            onDismiss = { editingTag = null },
        )
    }

    // 5. Library Tag Filter Dialog ("البحث في مفضلتي بهذا التاغ")
    libraryFilterTag?.let { rawTag ->
        RojLibraryTagFilterDialog(
            rawTag = rawTag,
            displayTag = controller.displayTag(rawTag),
            onOpenManga = { targetMangaId ->
                navigator?.push(MangaScreen(targetMangaId))
            },
            onDismiss = { libraryFilterTag = null },
        )
    }

    // 6. Full Tag Dictionary Manager
    if (showTagManager) {
        RojTagDictionaryManagerDialog(
            currentSourceName = sourceName,
            onDismiss = { showTagManager = false },
        )
    }

    // 7. Manage Saved Translated Chapter Sub-Version (Rename / Delete)
    managingVersion?.let { ver ->
        var newName by remember(ver.id) { mutableStateOf(ver.displayName) }
        AlertDialog(
            onDismissRequest = { managingVersion = null },
            title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إدارة النسخة المترجمة")), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = ("${ver.translatedPageCount}" + " / " + "${ver.pageCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة محفوظة محلياً على جهازك")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اسم النسخة المترجمة"))) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        RojTranslatedChapterStore.rename(context, ver.id, newName)
                        managingVersion = null
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تعديل الاسم ✓")), Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ الاسم")))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            RojTranslatedChapterStore.delete(context, ver.id)
                            managingVersion = null
                            Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حذف النسخة المترجمة")), Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { managingVersion = null }) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء")))
                    }
                }
            },
        )
    }
}

/**
 * Visually distinct indented sub-version row rendered directly underneath a translated chapter.
 */
@Composable
fun RojTranslatedSubChapterRow(
    version: RojTranslatedChapterVersion,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 30.dp, end = 14.dp, top = 2.dp, bottom = 6.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_roj_translate),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = version.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخة مترجمة محفوظة ·") + " " + "${version.translatedPageCount}" + "/" + "${version.pageCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة · اضغط مطولاً للتعديل")),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
