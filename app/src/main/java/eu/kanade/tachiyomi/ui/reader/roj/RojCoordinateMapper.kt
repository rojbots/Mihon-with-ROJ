// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.PointF
import android.view.View
import android.view.ViewParent
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.WebtoonStripImageView

/**
 * Zoom- and pan-invariant coordinate mapper for ROJ for Mihon.
 *
 * Solves zoomed-in tap/hover misalignment across BOTH:
 * 1. Webtoon mode, where WebtoonRecyclerView scales itself via scaleX/scaleY + translationX/Y.
 * 2. Pager mode, where SubsamplingScaleImageView zooms/pans internally via its own matrix
 *    (and optionally crops borders, making sWidth/sHeight differ slightly from raw bitmap size).
 */
data class RojPoint(val x: Float, val y: Float)

object RojCoordinateMapper {

    /**
     * Pure-math helper (100% JVM-testable) converting a raw screen coordinate into
     * a view's unscaled local coordinate space given its on-screen top-left and cumulative scale.
     */
    fun rawToViewLocal(
        rawX: Float,
        rawY: Float,
        viewScreenX: Float,
        viewScreenY: Float,
        cumulativeScaleX: Float,
        cumulativeScaleY: Float,
    ): RojPoint {
        val sx = if (cumulativeScaleX > 0.001f) cumulativeScaleX else 1f
        val sy = if (cumulativeScaleY > 0.001f) cumulativeScaleY else 1f
        return RojPoint(
            (rawX - viewScreenX) / sx,
            (rawY - viewScreenY) / sy,
        )
    }

    /**
     * Pure-math helper mapping unscaled view-local coordinates onto image pixels.
     */
    fun viewLocalToImage(
        localX: Float,
        localY: Float,
        viewWidth: Int,
        viewHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): RojPoint? {
        if (viewWidth <= 0 || viewHeight <= 0 || imageWidth <= 0 || imageHeight <= 0) return null
        if (localX < 0f || localY < 0f || localX > viewWidth.toFloat() || localY > viewHeight.toFloat()) {
            return null
        }
        return RojPoint(
            (localX * imageWidth.toFloat() / viewWidth.toFloat()).coerceIn(0f, imageWidth.toFloat()),
            (localY * imageHeight.toFloat() / viewHeight.toFloat()).coerceIn(0f, imageHeight.toFloat()),
        )
    }

    /**
     * Computes cumulative scaleX and scaleY applied to [view] by itself and all ancestor Views.
     */
    fun cumulativeScale(view: View): Pair<Float, Float> {
        var sx = view.scaleX
        var sy = view.scaleY
        var parent: ViewParent? = view.parent
        while (parent is View) {
            sx *= parent.scaleX
            sy *= parent.scaleY
            parent = parent.parent
        }
        return sx to sy
    }

    /**
     * Converts a raw screen point (rawX, rawY) into unscaled local coordinates of [view].
     */
    fun screenToViewLocal(view: View, rawX: Float, rawY: Float): RojPoint {
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val (sx, sy) = cumulativeScale(view)
        return rawToViewLocal(rawX, rawY, loc[0].toFloat(), loc[1].toFloat(), sx, sy)
    }

    /**
     * Maps a raw screen point (rawX, rawY) onto exact original image pixels for either
     * SubsamplingScaleImageView (Pager) or WebtoonStripImageView (Webtoon), at ANY zoom or pan.
     */
    fun screenToImageCoord(
        pageView: View?,
        rawX: Float,
        rawY: Float,
        originalWidth: Int = 0,
        originalHeight: Int = 0,
    ): PointF? {
        val view = pageView ?: return null
        val local = screenToViewLocal(view, rawX, rawY)
        if (local.x < 0f || local.y < 0f || local.x > view.width || local.y > view.height) {
            return null
        }
        return when (view) {
            is SubsamplingScaleImageView -> {
                if (!view.isReady) return null
                val src = view.viewToSourceCoord(local.x, local.y) ?: return null
                if (src.x < 0 || src.y < 0 || src.x >= view.sWidth || src.y >= view.sHeight) return null
                // Compensate if SubsamplingScaleImageView's decoded size differs from original bitmap
                val sw = view.sWidth
                val sh = view.sHeight
                if (originalWidth > 0 && originalHeight > 0 && sw > 0 && sh > 0 &&
                    (sw != originalWidth || sh != originalHeight)
                ) {
                    PointF(
                        (src.x * originalWidth.toFloat() / sw.toFloat()).coerceIn(0f, originalWidth.toFloat()),
                        (src.y * originalHeight.toFloat() / sh.toFloat()).coerceIn(0f, originalHeight.toFloat()),
                    )
                } else {
                    src
                }
            }
            is WebtoonStripImageView -> {
                val targetW = if (originalWidth > 0) originalWidth else view.sourceWidth
                val targetH = if (originalHeight > 0) originalHeight else view.sourceHeight
                viewLocalToImage(local.x, local.y, view.width, view.height, targetW, targetH)?.let { PointF(it.x, it.y) }
            }
            else -> null
        }
    }
}
