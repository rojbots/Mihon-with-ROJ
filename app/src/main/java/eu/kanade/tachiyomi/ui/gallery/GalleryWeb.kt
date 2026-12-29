// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import android.net.Uri
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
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

/** These integrations run only in the user's browser. No cookie collection or page scripting. */
enum class WebGallery(val title:String,val nsfw:Boolean,val prefix:String) {
    GEL("Gelbooru",true,"https://gelbooru.com/index.php?page=post&s=list&tags="),
    OPEN("Openverse",true,"https://openverse.org/search/image?q="),
    HITOMI(rojLabel("Hitomi · الويب"),true,"https://hitomi.la/search.html?"),
    LUS(rojLabel("Luscious · الويب"),true,"https://www.luscious.net/albums/list/?tagged="),
    AP("Anime-Pictures",true,"https://anime-pictures.net/posts?search_tag="),
    SANKAKU("Sankaku",true,"https://chan.sankakucomplex.com/?tags="),
    REAL("Realbooru",true,"https://realbooru.com/index.php?page=post&s=list&tags="),
    XBOORU("Xbooru",true,"https://xbooru.com/index.php?page=post&s=list&tags="),
    TBIB("TBIB",true,"https://tbib.org/index.php?page=post&s=list&tags="),
    SAKUGA("Sakugabooru",true,"https://www.sakugabooru.com/post?tags="),
    PIXIV("Pixiv",true,"https://www.pixiv.net/en/tags/"),
    DEVIANT("DeviantArt",true,"https://www.deviantart.com/search?q="),
    ARTSTATION("ArtStation",true,"https://www.artstation.com/search?sort_by=relevance&query="),
    BEHANCE("Behance",true,"https://www.behance.net/search/projects?search="),
    PEXELS("Pexels",false,"https://www.pexels.com/search/"),
    UNSPLASH("Unsplash",false,"https://unsplash.com/s/photos/"),
    PIXABAY("Pixabay",false,"https://pixabay.com/images/search/"),
    FLICKR("Flickr",true,"https://www.flickr.com/search/?text="),
    ZEROCHAN("Zerochan",true,"https://www.zerochan.net/"),
    TUMBLR("Tumblr",true,"https://www.tumblr.com/search/"),
    REDDIT("Reddit",true,"https://www.reddit.com/search/?q="),
    BLUESKY("Bluesky",true,"https://bsky.app/search?q="),
    MET("The Met",true,"https://www.metmuseum.org/art/collection/search?q="),
    EUROPEANA("Europeana",true,"https://www.europeana.eu/en/search?query=");
    fun link(query:String):String {
        if(query.isBlank())return "https://"+prefix.removePrefix("https://").substringBefore('/')+"/"
        val term=if(this==UNSPLASH)query.replace(' ','-') else query
        return prefix+Uri.encode(term)+when(this) {
            PIXIV -> "/artworks"
            PEXELS,PIXABAY -> "/"
            else -> ""
        }
    }
}

@Composable internal fun Website(v:GalleryState,site:WebGallery) {
    if(v.hide && site.nsfw)return
    val c=LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val terms=v.filter.terms(v.shelf.aliases).joinToString(" ")
    val query=if(site==WebGallery.GEL) terms else terms.replace('_',' ')
    val target=site.link(query)
    OutlinedButton(onClick={
        if(v.shelf.protectedOnly) v.msg=rojLabel("المتصفح خارج ضمانات الاتصال المحمي.")
        else confirm=true
    }) {
        Text(site.title)
        if(site.nsfw) Text("  NSFW",fontSize=11.sp,color=MaterialTheme.colorScheme.error)
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={Text(site.title)},
        text={Column {
            Text(rojLabel("سيُفتح الموقع باستخدام جلسة المتصفح. لا يتحكم ROJ في سجل المتصفح أو مسار اتصاله."))
            if(query.isNotBlank()) Note(rojLabel("سيُرسل البحث التالي فقط دون شروط الاستبعاد والفرز") + " · $query")
        }},
        dismissButton={TextButton(onClick={confirm=false}){Text(rojLabel("إلغاء"))}},
        confirmButton={TextButton(onClick={
            confirm=false
            if(!v.shelf.protectedOnly && !(site.nsfw && v.hide)) {
                try { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(c,Uri.parse(target)) }
                catch (_:Exception){v.msg=rojLabel("لا يوجد متصفح متاح")}
            }
        }){Text(rojLabel("فتح الموقع"))}})
}

