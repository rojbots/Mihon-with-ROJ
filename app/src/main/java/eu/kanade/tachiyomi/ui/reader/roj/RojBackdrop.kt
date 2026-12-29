// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import org.json.JSONObject

private var wallRevision by mutableIntStateOf(0)
private fun Context.walls() = getSharedPreferences("roj.local.walls", Context.MODE_PRIVATE)

internal fun readWall(context: Context, id: String): Wall {
    val raw = context.walls().getString(id, null) ?: return Wall()
    return runCatching {
        val o = JSONObject(raw)
        Wall(
            o.getString(
                "uri",
            ),
            o.getBoolean(
                "video",
            ),
            o.getDouble("z").toFloat().coerceIn(if (o.getString("uri").startsWith("art:")) .5f else 1f, 6f),
            o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.getDouble("a").toFloat().coerceIn(0f, 1f),
            o.getBoolean("fit"), o.optInt("frame").coerceIn(0, 4), o.optDouble("dim", 0.0).toFloat().coerceIn(0f, .85f),
            alternate = o.optBoolean("alternate"),
            template = o.optInt("template", -1).takeIf { it in 0..3 },
        )
    }.getOrDefault(Wall())
}

@Composable internal fun wall(id: String): Wall {
    val context = LocalContext.current
    return remember(id, wallRevision, context) { readWall(context, id) }
}

internal fun persistWall(c: Context, id: String, w: Wall) {
    val edit = c.walls().edit()
    if (w.uri.isBlank()) {
        edit.remove(id)
    } else {
        edit.putString(
            id,
            JSONObject().put("uri", w.uri).put("video", w.video).put("z", w.zoom.toDouble())
                .put("x", w.x.toDouble()).put("y", w.y.toDouble()).put("a", w.opacity.toDouble())
                .put("fit", w.fit).put("frame", w.frame).put("dim", w.dim.toDouble())
                .put("alternate", w.alternate).put("template", w.template ?: -1).toString(),
        )
    }
    edit.apply()
    wallRevision++
}

// Shared surfaces (e.g. a pager) have the same bounds even before a particular page is opened.
private fun surfaceKey(id: String) = when {
    id.startsWith("cat_") || id.startsWith("sub_") -> "library"
    id.startsWith("preset.") || id.startsWith("filter.") -> "filters"
    id.startsWith("feed.card.") || id.startsWith("card.") -> id
    id.startsWith("feed.") || id.startsWith("search.") -> "results"
    id.startsWith("album.") || id.startsWith("smart.") -> "albums"
    else -> id
}

internal fun isWallCard(id: String) = id.startsWith("card.") || id.startsWith("feed.card.") ||
    id.startsWith("cover.") || id.startsWith("badge.")

// Only retain pixel sizes, never activities, views or the media itself.
private val sizes = mutableStateMapOf<String, IntSize>()
internal fun measuredWall(id: String) = sizes[surfaceKey(id)]
internal fun Modifier.measureWall(id: String) = onSizeChanged { size ->
    if (size.width > 0 && size.height > 0) {
        val key = surfaceKey(id)
        if (sizes.size >= 256 && key !in sizes) sizes.remove(sizes.keys.first())
        sizes[key] = size
    }
}

@Composable fun HasWall(id: String) = wall(id).uri.isNotEmpty()

@Composable fun RojBackdrop(id: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val w = wall(id)
    val card = isWallCard(id)
    var visible by remember(id) { mutableStateOf(false) }
    val visibility = if (card && w.media) {
        Modifier.onGloballyPositioned { node ->
            val bounds = node.boundsInWindow()
            visible = node.isAttached && bounds.height > node.size.height * .25f && bounds.width > 0
        }
    } else {
        Modifier
    }
    Box(modifier.zIndex(-1f).measureWall(id).then(visibility).clipToBounds()) {
        if (w.uri.isNotBlank() && (!card || !w.media || visible)) {
            WallContent(w, card, Modifier.matchParentSize())
        }
    }
}

