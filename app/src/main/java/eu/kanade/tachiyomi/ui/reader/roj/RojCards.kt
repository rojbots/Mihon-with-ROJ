// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph

@Composable
fun SortControls(initial: Int, look: Int, scale: Int, finish: (Int, Int, Int) -> Unit) {
    var pos by remember { mutableIntStateOf(initial) }
    var shape by remember { mutableIntStateOf(look) }
    var size by remember { mutableIntStateOf(scale) }
    val close = { finish(initial, look, scale) }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Text(rojText("زر الفرز", "Sort button", "Bouton de tri", "Botón de orden"))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val positions = rojText(
                    "أعلى اليسار|أعلى اليمين|أسفل اليسار|أسفل اليمين",
                    "Top end|Top start|Bottom end|Bottom start",
                    "Haut fin|Haut début|Bas fin|Bas début",
                    "Arriba final|Arriba inicio|Abajo final|Abajo inicio",
                ).split('|')
                positions.chunked(2).forEachIndexed { row, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEachIndexed { i, label ->
                            val index = row * 2 + i
                            FilterChip(pos == index, { pos = index }, { Text(label) }, Modifier.weight(1f))
                        }
                    }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rojText(
                        "كبسولة|ممتلئ|رمز",
                        "Pill|Filled|Icon",
                        "Pilule|Plein|Icône",
                        "Píldora|Relleno|Icono",
                    ).split('|').forEachIndexed {
                            i,
                            label,
                        ->
                        FilterChip(shape == i, { shape = i }, { Text(label) })
                    }
                }
                Text(rojText("الحجم", "Size", "Taille", "Tamaño"))
                Slider(size.toFloat(), { size = it.toInt() }, valueRange = 0f..2f, steps = 1)
                TextButton({
                    pos = 0
                    shape = 0
                    size = 1
                }) { Text(RojUi.translate("إعادة ضبط")) }
            }
        },
        confirmButton = { TextButton({ finish(pos, shape, size) }) { Text(RojUi.translate("حفظ")) } },
        dismissButton = { TextButton(close) { Text(RojUi.translate("إلغاء")) } },
    )
}

private fun decode(s: String): Bitmap? = if (s.isBlank()) {
    null
} else {
    runCatching {
        val bytes = Base64.decode(s, Base64.NO_WRAP)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth in 1..720 && opts.outHeight in 1..240) {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
            )
        } else {
            null
        }
    }.getOrNull()
}

@Composable
fun RojPresetCard(p: RojFilterPreset) {
    val bitmap = remember(p.cover) { decode(p.cover) }
    Box(
        Modifier.width(
            162.dp,
        ).height(46.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (HasWall("badge." + p.id)) {
            RojBackdrop("badge." + p.id, Modifier.matchParentSize())
        } else if (bitmap !=
            null
        ) {
            Image(
                bitmap.asImageBitmap(),
                p.name.ifBlank {
                    RojUi.translate("الكل")
                },
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = p.opacity,
            )
        }
        if (p.name.isNotBlank()) {
            Text(
                p.name,
                Modifier.background(
                    androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.58f),
                    RoundedCornerShape(7.dp),
                ).padding(horizontal = 6.dp, vertical = 2.dp),
                color = androidx.compose.ui.graphics.Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun RojPresetEditor(
    src: String,
    card: RojFilterPreset?,
    filters: FilterList,
    close: () -> Unit,
    done: (RojFilterPreset?) -> Unit,
) {
    val context = LocalContext.current
    val initialPanel = wall("preset." + card?.id)
    val initialCover = wall("badge." + card?.id)
    val panel = remember(card?.id) { mutableStateOf(initialPanel) }
    val cover = remember(card?.id) { mutableStateOf(initialCover) }
    var oldCover by remember { mutableStateOf(card?.cover.orEmpty()) }
    var name by remember { mutableStateOf(card?.name.orEmpty()) }
    var replace by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!loading) close() },
        title = { Text(if (card == null) "حفظ الفلتر" else "تعديل الفلتر") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("اسم الفلتر") }, singleLine = true)
                WallButton("badge." + card?.id, "غلاف بطاقة الفلتر", cover, onSave = { oldCover = "" })
                if (oldCover.isNotEmpty() && card != null) {
                    RojPresetCard(card)
                    TextButton({ oldCover = "" }) { Text("إزالة الغلاف السابق") }
                }
                WallButton("preset." + card?.id, "خلفية اللوحة عند تطبيق الفلتر", panel)
                if (card != null) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(replace, { replace = it })
                        Text("استبدال الشروط المحفوظة بالشروط الحالية")
                    }
                    TextButton({
                        if (remove) {
                            RojFilterPresetStore.deletePreset(src, card.id)
                            persistWall(context, "preset." + card.id, Wall())
                            persistWall(context, "badge." + card.id, Wall())
                            done(null)
                        } else {
                            remove = true
                        }
                    }, enabled = !loading) {
                        Text(if (remove) "تأكيد الحذف" else "حذف الفلتر", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (failed) Text("تعذّر حفظ الفلتر", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                loading = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            RojFilterPresetStore.putCard(
                                src,
                                card,
                                name,
                                oldCover,
                                card?.opacity ?: .85f,
                                filters,
                                replace,
                            )
                        }
                    }
                    loading = false
                    result.onSuccess {
                        persistWall(context, "preset." + it.id, panel.value)
                        persistWall(context, "badge." + it.id, cover.value)
                        done(it)
                    }.onFailure { failed = true }
                }
            }, enabled = !loading && (name.isNotBlank() || oldCover.isNotBlank() || cover.value.uri.isNotEmpty())) {
                Text(RojUi.translate("حفظ"))
            }
        },
        dismissButton = { TextButton(close, enabled = !loading) { Text(RojUi.translate("إلغاء")) } },
    )
}

