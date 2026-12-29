// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/** Intercept only a confirmed selection, before either viewer transforms the event. */
internal class RojSelectionGesture(private val host: View) {
    var onSelect: ((Float, Float) -> Unit)? = null
    private val density = host.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop * 1.4f
    private val target = AimTarget(density)
    private var trigger: RojTapTrigger? = null
    private var down: MotionEvent? = null
    private var x = 0f
    private var y = 0f
    private var secondX = 0f
    private var secondY = 0f
    private var two = false
    private var captured = false
    private var forwardCancel: ((MotionEvent) -> Boolean)? = null
    private val active get() = host.isAttachedToWindow && host.hasWindowFocus() &&
        RojPageTranslationManager.uiState.value.active && RojTranslatorPreferences.config.value.tapTrigger == trigger

    private val hold = Runnable {
        if (!active || down == null) return@Runnable
        capture()
        if (trigger == RojTapTrigger.AIM) {
            placeTarget(x, y)
            host.overlay.add(target)
        } else {
            onSelect?.invoke(x, y)
        }
    }

    private fun placeTarget(rawX: Float, rawY: Float) {
        val loc = IntArray(2)
        host.getLocationOnScreen(loc)
        x = rawX
        y = (rawY - 46 * density).coerceAtLeast(loc[1] + 2f)
        val cx = (x - loc[0]).toInt()
        val cy = (y - loc[1]).toInt()
        val r = (20 * density).toInt()
        target.setBounds(cx - r, cy - r, cx + r, cy + r)
    }

    private fun capture() {
        captured = true
        host.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val cancel = MotionEvent.obtain(down ?: return)
        cancel.action = MotionEvent.ACTION_CANCEL
        try {
            forwardCancel?.invoke(cancel)
        } finally {
            cancel.recycle()
        }
    }

    fun reset() {
        host.removeCallbacks(hold)
        if (captured) host.overlay.remove(target)
        captured = false
        forwardCancel = null
        two = false
        down?.recycle()
        down = null
        trigger = null
    }

    fun dispatch(event: MotionEvent, forward: (MotionEvent) -> Boolean): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            reset()
            val cfg = RojTranslatorPreferences.config.value
            trigger = cfg.tapTrigger
            if (active && (cfg.tapTrigger.hold || trigger == RojTapTrigger.TWO_TAP)) {
                down = MotionEvent.obtain(event)
                x = event.rawX
                y = event.rawY
                forwardCancel = forward
                if (cfg.tapTrigger.hold) host.postDelayed(hold, cfg.pressMs)
            }
        } else if (down != null) {
            if (captured) {
                if (!active || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                    reset()
                } else if (action == MotionEvent.ACTION_UP) {
                    if (trigger == RojTapTrigger.AIM) {
                        placeTarget(event.rawX, event.rawY)
                        onSelect?.invoke(x, y)
                    }
                    reset()
                } else if (trigger == RojTapTrigger.AIM) {
                    placeTarget(event.rawX, event.rawY)
                }
                return true
            }
            val elapsed = event.eventTime - event.downTime
            val dx = event.rawX - event.x
            val dy = event.rawY - event.y
            val moved = hypot(event.rawX - x, event.rawY - y) > slop
            when {
                !active || moved || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP -> reset()
                action == MotionEvent.ACTION_POINTER_DOWN -> {
                    if (trigger != RojTapTrigger.TWO_TAP || event.pointerCount != 2 || elapsed > 180) {
                        reset()
                    } else {
                        two = true
                        secondX = event.getX(1) + dx
                        secondY = event.getY(1) + dy
                    }
                }
                two && (
                    event.pointerCount != 2 || elapsed > 300 ||
                        hypot(event.getX(1) + dx - secondX, event.getY(1) + dy - secondY) > slop
                    ) -> reset()
                two && action == MotionEvent.ACTION_POINTER_UP -> {
                    capture()
                    onSelect?.invoke((x + secondX) / 2, (y + secondY) / 2)
                    return true
                }
            }
        }
        return forward(event)
    }

    private class AimTarget(private val dp: Float) : Drawable() {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            for (border in listOf(true, false)) {
                pen.color = if (border) Color.BLACK else Color.WHITE
                pen.style = Paint.Style.STROKE
                pen.strokeWidth = (if (border) 3f else 1.5f) * dp
                canvas.drawCircle(cx, cy, 12 * dp, pen)
                pen.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, (if (border) 3f else 1.5f) * dp, pen)
            }
        }
        override fun setAlpha(alpha: Int) {
            pen.alpha = alpha
        }
        override fun setColorFilter(filter: ColorFilter?) {
            pen.colorFilter = filter
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
