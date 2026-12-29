// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.harf.translation.TranslationConfig
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Delete

/**
 * In-Reader Quick Glossary Bottom Sheet:
 * Add or remove character names & terms instantly without leaving the chapter.
 * Supports scoping to: This Manga Only, Active Genre/Mode (Murim, Adult/Hentai, Manhwa, etc.), or Global.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RojQuickGlossarySheet(
    mangaId: Long?,
    mangaTitle: String?,
    prefillSource: String = "",
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val allEntries by RojGlossaryStore.entries.collectAsState()
    val currentGenre = remember { TranslationConfig.workGenre() }

    var source by remember(prefillSource) { mutableStateOf(prefillSource) }
    var target by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) { RojGlossaryStore.init(context) }
    var scopeType by remember { mutableStateOf(RojGlossaryScopeType.GLOBAL) }
    var selectedGenre by remember { mutableStateOf(currentGenre) }

    val activeForCurrent = remember(allEntries, mangaId, currentGenre) {
        RojGlossaryStore.resolveFor(allEntries, mangaId, currentGenre)
    }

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
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المسرد السريع (أثناء القراءة)")),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (!mangaTitle.isNullOrBlank()) {
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المانغا الحالية:") + " " + "$mangaTitle"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            OutlinedTextField(
                value = source,
                onValueChange = { source = it },
                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكلمة أو الاسم الأصلي (مثل Qi / Isagi)"))) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = target,
                onValueChange = { target = it },
                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة المعتمدة (مثل تشي / إيساغي)"))) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نطاق تطبيق هذا المصطلح")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mangaId != null) {
                    FilterChip(
                        selected = scopeType == RojGlossaryScopeType.MANGA,
                        onClick = { scopeType = RojGlossaryScopeType.MANGA },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هذه المانغا فقط"))) },
                    )
                }
                FilterChip(
                    selected = scopeType == RojGlossaryScopeType.GENRE,
                    onClick = { scopeType = RojGlossaryScopeType.GENRE },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حسب التصنيف/الوضع"))) },
                )
                FilterChip(
                    selected = scopeType == RojGlossaryScopeType.GLOBAL,
                    onClick = { scopeType = RojGlossaryScopeType.GLOBAL },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عام للجميع"))) },
                )
            }

            if (scopeType == RojGlossaryScopeType.GENRE) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RojGlossaryStore.GENRE_SCOPES.forEach { (id, label) ->
                        FilterChip(
                            selected = selectedGenre == id,
                            onClick = { selectedGenre = id },
                            label = { Text(label) },
                        )
                    }
                }
            }

            Button(
                enabled = source.isNotBlank() && target.isNotBlank(),
                onClick = {
                    val (scopeVal, scopeLbl) = when (scopeType) {
                        RojGlossaryScopeType.GLOBAL -> "*" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عام"))
                        RojGlossaryScopeType.GENRE -> {
                            val lbl = RojGlossaryStore.GENRE_SCOPES.firstOrNull { it.first == selectedGenre }?.second ?: selectedGenre
                            selectedGenre to lbl
                        }
                        RojGlossaryScopeType.MANGA -> {
                            (mangaId?.toString() ?: "*") to (mangaTitle?.take(24) ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المانغا الحالية")))
                        }
                    }
                    RojGlossaryStore.add(
                        RojGlossaryEntry(
                            source = source.trim(),
                            target = target.trim(),
                            scopeType = scopeType,
                            scopeValue = scopeVal,
                            scopeLabel = scopeLbl,
                        ),
                    )
                    RojGlossaryStore.syncActiveToEngine(mangaId, currentGenre)
                    source = ""
                    target = ""
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت إضافة المصطلح للمسرد فوراً")), Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ في المسرد")))
            }

            HorizontalDivider()
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصطلحات النشطة الآن (") + "${activeForCurrent.size}" + ")"),
                style = MaterialTheme.typography.labelLarge,
            )
            if (activeForCurrent.isEmpty()) {
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد مصطلحات نشطة لهذه المانغا بعد.")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                activeForCurrent.take(15).forEach { entry ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${entry.source} → ${entry.target}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "${entry.scopeType.labelAr} · ${entry.scopeLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            RojGlossaryStore.delete(entry.id)
                            RojGlossaryStore.syncActiveToEngine(mangaId, currentGenre)
                        }) {
                            Icon(MaterialSymbols.Rounded.Delete, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
