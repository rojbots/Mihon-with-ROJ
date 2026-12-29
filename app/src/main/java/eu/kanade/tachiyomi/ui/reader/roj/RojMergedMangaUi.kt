// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.SwapCalls
import tachiyomi.domain.library.model.LibraryManga

// Smart chapter-count rank colors
val RojSourceHighColor = Color(0xFF4ADE80) // Green: highest chapter count
val RojSourceMidColor = Color(0xFF38BDF8)  // Blue: mid / equal chapter count
val RojSourceLowColor = Color(0xFFFB7185)  // Coral-Red: lowest chapter count

/**
 * Returns the smart color for a merged source based on its chapter count relative to peers:
 * - Green: highest chapter count
 * - Coral-Red: lowest chapter count (when sources have differing counts)
 * - Blue: middle counts or when all sources have equal counts
 */
fun rojRankColorForChapterCount(count: Int, minCount: Int, maxCount: Int): Color {
    if (maxCount <= minCount) return RojSourceMidColor
    return when {
        count >= maxCount -> RojSourceHighColor
        count <= minCount -> RojSourceLowColor
        else -> RojSourceMidColor
    }
}

/**
 * Smart color-coded multi-source display inside MangaInfoHeader.
 * Replaces the single source label when the work has multiple linked sources,
 * and opens the Source Switcher directly when tapped!
 */
@Composable
fun RojMergedHeaderSourceDisplay(
    mangaId: Long,
    fallbackSourceName: String,
    onSingleSourceClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    LaunchedEffect(context) { RojMergedMangaStore.init(context) }

    val groups by RojMergedMangaStore.groups.collectAsState()
    val group = remember(groups, mangaId) {
        groups.firstOrNull { g -> g.members.any { it.mangaId == mangaId } && g.members.size > 1 }
    }

    if (group == null) {
        Text(
            text = fallbackSourceName,
            modifier = modifier.clickable(onClick = onSingleSourceClick),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
        return
    }

    val countsByManga by produceState<Map<Long, Int>>(initialValue = emptyMap(), group) {
        value = withContext(Dispatchers.IO) {
            val out = LinkedHashMap<Long, Int>()
            group.members.forEach { m ->
                out[m.mangaId] = runCatching {
                    context.appGraph.getChaptersByMangaId.await(m.mangaId).size
                }.getOrDefault(0)
            }
            out
        }
    }

    var showSwitcher by remember { mutableStateOf(false) }
    var showAddSource by remember { mutableStateOf(false) }

    val minCount = countsByManga.values.minOrNull() ?: 0
    val maxCount = countsByManga.values.maxOrNull() ?: 0
    val sortedMembers = remember(group, countsByManga) {
        group.members.sortedByDescending { countsByManga[it.mangaId] ?: 0 }
    }

    val annotated = buildAnnotatedString {
        sortedMembers.forEachIndexed { idx, member ->
            if (idx > 0) {
                withStyle(SpanStyle(color = Color(0xFF9CA3AF))) { append(" · ") }
            }
            val cnt = countsByManga[member.mangaId] ?: 0
            val color = rojRankColorForChapterCount(cnt, minCount, maxCount)
            withStyle(
                SpanStyle(
                    color = color,
                    fontWeight = if (member.mangaId == mangaId) FontWeight.Bold else FontWeight.SemiBold,
                ),
            ) {
                append(member.sourceName)
                if (cnt > 0) append(" ($cnt)")
            }
        }
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { showSwitcher = true }
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = annotated,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
        )
        
    }

    if (showSwitcher) {
        RojMergedSourceSwitcherDialog(
            group = group,
            currentMangaId = mangaId,
            countsByMangaId = countsByManga,
            onSelectMember = { target ->
                showSwitcher = false
                if (target.mangaId != mangaId) {
                    navigator?.replace(MangaScreen(target.mangaId))
                }
            },
            onRemoveMember = { target ->
                RojMergedMangaStore.removeMember(group.groupId, target.mangaId)
                if (group.members.size <= 2) showSwitcher = false
            },
            onAddNewSource = {
                showSwitcher = false
                showAddSource = true
            },
            onDismiss = { showSwitcher = false },
        )
    }

    if (showAddSource) {
        val currentMember = group.members.firstOrNull { it.mangaId == mangaId }
        RojManualMergePickerDialog(
            currentMangaId = mangaId,
            currentSourceId = currentMember?.sourceId ?: 0L,
            currentSourceName = currentMember?.sourceName ?: fallbackSourceName,
            currentTitle = currentMember?.title.orEmpty(),
            onDismiss = { showAddSource = false },
        )
    }
}

