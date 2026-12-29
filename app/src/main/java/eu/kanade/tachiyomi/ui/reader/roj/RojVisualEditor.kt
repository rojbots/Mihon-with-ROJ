// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

private data class Detail(val bitmap: Bitmap, val area: Rect)

@Suppress("DEPRECATION")
private fun detail(bytes: ByteArray, b: RojBubbleState): Detail {
    val decoder = requireNotNull(BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false))
    try {
        val box = RectF(b.bounds).apply { union(b.displayBounds) }
        val pad = max(184f, max(box.width(), box.height()) * 0.48f)
        box.inset(-pad, -pad)
        val crop = Rect().also { box.roundOut(it) }
        check(crop.intersect(0,0,decoder.width,decoder.height))
        return Detail(requireNotNull(decoder.decodeRegion(crop, null)), crop)
    } finally { decoder.recycle() }
}

private fun RojBubbleState.localized(area: Rect): RojBubbleState {
    fun local(r: RectF) = RectF(r).apply { offset(-area.left.toFloat(), -area.top.toFloat()) }
    val marks = paintMarks.split(';').mapNotNull { item ->
        val m = item.split(',')
        if (m.size != 4) null else listOf(m[0], (m[1].toFloat()-area.left), (m[2].toFloat()-area.top), m[3]).joinToString(",")
    }.joinToString(";")
    return copy(bounds = local(bounds), displayBounds = local(displayBounds), lineRects = lineRects.map { local(it) },
        paintMarks = marks, isTranslated = true)
}

