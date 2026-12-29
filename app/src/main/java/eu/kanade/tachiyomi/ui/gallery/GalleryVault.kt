// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.gallery

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** All writes are serialized, including incoming shares. Never reset an unreadable index. */
class GalleryVault(context: Context) {
    private val root = File(context.noBackupFilesDir,"roj-gallery-1")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key by lazy {
        synchronized(keyLock) {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(alias,null) as? SecretKey) ?: run {
                check(!File(root,index).exists())
                val gen = KeyGenerator.getInstance("AES","AndroidKeyStore")
                gen.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                gen.generateKey()
            }
        }
    }
    private fun read(name: String): ByteArray {
        val bytes = AtomicFile(File(root,name)).readFully()
        require(bytes.size >= 28)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,bytes,0,12))
        c.updateAAD(name.toByteArray())
        return c.doFinal(bytes,12,bytes.size-12)
    }
    private fun write(name: String, bytes: ByteArray) {
        root.mkdirs()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key)
        require(c.iv.size == 12)
        c.updateAAD(name.toByteArray())
        val file = AtomicFile(File(root,name))
        val stream = file.startWrite()
        try {
            stream.write(c.iv)
            stream.write(c.doFinal(bytes))
            file.finishWrite(stream)
        } catch (e:Throwable) {
            file.failWrite(stream)
            throw e
        }
    }
    private fun current(): Shelf {
        val f = File(root,index)
        if (!f.exists() && !File(root,index+".bak").exists()) return Shelf()
        return json.decodeFromString(Shelf.serializer(),read(index).decodeToString())
    }
    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { current() } }
    suspend fun edit(change:(Shelf)->Shelf) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val next = change(current())
            write(index,json.encodeToString(Shelf.serializer(),next).toByteArray())
            next
        }
    }
    suspend fun bytes(name:String) = withContext(Dispatchers.IO) {
        require(name.matches(Regex("[a-f0-9-]{36}")))
        read(name)
    }
    suspend fun download(p:Picture, bytes:ByteArray): Shelf = withContext(Dispatchers.IO) {
        val file = UUID.randomUUID().toString()
        write(file,bytes)
        var old: String? = null
        val result = edit { s ->
            old = s.files[p.key]
            s.copy(files=s.files+(p.key to file),
                starredDownloads=if(s.liked(p.key)) s.starredDownloads+p.key else s.starredDownloads,
                favorites=if (s.favorites.any { it.key==p.key })
                s.favorites.map { if(it.key==p.key) it.copy(width=p.width,height=p.height) else it } else listOf(p)+s.favorites)
        }
        old?.let { File(root,it).delete() }
        result
    }
    suspend fun preview(p:Picture, bytes:ByteArray):Shelf = withContext(Dispatchers.IO) {
        val file=UUID.randomUUID().toString()
        write(file,bytes)
        val result=edit { s->
            if(s.favorites.any { it.key==p.key } && p.key !in s.files && p.key !in s.previews)
                s.copy(previews=s.previews+(p.key to file)) else s
        }
        if(result.previews[p.key]!=file) File(root,file).delete()
        result
    }
    suspend fun remove(p:Picture) = withContext(Dispatchers.IO) {
        var old:String? = null
        var preview:String? = null
        val result = edit { s ->
            old = s.files[p.key]
            preview=s.previews[p.key]
            s.copy(starredDownloads=s.starredDownloads-p.key,previews=s.previews-p.key,files=s.files-p.key,favorites=s.favorites.filterNot { it.key==p.key },
                albums=s.albums.mapValues { it.value-p.key })
        }
        old?.let { File(root,it).delete() }
        preview?.let { File(root,it).delete() }
        result
    }
    companion object {
        private const val alias = "roj.gallery.v1"
        private const val index = "catalog"
        private val mutex = Mutex()
        private val keyLock = Any()
    }
}
