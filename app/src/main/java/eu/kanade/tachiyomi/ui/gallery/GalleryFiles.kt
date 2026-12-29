// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract as Docs
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val fileLock=Mutex()
private fun safeName(input:String):String = input.map{ if(it in "/\\:*?\"<>|" || it.isISOControl())'_' else it }.joinToString("").trim(' ','.').take(60).ifBlank{"Unknown"}
fun Picture.outputName(pattern:String,index:Int,query:String,ext:String):List<String>{
    val fields=mapOf("artist" to artist,"character" to characters,"copyright" to series,
        "id" to id,"source" to feed.title,"tags" to tags.take(4).joinToString("_"),"date" to date.take(10),
        "width" to width.toString(),"height" to height.toString(),"index" to index.toString().padStart(4,'0'),
        "album" to album.ifBlank{query.ifBlank{"Batch"}},"search" to query,"preset" to query,"rating" to rating,
        "md5" to digest,"extension" to ext)
    val segments=pattern.removeSuffix(".{extension}").split('/').filter{it.isNotBlank()}.take(6).map{part->
        safeName(Regex("\\{([a-z_]+)\\}").replace(part){ match->safeName(fields[match.groupValues[1]].orEmpty()) })
    }.ifEmpty{listOf(safeName(id))}
    return segments.dropLast(1)+(segments.last().removeSuffix("."+ext)+"."+ext)
}
suspend fun exportPicture(c:Context,s:Shelf,p:Picture,bytes:ByteArray,index:Int,bulk:Boolean,query:String,mime:String)=withContext(Dispatchers.IO){
    val a=s.account(p.feed)
    val tree=Uri.parse(a.folder.ifBlank{s.folder})
    val cr=c.contentResolver
    val ext=when(mime){"image/jpeg"->"jpg";"image/png"->"png";"image/webp"->"webp";"image/avif"->"avif";"image/gif"->"gif";"image/bmp"->"bmp";else->error("format")}
    val path=p.outputName(a.pattern.ifBlank{if(bulk)s.batchTemplate else s.template},index,query,ext)
    fileLock.withLock{
        var dir=Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree))
        fun child(name:String):Uri?{
            val u=Docs.buildChildDocumentsUriUsingTree(tree,Docs.getDocumentId(dir))
            cr.query(u,arrayOf(Docs.Document.COLUMN_DOCUMENT_ID,Docs.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{ cur->
                while(cur.moveToNext())if(cur.getString(1)==name)return Docs.buildDocumentUriUsingTree(tree,cur.getString(0))
            }
            return null
        }
        path.dropLast(1).forEach{dir=child(it) ?: requireNotNull(Docs.createDocument(cr,dir,Docs.Document.MIME_TYPE_DIR,it))}
        var name=path.last()
        if(child(name)!=null)name=name.substringBeforeLast('.')+"_"+safeName(p.id)+"."+ext
        val file=requireNotNull(Docs.createDocument(cr,dir,mime,name))
        try{requireNotNull(cr.openOutputStream(file)).use{out->
            var i=0
            while(i<bytes.size){ensureActive();val n=minOf(65536,bytes.size-i);out.write(bytes,i,n);i+=n}
        }}catch(e:Exception){runCatching{Docs.deleteDocument(cr,file)};throw e}
    }
}
