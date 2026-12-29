// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import eu.kanade.tachiyomi.ui.reader.roj.wallCard
import eu.kanade.tachiyomi.ui.reader.roj.LocalWallDesign
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.reader.roj.Wall
import eu.kanade.tachiyomi.ui.reader.roj.WallButton
import eu.kanade.tachiyomi.ui.reader.roj.WallEditor
import eu.kanade.tachiyomi.ui.reader.roj.persistWall
import mihon.icons.materialsymbols.rounded.MoreVert

@Composable internal fun Line(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable internal fun Pick(name: String, on: Boolean = false, click: () -> Unit) {
    FilterChip(
        selected = on, onClick = click, label = { Text(name, maxLines = 1) },
        shape = if (LocalWallDesign.current == null) androidx.compose.material3.FilterChipDefaults.shape else MaterialTheme.shapes.small,
    )
}

@Composable internal fun Field(
    name: String,
    value: String,
    secret: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(),
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        { change(it.take(512)) },
        singleLine = true,
        label = { Text(name, maxLines = 1) },
        modifier = modifier.padding(horizontal = 12.dp, vertical = 3.dp),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(15.dp),
    )
}

@Composable internal fun Title(s: String) {
    Text(
        s,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 5.dp),
    )
}

@Composable internal fun Note(s: String) {
    Text(
        s,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
    )
}

@Composable internal fun Setting(title: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(on, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = change)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable internal fun Sources(v: GalleryState, browse: () -> Unit) {
    val f = v.filter
    var sourceText by remember { mutableStateOf("") }
    var editCard by remember { mutableStateOf<Feed?>(null) }
    editCard?.let { feed -> WallEditor("feed.card." + feed.name, (rojLabel("بطاقة") + " ") + feed.title, { editCard = null }) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Title(rojLabel("مصادر البحث"))
        Note(rojLabel("اضغط اسم المصدر لفتحه مباشرة، أو حدّد المربعات للبحث المشترك."))
        Line {
            Pick(rojLabel("تحديد الكل")) {
                v.filter =
                    f.copy(feeds = v.shelf.visible(v.hide).filterNot { it == Feed.LOCAL || it == Feed.PIN }.toSet())
            }
            Pick(rojLabel("إلغاء الكل")) { v.filter = f.copy(feeds = emptySet()) }
            Button(enabled = v.shelf.selected(f, v.hide).isNotEmpty(), onClick = {
                if (sourceText.isNotBlank()) v.filter = v.filter.copy(text = sourceText)
                browse()
            }) { Text((rojLabel("بحث مشترك ·") + " ") + v.shelf.selected(f, v.hide).size) }
        }
        Field(rojLabel("بحث داخل المصدر عند فتحه"), sourceText) { sourceText = it }
        Title(rojLabel("مصادر مدمجة"))
        v.shelf.visible(v.hide).filterNot { it == Feed.LOCAL || it == Feed.PIN }.forEach { feed ->
            val status = when (feed) {
                Feed.RULE -> if (v.shelf.account(feed).token.isBlank()) rojLabel("يتطلب حسابًا") else feed.host
                Feed.LUS -> rojLabel("تجريبي · ألبومات الصور فقط")
                Feed.GEL -> if (v.shelf.account(feed).login.isBlank() ||
                    v.shelf.account(feed).token.isBlank()
                ) {
                    rojLabel("يتطلب ربط الحساب")
                } else {
                    rojLabel("تم ربط الحساب")
                }
                Feed.WALL -> rojLabel("المحتوى الكامل يعتمد على صلاحيات الحساب")
                Feed.DAN, Feed.DONSAFE -> rojLabel("قد تُفحص الوسوم الإضافية محليًا")
                Feed.OPEN -> rojLabel("معاينات محدودة بالنطاقات المسموحة")
                else -> feed.host
            }
            fun toggle() {
                if (feed == Feed.PIN) {
                    v.tab = 1
                    return
                }
                v.filter = f.copy(feeds = if (feed in f.feeds) f.feeds - feed else f.feeds + feed)
            }
            eu.kanade.tachiyomi.ui.reader.roj.WallTheme("feed.card." + feed.name) {
            Box(
                Modifier.padding(
                    horizontal = 12.dp,
                    vertical = 3.dp,
                ).wallCard().clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop("feed.card." + feed.name, Modifier.matchParentSize())
                    ListItem(
                        modifier = Modifier.combinedClickable(onLongClick = { editCard = feed }, onClick = {
                            v.openSource(feed) {
                                if (sourceText.isNotBlank()) v.filter = v.filter.copy(text = sourceText)
                                browse()
                            }
                        }),
                        colors = ListItemDefaults.colors(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                        headlineContent = {
                            Text(feed.title)
                        },
                        supportingContent = { Text(if (feed.nsfw) "NSFW · $status" else status) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box {
                                    var menu by remember(feed) { mutableStateOf(false) }
                                    IconButton({ menu = true }) {
                                        Icon(
                                            mihon.icons.materialsymbols.MaterialSymbols.Rounded.MoreVert,
                                            (rojLabel("خيارات") + " ") + feed.title,
                                        )
                                    }
                                    DropdownMenu(menu, { menu = false }) {
                                        DropdownMenuItem(text = { Text(rojLabel("تخصيص البطاقة")) }, onClick = {
                                            menu = false
                                            editCard = feed
                                        })
                                        DropdownMenuItem(text = { Text(rojLabel("إعدادات المصدر")) }, onClick = {
                                            menu = false
                                            v.profile =
                                                feed
                                        })
                                    }
                                }
                                Checkbox(feed in f.feeds, { toggle() })
                            }
                        },
                    )
                }
            }
        }
        Title(rojLabel("بحث الويب"))
        Note(rojLabel("يفتح كل موقع في تبويب المتصفح بعد التأكيد. هذه المواقع خارج البحث الموحّد ولا تستقبل طلبات تلقائية."))
        FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WebGallery.entries.forEach { Website(v, it) }
        }
    }
}

