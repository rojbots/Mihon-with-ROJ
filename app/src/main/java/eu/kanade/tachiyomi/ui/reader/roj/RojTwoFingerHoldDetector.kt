// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import kotlin.math.hypot

/**
 * Detects a stationary 2-finger long press (default ~1.6s, configurable 1.0s..2.5s)
 * without interfering with pinch-to-zoom or 1-finger scrolling/tapping.
 */
class RojTwoFingerHoldDetector(
    context: Context,
    private val onTwoFingerHold: (rawMidX: Float, rawMidY: Float) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val maxDriftPx = 42f * context.resources.displayMetrics.density

    private var tracking = false
    private var triggered = false
    private var startX0 = 0f
    private var startY0 = 0f
    private var startX1 = 0f
    private var startY1 = 0f
    private var rawMidX = 0f
    private var rawMidY = 0f

    private val holdRunnable = Runnable {
        if (tracking && !triggered) {
            triggered = true
            tracking = false
            onTwoFingerHold(rawMidX, rawMidY)
        }
    }

    fun onTouchEvent(ev: MotionEvent, enabled: Boolean): Boolean {
        if (!enabled) {
            cancel()
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount == 2) {
                    startX0 = ev.getX(0)
                    startY0 = ev.getY(0)
                    startX1 = ev.getX(1)
                    startY1 = ev.getY(1)
                    val offsetX = ev.rawX - ev.x
                    val offsetY = ev.rawY - ev.y
                    rawMidX = ((startX0 + startX1) / 2f) + offsetX
                    rawMidY = ((startY0 + startY1) / 2f) + offsetY
                    tracking = true
                    triggered = false
                    handler.removeCallbacks(holdRunnable)
                    val delay = RojTranslatorPreferences.config.value.twoFingerHoldMs
                    handler.postDelayed(holdRunnable, delay)
                } else {
                    cancel()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && ev.pointerCount == 2) {
                    val d0 = hypot(ev.getX(0) - startX0, ev.getY(0) - startY0)
                    val d1 = hypot(ev.getX(1) - startX1, ev.getY(1) - startY1)
                    if (d0 > maxDriftPx || d1 > maxDriftPx) {
                        // User is pinch-zooming or panning; cancel immediately
                        cancel()
                    }
                } else if (tracking) {
                    cancel()
                }
            }
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> {
                val wasTriggered = triggered
                cancel()
                return wasTriggered
            }
        }
        return triggered
    }

    fun cancel() {
        tracking = false
        triggered = false
        handler.removeCallbacks(holdRunnable)
    }
}
