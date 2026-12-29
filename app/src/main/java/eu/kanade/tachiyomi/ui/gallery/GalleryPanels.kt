// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import eu.kanade.tachiyomi.ui.reader.roj.WallIcon
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.SwapCalls

private fun copyToClipboard(c: android.content.Context, text: String) {
    c.getSystemService(
        android.content.ClipboardManager::class.java,
    ).setPrimaryClip(android.content.ClipData.newPlainText("ROJ", text))
}

@Composable internal fun TagInput(
    v: GalleryState,
    label: String,
    value: String,
    cat: String = "",
    change: (String) -> Unit,
) {
    var browse by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var rows by remember { mutableStateOf<List<TagHit>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    val c = LocalContext.current
    val feeds = v.shelf.selected(v.filter, v.hide)
    var choice by remember { mutableStateOf<Feed?>(null) }
    val feed = choice?.takeIf { it in feeds } ?: feeds.firstOrNull()
    val term = if (browse) query else value.substringAfterLast(',').substringAfterLast('،').trim()
    fun add(t: String) {
        val base = if (browse || term.isBlank()) parts(value) else parts(value).dropLast(1)
        change((base + canonical(t)).distinct().joinToString(", ") + ", ")
    }
    LaunchedEffect(feed, term, browse, mode, page, v.net) {
        if (page == 1) rows = emptyList()
        message = ""
        if (!browse && term.length < 2) return@LaunchedEffect
        delay(if (browse) 170L else 340L)
        val cached = (v.results + v.shelf.favorites).filter {
            it.feed == feed
        }.flatMap { it.tags }.distinct().filter { it.contains(canonical(term), true) }
        if (feed == null || feed.tagUrl(term, v.shelf) == null) {
            message = rojLabel("وسوم محلية من النتائج المحمّلة")
            rows = cached.take(40).map { TagHit(it, null) }
            return@LaunchedEffect
        }
        do {
            try {
                message = rojLabel("جارٍ التحديث")
                val incoming = v.net.suggest(feed, term, v.shelf, mode, cat, page)
                rows = if (page == 1) incoming else (rows + incoming).distinctBy { it.name }
                message =
                    if (rows.isEmpty()) {
                        rojLabel("لا توجد اقتراحات مطابقة")
                    } else {
                        (rojLabel("تحديث") + " ") +
                            java.time.LocalTime.now().toString().take(5)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = rojLabel("تعذّر التحديث · اقتراحات محلية")
                rows = cached.take(40).map { TagHit(it, null) }
            }
            if (browse) delay(300000)
        } while (browse)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Field(label, value, modifier = Modifier.weight(1f), change = change)
        IconButton(onClick = {
            browse = true
            page = 1
        }) { Icon(MaterialSymbols.Rounded.Explore, (rojLabel("استكشف") + " ") + label) }
    }
    if (!browse && rows.isNotEmpty()) {
        Line {
            rows.take(8).forEach { t ->
                Pick(t.name.replace('_', ' ') + (t.count?.let { " · $it" } ?: "")) { add(t.name) }
            }
        }
    }
    if (browse) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { browse = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.systemBarsPadding().imePadding()) {
                    Line {
                        IconButton(onClick = { browse = false }) { Icon(MaterialSymbols.Rounded.Close, rojLabel("إغلاق")) }
                        Text(label)
                        Text(feed?.title.orEmpty())
                    }
                    if (feeds.size > 1) {
                        Line {
                            feeds.forEach { f ->
                                Pick(f.title, f == feed) {
                                    choice = f
                                    page = 1
                                }
                            }
                        }
                    }
                    Field(rojLabel("البحث في الوسوم"), query) {
                        query = it
                        page = 1
                    }
                    Line {
                        listOf(rojLabel("الأشهر"), rojLabel("الاسم"), rojLabel("الأحدث")).forEachIndexed { i, t ->
                            Pick(t, mode == i) {
                                mode = i
                                page = 1
                            }
                        }
                    }
                    Note(message)
                    LazyColumn(Modifier.weight(1f)) {
                        items(rows) { t ->
                            ListItem(
                                headlineContent = { Text(t.name.replace('_', ' ')) },
                                supportingContent = { Text(t.count?.let { "$it " + rojLabel("صورة") } ?: rojLabel("العدد غير متاح")) },
                                trailingContent = { TextButton(onClick = { copyToClipboard(c, t.name) }) { Text(rojLabel("نسخ")) } },
                                modifier = Modifier.clickable {
                                    add(t.name)
                                    browse = false
                                },
                            )
                        }
                        if (rows.size >= page * 40) item { LaunchedEffect(page) { page++ } }
                    }
                }
            }
        }
    }
}

