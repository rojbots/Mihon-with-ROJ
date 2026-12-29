// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.*
import mihon.icons.materialsymbols.roundedfilled.Favorite

@Composable internal fun Details(v:GalleryState,p:Picture,back:()->Unit,expand:()->Unit,edit:()->Unit){
    val c=LocalContext.current
    val liked=v.shelf.liked(p.key)
    var picked by remember(p.key){mutableStateOf("")}
    var data by remember(p.key){mutableStateOf(false)}
    var tags by remember(p.key){mutableStateOf(true)}
    val ratio=if(p.width>0 && p.height>0)(p.width.toFloat()/p.height).coerceIn(.68f,3f) else 1f
    val source=when(p.feed){
        Feed.DAN,Feed.DONSAFE,Feed.E621,Feed.E926->"https://"+p.feed.host+"/posts/"+p.id
        Feed.GEL,Feed.SAFE,Feed.RULE->"https://"+p.feed.host.removePrefix("api.")+"/index.php?page=post&s=view&id="+p.id
        Feed.KON,Feed.KONSAFE,Feed.YAN->"https://"+p.feed.host+"/post/show/"+p.id
        Feed.WALL->"https://wallhaven.cc/w/"+p.id
        Feed.ZERO->"https://www.zerochan.net/"+p.id
        Feed.DERPI->"https://derpibooru.org/images/"+p.id
        else->p.full
    }
    fun browse(t:String){
        v.filter=Filter(include=t,feeds=setOf(p.feed));back();v.runSearch()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color.Black)){
            Photo(v,p,true,Modifier.fillMaxSize().combinedClickable(onClick=expand,onDoubleClick={if(v.shelf.doubleTap)v.like(p) else expand()}))
            FilledTonalIconButton(onClick=back,modifier=Modifier.align(Alignment.TopStart).padding(6.dp)){Icon(MaterialSymbols.Rounded.Close,rojLabel("رجوع"))}
            FilledTonalIconButton(onClick={data=!data},modifier=Modifier.align(Alignment.TopEnd).padding(6.dp)){Icon(MaterialSymbols.Rounded.Info,rojLabel("التفاصيل"))}
        }
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.SpaceEvenly){
            IconButton(onClick={v.like(p)}){Icon(if(liked)MaterialSymbols.RoundedFilled.Favorite else MaterialSymbols.Rounded.Favorite,rojLabel("المفضلة"),tint=if(liked)Color(0xFFF45665) else MaterialTheme.colorScheme.onSurface)}
            IconButton(onClick={if(!liked && p.key !in v.shelf.files)v.like(p);edit()}){Icon(MaterialSymbols.Rounded.Bookmark,rojLabel("الفئات"))}
            IconButton(enabled=p.key !in v.shelf.files && p.key !in v.busy,onClick={v.requestSave(listOf(p))}){
                if(p.key in v.busy)CircularProgressIndicator(Modifier.size(20.dp))
                else Icon(if(p.key in v.shelf.files)MaterialSymbols.Rounded.Check else MaterialSymbols.Rounded.Download,rojLabel("تنزيل"))
            }
            IconButton(enabled=source.isNotBlank(),onClick={
                val send=android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,source)
                runCatching{c.startActivity(android.content.Intent.createChooser(send,rojLabel("مشاركة رابط المنشور")))}
            }){Icon(MaterialSymbols.Rounded.Share,rojLabel("مشاركة"))}
            IconButton(onClick=edit){Icon(MaterialSymbols.Rounded.MoreVert,rojLabel("المزيد"))}
        }
        HorizontalDivider()
        if(p.title.isNotBlank())Title(p.title)
        Line{
            Text(p.feed.title,style=MaterialTheme.typography.titleMedium)
            if(p.feed.nsfw)Text("NSFW",color=MaterialTheme.colorScheme.error)
            p.likes?.let{Text(rojLabel("المفضلات") + " $it")}
            if(p.hasScore)Text((rojLabel("النقاط") + " ")+p.score)
            p.views?.let{Text(rojLabel("المشاهدات") + " $it")}
            p.comments?.let{Text(rojLabel("التعليقات") + " $it")}
        }
        if(p.artist.isNotBlank())Line{
            Text(p.artist)
            Pick(rojLabel("متابعة الفنان")){v.follow(p.artist,Filter(artist=p.artist,feeds=setOf(p.feed)))}
            Pick(rojLabel("أعماله")){v.filter=Filter(artist=p.artist,feeds=setOf(p.feed));back();v.runSearch()}
        }
        if(p.by.isNotBlank())Line{
            Text((rojLabel("الناشر ·") + " ")+p.by)
            Pick(rojLabel("متابعة")){v.follow(p.feed.title+" · "+p.by,Filter(uploader=p.by,feeds=setOf(p.feed)))}
        }
        if(!v.online && p.key !in v.shelf.files)Line{Pick(rojLabel("جلب الأصل")){v.online=true}}
        for(link in listOf(source,p.origin).filter{it.startsWith("https://")}.distinct()){
            OutlinedButton(modifier=Modifier.fillMaxWidth().padding(horizontal=14.dp),onClick={
                if(v.shelf.protectedOnly)v.msg=rojLabel("التصفح الخارجي غير متاح في الوضع المحمي")
                else runCatching{CustomTabsIntent.Builder().build().launchUrl(c,Uri.parse(link))}.onFailure{v.msg=rojLabel("تعذر فتح المصدر")}
            }){Text(Uri.parse(link).host.orEmpty()+" ↗")}
        }
        TextButton(onClick={tags=!tags}){Text((rojLabel("الوسوم ·") + " ")+p.tags.size)}
        AnimatedVisibility(tags){
            Column{
                val chars=p.characters.split(' ').filter{it.isNotBlank()}
                val works=p.series.split(' ').filter{it.isNotBlank()}
                val groups=listOf(rojLabel("العمل") to works,rojLabel("الشخصيات") to chars,rojLabel("عام") to (p.tags-works.toSet()-chars.toSet()))
                groups.forEachIndexed{i,(title,items)->
                    if(items.isNotEmpty()){
                        Title(title)
                        val color=listOf(MaterialTheme.colorScheme.tertiaryContainer,MaterialTheme.colorScheme.secondaryContainer,MaterialTheme.colorScheme.primaryContainer)[i]
                        FlowRow(Modifier.padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            items.forEach{t->Surface(onClick={picked=t},color=color,shape=RoundedCornerShape(9.dp)){
                                Text(t.replace('_',' '),Modifier.padding(horizontal=9.dp,vertical=5.dp),fontSize=13.sp)
                            }}
                        }
                    }
                }
            }
        }
        TextButton(onClick={data=!data}){Text((rojLabel("تفاصيل الملف ·") + " ")+p.width+" × "+p.height)}
        AnimatedVisibility(data){
            Note(listOf(p.id,p.full.substringBefore('?').substringAfterLast('.').uppercase().take(6),p.rating,p.date,p.sizeBytes.takeIf{it>0}?.let{"$it bytes"}.orEmpty(),p.album).filter{it.isNotBlank()}.joinToString(" · "))
        }
        Spacer(Modifier.height(40.dp))
    }
    if(picked.isNotBlank()){
        val t=picked
        var count by remember(t){mutableStateOf<Int?>(null)}
        LaunchedEffect(t){count=runCatching{v.net.suggest(p.feed,t,v.shelf).firstOrNull{canonical(it.name)==canonical(t)}?.count}.getOrNull()}
        AlertDialog(onDismissRequest={picked=""},title={Text(t.replace('_',' '))},text={
            Column{
                count?.let{Note("$it " + rojLabel("صورة"))}
                fun join(s:String)=(parts(s)+t).distinct().joinToString(", ")
                Line{Pick(rojLabel("مطلوب")){v.filter=v.filter.copy(include=join(v.filter.include));picked=""}
                    Pick(rojLabel("أو")){v.filter=v.filter.copy(any=join(v.filter.any));picked=""}
                    Pick(rojLabel("استبعاد")){v.filter=v.filter.copy(exclude=join(v.filter.exclude));picked=""}}
                Line{Pick(rojLabel("متابعة")){v.follow(t,Filter(include=t,feeds=setOf(p.feed)));picked=""}
                    Pick(rojLabel("نسخ")){c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("tag",t));picked=""}}
            }
        },confirmButton={TextButton(onClick={browse(t)}){Text(rojLabel("بحث"))}},dismissButton={TextButton(onClick={picked=""}){Text(rojLabel("إغلاق"))}})
    }
}
