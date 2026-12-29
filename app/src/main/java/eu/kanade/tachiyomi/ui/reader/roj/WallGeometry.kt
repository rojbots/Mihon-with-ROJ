// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

internal data class Wall(
    val uri: String = "",
    val video: Boolean = false,
    val zoom: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val opacity: Float = .45f,
    val fit: Boolean = false,
    val frame: Int = 0,
    val dim: Float = 0f,
    val alternate: Boolean = false,
    val template: Int? = null,
) {
    val illustration get() = uri.removePrefix("art:").toIntOrNull()?.takeIf { uri.startsWith("art:") && it in 0..3 }
    val design get() = illustration ?: template?.takeIf { it in 0..3 }
    val media get() = uri.startsWith("content:") || uri.startsWith("file:")
}

// All measurements are fractions of the viewport, not of the decoded bitmap.
// Pan the original media before clipping so either edge is reachable at 1x.
internal data class Placement(val width: Float, val height: Float, val x: Float, val y: Float) {
    val left get() = (1f - width) / 2f + x
    val top get() = (1f - height) / 2f + y
}

internal fun Wall.place(viewport: Float, media: Float): Placement {
    val factor = media / viewport
    val h = (if (fit) minOf(1f, 1f / factor) else maxOf(1f, 1f / factor)) * zoom.coerceIn(1f, 6f)
    val w = h * factor
    val dx = ((w - 1f) / 2f).coerceAtLeast(0f)
    val dy = ((h - 1f) / 2f).coerceAtLeast(0f)
    return Placement(w, h, x.coerceIn(-dx, dx), y.coerceIn(-dy, dy))
}

internal fun Wall.transform(
    viewport: Float,
    media: Float,
    scale: Float,
    dx: Float = 0f,
    dy: Float = 0f,
    pivotX: Float = 0f,
    pivotY: Float = 0f,
): Wall {
    if (viewport <= 0f || media <= 0f) return this
    val pos = place(viewport, media)
    val next = (zoom * scale).coerceIn(1f, 6f)
    val ratio = next / zoom.coerceIn(1f, 6f)
    val moved = copy(
        zoom = next,
        x = pivotX + (pos.x - pivotX) * ratio + dx,
        y = pivotY + (pos.y - pivotY) * ratio + dy,
    )
    val result = moved.place(viewport, media)
    return moved.copy(x = result.x, y = result.y)
}