@Composable internal fun AccountPanel(v: GalleryState, feed: Feed, done: () -> Unit) {
    val s = v.shelf
    val scope = rememberCoroutineScope()
    val c = LocalContext.current
    var a by remember(feed) { mutableStateOf(s.account(feed)) }
    var reveal by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    fun snapshot(base: Shelf): Shelf {
        val key = feed.name + ":" + a.name.trim()
        return base.copy(profiles = base.profiles + (key to a), chosen = base.chosen + (feed.name to key))
    }
    val folder = folderPicker { a = a.copy(folder = it) }
    BackHandler { done() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 40.dp)) {
        Line {
            IconButton(onClick = done) { Icon(MaterialSymbols.Rounded.Close, rojLabel("إغلاق")) }
            Text(feed.title, style = MaterialTheme.typography.titleLarge)
            Button(onClick = {
                val acc = a
                val k = feed.name + ":" + acc.name.trim()
                v.reset()
                v.edit { it.copy(profiles = it.profiles + (k to acc), chosen = it.chosen + (feed.name to k)) }
                done()
            }, enabled = a.name.isNotBlank() && !running) { Text(rojLabel("حفظ")) }
        }
        Note(feed.host)
        Group(
            if (feed.supportsKey) rojLabel("الحساب") else rojLabel("الملف الشخصي"),
            a.name,
            initial = feed.needsKey && a.token.isBlank(),
        ) {
            Line {
                s.profiles.filterKeys { it.startsWith(feed.name + ":") }.forEach { (k, p) ->
                    Pick(p.name, p == a) {
                        a = p
                        status = ""
                    }
                }
                Pick(rojLabel("ملف جديد")) {
                    a = Account()
                    status = ""
                }
            }
            Field(rojLabel("اسم الملف الشخصي"), a.name) { a = a.copy(name = it) }
            if (feed.supportsKey) {
                Title(if (feed.needsKey) rojLabel("الربط مطلوب للقراءة") else rojLabel("ربط اختياري"))
                if (feed !=
                    Feed.WALL
                ) {
                    Field(if (feed.needsKey) "User ID" else rojLabel("اسم الحساب"), a.login) {
                        a = a.copy(login = it.trim())
                        status =
                            ""
                    }
                }
                Field(rojLabel("مفتاح الواجهة"), a.token, !reveal) {
                    a = a.copy(token = it.trim())
                    status = ""
                }
                Line {
                    Pick(if (reveal) rojLabel("إخفاء") else rojLabel("إظهار")) { reveal = !reveal }
                    Pick(rojLabel("لصق البيانات")) {
                        val text = c.getSystemService(
                            android.content.ClipboardManager::class.java,
                        ).primaryClip?.takeIf {
                            it.itemCount >
                                0
                        }?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                        val pair = parsePair(text)
                        if (pair != null) {
                            a = a.copy(login = pair.first, token = pair.second)
                        } else if (text.length in 8..512 && !text.contains("://")) {
                            a = a.copy(token = text)
                        } else {
                            status = rojLabel("تحقق من النص المنسوخ")
                        }
                    }
                    Pick(rojLabel("صفحة المفتاح")) {
                        val url = when (feed) {
                            Feed.GEL -> "https://gelbooru.com/index.php?page=account&s=options"
                            Feed.RULE -> "https://rule34.xxx/index.php?page=account&s=options"
                            Feed.WALL -> "https://wallhaven.cc/settings/account"
                            Feed.E621, Feed.E926 -> "https://" + feed.host + "/users/home"
                            else -> "https://" + feed.host + "/api_keys"
                        }
                        if (!s.protectedOnly) {
                            runCatching { CustomTabsIntent.Builder().build().launchUrl(c, Uri.parse(url)) }.onFailure {
                                status =
                                    rojLabel("تعذّر فتح المتصفح")
                            }
                        } else {
                            status = rojLabel("المتصفح خارج وضع الاتصال المحمي")
                        }
                    }
                }
                if (feed == Feed.DAN) Setting(rojLabel("مزامنة تغييرات القلب مع الموقع"), a.sync) { a = a.copy(sync = it) }
                Note(rojLabel("تذهب بيانات الربط إلى هذا المصدر فقط. نجاح البحث العام وحده لا يثبت صلاحيات الكتابة."))
            }
        }
        Group(rojLabel("جودة العرض والتنزيل"), rojLabel("تجاوز إعدادات المكتبة لهذا المصدر")) {
            Choices(rojLabel("الجودة"), a.quality, mapOf(-1 to rojLabel("إعداد المكتبة")) + qualities.indexed()) {
                a = a.copy(quality = it)
            }
            Line {
                Pick(rojLabel("مجلد مستقل"), a.folder.isNotEmpty()) { folder.launch(null) }
                Pick(rojLabel("استخدام العام")) {
                    a =
                        a.copy(folder = "", pattern = "")
                }
            }
            Field(rojLabel("قالب تسمية خاص"), a.pattern) { a = a.copy(pattern = it) }
        }
        Group(rojLabel("الاتصال والفحص"), feed.host) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                eu.kanade.tachiyomi.ui.reader.roj.RouteOptions("feed." + feed.name) { v.net.clear() }
            }
            Line {
                Button(enabled = !running, onClick = {
                    if (feed.supportsKey && feed != Feed.WALL && a.token.isNotBlank() &&
                        a.login.isBlank()
                    ) {
                        status = rojLabel("أدخل اسم المستخدم أو رقم الحساب")
                        return@Button
                    }
                    val data = snapshot(s)
                    val net = v.net
                    running = true
                    scope.launch {
                        try {
                            if (a.token.isNotEmpty() && feed in setOf(Feed.DAN, Feed.DONSAFE)) {
                                status = rojLabel("التحقق من الحساب")
                                val profile = org.json.JSONObject(
                                    net.read(
                                        feed,
                                        url(feed, "profile.json"),
                                        true,
                                        data.account(feed),
                                    ).decodeToString(),
                                )
                                require(profile.str("name").equals(data.account(feed).login, true))
                            }
                            status = rojLabel("فحص البحث")
                            val rows = net.fetchPage(feed, Filter(feeds = setOf(feed)), data, 1)
                            if (rows.isEmpty()) {
                                status = rojLabel("الاتصال متاح · لا نتائج قابلة للعرض")
                                return@launch
                            }
                            status = rojLabel("نجح البحث · فحص الصورة")
                            val p = rows.first()
                            withContext(Dispatchers.IO) { decodeImage(net.read(feed, p.thumb), 240).recycle() }
                            status = rojLabel("نجح البحث والمعاينة · فحص الأصل")
                            withContext(Dispatchers.IO) { decodeImage(net.read(feed, p.full), 240).recycle() }
                            status = rojLabel("نجح عرض الأصل · فحص استمرار التصفح")
                            val next = net.fetchPage(feed, Filter(feeds = setOf(feed)), data, 2)
                            status = rojLabel("نجح البحث والمعاينة والأصل · الدفعة الثانية") + " ${next.size}"
                            if (feed.tagUrl("sky", data) != null) {
                                status += (" " + rojLabel("· الوسوم") + " ") + net.suggest(feed, "sky", data).size
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            status +=
                                " · " +
                                when (e.message) {
                                    "401" -> rojLabel("بيانات الربط مطلوبة أو مرفوضة")
                                    "403" -> rojLabel("المصدر رفض الوصول")
                                    "429" -> rojLabel("انتظر قبل إعادة الطلب")
                                    "VPN" -> rojLabel("الاتصال المحمي متوقف")
                                    else -> rojLabel("تعذّر إتمام الفحص")
                                }
                        } finally {
                            running = false
                        }
                    }
                }) { Text(rojLabel("تحقق واختبر الاتصال")) }
            }
        }
        Note(status)
        val profileKey = feed.name + ":" + a.name.trim()
        val legacy = (feed == Feed.GEL && s.gelKey.isNotBlank() || feed == Feed.WALL && s.wallKey.isNotBlank()) &&
            a.name == feed.title
        var deleting by remember { mutableStateOf(false) }
        if (profileKey in s.profiles || legacy) {
            TextButton({ deleting = true }) {
                Text(rojLabel("حذف الملف الشخصي"), color = MaterialTheme.colorScheme.error)
            }
        }
        if (deleting) {
            AlertDialog(
                onDismissRequest = { deleting = false },
                title = { Text((rojLabel("حذف ملف") + " ") + a.name + "؟") },
                confirmButton = {
                    TextButton({
                        v.reset()
                        v.edit {
                            it.copy(
                                profiles = it.profiles - profileKey,
                                gelKey = if (legacy && feed == Feed.GEL) "" else it.gelKey,
                                gelId = if (legacy && feed == Feed.GEL) "" else it.gelId,
                                wallKey = if (legacy && feed == Feed.WALL) "" else it.wallKey,
                                chosen = if (it.chosen[feed.name] == profileKey) it.chosen - feed.name else it.chosen,
                            )
                        }
                        done()
                    }) { Text(rojLabel("حذف")) }
                },
                dismissButton = { TextButton({ deleting = false }) { Text(rojLabel("إلغاء")) } },
            )
        }
    }
}
val qualities get() = listOf(rojLabel("اقتصادية"), rojLabel("متوازنة"), rojLabel("عالية"), rojLabel("الأصلية"))