@Composable internal fun Advanced(v: GalleryState) {
    val f = v.filter
    val feeds = v.shelf.selected(f, v.hide)
    val metrics = feeds.flatMap { it.metrics }.toSet()
    val tags = listOf(f.person, f.artist, f.series, f.studio, f.uploader, f.include, f.any, f.exclude) + f.groups
    val dims =
        listOf(f.minWidth, f.maxWidth, f.minHeight, f.maxHeight, f.maxMB, f.shape).any { it > 0 } ||
            f.format.isNotBlank()
    val activeMetrics =
        listOfNotNull(
            f.minLikes,
            f.maxLikes,
            f.minScore,
            f.maxScore,
            f.minComments,
            f.maxComments,
            f.minViews,
            f.maxViews,
        )
    val dates = f.start.isNotBlank() || f.end.isNotBlank() || f.days > 0
    val time = mapOf(0 to rojLabel("كل الأوقات"), 1 to rojLabel("اليوم"), 7 to rojLabel("آخر أسبوع"), 30 to rojLabel("آخر شهر"), 365 to rojLabel("آخر سنة"))
    SortMenu(v) {}
    Group(
        rojLabel("الوسوم والأسماء"),
        tags.filter(String::isNotBlank).joinToString(" · ").take(74).ifBlank {
            rojLabel("تضمين واستبعاد وفنانون")
        },
    ) {
        Note(rojLabel("افصل الوسوم بفاصلة. يجب أن تطابق الصورة وسمًا واحدًا على الأقل من كل مجموعة."))
        TagInput(v, rojLabel("الشخصية"), f.person, "4") { v.filter = f.copy(person = it) }
        TagInput(v, rojLabel("الفنان"), f.artist, "1") { v.filter = f.copy(artist = it) }
        TagInput(v, rojLabel("العمل"), f.series, "3") { v.filter = f.copy(series = it) }
        TagInput(v, rojLabel("الاستوديو"), f.studio) { v.filter = f.copy(studio = it) }
        if (feeds.any { it.booru || it == Feed.WIKI || it == Feed.NATURE || it == Feed.DERPI } ||
            f.uploader.isNotBlank()
        ) {
            Field(rojLabel("الناشر أو معرّفه"), f.uploader) { v.filter = f.copy(uploader = it) }
        }
        TagInput(v, rojLabel("جميع الوسوم"), f.include) { v.filter = f.copy(include = it) }
        TagInput(v, rojLabel("واحد على الأقل · 1"), f.any) { v.filter = f.copy(any = it) }
        f.groups.forEachIndexed { i, g ->
            TagInput(v, (rojLabel("واحد على الأقل ·") + " ") + (i + 2), g) { t ->
                v.filter = f.copy(groups = f.groups.toMutableList().apply { set(i, t) })
            }
            TextButton(onClick = {
                v.filter = f.copy(groups = f.groups.filterIndexed { j, _ -> i != j })
            }) { Text(rojLabel("إزالة المجموعة")) }
        }
        Line { Pick(rojLabel("إضافة مجموعة أو")) { v.filter = f.copy(groups = f.groups + "") } }
        TagInput(v, rojLabel("المستبعدة"), f.exclude) { v.filter = f.copy(exclude = it) }
    }
    if (metrics.isNotEmpty() ||
        activeMetrics.isNotEmpty()
    ) {
        Group(
            rojLabel("التفاعل"),
            if (activeMetrics.isEmpty()) {
                rojLabel("النقاط والأعداد المتاحة للمصدر")
            } else {
                (rojLabel("حدود مفعّلة ·") + " ") +
                    activeMetrics.size
            },
        ) {
            Note(rojLabel("عند تحديد حدّ تُستبعد الصور التي لا يوفّر المصدر قيمتها."))
            if (Sort.FAVORITES in metrics || f.minLikes != null ||
                f.maxLikes != null
            ) {
                NumberPair(rojLabel("المفضلات"), f.minLikes, f.maxLikes) { a, b -> v.filter = f.copy(minLikes = a, maxLikes = b) }
            }
            if (Sort.SCORE in metrics || f.minScore != null ||
                f.maxScore != null
            ) {
                NumberPair(rojLabel("النقاط"), f.minScore, f.maxScore) { a, b -> v.filter = f.copy(minScore = a, maxScore = b) }
            }
            if (Sort.VIEWS in metrics || f.minViews != null ||
                f.maxViews != null
            ) {
                NumberPair(rojLabel("المشاهدات"), f.minViews, f.maxViews) { a, b ->
                    v.filter =
                        f.copy(minViews = a, maxViews = b)
                }
            }
            if (Sort.COMMENTS in metrics || f.minComments != null ||
                f.maxComments != null
            ) {
                NumberPair(rojLabel("التعليقات"), f.minComments, f.maxComments) { a, b ->
                    v.filter =
                        f.copy(minComments = a, maxComments = b)
                }
            }
        }
    }
    Group(rojLabel("الصورة والملف"), if (dims) rojLabel("تصفية مفعّلة") else rojLabel("الشكل والأبعاد والصيغة")) {
        if (feeds.any { it.hasDimensions } || dims) {
            Choices(rojLabel("الشكل"), f.shape, listOf(rojLabel("الكل"), rojLabel("طولية"), rojLabel("أفقية"), rojLabel("مربعة")).indexed()) {
                v.filter =
                    f.copy(shape = it)
            }
            NumberPair(rojLabel("العرض"), f.minWidth.takeIf { it > 0 }, f.maxWidth.takeIf { it > 0 }) { a, b ->
                v.filter =
                    f.copy(minWidth = a ?: 0, maxWidth = b ?: 0)
            }
            NumberPair(rojLabel("الارتفاع"), f.minHeight.takeIf { it > 0 }, f.maxHeight.takeIf { it > 0 }) { a, b ->
                v.filter =
                    f.copy(minHeight = a ?: 0, maxHeight = b ?: 0)
            }
        }
        if (feeds.any { it.hasSize } ||
            f.maxMB > 0
        ) {
            Field(rojLabel("أقصى حجم بالميغابايت"), f.maxMB.takeIf { it > 0 }?.toString().orEmpty()) {
                v.filter = f.copy(maxMB = it.toIntOrNull()?.coerceAtLeast(0) ?: 0)
            }
        }
        Choices(
            rojLabel("الصيغة"),
            f.format,
            listOf("", "jpg", "png", "webp", "gif", "avif").associateWith {
                it.ifBlank { rojLabel("الكل") }
            },
        ) {
            v.filter =
                f.copy(format = it)
        }
    }
    Group(
        rojLabel("التاريخ والمحتوى"),
        when {
            f.days > 0 -> time[f.days].orEmpty()
            dates -> f.start + " – " + f.end
            else -> rojLabel("تاريخ النشر والتصنيف")
        },
    ) {
        if (feeds.any { it.hasDate } || dates) {
            Choices(rojLabel("الفترة"), f.days, time) { v.filter = f.copy(days = it, start = "", end = "") }
            eu.kanade.tachiyomi.ui.reader.roj.RangeButton(rojLabel("تاريخ النشر"), f.start, f.end, true) { a, b ->
                v.filter =
                    f.copy(start = a, end = b, days = 0)
            }
        }
        Choices(rojLabel("الذكاء الاصطناعي"), f.ai, listOf(rojLabel("الكل"), rojLabel("مولّدة"), rojLabel("استبعاد المولّدة")).indexed()) {
            v.filter =
                f.copy(ai = it)
        }
        if (v.shelf.history || f.unseen) Setting(rojLabel("إخفاء ما شاهدته"), f.unseen) { v.filter = f.copy(unseen = it) }
        if (feeds.any { it.booru || it == Feed.WALL || it == Feed.OPEN } || f.rating.isNotBlank()) {
            Field(rojLabel("رمز التصنيف لدى المصدر"), f.rating) { v.filter = f.copy(rating = it) }
        }
    }
    Group(rojLabel("الفلاتر المحفوظة"), (rojLabel("حفظ وتعديل ·") + " ") + v.shelf.filters.size) { ManagePresets(v) }
}