@Composable internal fun WallContent(
    w: Wall,
    card: Boolean,
    modifier: Modifier,
    onRatio: (Float) -> Unit = {},
    onError: () -> Unit = {},
) {
    Box(modifier.clipToBounds()) {
        val layer = Modifier.matchParentSize()
        when {
            w.media -> WallMedia(w, layer, if (card) 1080 else 2048, onRatio, onError)
            w.illustration != null -> IllustratedWall(w, card, layer)
            w.uri.startsWith("style:") -> LegacyWall(w, layer)
        }
        if (w.dim > 0f) Box(layer.background(Color.Black.copy(alpha = w.dim)))
        if (card) Box(layer.background(MaterialTheme.colorScheme.surface.copy(alpha = .22f)))
        if (w.frame > 0) WallFrame(w.frame, layer)
    }
}

@Composable private fun WallMedia(
    w: Wall, modifier: Modifier, limit: Int,
    onRatio: (Float) -> Unit, onError: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var started by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val listener = LifecycleEventObserver { _, _ ->
            started =
                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener) }
    }
    if (!started) return
    val c = LocalContext.current
    val uri = remember(w.uri) { Uri.parse(w.uri) }
    key(uri) {
        if (w.video) {
            AndroidView(
                factory = { VideoWall(it, uri, onRatio, onError) },
                modifier = modifier.graphicsLayer {
                    clip = true
                    alpha = w.opacity
                },
                onRelease = { it.stopVideo() },
                update = { it.wall = w },
            )
        } else {
            val request = remember(c, uri, limit) {
                ImageRequest.Builder(c).data(uri).size(limit).scale(Scale.FIT).crossfade(false).build()
            }
            val painter = rememberAsyncImagePainter(request)
            val state by painter.state.collectAsState()
            val image = (state as? AsyncImagePainter.State.Success)?.result?.image
            LaunchedEffect(state) {
                if (state is AsyncImagePainter.State.Error) onError()
                if (image != null && image.height > 0) onRatio(image.width.toFloat() / image.height)
            }
            if (image != null && image.width > 0 && image.height > 0) {
                Canvas(modifier) {
                    if (size.isEmpty()) return@Canvas
                    val pos = w.place(size.width / size.height, image.width.toFloat() / image.height)
                    val destination = Size(pos.width * size.width, pos.height * size.height)
                    translate(pos.left * size.width, pos.top * size.height) {
                        with(painter) { draw(destination, alpha = w.opacity) }
                    }
                }
            }
        }
    }
}

private class VideoWall(
    c: Context,
    val uri: Uri,
    val onRatio: (Float) -> Unit,
    val onError: () -> Unit,
) : TextureView(c), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var ratio = 0f
    var wall = Wall()
        set(value) {
            field = value
            resize()
        }

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    private fun resize() {
        if (ratio <= 0 || width <= 0 || height <= 0) return
        val pos = wall.place(width.toFloat() / height, ratio)
        setTransform(
            Matrix().apply {
                setScale(pos.width, pos.height)
                postTranslate(pos.left * width, pos.top * height)
            },
        )
    }

    fun stopVideo() {
        player?.release()
        player = null
    }

    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
        runCatching {
            val p = MediaPlayer()
            player = p
            val surface = Surface(t)
            try {
                p.setSurface(surface)
            } finally {
                surface.release()
            }
            p.setVolume(0f, 0f)
            p.isLooping = true
            p.setOnErrorListener { failed, _, _ ->
                if (failed === player) {
                    stopVideo()
                    onError()
                }
                true
            }
            p.setOnVideoSizeChangedListener { current, x, y ->
                if (current === player && x > 0 && y > 0) {
                    ratio = x.toFloat() / y
                    onRatio(ratio)
                    resize()
                }
            }
            p.setOnPreparedListener { if (it === player) it.start() }
            p.setDataSource(context, uri)
            p.prepareAsync()
        }.onFailure {
            stopVideo()
            onError()
        }
    }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) = resize()
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
        stopVideo()
        return true
    }
}
