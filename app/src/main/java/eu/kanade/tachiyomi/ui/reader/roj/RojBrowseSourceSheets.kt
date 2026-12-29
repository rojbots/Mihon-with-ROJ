// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RojSourceQuickItem(
    val mangaId: Long,
    val title: String,
    val subtitle: String,
    val badge: String = "",
)

/**
 * ROJ v8.0.0 — Browse Source Quick Sheets:
 * 1. «آخر ما شاهدته» (Recently read manga strictly from this specific source, newest first).
 * 2. «مكتبتي هنا» (Library favorites strictly from this specific source with unread chapter counts).
 */
@Composable
fun RojSourceHistoryOrLibraryDialog(
    sourceId: Long,
    sourceName: String,
    showLibraryMode: Boolean,
    onOpenManga: (mangaId: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var itemsList by remember { mutableStateOf<List<RojSourceQuickItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(sourceId, showLibraryMode) {
        loaded = false
        itemsList = withContext(Dispatchers.IO) {
            if (showLibraryMode) {
                val lib = runCatching { Injekt.get<GetLibraryManga>().await() }.getOrDefault(emptyList())
                lib.filter { it.manga.source == sourceId }
                    .sortedByDescending { it.unreadCount }
                    .map { lm ->
                        RojSourceQuickItem(
                            mangaId = lm.manga.id,
                            title = lm.manga.title,
                            subtitle = if (lm.totalChapters > 0) ("${lm.totalChapters}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل")) else sourceName,
                            badge = if (lm.unreadCount > 0) ("${lm.unreadCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("غير مقروء")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مكتمل ✓")),
                        )
                    }
            } else {
                val history = runCatching { Injekt.get<GetHistory>().subscribe("").first() }.getOrDefault(emptyList())
                val getManga = runCatching { Injekt.get<GetManga>() }.getOrNull() ?: return@withContext emptyList()
                val fmt = SimpleDateFormat("yyyy/MM/dd · HH:mm", Locale.US)
                val seen = HashSet<Long>()
                buildList {
                    for (h in history) {
                        if (!seen.add(h.mangaId)) continue
                        val m = runCatching { getManga.await(h.mangaId) }.getOrNull() ?: continue
                        if (m.source != sourceId) continue
                        val dateStr = h.readAt?.let { fmt.format(Date(it.toEpochMilliseconds())) }.orEmpty()
                        add(
                            RojSourceQuickItem(
                                mangaId = m.id,
                                title = m.title,
                                subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الفصل") + " " + "${h.chapterNumber.toInt().takeIf { h.chapterNumber % 1.0 == 0.0 } ?: h.chapterNumber}") +
                                    if (dateStr.isNotBlank()) " · $dateStr" else "",
                            ),
                        )
                        if (size >= 60) break
                    }
                }
            }
        }
        loaded = true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = if (showLibraryMode) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مكتبتي في") + " " + "$sourceName") else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("آخر ما شاهدته في") + " " + "$sourceName"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Text(
                    text = if (loaded) ("${itemsList.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عمل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري التحميل...")),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            if (!loaded) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري قراءة السجل المحلي...")), style = MaterialTheme.typography.bodySmall)
            } else if (itemsList.isEmpty()) {
                Text(
                    text = if (showLibraryMode) {
                        (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد أعمال مضافة لمكتبتك من هذا المصدر بعد."))
                    } else {
                        (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم تشاهد أي عمل من هذا المصدر بعد."))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(itemsList, key = { it.mangaId }) { item ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    onOpenManga(item.mangaId)
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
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
                                        text = item.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.subtitle,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (item.badge.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = item.badge,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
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
