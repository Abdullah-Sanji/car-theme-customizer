package app.songhome.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.settings.Prefs
import kotlin.math.abs

/**
 * The opt-in home gestures, chained after the edit long-press on every grid (see [CardGridView.touchInterceptor]):
 * swipe up (at least 96 dp, |dy| > 2 |dx|) opens the app list, and a double-tap (second tap within 300 ms and 48 dp
 * of the first) on empty space dims the screen. Both are off unless their pref is on, and then this adds nothing to
 * the touch path (no tracking, returns false). Nothing starts in edit mode or on a widget card. Returning true
 * takes the rest of the gesture from the cards (they get ACTION_CANCEL).
 */
class HomeGestures(
    ctx: Context,
    private val pager: HomePager,
    private val prefs: () -> Prefs?,
    private val isEditing: () -> Boolean,
    private val onSwipeUp: () -> Unit,
    private val onDim: () -> Unit,
) : (MotionEvent) -> Boolean {
    private val density = ctx.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val swipeMin = SWIPE_UP_DP * density
    private val tapGap = DOUBLE_TAP_DP * density

    private var swipe = false      // tracking a possible swipe
    private var tap = false        // tracking a possible tap on empty space
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var lastTapUp = -1L

    private fun grid() = pager.grids.getOrNull(pager.currentPage)

    override fun invoke(ev: MotionEvent): Boolean {
        val p = prefs()
        val wantSwipe = p?.swipeUpApps == true
        val wantDim = p?.doubleTapDim == true
        if (!wantSwipe && !wantDim) {
            swipe = false
            tap = false
            lastTapUp = -1L
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipe = false
                tap = false
                if (isEditing()) return false
                val card = grid()?.cardAt(ev.x, ev.y)
                downX = ev.x
                downY = ev.y
                downTime = ev.eventTime
                swipe = wantSwipe && card?.type != CardType.WIDGET
                tap = wantDim && card == null
                if (!tap) lastTapUp = -1L
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipe = false
                tap = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (isEditing()) { swipe = false; tap = false; return false }
                if (swipe && swiped(ev)) {
                    swipe = false
                    tap = false
                    onSwipeUp()
                    return true
                }
                if (tap && (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop)) {
                    tap = false
                    lastTapUp = -1L
                }
            }
            MotionEvent.ACTION_UP -> {
                if (isEditing()) { swipe = false; tap = false; return false }
                if (swipe && swiped(ev)) {
                    swipe = false
                    tap = false
                    onSwipeUp()
                    return true
                }
                if (tap && !isEditing() && ev.eventTime - downTime <= DOUBLE_TAP_MS) {
                    val quick = lastTapUp >= 0 && downTime - lastTapUp <= DOUBLE_TAP_MS &&
                        abs(downX - lastTapX) <= tapGap && abs(downY - lastTapY) <= tapGap
                    if (quick) {
                        lastTapUp = -1L
                        onDim()
                    } else {
                        lastTapUp = ev.eventTime
                        lastTapX = downX
                        lastTapY = downY
                    }
                }
                swipe = false
                tap = false
            }
            MotionEvent.ACTION_CANCEL -> {
                swipe = false
                tap = false
            }
        }
        return false
    }

    private fun swiped(ev: MotionEvent): Boolean {
        val dy = ev.y - downY
        val dx = ev.x - downX
        return -dy >= swipeMin && abs(dy) > 2f * abs(dx)
    }

    companion object {
        const val SWIPE_UP_DP = 96f
        const val DOUBLE_TAP_DP = 48f
        const val DOUBLE_TAP_MS = 300L
    }
}
