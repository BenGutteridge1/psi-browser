package com.bengutteridge.psi.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController as R

/**
 * GeckoView with pull down to reload. On each touch-down Gecko reports whether the page is at its top
 * and leaves the drag to the browser (pages that use the drag themselves, like maps, are left alone).
 */
class PsiGeckoView(context: Context) : GeckoView(context) {
    /** Pull progress: 0 = none, 1 = far enough to reload. Negative = released and reloading. */
    var onPull: (Float) -> Unit = {}
    var onReload: () -> Unit = {}
    /** Whether the page is scrolled to its top. Gecko's own flag can't be used: with the toolbar's
     *  vertical clipping set, it always reports that the page can scroll further up. */
    var atTop: () -> Boolean = { false }
    /** A tap on the page (not a scroll): closes Find in page. */
    var onTap: () -> Unit = {}
    private var downX = 0f
    private var downAt = 0L
    /** When the page was last touched (for links that a page's script opens just after a tap). */
    var lastTap = 0L
    private var canPull = false
    private var downY = 0f
    private var pulling = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                canPull = false; pulling = false; downY = event.y; downX = event.x; downAt = event.eventTime
                val top = atTop()
                onTouchEventForDetailResult(event).accept({ d ->
                    // The browser (not the page's own script) handles the drag, and the page can overscroll.
                    // A page too short to scroll leaves the touch unhandled: that's a pull too. Only pages
                    // that take the drag themselves (HANDLED_CONTENT: maps, carousels) keep it.
                    canPull = top && d != null && (d.handledResult() == R.INPUT_RESULT_UNHANDLED ||
                        (d.handledResult() == R.INPUT_RESULT_HANDLED && d.overscrollDirections() and R.OVERSCROLL_FLAG_VERTICAL != 0))
                }, { })
                return true
            }
            MotionEvent.ACTION_MOVE -> if (canPull && event.pointerCount == 1) {
                val dy = event.y - downY
                if (dy > touchSlop || pulling) { pulling = true; onPull((dy / threshold()).coerceIn(0f, 1.25f)) }
                if (dy < 0 && pulling) { pulling = false; onPull(0f) }
            }
            MotionEvent.ACTION_UP -> if (pulling.also {
                    lastTap = android.os.SystemClock.uptimeMillis()
                    if (event.eventTime - downAt < 400 && kotlin.math.hypot(event.x - downX, event.y - downY) < touchSlop) onTap()
                }) {
                pulling = false
                if ((event.y - downY) >= threshold()) { onReload(); onPull(-1f) } else onPull(0f)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> if (pulling) { pulling = false; onPull(0f) }
        }
        return super.onTouchEvent(event)
    }

    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private fun threshold() = height * 0.12f
}