@Composable private fun folderPicker(onPick: (String) -> Unit): androidx.activity.result.ActivityResultLauncher<Uri?> {
    val c = LocalContext.current
    return rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                c.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                onPick(uri.toString())
            }.onFailure {
                android.widget.Toast.makeText(
                    c,
                    rojLabel("لا يمكن الاحتفاظ بإذن المجلد"),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

@Composable internal fun SaveDialog(v: GalleryState) {
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf(v.shelf.folder) }
    var pattern by remember { mutableStateOf(v.shelf.template) }
    var batch by remember { mutableStateOf(v.shelf.batchTemplate) }
    var bulk by remember { mutableStateOf(false) }
    val picker = folderPicker { folder = it }
    val p = v.pendingSave.firstOrNull() ?: Picture(Feed.SAFE, "12345", "", "", artist = "Artist")
    fun cancel() {
        v.choosing = false
        v.pendingSave = emptyList()
    }
    AlertDialog(onDismissRequest = { cancel() }, title = { Text(rojLabel("وجهة التنزيل")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Note(rojLabel("يُحفظ اختيارك للتنزيلات القادمة. المجلد الخارجي قد يظهر في المعرض."))
            Line {
                Pick(rojLabel("خاص مشفّر"), folder == "private") { folder = "private" }
                Pick(rojLabel("اختيار مجلد")) { picker.launch(null) }
            }
            if (folder.isNotBlank() && folder != "private") {
                Note(Uri.decode(folder.substringAfterLast('/')))
                Line {
                    Pick(rojLabel("فردي"), !bulk) { bulk = false }
                    Pick(rojLabel("جماعي"), bulk) { bulk = true }
                }
                val current = if (bulk) batch else pattern
                Field(rojLabel("المجلدات واسم الملف"), current) { if (bulk) batch = it else pattern = it }
                Note(p.outputName(current, 1, "Search", "jpg").joinToString("/"))
                FlowRow {
                    listOf("source", "artist", "character", "copyright", "id", "index", "album", "date", "tags", "width", "height", "rating", "search", "md5", "extension").forEach { t ->
                        TextButton(onClick = { if (bulk) batch += "{$t}" else pattern += "{$t}" }) { Text(t) }
                    }
                }
            }
        }
    }, confirmButton = {
        Button(enabled = folder.isNotBlank(), onClick = {
            val pending = v.pendingSave
            scope.launch {
                v.edit { it.copy(folder = folder, template = pattern, batchTemplate = batch) }.join()
                cancel()
                if (v.shelf.folder == folder) v.requestSave(pending)
            }
        }) { Text(rojLabel("حفظ")) }
    }, dismissButton = { TextButton(onClick = { cancel() }) { Text(rojLabel("إلغاء")) } })
}

@Composable internal fun CoverEditor(v: GalleryState, name: String) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var x by remember(image) { mutableFloatStateOf(.5f) }
    var y by remember(image) { mutableFloatStateOf(.5f) }
    var scale by remember(image) { mutableFloatStateOf(1f) }
    var alpha by remember { mutableFloatStateOf(.65f) }
    var choose by remember { mutableStateOf(false) }
    if (name in
        v.shelf.covers
    ) {
        TextButton({
            v.edit { it.copy(covers = it.covers - name, opacity = it.opacity - name) }
        }) { Text(rojLabel("إزالة الغلاف المحفوظ")) }
    }
    if (v.results.isNotEmpty()) TextButton({ choose = !choose }) { Text(rojLabel("اختيار الغلاف من النتائج")) }
    if (choose) {
        Line {
            v.results.take(10).forEach { p ->
                Box(
                    Modifier.size(64.dp).clip(MaterialTheme.shapes.small).clickable {
                        scope.launch {
                            image = runCatching { v.image(p, false) }.getOrNull()
                            if (image == null) v.msg = rojLabel("تعذّر تحميل الغلاف")
                            choose = false
                        }
                    },
                ) { Photo(v, p, false, Modifier.fillMaxSize()) }
            }
        }
    }
    image?.let { b ->
        val crop = remember(b, x, y, scale) {
            val w = (minOf(b.width, b.height * 2) / scale).toInt().coerceAtLeast(1)
            val h = (w / 2).coerceAtLeast(1)
            android.graphics.Bitmap.createBitmap(b, ((b.width - w) * x).toInt(), ((b.height - h) * y).toInt(), w, h)
        }
        Box(
            Modifier.padding(
                12.dp,
            ).fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(16.dp)).background(Color.Black),
        ) {
            Image(crop.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = alpha)
            Text(name, Modifier.align(Alignment.Center), color = Color.White)
        }
        Note(rojLabel("التكبير · الموضع الأفقي والعمودي · الوضوح"))
        Slider(scale, { scale = it }, valueRange = 1f..3f)
        Slider(x, { x = it })
        Slider(y, { y = it })
        Slider(alpha, { alpha = it })
        Button(enabled = name.isNotBlank(), onClick = {
            scope.launch {
                val encoded = withContext(Dispatchers.Default) {
                    java.io.ByteArrayOutputStream().use { out ->
                        android.graphics.Bitmap.createScaledBitmap(
                            crop,
                            480,
                            240,
                            true,
                        ).compress(android.graphics.Bitmap.CompressFormat.JPEG, 84, out)
                        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                    }
                }
                eu.kanade.tachiyomi.ui.reader.roj.persistWall(
                    c,
                    "cover." + name,
                    eu.kanade.tachiyomi.ui.reader.roj.Wall(),
                )
                v.edit { it.copy(covers = it.covers + (name to encoded), opacity = it.opacity + (name to alpha)) }
                image = null
            }
        }) { Text(rojLabel("حفظ الغلاف")) }
    }
}

