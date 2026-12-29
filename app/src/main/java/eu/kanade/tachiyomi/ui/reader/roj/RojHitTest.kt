// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

/** Distances to ink edges, not to a paragraph's centre. Coordinates are image pixels. */
internal object RojHitTest {
    fun distance(x: Float, y: Float, left: Float, top: Float, right: Float, bottom: Float): Float =
        kotlin.math.hypot(maxOf(left - x, x - right, 0f), maxOf(top - y, y - bottom, 0f))

    fun radius(width: Int, height: Int, tolerance: Int): Float =
        (minOf(width, height) * .033f).coerceIn(16f, 48f) * when (tolerance) {
            0 -> .35f
            2 -> 1.65f
            else -> 1f
        }

    fun nearest(groups: List<RojLineCluster>, x: Float, y: Float, radius: Float): RojLineCluster? {
        return groups.asSequence().filter { it.joinedText.isNotBlank() }.mapNotNull { cluster ->
            val nearest = cluster.lines.minOfOrNull {
                distance(x, y, it.left, it.top, it.right, it.bottom)
            } ?: return@mapNotNull null
            if (nearest <= radius) cluster to nearest else null
        }.minByOrNull { it.second }?.first
    }
}