/**
 * Clean, compact Source Switcher bar placed directly above the native Mihon chapter list.
 * - For merged works: shows active source + "تغيير المصدر (N)" button opening the color-coded switcher.
 * - For single-source works: shows a clean "إضافة مصدر آخر" button to link additional sources.
 */
@Composable
fun RojMergedSourceSwitcherBar(
    currentMangaId: Long,
    currentSourceId: Long,
    currentSourceName: String,
    currentTitle: String,
    currentChapterCount: Int,
    refreshTrigger: Any? = null,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    LaunchedEffect(context) { RojMergedMangaStore.init(context) }

    val groups by RojMergedMangaStore.groups.collectAsState()
    val group = remember(groups, currentMangaId) {
        groups.firstOrNull { g -> g.members.any { it.mangaId == currentMangaId } && g.members.size > 1 }
    }

    var showSwitcher by remember { mutableStateOf(false) }
    var showAddSource by remember { mutableStateOf(false) }

    val countsByManga by produceState<Map<Long, Int>>(
        initialValue = mapOf(currentMangaId to currentChapterCount),
        group,
        currentChapterCount,
        refreshTrigger,
    ) {
        if (group == null) {
            value = mapOf(currentMangaId to currentChapterCount)
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val out = LinkedHashMap<Long, Int>()
            group.members.forEach { m ->
                out[m.mangaId] = if (m.mangaId == currentMangaId && currentChapterCount > 0) {
                    currentChapterCount
                } else {
                    runCatching { context.appGraph.getChaptersByMangaId.await(m.mangaId).size }.getOrDefault(0)
                }
            }
            out
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (group != null) {
            val minCount = countsByManga.values.minOrNull() ?: 0
            val maxCount = countsByManga.values.maxOrNull() ?: 0
            val curCount = countsByManga[currentMangaId] ?: currentChapterCount
            val curColor = rojRankColorForChapterCount(curCount, minCount, maxCount)

            FilledTonalButton(
                onClick = { showSwitcher = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.SwapCalls,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تغيير المصدر")),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = curColor.copy(alpha = 0.18f),
                ) {
                    Text(
                        text = "$currentSourceName · $curCount",
                        color = curColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = ("${group.members.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصادر")),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                
            }
        } else {
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { showAddSource = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.SwapCalls,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ربط مصدر آخر")), style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    if (showSwitcher && group != null) {
        RojMergedSourceSwitcherDialog(
            group = group,
            currentMangaId = currentMangaId,
            countsByMangaId = countsByManga,
            onSelectMember = { target ->
                showSwitcher = false
                if (target.mangaId != currentMangaId) {
                    navigator?.replace(MangaScreen(target.mangaId))
                }
            },
            onRemoveMember = { target ->
                RojMergedMangaStore.removeMember(group.groupId, target.mangaId)
                if (group.members.size <= 2) showSwitcher = false
            },
            onAddNewSource = {
                showSwitcher = false
                showAddSource = true
            },
            onDismiss = { showSwitcher = false },
        )
    }

    if (showAddSource) {
        RojManualMergePickerDialog(
            currentMangaId = currentMangaId,
            currentSourceId = currentSourceId,
            currentSourceName = currentSourceName,
            currentTitle = currentTitle,
            onDismiss = { showAddSource = false },
        )
    }
}

/**
 * Clean Source Switcher Dialog listing all linked sources with color-coded chapter counts
 * (Green = highest, Blue = medium/equal, Coral-Red = lowest) + "إضافة مصدر جديد".
 */
@Composable
fun RojMergedSourceSwitcherDialog(
    group: RojMergeGroup,
    currentMangaId: Long,
    countsByMangaId: Map<Long, Int>,
    onSelectMember: (RojMergedMember) -> Unit,
    onRemoveMember: (RojMergedMember) -> Unit,
    onAddNewSource: () -> Unit,
    onDismiss: () -> Unit,
) {
    val minCount = countsByMangaId.values.minOrNull() ?: 0
    val maxCount = countsByMangaId.values.maxOrNull() ?: 0
    val sorted = remember(group, countsByMangaId) {
        group.members.sortedByDescending { countsByMangaId[it.mangaId] ?: 0 }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.SwapCalls,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تغيير المصدر")), fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختر المصدر لعرض قائمته الأصلية بالكامل، وعند السحب للتحديث تتحدث كل المصادر معاً.")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(sorted, key = { it.mangaId }) { member ->
                        val count = countsByMangaId[member.mangaId] ?: 0
                        val rankColor = rojRankColorForChapterCount(count, minCount, maxCount)
                        val isCurrent = member.mangaId == currentMangaId

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isCurrent) {
                                        Modifier.border(
                                            1.dp,
                                            rankColor.copy(alpha = 0.7f),
                                            RoundedCornerShape(12.dp),
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            ),
                            onClick = { onSelectMember(member) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(rankColor),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = member.sourceName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isCurrent) {
                                            Icon(
                                                imageVector = MaterialSymbols.Rounded.Check,
                                                contentDescription = null,
                                                tint = rankColor,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = ("$count" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل")),
                                        color = rankColor,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                if (!isCurrent) {
                                    IconButton(
                                        onClick = { onRemoveMember(member) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbols.Rounded.Close,
                                            contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إزالة من المزيج")),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Button(
                    onClick = onAddNewSource,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مصدر جديد")))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق"))) }
        },
    )
}

/**
 * Manual merge picker so users can link ANY work in their library even if its title differs
 * slightly across sources.
 */
@Composable
fun RojManualMergePickerDialog(
    currentMangaId: Long,
    currentSourceId: Long,
    currentSourceName: String,
    currentTitle: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var libraryWorks by remember { mutableStateOf<List<Pair<LibraryManga, String>>>(emptyList()) }

    LaunchedEffect(currentMangaId) {
        libraryWorks = withContext(Dispatchers.IO) {
            runCatching {
                val srcMgr = context.appGraph.sourceManager
                context.appGraph.getLibraryManga.await()
                    .filter { it.manga.id != currentMangaId }
                    .map { lm -> lm to srcMgr.getOrStub(lm.manga.source).name }
                    .sortedBy { it.first.manga.title.lowercase() }
            }.getOrDefault(emptyList())
        }
    }

    val filtered = remember(libraryWorks, query) {
        if (query.isBlank()) {
            libraryWorks.take(40)
        } else {
            libraryWorks.filter { (lm, srcName) ->
                lm.manga.title.contains(query, ignoreCase = true) ||
                    srcName.contains(query, ignoreCase = true)
            }.take(40)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.SwapCalls,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مصدر جديد للعمل")))
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ابحث بالاسم أو المصدر في مكتبتك..."))) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد أعمال مطابقة في المكتبة.")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filtered, key = { it.first.manga.id }) { (lm, srcName) ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                onClick = {
                                    RojMergedMangaStore.init(context)
                                    RojMergedMangaStore.mergeMembers(
                                        RojMergedMember(
                                            mangaId = currentMangaId,
                                            sourceId = currentSourceId,
                                            sourceName = currentSourceName,
                                            title = currentTitle,
                                        ),
                                        RojMergedMember(
                                            mangaId = lm.manga.id,
                                            sourceId = lm.manga.source,
                                            sourceName = srcName,
                                            title = lm.manga.title,
                                        ),
                                    )
                                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم ربط المصدر:") + " " + "$srcName"), Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                },
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(lm.manga.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = ("$srcName" + " · " + "${lm.totalChapters}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق"))) }
        },
    )
}