@Composable internal fun Presets(v: GalleryState, apply: (Filter) -> Unit) {
    Line {
        v.shelf.filters.forEach { (name, f) ->
            val cover = v.shelf.covers[name]
            val count = if (v.shelf.history &&
                v.shelf.following[name] == f
            ) {
                v.followRows.count {
                    it.key !in v.shelf.seen && it.feed in f.feeds &&
                        f.accepts(it, v.shelf.aliases, v.shelf.block, v.hide, true)
                }
            } else {
                0
            }
            val caption = if (count == 0) name else "$name · $count"
            val image =
                remember(cover) {
                    cover?.let {
                        runCatching { decodeImage(android.util.Base64.decode(it, 0), 480).asImageBitmap() }.getOrNull()
                    }
                }
            val custom = eu.kanade.tachiyomi.ui.reader.roj.HasWall("cover." + name)
            fun select() {
                v.presetName = name
                apply(f)
            }
            if (image == null && !custom) {
                Pick(caption, v.filter == f && v.presetName == name) { select() }
            } else {
                Box(
                    Modifier.width(
                        140.dp,
                    ).height(70.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black).clickable {
                        select()
                    },
                ) {
                    if (custom) {
                        eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop("cover." + name, Modifier.matchParentSize())
                    } else if (image !=
                        null
                    ) {
                        Image(
                            image,
                            null,
                            Modifier.fillMaxSize(),
                            alpha = v.shelf.opacity[name] ?: .65f,
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Text(
                        caption,
                        Modifier.align(
                            Alignment.Center,
                        ).background(Color.Black.copy(alpha = .6f), MaterialTheme.shapes.small).padding(4.dp),
                        color = Color.White,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable internal fun BrowseBar(v: GalleryState, advanced: Boolean, showFilters: () -> Unit, search: () -> Unit) {
    var sort by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var editWall by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val feed = v.shelf.selected(v.filter, v.hide).singleOrNull()
    var hints by remember { mutableStateOf<List<TagHit>>(emptyList()) }
    var focus by remember { mutableStateOf(false) }
    val query = v.filter.text
    LaunchedEffect(query, feed, focus, v.net) {
        hints = emptyList()
        val word = query.substringAfterLast(',').substringAfterLast('،').trim()
        if (!focus || word.length < 2 || feed == null) return@LaunchedEffect
        delay(320)
        try {
            hints = v.net.suggest(feed, word, v.shelf).take(6)
        } catch (
            e: CancellationException,
        ) {
            throw e
        } catch (_: Exception) {}
    }
    fun submit() {
        focus = false
        keyboard?.hide()
        search()
    }
    Column(Modifier.statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(if (v.shelf.compact) 50.dp else 60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                v.tab = 2
                focus = false
            }) { Icon(MaterialSymbols.Rounded.Explore, rojLabel("المصادر")) }
            androidx.compose.foundation.text.BasicTextField(
                value = query, onValueChange = {
                    v.filter =
                        v.filter.copy(text = it.take(512))
                    focus = true
                },
                modifier = Modifier.weight(
                    1f,
                ).clip(
                    RoundedCornerShape(18.dp),
                ).background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                ).padding(horizontal = 12.dp, vertical = 10.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                singleLine = true, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submit() }),
                decorationBox = { inner ->
                    Box {
                        if (query.isBlank()) {
                            Text(
                                feed?.title ?: rojLabel("بحث مشترك"),
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp,
                            )
                        }
                        inner()
                    }
                },
            )
            IconButton(onClick = { submit() }) { WallIcon(0, rojLabel("بحث")) { Icon(MaterialSymbols.Rounded.Search, rojLabel("بحث")) } }
            if (!advanced) {
                Box {
                    IconButton({ sort = true }) { Icon(MaterialSymbols.Rounded.SwapCalls, rojLabel("الترتيب")) }
                    DropdownMenu(expanded = sort, onDismissRequest = { sort = false }) {
                        val options =
                            sortOptions(
                                v.shelf.selected(v.filter, v.hide),
                                v.filter.terms(v.shelf.aliases).isNotEmpty(),
                            )
                        options.forEach { (order, title) ->
                            DropdownMenuItem(
                                text = { Text(title) },
                                trailingIcon = {
                                    if (v.filter.order ==
                                        order
                                    ) {
                                        Icon(MaterialSymbols.Rounded.Check, rojLabel("محدد"))
                                    }
                                },
                                onClick = {
                                    v.filter = v.filter.copy(sort = order.id)
                                    sort = false
                                    submit()
                                },
                            )
                        }
                    }
                }
            }
            IconButton(onClick = {
                focus = false
                showFilters()
            }) {
                Icon(
                    MaterialSymbols.Rounded.FilterList,
                    rojLabel("الفلاتر"),
                    tint = if (advanced ||
                        v.filter != Filter(text = query, feeds = v.filter.feeds)
                    ) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            if (!advanced) {
                Box {
                    IconButton({ menu = true }) { Icon(MaterialSymbols.Rounded.MoreVert, rojLabel("خيارات البحث")) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (feed ==
                                        null
                                    ) {
                                        rojLabel("خلفية البحث المشترك")
                                    } else {
                                        (rojLabel("خلفية نتائج") + " ") + feed.title
                                    },
                                )
                            },
                            onClick = {
                                menu = false
                                editWall = true
                            },
                        )
                        DropdownMenuItem(text = { Text(rojLabel("متابعة هذا البحث")) }, onClick = {
                            menu = false
                            v.follow(query.ifBlank { feed?.title ?: rojLabel("بحث مشترك") }, v.filter)
                        })
                        if (v.results.isNotEmpty()) {
                            DropdownMenuItem(text = { Text(rojLabel("تنزيل النتائج · حتى 100")) }, onClick = {
                                menu = false
                                v.requestSave(resultOrder(v.results, v.active ?: v.filter, v.shelf).take(100))
                            })
                        }
                    }
                }
            }
            if (editWall) {
                eu.kanade.tachiyomi.ui.reader.roj.WallEditor(
                    "feed." + (feed?.name ?: "shared"),
                    (rojLabel("خلفية") + " ") + (feed?.title ?: rojLabel("البحث المشترك")),
                    { editWall = false },
                )
            }
        }
        if (hints.isNotEmpty()) {
            Line {
                hints.forEach { t ->
                    Pick(t.name.replace('_', ' ') + (t.count?.let { " · $it" } ?: "")) {
                        v.filter = v.filter.copy(text = (parts(query).dropLast(1) + t.name).joinToString(", ") + ", ")
                        focus = false
                    }
                }
            }
        }
        if (v.working) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
    }
}