@Composable private fun ManagePresets(v: GalleryState) {
    val f = v.filter
    val c = LocalContext.current
    var name by androidx.compose.runtime.saveable.rememberSaveable(v.presetName) {
        mutableStateOf(v.presetName.orEmpty())
    }
    var remove by remember { mutableStateOf<String?>(null) }
    val key = name.trim()
    Field(rojLabel("اسم الفلتر"), name) { name = it }
    Line {
        Button(enabled = key.isNotBlank(), onClick = {
            v.presetName = key
            v.edit { it.copy(filters = it.filters + (key to f), last = f) }
        }) { Text(if (key in v.shelf.filters) rojLabel("تحديث الشروط") else rojLabel("حفظ كفلتر")) }
        if (key.isNotBlank()) TextButton({ v.follow(key, f) }) { Text(rojLabel("متابعة البحث")) }
    }
    if (key in v.shelf.filters) {
        androidx.compose.runtime.key(key) {
            WallButton("cover." + key, rojLabel("غلاف بطاقة الفلتر"), onSave = {
                v.edit { it.copy(covers = it.covers - key, opacity = it.opacity - key) }
            })
            CoverEditor(v, key)
            WallButton("search." + key, rojLabel("خلفية نتائج الفلتر"))
        }
    }
    v.shelf.filters.forEach { (id, preset) ->
        Line {
            Pick(id, id == key) {
                v.filter = preset
                name = id
                v.presetName = id
            }
            Pick(rojLabel("نسخ")) {
                v.filter = preset
                name = id + " 2"
            }
            Pick(rojLabel("حذف")) { remove = id }
        }
    }
    remove?.let { id ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(rojLabel("حذف الفلتر") + " «$id»") },
            confirmButton = {
                TextButton({
                    v.edit { it.copy(filters = it.filters - id, covers = it.covers - id, opacity = it.opacity - id) }
                    persistWall(c, "search." + id, Wall())
                    persistWall(c, "cover." + id, Wall())
                    if (id == key) name = ""
                    if (v.presetName == id) v.presetName = null
                    remove = null
                }) { Text(rojLabel("حذف")) }
            },
            dismissButton = { TextButton({ remove = null }) { Text(rojLabel("إلغاء")) } },
        )
    }
}

@Composable internal fun Aliases(v: GalleryState) {
    var alias by remember { mutableStateOf("") }
    var term by remember { mutableStateOf("") }
    Title(rojLabel("قاموس الأسماء المحلي"))
    Field(rojLabel("الاسم البديل"), alias) { alias = it }
    Field(rojLabel("الوسم الأصلي"), term) { term = it }
    Line {
        Pick(rojLabel("ربط الاسم")) {
            if (alias.isNotBlank() && term.isNotBlank()) {
                val pair = canonical(alias) to canonical(term)
                v.edit { it.copy(aliases = it.aliases + pair) }
                alias = ""
                term = ""
            }
        }
        v.shelf.aliases.forEach { (a, t) -> Pick("$a · $t ×") { v.edit { it.copy(aliases = it.aliases - a) } } }
    }
}

@Composable private fun NumberPair(label: String, low: Int?, high: Int?, change: (Int?, Int?) -> Unit) {
    eu.kanade.tachiyomi.ui.reader.roj.RangeButton(label, low?.toString().orEmpty(), high?.toString().orEmpty()) {
            a,
            b,
        ->
        change(a.toIntOrNull(), b.toIntOrNull())
    }
}