@Composable
fun RojVisualEditor(pageKey: String, initial: RojBubbleState, bytes: ByteArray, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(initial) }
    var source by remember { mutableStateOf<Detail?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var original by remember { mutableStateOf(false) }
    var maskView by remember { mutableStateOf(false) }
    var alternative by remember { mutableStateOf("") }
    var picker by remember { mutableStateOf<Int?>(null) }
    var showOptions by remember { mutableStateOf(false) }
    var showLayers by remember { mutableStateOf(false) }
    val storage = remember { context.getSharedPreferences("roj_editor_drafts", android.content.Context.MODE_PRIVATE) }
    val draftKey = pageKey + "_" + initial.id
    val canPersist = RojTranslatorPreferences.config.value.cacheRetention == RojCacheRetention.FOREVER ||
        RojTranslatorPreferences.config.value.cacheRetention.ttlMs > 0
    var recovered by remember {
        mutableStateOf(if (!canPersist) null else runCatching {
            val json = org.json.JSONObject(storage.getString(draftKey, "") ?: "")
            RojBubbleState.fromJson(json).takeIf { it.updatedAt == initial.updatedAt && it.bounds == initial.bounds }
        }.getOrNull())
    }
    LaunchedEffect(draft) {
        if (draft != initial && canPersist) {
            delay(500)
            storage.edit().putString(draftKey, draft.toJson().toString()).apply()
        }
    }
    fun discard() { storage.edit().remove(draftKey).apply(); close() }
    var tool by remember { mutableStateOf("move") }
    var radius by remember { mutableFloatStateOf(6f) }
    val undo = remember { mutableStateListOf<RojBubbleState>() }
    val redo = remember { mutableStateListOf<RojBubbleState>() }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun before() {
        if (undo.lastOrNull() != draft) undo.add(draft)
        if (undo.size > 60) undo.removeAt(0)
        redo.clear()
    }
    fun change(next: RojBubbleState) { before(); draft = next }
    LaunchedEffect(bytes) {
        source = withContext(Dispatchers.IO) { runCatching { detail(bytes, initial) }.getOrNull() }
        if (source == null) message = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّرت قراءة المنطقة"))
    }
    LaunchedEffect(draft, source, maskView) {
        val img = source ?: return@LaunchedEffect
        delay(115)
        val snapshot = draft.localized(img.area)
        preview = withContext(Dispatchers.Default) {
            runCatching {
                if (maskView) {
                    val copy = img.bitmap.copy(Bitmap.Config.ARGB_8888, true)
                    val analysis = RojRestorationEngine.classifyBitmapBackground(img.bitmap, snapshot.bounds)
                    val quality = RojTranslatorPreferences.config.value.cleaningQuality
                    val mask = RojInkMask.build(img.bitmap, snapshot.lineRects.ifEmpty { listOf(snapshot.bounds) },
                        analysis.dominantColor, null, quality)
                    if (mask != null) {
                        val pixels = IntArray(mask.width * mask.height)
                        copy.getPixels(pixels,0,mask.width,mask.left,mask.top,mask.width,mask.height)
                        for (i in pixels.indices) if (mask.contains(mask.left+i%mask.width,mask.top+i/mask.width)) pixels[i] = 0xffe23457.toInt()
                        copy.setPixels(pixels,0,mask.width,mask.left,mask.top,mask.width,mask.height)
                    }
                    copy
                } else RojBubbleRenderer.bakePage(context, img.bitmap, listOf(snapshot), preview = true)
            }.getOrNull()
        }
        if (preview == null) message = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّرت المعاينة"))
    }
    Dialog(onDismissRequest = { if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.98f).fillMaxHeight(0.94f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !busy, onClick = { discard() }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
                    TextButton(enabled = undo.isNotEmpty(), onClick = { redo.add(draft); draft = undo.removeAt(undo.lastIndex) }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تراجع"))) }
                    TextButton(enabled = redo.isNotEmpty(), onClick = { undo.add(draft); draft = redo.removeAt(redo.lastIndex) }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة"))) }
                    Button(enabled = !busy && (draft.cleanOnly || draft.translatedText.isNotBlank()), onClick = {
                        val snapshot = draft
                        busy = true
                        scope.launch {
                            val ok = runCatching {
                                withContext(Dispatchers.IO) {
                                    val bmp = requireNotNull(RojPageTranslationManager.decodeBitmapSafe(bytes))
                                    try { RojPageTranslationManager.updateBubbleFull(context, pageKey, bmp, snapshot) }
                                    finally { bmp.recycle() }
                                }
                            }.getOrDefault(false)
                            busy = false
                            if (ok) discard() else message = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لم يتم الحفظ. التعديل ما زال هنا"))
                        }
                    }) { Text(if (busy) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ…")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ"))) }
                }
                recovered?.let { saved ->
                    TextButton(onClick = { change(saved); recovered = null }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استعادة مسودة غير محفوظة"))) }
                }
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                val img = source
                if (img != null) {
                    val shown = if (original) img.bitmap else preview ?: img.bitmap
                    Box(Modifier.fillMaxWidth().weight(0.42f).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Image(shown.asImageBitmap(), (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("معاينة الفقاعة")), contentScale = ContentScale.FillBounds,
                            modifier = Modifier.aspectRatio(img.area.width().toFloat()/img.area.height())
                                .pointerInput(tool, radius, original) {
                                    if (original) return@pointerInput
                                    detectDragGestures(onDragStart = { before() }) { pointer, delta ->
                                        pointer.consume()
                                        val sx = img.area.width().toFloat()/size.width
                                        val sy = img.area.height().toFloat()/size.height
                                        if (tool == "move") draft = draft.copy(
                                            offsetX = draft.offsetX + delta.x*sx, offsetY = draft.offsetY + delta.y*sy)
                                        else if (tool == "sample") {
                                            picker = img.bitmap.getPixel((pointer.position.x * sx).toInt().coerceIn(0,img.bitmap.width-1),
                                                (pointer.position.y * sy).toInt().coerceIn(0,img.bitmap.height-1))
                                        } else {
                                            val marks = StringBuilder(draft.paintMarks)
                                            val steps = (delta.getDistance()*sx/radius).toInt().coerceIn(1,40)
                                            for (i in 1..steps) {
                                                val pos = pointer.position - delta * (1f-i.toFloat()/steps)
                                                marks.append(if (tool == "paint") (picker ?: -1).toString() else tool).append(',').append((img.area.left+pos.x*sx).toInt())
                                                    .append(',').append((img.area.top+pos.y*sy).toInt()).append(',').append(radius.toInt()).append(';')
                                            }
                                            draft = draft.copy(paintMarks = marks.toString())
                                        }
                                    }
                                })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = original, onClick = { original = !original }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الأصل"))) })
                    FilterChip(selected = maskView, onClick = { maskView = !maskView; original = false }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قناع أولي"))) })
                    listOf("move" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحريك")), "erase" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فرشاة محو")), "restore" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استعادة الرسم")), "sample" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قطّارة")), "paint" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلوين"))).forEach { (id, name) ->
                        FilterChip(selected = tool == id, onClick = { tool = id; original = false; maskView = false }, label = { Text(name) })
                    }
                }
                Column(Modifier.weight(0.58f).verticalScroll(rememberScrollState())) {
                    if (tool == "sample" || tool == "paint") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(24.dp).background(androidx.compose.ui.graphics.Color(picker ?: -1)))
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اسحب القطّارة ثم استخدم التلوين")))
                        }
                    }
                    if (tool != "move") {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نصف قطر الفرشاة") + " ") + radius.toInt())
                        Slider(value = radius, onValueChange = { radius = it }, valueRange = 1f..48f)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(draft.cleanOnly, { change(draft.copy(cleanOnly = !draft.cleanOnly)) }, { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تبييض فقط"))) })
                        FilterChip(draft.locked, { change(draft.copy(locked = !draft.locked)) }, { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قفل الترجمة"))) })
                        TextButton(onClick = { change(initial) }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة ضبط"))) }
                    }
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استعادة الخلفية")))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قناع الحروف")), 50 to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دقيق")), 100 to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")), 160 to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("موسّع"))).forEach { (scale,label) ->
                            FilterChip(draft.repairScale == scale, { change(draft.copy(repairScale = scale)) }, { Text(label) })
                        }
                    }
                    OutlinedTextField(value = draft.translatedText, onValueChange = { change(draft.copy(translatedText = it, cleanOnly = false)) },
                        modifier = Modifier.fillMaxWidth(), label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة"))) })
                    OutlinedTextField(value = draft.originalText, onValueChange = { change(draft.copy(originalText = it)) },
                        modifier = Modifier.fillMaxWidth(), label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصحيح النص الأصلي"))) })
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("←" to (-1f to 0f), "→" to (1f to 0f), "↑" to (0f to -1f), "↓" to (0f to 1f)).forEach { (label, step) ->
                            TextButton(onClick = { change(draft.copy(offsetX = draft.offsetX+step.first, offsetY = draft.offsetY+step.second)) }) { Text(label) }
                        }
                    }
                    TextButton(onClick = { showOptions = !showOptions }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اقتراح بديل عبر AI · يبقى النص الحالي حتى الاعتماد"))) }
                    if (showOptions) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            listOf((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دقيق")) to "precise, preserve details", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("طبيعي")) to "idiomatic dialogue", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أدبي")) to "literary and fluent").forEach { (name, style) ->
                                TextButton(enabled = !busy && draft.originalText.isNotBlank(), onClick = {
                                    busy = true
                                    message = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري طلب اقتراح…"))
                                    scope.launch {
                                        val result = runCatching { RojPageTranslationManager.suggest(context, pageKey, draft, style) }
                                        alternative = result.getOrDefault("")
                                        message = if (result.isFailure) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّر الاقتراح. تحقق من إعدادات AI")) else ""
                                        busy = false
                                    }
                                }) { Text(name) }
                            }
                        }
                        if (alternative.isNotBlank()) {
                            Text(alternative)
                            TextButton(onClick = { change(draft.copy(translatedText = alternative, cleanOnly = false)); alternative = "" }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اعتماد البديل"))) }
                        }
                    }
                    TextButton(onClick = { showLayers = !showLayers }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تنسيق النص والخلفية"))) }
                    if (showLayers) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            listOf((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")) to null, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عريض")) to "BOLD", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عادي")) to "REGULAR", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مائل")) to "ITALIC", (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صراخ")) to "SHOUT").forEach { (label, id) ->
                                TextButton(onClick = { change(draft.copy(customFontStyle = id)) }) { Text(label) }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick = { change(draft.copy(customTextColor = picker, customBgColor = null)) }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لون القطّارة للنص"))) }
                            TextButton(onClick = { change(draft.copy(customBgColor = picker)) }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لون القطّارة للخلفية"))) }
                            TextButton(onClick = { change(draft.copy(customTextColor = null, customBgColor = null)) }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ألوان تلقائية"))) }
                        }
                    }
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حجم الخط ·") + " ") + (draft.customFontScale*100).toInt() + "%")
                    Slider(draft.customFontScale, { change(draft.copy(customFontScale = it)) }, valueRange = 0.6f..1.8f)
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دوران ·") + " ") + draft.rotation.toInt() + "°")
                    Slider(draft.rotation, { change(draft.copy(rotation = it)) }, valueRange = -180f..180f)
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض الكتابة")))
                    Slider(draft.widthScale, { change(draft.copy(widthScale = it)) }, valueRange = 0.5f..2f)
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ارتفاع الكتابة")))
                    Slider(draft.heightScale, { change(draft.copy(heightScale = it)) }, valueRange = 0.5f..2f)
                }
            }
        }
    }
}
