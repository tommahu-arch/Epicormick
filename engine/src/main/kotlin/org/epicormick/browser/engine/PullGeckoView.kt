/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController

/**
 * A GeckoView that notices a pull down from the top of the page, for pull to refresh. Every touch still goes to
 * the page. A pull starts only if, when the finger came down, the engine said the page is at its top, did not take
 * the touch for itself (maps, games) and allows overscroll there (no `overscroll-behavior: none`).
 */
internal class PullGeckoView(
    context: Context,
    /** How far the finger has pulled, in pixels; 0 when there is no pull. */
    private val onPull: (Float) -> Unit,
    /** The finger was lifted after a pull of this many pixels. */
    private val onRelease: (Float) -> Unit,
) : GeckoView(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = ViewConfiguration.getLongPressTimeout().toLong()
    private var canPull = false
    private var pulling = false
    private var downX = 0f
    private var downY = 0f
    private var startY = 0f
    private var downTime = 0L

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stop(release = false)
                canPull = false
                downX = event.x
                downY = event.y
                downTime = event.eventTime
                val result = onTouchEventForDetailResult(event)
                result.accept { detail -> canPull = detail != null && allowsPull(detail) }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> stop(release = false) // pinch
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) {
                val dy = event.y - downY
                if (!pulling && canPull && dy > slop && dy > abs(event.x - downX) &&
                    event.eventTime - downTime < longPress // a long press then a drag selects text
                ) {
                    pulling = true
                    startY = downY + slop
                }
                if (pulling) onPull((event.y - startY).coerceAtLeast(0f))
            }
            MotionEvent.ACTION_UP -> stop(release = true, y = event.y)
            MotionEvent.ACTION_CANCEL -> stop(release = false)
        }
        return super.onTouchEvent(event)
    }

    private fun stop(release: Boolean, y: Float = 0f) {
        canPull = false
        if (!pulling) return
        pulling = false
        onPull(0f)
        if (release) onRelease((y - startY).coerceAtLeast(0f))
    }

    private fun allowsPull(detail: PanZoomController.InputResultDetail): Boolean =
        detail.handledResult() != PanZoomController.INPUT_RESULT_HANDLED_CONTENT &&
            detail.handledResult() != PanZoomController.INPUT_RESULT_IGNORED &&
            detail.scrollableDirections() and PanZoomController.SCROLLABLE_FLAG_TOP == 0 &&
            detail.overscrollDirections() and PanZoomController.OVERSCROLL_FLAG_VERTICAL != 0
}
