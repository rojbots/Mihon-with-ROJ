// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import eu.kanade.tachiyomi.ui.reader.roj.wallCard
import eu.kanade.tachiyomi.ui.reader.roj.WallIcon
import eu.kanade.tachiyomi.ui.reader.roj.LocalWallDesign
import android.content.Context
import mihon.icons.materialsymbols.rounded.ArrowUpward
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import android.net.Uri
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.*
import mihon.icons.materialsymbols.roundedfilled.Favorite
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@Composable internal fun GalleryScreen(v:GalleryState,exit:()->Unit) {
    val c=LocalContext.current
    val s=v.shelf
    val snack=remember { SnackbarHostState() }
    var pending by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun start() {
        scope.launch {
            v.connect().join()
            if(pending && GalleryTunnel.vpn(c)!=null) v.runSearch()
            pending=false
        }
    }
    val consent=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if(it.resultCode==android.app.Activity.RESULT_OK) start() else {pending=false;v.msg=rojLabel("لم يُسمح بالاتصال")}
    }
    fun connect() {
        if(GalleryTunnel.vpn(c)!=null){pending=false;v.msg=rojLabel("هناك VPN نشط بالفعل");return}
        val intent=VpnService.prepare(c)
        if(intent==null) start() else consent.launch(intent)
    }
    fun search() {
        if(s.protectedOnly && s.wire.isNotBlank() && GalleryTunnel.vpn(c)==null) {
            pending=true; connect()
        } else v.runSearch()
    }
    var open by remember { mutableStateOf<Picture?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var beforeEdit by remember { mutableStateOf<Filter?>(null) }
    fun toggleFilters() {
        if (advanced) beforeEdit?.let { v.filter = it } else beforeEdit = v.filter
        advanced = !advanced
    }
    var local by remember { mutableStateOf("") }
    var localSearch by remember { mutableStateOf(false) }
    var categories by rememberSaveable { mutableStateOf(false) }
    var stars by rememberSaveable { mutableStateOf(false) }
    var albumName by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val grid=rememberLazyStaggeredGridState()
    val resultsGrid=rememberLazyStaggeredGridState()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        it.take(40).forEach(v::importImage)
    }
    LaunchedEffect(v.msg) {
        val message=v.msg
        if(message.isNotBlank()) {snack.showSnackbar(message);v.msg=""}
    }
    LaunchedEffect(Unit) {
        while(isActive) { v.connected=GalleryTunnel.up();delay(1500) }
    }
    var hidden by remember(v.tab,advanced,open){mutableStateOf(false)}
    val scroll=remember(s.hideBars,v.tab,advanced){
        object:NestedScrollConnection {
            override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset{
                if(s.hideBars && v.tab==1 && !advanced && source==NestedScrollSource.UserInput && kotlin.math.abs(available.y)>2)
                    hidden=available.y<0
                return Offset.Zero
            }
        }
    }
    var selectedFollowing by remember{mutableStateOf("")}
    val followGrid=rememberLazyStaggeredGridState()
    fun submit(){
        if (s.selected(v.filter, v.hide).isEmpty()) {
            v.msg = rojLabel("حدّد مصدرًا للبحث أولًا")
            v.tab = 2
            advanced = false
            return
        }
        advanced=false;hidden=false;search()
        scope.launch{resultsGrid.scrollToItem(0)}
    }
    if(v.choosing)SaveDialog(v)
    BackHandler {
        when {
            v.profile!=null -> v.profile=null
            open!=null -> open=null
            v.tab==1 && advanced -> toggleFilters()
            v.tab==1 -> v.tab=2
            (v.tab==0 || v.tab==3) && localSearch -> { localSearch=false; local="" }
            v.tab==0 && categories -> { categories=false; v.album=""; v.smart="" }
            v.tab!=0 -> v.tab=0
            else -> exit()
        }
    }
    val tabs=listOf(rojLabel("المكتبة"),rojLabel("استكشاف"),rojLabel("متابعة"),rojLabel("المصادر"),rojLabel("المزيد"))
    val places=listOf(0,1,5,2,4)
    val displayed = if (advanced) v.filter else v.active ?: v.filter
    val feedWall = "feed." + (s.selected(displayed, v.hide).singleOrNull()?.name ?: "shared")
    val preset = v.presetName?.takeIf { s.filters[it] == displayed }
        ?: s.filters.entries.singleOrNull { it.value == displayed }?.key
    val wallId = when (v.tab) {
        2 -> "photo.sources"
        1 -> if (preset != null && eu.kanade.tachiyomi.ui.reader.roj.HasWall("search." + preset)) "search." + preset else feedWall
        else -> if (v.smart.isNotBlank()) "smart." + v.smart else "album." + v.album
    }
    val styledPage = wallId.takeIf { open == null && v.profile == null && v.tab in listOf(0, 1, 2) && !advanced }
    eu.kanade.tachiyomi.ui.reader.roj.WallTheme(styledPage) {
    Scaffold(snackbarHost={SnackbarHost(snack)},topBar={
        if(open==null && v.profile==null && v.tab==1) {
            AnimatedVisibility(!hidden,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()){
                BrowseBar(v,advanced,{toggleFilters()},{submit()})
            }
        }
        if(open==null && v.profile==null && v.tab!=1) Column {
            LibraryHeader(search={
                if(v.tab==0 || v.tab==3) {
                    localSearch=!localSearch
                    if(!localSearch) local=""
                } else { v.tab=1;advanced=false }
            }, filter = {}, left = {
                when (v.tab) {
                    2 -> eu.kanade.tachiyomi.ui.reader.roj.WallButton("photo.sources", rojLabel("خلفية قائمة مصادر الصور"), iconOnly = true)
                    0 -> eu.kanade.tachiyomi.ui.reader.roj.WallButton(
                        if (v.smart.isNotBlank()) "smart." + v.smart else "album." + v.album,
                        if (v.album.isBlank() && v.smart.isBlank()) rojLabel("خلفية مكتبة الصور") else (rojLabel("خلفية") + " ") + v.smart.ifBlank { v.album },
                        iconOnly = true,
                    )
                    5 -> IconButton({ v.refreshFollowing(selectedFollowing) }) { Icon(MaterialSymbols.Rounded.Refresh, rojLabel("تحديث المتابعة")) }
                    4 -> Text(rojLabel("الإعدادات"), style = MaterialTheme.typography.titleSmall)
                    3 -> Text(rojLabel("التنزيلات"), style = MaterialTheme.typography.titleSmall)
                }
            })
            if(s.protectedOnly || v.busy.isNotEmpty()) Line {
                if(s.protectedOnly) TextButton(onClick={v.tab=4}){ Text(if(GalleryTunnel.vpn(c)!=null)"VPN" else rojLabel("بانتظار VPN")) }
                if (v.busy.isNotEmpty()) TextButton(onClick={v.tab=3}){ Text((rojLabel("جارٍ التنزيل ·") + " ")+v.busy.size) }
            }
        }
    },bottomBar={
        if(open==null && v.ready && v.profile==null && !hidden) NavigationBar {
            val marks=listOf(MaterialSymbols.Rounded.LocalLibrary,MaterialSymbols.Rounded.Search,
                MaterialSymbols.Rounded.Group,MaterialSymbols.Rounded.Explore,MaterialSymbols.Rounded.Settings)
            tabs.forEachIndexed { i,label->
                val size by animateDpAsState(if(v.tab==places[i])25.dp else 22.dp,tween(180))
                NavigationBarItem(selected=v.tab==places[i],onClick={v.tab=places[i];advanced=false},
                    icon={
                        if (i < 2) WallIcon(if (i == 0) 1 else 0, label, Modifier.size(size)) {
                            Icon(marks[i], label, Modifier.size(size))
                        } else Icon(marks[i],label,Modifier.size(size))
                    },
                    label={Text(label,maxLines=1,fontSize=11.sp,overflow=TextOverflow.Ellipsis)})
            }
        }
    }) { padding->
        Box(Modifier.fillMaxSize().padding(padding).nestedScroll(scroll)) {
            if (styledPage != null) {
                eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop(wallId, Modifier.matchParentSize())
            }
            when {
                v.error -> Text(rojLabel("تعذّر فتح المكتبة المشفّرة. لم تُحذف البيانات."),Modifier.align(Alignment.Center))
                !v.ready -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                v.profile!=null -> AccountPanel(v,requireNotNull(v.profile)){v.profile=null}
                open!=null -> Viewer(v,requireNotNull(open),{open=null},{open=it})
                v.tab==2 -> Sources(v){ advanced=false;search();scope.launch { resultsGrid.scrollToItem(0) } }
                v.tab==4 -> Settings(v){connect()}
                v.tab==5 -> Column{
                    val followed=s.following.filterValues{s.selected(it,v.hide).isNotEmpty()}
                    LaunchedEffect(selectedFollowing,followed,v.hide){v.refreshFollowing(selectedFollowing)}
                    Line{Pick(rojLabel("الجميع"),selectedFollowing==""){selectedFollowing=""}
                        followed.keys.forEach{k->Pick(k,selectedFollowing==k){selectedFollowing=k}}

                    }
                    if(selectedFollowing.isNotEmpty())Line{
                        Pick(rojLabel("فتح البحث")){followed[selectedFollowing]?.let{v.filter=it;submit()}}
                        Pick(rojLabel("إلغاء المتابعة")){val key=selectedFollowing;selectedFollowing="";v.edit{it.copy(following=it.following-key)}}
                    }
                    if(followed.isEmpty()){Title(rojLabel("تابع فنانيك ووسومك"));Note(rojLabel("اختر متابعة من تفاصيل صورة أو احفظ البحث في المتابعة."))}
                    else Note(v.followStatus)
                    Grid(v,v.followRows,followGrid){open=it}
                }
                v.tab==1 -> Column {
                    if(advanced) Column(Modifier.fillMaxSize().imePadding()){
                        Line{Button(onClick={submit()}){Text(rojLabel("تطبيق"))};Pick(rojLabel("مسح")){v.filter=Filter(feeds=v.filter.feeds);v.presetName=null};Pick(rojLabel("المصادر")){v.tab=2}}
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Presets(v) { v.filter = it }
                            Advanced(v)
                            Spacer(Modifier.height(40.dp))
                        }
                    }else{
                        val items=remember(v.results,v.active,s.aliases){resultOrder(v.results,v.active ?: Filter(),s)}
                        val nearEnd by remember(s.prefetch){derivedStateOf{
                            val info=resultsGrid.layoutInfo
                            info.totalItemsCount>0 && (info.visibleItemsInfo.maxOfOrNull{it.index} ?: -1)>=info.totalItemsCount-s.prefetch-1
                        }}
                        LaunchedEffect(nearEnd,v.working,v.more,v.paused,items.size){
                            if(nearEnd && !v.working && v.more && !v.paused && items.isNotEmpty())v.runSearch(true)
                        }
                        if(!hidden && v.failures.isNotEmpty()){
                            Note(v.failures.joinToString()+(" " + rojLabel("· تحقق من حساب المصدر أو الاتصال")))
                        }
                        if(v.paused && !v.working)Line{
                            Pick(rojLabel("إعادة المحاولة")){v.paused=false;v.runSearch(true)}
                            Pick(rojLabel("فحص المصدر")){v.tab=2}
                        }
                        if(items.isEmpty() && !v.working){
                            Presets(v){v.filter=it;submit()}
                            Title(when{v.active==null->rojLabel("استكشف الصور");v.failures.isNotEmpty()->rojLabel("تعذّر تحميل النتائج");else->rojLabel("لا توجد صور مطابقة")})
                            Line{Pick(rojLabel("المصادر")){v.tab=2};Pick(rojLabel("تعديل الفلاتر")){toggleFilters()}}
                        }
                        Box(Modifier.weight(1f)){
                            Grid(v,items,resultsGrid){open=it}
                            if(resultsGrid.firstVisibleItemIndex>35 && !hidden)SmallFloatingActionButton(
                                onClick={scope.launch{resultsGrid.animateScrollToItem(0)}},modifier=Modifier.align(Alignment.BottomEnd).padding(12.dp)
                            ){androidx.compose.material3.Icon(mihon.icons.materialsymbols.MaterialSymbols.Rounded.ArrowUpward,rojLabel("أعلى الصفحة"))}
                        }
                    }
                }
                else -> Column {
                    val downloads=v.tab==3
                    val saved=remember(s,v.hide,local,v.album,v.smart,downloads,stars) {
                        val smart=s.filters[v.smart]
                        val albumKeys=s.albumKeys(v.album)
                        val rows=s.favorites.filter { p ->
                            p.feed!=Feed.PIN && !(v.hide && p.feed.nsfw) &&
                            (if(downloads) p.key in s.files else
                                (!stars || p.key !in s.files || p.key in s.starredDownloads) && (v.album.isEmpty() || p.key in albumKeys) &&
                                (smart==null || (p.feed in smart.feeds && smart.accepts(p,s.aliases,s.block,v.hide,true)))) &&
                            Filter(text=local).accepts(p,s.aliases,s.block,v.hide,true)
                        }
                        order21(rows,if(downloads)0 else smart?.sort ?: 0)
                    }
                    val current=when { downloads->2; categories || v.album!="" || v.smart!="" ->3; stars->1; else->0 }
                    PrimaryTabRow(selectedTabIndex=current) {
                        listOf(rojLabel("الكل"),rojLabel("المفضلة"),rojLabel("التنزيلات"),rojLabel("الفئات")).forEachIndexed { i,name ->
                            Tab(selected=i==current,onClick={
                                stars=i==1
                                categories=i==3
                                if(!categories){ v.album="";v.smart="" }
                                v.tab=if(i==2)3 else 0
                                scope.launch { grid.scrollToItem(0) }
                            }) { Box(Modifier.height(46.dp),contentAlignment=Alignment.Center){Text(name,fontSize=13.sp,maxLines=1)} }
                        }
                    }
                    AnimatedVisibility(localSearch) { Field((rojLabel("بحث محلي ·") + " ")+saved.size,local){local=it} }
                    if(!downloads && categories) {
                        Line {
                            Pick(rojLabel("الكل"),v.album=="" && v.smart==""){v.album="";v.smart=""}
                            s.albums.keys.forEach { a -> Pick(a,a==v.album){v.album=a;v.smart=""} }
                            Pick(rojLabel("+ فئة")){adding=!adding}
                            Pick(rojLabel("استيراد صور")){picker.launch(arrayOf("image/*"))}
                        }
                        if(adding) {
                            Field(rojLabel("اسم الفئة أو الرئيسية / الفرعية"),albumName){albumName=it}
                            Line {
                                Pick(rojLabel("إنشاء")){
                                    val n=albumName.split("/").map { it.trim() }.filter { it.isNotBlank() }.joinToString("/")
                                    if(n.isNotBlank() && n !in s.albums) {
                                        v.edit { s0->
                                            val levels=n.split("/")
                                            val tree=levels.indices.associate { levels.take(it+1).joinToString("/") to emptySet<String>() }
                                            s0.copy(albums=tree+s0.albums)
                                        }
                                        adding=false;albumName=""
                                    }
                                }
                                if(v.album.isNotBlank()) Pick(rojLabel("إزالة الفئة دون الصور")) {
                                    val a=v.album;v.album="";v.edit { it.copy(albums=it.albums-a) }
                                    eu.kanade.tachiyomi.ui.reader.roj.persistWall(c, "album." + a, eu.kanade.tachiyomi.ui.reader.roj.Wall())
                                }
                            }
                        }
                        if(s.filters.isNotEmpty()) Line {
                            Text(rojLabel("ذكية"))
                            s.filters.keys.forEach { a->Pick(a,v.smart==a){v.album="";v.smart=a} }
                        }
                    }
                    if(saved.any { it.key !in s.files && it.key !in s.previews && it.feed!=Feed.PIN } && !v.online)
                        Line { Pick(rojLabel("جلب المعاينات من المصادر")){v.online=true} }
                    if(saved.isEmpty()) {
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
                            horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center) {
                            Icon(if(downloads) MaterialSymbols.Rounded.Download else MaterialSymbols.Rounded.Photo,
                                null, Modifier.size(48.dp), tint=MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(18.dp))
                            Text(when { local.isNotBlank()->rojLabel("لم نجد صوراً مطابقة"); downloads->rojLabel("لا توجد تنزيلات بعد"); else->rojLabel("لا توجد صور هنا بعد") },
                                style=MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(8.dp))
                            Text(if(downloads)rojLabel("ستظهر هنا الصور التي تنزّلها على جهازك") else rojLabel("اضغط على القلب لحفظ صورة من نتائج البحث"),
                                style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(20.dp))
                            if(local.isNotBlank()) Button(onClick={local=""}) { Text(rojLabel("مسح البحث")) }
                            else Button(onClick={v.tab=2}){Text(rojLabel("تصفّح المصادر"))}
                            TextButton(onClick={picker.launch(arrayOf("image/*"))}){Text(rojLabel("استيراد من الجهاز"))}
                        }
                    }
                    if(saved.isNotEmpty()) Grid(v,saved,grid,open={open=it})
                }
            }
        }
    }
    }
}
@Composable private fun Grid(v:GalleryState,rows:List<Picture>,state:LazyStaggeredGridState,open:(Picture)->Unit) {
    val keys=remember(v.shelf.favorites){v.shelf.favorites.map { it.key }.toSet()}
    var preview by remember{mutableStateOf<Picture?>(null)}
    if(preview!=null)androidx.compose.ui.window.Dialog(onDismissRequest={preview=null}){
        Photo(v,requireNotNull(preview),true,Modifier.fillMaxWidth().heightIn(max=550.dp).aspectRatio(.75f).clickable{preview=null})
    }
    LazyVerticalStaggeredGrid(columns=StaggeredGridCells.Fixed(if(v.shelf.style==4)1 else v.shelf.columns),state=state,contentPadding=PaddingValues(8.dp),
        horizontalArrangement=Arrangement.spacedBy(v.shelf.gap.dp),verticalItemSpacing=v.shelf.gap.dp) {
        items(rows,key={it.key},span={p->if(v.shelf.style==0 && p.height>0 && p.width>p.height*1.62f)StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane}) { p->
            val ratio=if(p.width>0 && p.height>0)(p.width.toFloat()/p.height).coerceIn(.25f,4f) else .85f
            Box(Modifier.animateItem().aspectRatio(when(v.shelf.style){1->1f;2->1.45f;else->ratio}).wallCard().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onLongClick={preview=p},onDoubleClick={if(v.shelf.doubleTap)v.like(p)},onClick={v.viewing=rows;open(p)})) {
                Photo(v,p,false,Modifier.fillMaxSize())
                if(v.shelf.badges && (p.likes!=null || p.hasScore)){
                    Row(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).padding(5.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha=.62f)).padding(horizontal=7.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically){
                        if(p.likes!=null)Icon(MaterialSymbols.RoundedFilled.Favorite,rojLabel("المفضلات"),Modifier.size(14.dp),tint=Color(0xFFFF6374))
                        Text(p.likes?.let{" $it"} ?: "↑ ${p.score}",color=Color.White,fontSize=11.sp)
                    }
                }
                if(v.shelf.showSize && p.width>0)Text("${p.width}×${p.height}",Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopRight).background(Color.Black.copy(alpha=.58f)).padding(4.dp),color=Color.White,fontSize=10.sp)
                if(v.shelf.quickSave && p.feed!=Feed.LOCAL)IconButton(onClick={if(p.key in v.shelf.files)v.msg=rojLabel("محفوظة بالفعل") else v.requestSave(listOf(p))},modifier=Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomRight)){
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha=.58f)),contentAlignment=Alignment.Center){
                        if(p.key in v.busy)CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                        else Icon(if(p.key in v.shelf.files)MaterialSymbols.Rounded.Check else MaterialSymbols.Rounded.Download,rojLabel("تنزيل"),Modifier.size(22.dp),tint=Color.White)
                    }
                }
                IconButton(onClick={v.like(p)},modifier=Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft)) {
                    val liked=if(p.key in v.shelf.files) p.key in v.shelf.starredDownloads else p.key in keys
                    val heart by animateColorAsState(if(liked)MaterialTheme.colorScheme.primary else Color.White,tween(180))
                    val size by animateDpAsState(if(liked)25.dp else 20.dp,spring(dampingRatio=.62f))
                    Surface(shape=if(LocalWallDesign.current == null) RoundedCornerShape(50) else MaterialTheme.shapes.small,color=Color.Black.copy(alpha=.58f)) {
                        Box(Modifier.size(34.dp),contentAlignment=Alignment.Center) {
                            if (liked) {
                                WallIcon(2, rojLabel("إزالة من المفضلة"), Modifier.size(size)) {
                                    Icon(MaterialSymbols.RoundedFilled.Favorite, rojLabel("إزالة من المفضلة"), Modifier.size(size), tint = heart)
                                }
                            } else Icon(MaterialSymbols.Rounded.Favorite, rojLabel("إضافة إلى المفضلة"), Modifier.size(size), tint = heart)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun Photo(v:GalleryState,p:Picture,full:Boolean,modifier:Modifier) {
    val file=v.shelf.files[p.key] ?: (if(!full || !v.online)v.shelf.previews[p.key] else null)
    var bitmap by remember(p.key,file,full){mutableStateOf<ImageBitmap?>(null)}
    var failed by remember(p.key,file){mutableStateOf("")}
    var attempt by remember(p.key){mutableIntStateOf(0)}
    LaunchedEffect(p.key,file,v.net,v.online,attempt,v.shelf.quality,v.shelf.mobile,v.shelf.chosen) {
        failed=""
        try { bitmap=v.image(p,full)?.asImageBitmap() }
        catch(e:CancellationException){throw e}
        catch(e:Exception){failed=when {
            e.message in setOf("403","401","404","429","503","VPN")->e.message!!
            e is java.net.UnknownHostException->"DNS"
            e is java.net.SocketTimeoutException->rojLabel("انتهت المهلة")
            e is IllegalArgumentException->rojLabel("صيغة الملف")
            else->rojLabel("الاتصال")
        }}
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        val b=bitmap
        when {
            b!=null -> {
                val opacity=remember(b){Animatable(0f)}
                LaunchedEffect(b){opacity.animateTo(1f,tween(160))}
                Image(b,p.title,Modifier.fillMaxSize().graphicsLayer { alpha=opacity.value },contentScale=if(full || v.shelf.style !in 1..2)ContentScale.Fit else ContentScale.Crop)
            }
            
            failed.isNotEmpty() -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(MaterialSymbols.Rounded.CloudOff,null)
                Text(p.feed.title+" · "+failed, fontSize=11.sp)
                TextButton(onClick={attempt++}){Text(rojLabel("إعادة"))}
            }
            file==null && !v.online -> Text(p.title.ifBlank { p.feed.title },maxLines=2)
            else -> CircularProgressIndicator(Modifier.size(22.dp))
        }
    }
}


@Composable private fun Viewer(v:GalleryState,p:Picture,close:()->Unit,move:(Picture)->Unit) {
    var zoom by remember(p.key){mutableFloatStateOf(1f)}
    var x by remember(p.key){mutableFloatStateOf(0f)}
    var y by remember(p.key){mutableFloatStateOf(0f)}
    var info by remember(p.key){mutableStateOf(false)}
    var fullscreen by remember{mutableStateOf(false)}
    var chrome by remember{mutableStateOf(false)}
    LaunchedEffect(p.key){v.seen(p)}
    BackHandler(enabled=fullscreen){fullscreen=false}
    var confirm by remember(p.key) {mutableStateOf(false)}
    val pos=v.viewing.indexOfFirst { it.key==p.key }
    fun step(d:Int) { if(pos>=0) v.viewing.getOrNull(pos+d)?.let(move) }
    val saved=v.shelf.favorites.any { it.key==p.key }
    val downloaded=p.key in v.shelf.files
    if(!fullscreen) {
        Details(v,p,close,{fullscreen=true},{info=!info})
    }else Column(Modifier.fillMaxSize().background(Color.Black)) {
        if(chrome)Line{TextButton(onClick={fullscreen=false}){Text(rojLabel("رجوع"))};Text(p.feed.title,color=Color.White)}
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(Color.Black)
            .pointerInput(p.key,v.shelf.doubleTap) {
                detectTapGestures(onTap={chrome=!chrome},onDoubleTap={if(v.shelf.doubleTap)v.like(p) else zoom=if(zoom>1)1f else 2f})
            }.pointerInput(p.key){
                awaitEachGesture{
                    awaitFirstDown(requireUnconsumed=false)
                    var drag=Offset.Zero
                    var multi=false
                    var moved=false
                    do{
                        val event=awaitPointerEvent()
                        if(event.changes.size>1)multi=true
                        val pan=event.calculatePan()
                        drag+=pan
                        if(multi || drag.getDistance()>viewConfiguration.touchSlop)moved=true
                        if(moved){
                            zoom=(zoom*event.calculateZoom()).coerceIn(1f,6f)
                            val mx=size.width*(zoom-1)/2
                            val my=size.height*(zoom-1)/2
                            x=(x+pan.x).coerceIn(-mx,mx);y=(y+pan.y).coerceIn(-my,my)
                            event.changes.forEach{it.consume()}
                        }
                    }while(event.changes.any{it.pressed})
                    if(!multi && moved && zoom==1f){
                        if(kotlin.math.abs(drag.x)>size.width*.20f && kotlin.math.abs(drag.x)>kotlin.math.abs(drag.y))step(if(drag.x<0)1 else -1)
                        else if(drag.y>size.height*.13f)fullscreen=false
                    }
                }
            }) {
            Photo(v,p,true,Modifier.fillMaxSize().graphicsLayer {scaleX=zoom;scaleY=zoom;translationX=x;translationY=y})
        }
        if(chrome)Line {
            val liked=v.shelf.liked(p.key)
            Pick(if(liked)rojLabel("في المفضلة") else rojLabel("إضافة للمفضلة"),liked){v.like(p)}
            if(!downloaded && p.key !in v.busy) Pick(rojLabel("تنزيل")){v.requestSave(listOf(p))}
            if(!v.online && !downloaded && p.feed!=Feed.PIN) Pick(rojLabel("جلب الصورة")){v.online=true}
            Pick(rojLabel("التفاصيل والفئات"),info){info=!info}
            if(saved) Pick(rojLabel("حذف")){confirm=true}
        }
    }
    if(info)androidx.compose.ui.window.Dialog(onDismissRequest={info=false}){
        Surface(shape=RoundedCornerShape(18.dp)){
        Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState())) {
            Line{Pick(rojLabel("إغلاق")){info=false};if(saved)Pick(rojLabel("حذف")){confirm=true}}
            if(p.title.isNotBlank()) Note(p.title)
            if(saved) {
                var custom by remember(p.key){mutableStateOf(p.title)}
                var tags by remember(p.key){mutableStateOf("")}
                Field(rojLabel("اسم الصورة أو الشخص"),custom){custom=it}
                Field(rojLabel("إضافة وسوم محلية"),tags){tags=it}
                Line { Pick(rojLabel("حفظ بيانات الصورة")){
                    val changed=p.copy(title=custom,tags=(p.tags+parts(tags)).distinct())
                    v.edit { s0->s0.copy(favorites=s0.favorites.map { if(it.key==p.key)changed else it }) }
                    v.viewing=v.viewing.map { if(it.key==p.key)changed else it }
                    tags=""
                    move(changed)
                } }
            }
            if(p.artist.isNotBlank()) Line { Pick(p.artist){v.filter=Filter(artist=p.artist,feeds=setOf(p.feed));v.tab=1;close()} }
            if(saved) Line {
                Text(rojLabel("الفئات"))
                v.shelf.albums.forEach { (a,set)->
                    Pick(a,p.key in set){v.edit { s->
                        val old=s.albums[a].orEmpty()
                        s.copy(albums=s.albums+(a to if(p.key in old)old-p.key else old+p.key))
                    }}
                }
            }
            if(p.tags.isNotEmpty()) Note(rojLabel("اضغط على الوسم لإضافته إلى شروط البحث"))
            FlowRow(Modifier.padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                p.tags.forEach { tag->
                    val list=parts(v.filter.include)
                    Pick(tag,canonical(tag) in list){
                        val t=canonical(tag)
                        v.filter=v.filter.copy(include=(if(t in list)list-t else list+t).joinToString(", "))
                    }
                }
            }
        }
    }
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(rojLabel("إزالة من المكتبة؟"))},
        text={Text(rojLabel("ستُحذف النسخة المحلية أيضاً إن وجدت."))},
        confirmButton={TextButton(onClick={v.remove(p);close()}){Text(rojLabel("حذف"))}},
        dismissButton={TextButton(onClick={confirm=false}){Text(rojLabel("إلغاء"))}})
}