@Composable
fun RojPresetImport(src: String, filters: FilterList, close: () -> Unit, done: (RojFilterPreset) -> Unit) {
    val all by RojFilterPresetStore.presetsBySource.collectAsState()
    val context = LocalContext.current
    val names by produceState<Map<String, String>>(emptyMap()) {
        value = withContext(Dispatchers.IO) {
            context.appGraph.sourceManager.getOnlineSources().associate {
                RojFilterPresetStore.sourceKey(it.id, it.name) to it.name + " (" + it.lang + ")"
            }
        }
    }
    val cards = all.filterKeys { it != src }.values.flatten()
    var move by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Text(rojText("نقل الفلاتر", "Import filters", "Importer des filtres", "Importar filtros"))
        },
        text = {
            Column {
                Text(
                    rojText(
                        "العدد يبيّن الخيارات المتوافقة. النقل الكامل فقط يحذف الأصل.",
                        "Matching options shown. Move requires a full match.",
                        "Le déplacement exige une correspondance complète.",
                        "Mover requiere compatibilidad total.",
                    ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(move, { move = it })
                    Text(rojText("نقل بدل النسخ", "Move instead of copy", "Déplacer", "Mover en vez de copiar"))
                }
                if (cards.isEmpty()) {
                    Text(
                        rojText(
                            "لا فلاتر في مصادر أخرى",
                            "No other presets",
                            "Aucun autre filtre",
                            "Sin otros filtros",
                        ),
                    )
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(cards) { card ->
                        val match = remember(card, filters) { RojFilterPresetStore.compatible(card, filters) }
                        Text(names[card.sourceKey] ?: card.sourceKey, style = MaterialTheme.typography.labelSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RojPresetCard(card)
                            TextButton(onClick = {
                                RojFilterPresetStore.applyToFilters(filters, match)
                                val saved = RojFilterPresetStore.putCard(
                                    src,
                                    null,
                                    card.name,
                                    card.cover,
                                    card.opacity,
                                    filters,
                                    true,
                                )
                                for (prefix in listOf("badge.", "preset.")) {
                                    persistWall(context, prefix + saved.id, readWall(context, prefix + card.id))
                                    if (move) persistWall(context, prefix + card.id, Wall())
                                }
                                if (move) RojFilterPresetStore.deletePreset(card.sourceKey, card.id)
                                done(saved)
                            }, enabled = match.isNotEmpty() && (!move || match.size == card.values.size)) {
                                Text(match.size.toString() + "/" + card.values.size + " ↗")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(RojUi.translate("إلغاء")) } },
    )
}
