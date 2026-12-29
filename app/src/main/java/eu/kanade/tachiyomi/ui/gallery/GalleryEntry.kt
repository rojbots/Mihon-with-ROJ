// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import eu.kanade.tachiyomi.ui.reader.roj.WallIcon
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.lifecycle.ViewModelProvider
import eu.kanade.tachiyomi.ui.main.MainActivity
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.*

internal fun Context.galleryPrefs()=getSharedPreferences("roj-gallery-policy",Context.MODE_PRIVATE)

@Composable fun FirstGalleryNotice() {
    val prefs=LocalContext.current.galleryPrefs()
    var show by remember { mutableStateOf(!prefs.getBoolean("notice",false)) }
    fun done() { prefs.edit().putBoolean("notice",true).apply(); show=false }
    if(show) AlertDialog(onDismissRequest={done()}, title={ Text(rojLabel("مصادر الصور · NSFW")) },
        text={ Text(rojLabel("تضم مكتبة الصور مصادر قد تعرض محتوى للبالغين. تظهر هذه المصادر في القائمة العامة بعلامة NSFW. يمكنك إخفاؤها في أي وقت من إعدادات مكتبة الصور.")) },
        confirmButton={ TextButton(onClick={done()}) { Text(rojLabel("فهمت")) } })
}


private val LibraryMode = staticCompositionLocalOf<MutableState<Boolean>> { error("Library host required") }

@Composable
internal fun LibraryHost(manga: @Composable () -> Unit) {
    val photos = remember { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    val activity = LocalActivity.current as? MainActivity
    CompositionLocalProvider(LibraryMode provides photos) {
        Box(Modifier.fillMaxSize()) {
            Box(if (photos.value) Modifier.clearAndSetSemantics {} else Modifier) { manga() }
            AnimatedVisibility(
                visible = photos.value,
                enter = fadeIn(tween(110)),
                exit = fadeOut(tween(95)),
            ) {
                holder.SaveableStateProvider("roj.photos") {
                    if (activity != null) {
                        val state = remember(activity) {
                            ViewModelProvider(activity, ViewModelProvider.AndroidViewModelFactory(activity.application))[GalleryState::class.java]
                        }
                        DisposableEffect(state) { onDispose { state.pauseBrowsing() } }
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
                            GalleryScreen(state) { photos.value = false }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryHeader(search:()->Unit, filter:()->Unit, active:Boolean=false,left:(@Composable ()->Unit)?=null,title:String?=null) {
    val mode = LibraryMode.current
    val cs = MaterialTheme.colorScheme
    val selected=mode.value
    val position=remember { Animatable(1f) }
    LaunchedEffect(selected) {
        position.animateTo(if(selected) 0f else 1f, tween(280,easing=FastOutSlowInEasing))
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal=2.dp)){
            val side=headerSide(maxWidth.value).dp
            val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
            Row(Modifier.align(Alignment.CenterStart).width(side-4.dp).clipToBounds(),verticalAlignment=Alignment.CenterVertically){
            if(left!=null) left() else IconButton(onClick=filter,modifier=Modifier){
                Icon(MaterialSymbols.Rounded.FilterList,rojLabel("الفلاتر"),tint=if(active)cs.primary else cs.onSurface)
            }
            } 
            Row(Modifier.align(Alignment.CenterEnd).width(side-4.dp).clipToBounds(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
                if(title!=null && side>=100.dp) Text(title,fontSize=12.sp,maxLines=1,modifier=Modifier.widthIn(max=48.dp),overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                IconButton(onClick=search){
                WallIcon(0, rojLabel("البحث")) { Icon(MaterialSymbols.Rounded.Search,rojLabel("البحث")) } }
            }
            BoxWithConstraints(Modifier.align(Alignment.Center).padding(horizontal=side).widthIn(max=186.dp).fillMaxWidth()
                .height(34.dp).clip(CircleShape).background(cs.surfaceContainerHigh)
                .border(1.dp,cs.outlineVariant,CircleShape).padding(3.dp)
                .pointerInput(Unit){
                    var distance=0f
                    detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={
                        if(kotlin.math.abs(distance)>size.width*.15f) mode.value=distance<0f
                    }) { change,dx->change.consume();distance+=dx }
                }) {
                val half=maxWidth/2
                Box(Modifier.offset(x=half*position.value).width(half).fillMaxHeight().background(cs.primary,CircleShape))
                Row(Modifier.fillMaxSize()){
                    listOf(true,false).forEach { image ->
                        val fg by animateColorAsState(if(image==selected) cs.onPrimary else cs.onSurface,tween(170))
                        Row(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).selectable(
                            selected=image==selected, role=Role.Tab, onClick={mode.value=image}),
                            horizontalArrangement=Arrangement.spacedBy(3.dp,Alignment.CenterHorizontally),
                            verticalAlignment=Alignment.CenterVertically){
                            if(half>=60.dp*fontScale) Text(if(image)rojLabel("صور") else rojLabel("مانغا"),color=fg,fontSize=12.sp,maxLines=1)
                            Icon(if(image)MaterialSymbols.Rounded.Photo else MaterialSymbols.Rounded.Book,
                                if(image)rojLabel("صور") else rojLabel("مانغا"),Modifier.size(16.dp),tint=fg)
                        }
                    }
                }
            }
        }
    }
}

// Symmetric gutters leave a four-dp gap even with long progress labels.
internal fun headerSide(width:Float)=minOf(118f, (width-88f).coerceAtLeast(8f)/2f)
