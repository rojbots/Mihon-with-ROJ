// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Palette

@Composable internal fun WallButton(
    id: String,
    label: String,
    pending: MutableState<Wall>? = null,
    iconOnly: Boolean = false,
    legacy: Wall? = null,
    onSave: ((Wall) -> Unit)? = null,
) {
    var open by remember(id) { mutableStateOf(false) }
    if (iconOnly) {
        IconButton(onClick = { open = true }) {
            Icon(MaterialSymbols.Rounded.Palette, label)
        }
    } else {
        TextButton(onClick = { open = true }) {
            Icon(MaterialSymbols.Rounded.Palette, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label)
        }
    }
    if (open) WallEditor(id, label, { open = false }, pending, legacy, onSave)
}

@Composable internal fun WallEditor(
    id: String,
    label: String,
    close: () -> Unit,
    pending: MutableState<Wall>? = null,
    legacy: Wall? = null,
    onSave: ((Wall) -> Unit)? = null,
) {
    val context = LocalContext.current
    val current = pending?.value ?: wall(id).takeIf { it.uri.isNotEmpty() } ?: legacy ?: Wall()
    var draft by remember(id) { mutableStateOf(current) }
    var keepMedia by remember(id) { mutableStateOf(current.template != null && current.media) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var ratio by remember(draft.uri) { mutableFloatStateOf(0f) }
    val card = isWallCard(id)
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val measured = measuredWall(id)
    val bounds = with(density) {
        when {
            id.startsWith("cover.") -> IntSize(140.dp.roundToPx(), 70.dp.roundToPx())
            id.startsWith("badge.") -> IntSize(162.dp.roundToPx(), 46.dp.roundToPx())
            measured != null -> measured
            id.startsWith("feed.card.") -> IntSize(
                (config.screenWidthDp - 24).coerceAtLeast(1).dp.roundToPx(), 72.dp.roundToPx(),
            )
            card -> IntSize(config.screenWidthDp.dp.roundToPx(), 56.dp.roundToPx())
            else -> IntSize(config.screenWidthDp.dp.roundToPx(), config.screenHeightDp.dp.roundToPx())
        }
    }
    val aspect = bounds.width.toFloat() / bounds.height.coerceAtLeast(1)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                require(uri.scheme == "content")
                val type = context.contentResolver.getType(uri).orEmpty()
                require(type.startsWith("video/") || type.startsWith("image/"))
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                draft =
                    Wall(
                        uri.toString(),
                        video = type.startsWith("video/"),
                        opacity = if (card) .8f else .45f,
                        frame = draft.frame,
                        template = draft.design,
                    )
                keepMedia = draft.template != null
                error = null
            }.onFailure { error = rojLabel("تعذّر فتح الملف. اختر صورة أو فيديو محفوظًا على الجهاز.") }
        }
    }
    fun save() {
        if (pending != null) pending.value = draft else persistWall(context, id, draft)
        onSave?.invoke(draft)
        close()
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                val shape = RoundedCornerShape(if (card) 12.dp else 3.dp)
                BoxWithConstraints(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val previewWidth = minOf(maxWidth, config.screenHeightDp.dp * .31f * aspect)
                    Box(
                        Modifier.width(previewWidth).aspectRatio(aspect).clip(shape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                            .pointerInput(draft.uri, aspect, ratio) {
                                detectTransformGestures { pivot, pan, scale, _ ->
                                    val dx = pan.x / size.width
                                    val dy = pan.y / size.height
                                    if (draft.media) {
                                        draft =
                                            draft.transform(
                                                aspect,
                                                ratio,
                                                scale,
                                                dx,
                                                dy,
                                                pivot.x / size.width - .5f,
                                                pivot.y / size.height - .5f,
                                            )
                                    } else if (draft.illustration != null) {
                                        draft = draft.copy(
                                            x = (draft.x + dx).coerceIn(-.48f, .48f),
                                            y = (draft.y + dy).coerceIn(-.6f, .4f),
                                            zoom = (draft.zoom * scale).coerceIn(.5f, 3f),
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (draft.uri.isEmpty()) {
                            Text(rojLabel("معاينة"), style = MaterialTheme.typography.labelMedium)
                        } else {
                            WallContent(draft, card, Modifier.matchParentSize(), { ratio = it }, {
                                error =
                                    rojLabel("تعذّر عرض الملف")
                            })
                        }
                    }
                }
                val estimate = measured == null && !id.startsWith("cover.") && !id.startsWith("badge.")
                Text(
                    "‎${bounds.width} × ${bounds.height} px" + if (estimate) (" " + rojLabel("· تقريبي")) else "",
                    style = MaterialTheme.typography.labelSmall,
                )
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    OutlinedButton({ pick.launch(arrayOf("image/*", "video/*")) }, Modifier.fillMaxWidth()) {
                        Text(rojLabel("صورة أو GIF أو فيديو"))
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(rojLabel("قوالب روج"), style = MaterialTheme.typography.titleSmall)
                    if (draft.media) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(keepMedia, { keepMedia = true }, label = { Text(rojLabel("مع وسائطي")) })
                            FilterChip(!keepMedia, { keepMedia = false }, label = { Text(rojLabel("مع الشخصية")) })
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        artNames.forEachIndexed { index, name ->
                            val style = Wall("art:$index", opacity = if (card) .87f else .55f, frame = index + 1)
                            Column(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                    .border(
                                        if (draft.design == index) 2.dp else 1.dp,
                                        if (draft.design ==
                                            index
                                        ) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                        MaterialTheme.shapes.medium,
                                    )
                                    .clickable {
                                        draft = if (draft.media && keepMedia) {
                                            draft.copy(template = index, frame = index + 1)
                                        } else {
                                            style.copy(alternate = draft.alternate)
                                        }
                                        error = null
                                    }.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                IllustratedWall(
                                    style.copy(opacity = 1f, y = .43f, zoom = 1.93f, alternate = draft.alternate),
                                    false,
                                    Modifier.fillMaxWidth().height(74.dp).clip(MaterialTheme.shapes.small),
                                )
                                Text(name, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (draft.design != null) {
                        WallDesign(draft) {
                            Row(
                                Modifier.fillMaxWidth().height(56.dp).wallCard().padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                WallIcon(0, rojLabel("بحث")) {}
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        rojLabel("الأحدث"),
                                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                WallIcon(1, rojLabel("قراءة")) {}
                                WallIcon(2, rojLabel("المفضلة")) {}
                            }
                        }
                        if (draft.illustration != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!draft.alternate, {
                                    draft = draft.copy(alternate = false)
                                }, label = { Text(rojLabel("جانبية")) })
                                FilterChip(draft.alternate, {
                                    draft = draft.copy(alternate = true)
                                }, label = { Text(rojLabel("أمامية")) })
                            }
                        } else {
                            TextButton({
                                draft = draft.copy(template = null, frame = 0)
                            }) { Text(rojLabel("الاحتفاظ بالوسائط دون القالب")) }
                        }
                    }
                    if (draft.uri.isNotEmpty()) {
                        if (draft.media || draft.illustration != null) {
                            Text(rojLabel("اسحب داخل الإطار وقرّب بإصبعين"), style = MaterialTheme.typography.bodySmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(rojLabel("التكبير"), style = MaterialTheme.typography.labelLarge)
                                Slider(draft.zoom, {
                                    draft =
                                        if (draft.media) {
                                            draft.transform(
                                                aspect,
                                                ratio,
                                                it / draft.zoom,
                                            )
                                        } else {
                                            draft.copy(zoom = it)
                                        }
                                }, Modifier.weight(1f), valueRange = if (draft.media) 1f..6f else .5f..3f)
                                TextButton({ draft = draft.copy(x = 0f, y = 0f, zoom = 1f) }) { Text(rojLabel("توسيط")) }
                            }
                        }
                        if (draft.media) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(rojLabel("ملء الإطار"), rojLabel("احتواء الملف")).forEachIndexed { index, text ->
                                    FilterChip(draft.fit == (index == 1), {
                                        draft = draft.copy(fit = index == 1, x = 0f, y = 0f, zoom = 1f)
                                    }, { Text(text) })
                                }
                            }
                        }
                        var frames by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton({
                                frames = true
                            }, Modifier.fillMaxWidth()) { Text((rojLabel("الإطار ·") + " ") + frameNames[draft.frame] + " ▾") }
                            DropdownMenu(frames, { frames = false }) {
                                frameNames.forEachIndexed { i, name ->
                                    DropdownMenuItem(text = { Text(name) }, onClick = {
                                        draft = draft.copy(frame = i)
                                        frames =
                                            false
                                    })
                                }
                            }
                        }
                        Text(rojLabel("الوضوح") + "  ${(draft.opacity * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                        Slider(draft.opacity, { draft = draft.copy(opacity = it) }, valueRange = .05f..1f)
                        Text(rojLabel("التعتيم") + "  ${(draft.dim * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                        Slider(draft.dim, { draft = draft.copy(dim = it) }, valueRange = 0f..0.85f)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (draft.uri.isNotBlank()) {
                        TextButton({
                            draft = Wall()
                            error = null
                        }) {
                            Text(rojLabel("إزالة"), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(close) { Text(rojLabel("إلغاء")) }
                    Button(::save, enabled = error == null && (!draft.media || ratio > 0f)) {
                        Text(if (pending == null) rojLabel("حفظ") else rojLabel("تطبيق"))
                    }
                }
            }
        }
    }
}
