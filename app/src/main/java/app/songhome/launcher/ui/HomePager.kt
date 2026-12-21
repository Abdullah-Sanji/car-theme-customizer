package app.songhome.launcher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * Holds one [CardGridView] per home page side by side and slides between them. The first child is the layout's
 * `card_area` (page 1). Swiping is horizontal only: after the touch slop with |dx| > 1.5 |dy|; the page changes at
 * more than a third of the width or a fling above 1000 dp/s and slides in 250 ms. A touch that starts where
 * [blockSwipeAt] says (widgets) never becomes a page swipe. Pages other than the current one are INVISIBLE once
 * settled, so their cards (music ticker, widgets) are not running.
 */
class HomePager @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    init { forceLtr() } // swiping left always goes to the next page

    val grids: List<CardGridView> get() = (0 until childCount).mapNotNull { getChildAt(it) as? CardGridView }

    var currentPage: Int = 0
        private set

    var onPageChanged: (Int) -> Unit = {}

    var swipeEnabled: Boolean = true

    /** (x, y) in the current page's grid coordinates; true where a page swipe must not start (widget cards). */
    var blockSwipeAt: (x: Float, y: Float) -> Boolean = { _, _ -> false }

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val flingPx = 1000f * ctx.resources.displayMetrics.density
    private val strip = dpi(PageDots.STRIP_DP)
    private var topInset = 0
    private var animator: ValueAnimator? = null

    // ---- pages -------------------------------------------------------------------------------------

    /** Grows or shrinks to [n] pages (1..); new grids come from [factory]. Page 1 (the first child) always stays. */
    fun setPageCount(n: Int, factory: () -> CardGridView) {
        val want = n.coerceAtLeast(1)
        while (grids.size < want) {
            val g = factory()
            g.visibility = INVISIBLE
            addView(g, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        while (grids.size > want) removeView(grids.last())
        pagesChanged()
    }

    /** Removes the page at [index] (never page 1); the current page moves to the one before it if it was at or after [index]. */
    fun removePage(index: Int) {
        val all = grids
        if (index <= 0 || index >= all.size) return
        removeView(all[index])
        val was = currentPage
        currentPage = if (was >= index) (was - 1).coerceAtLeast(0) else was
        pagesChanged()
        if (was != currentPage) onPageChanged(currentPage)
    }

    private fun pagesChanged() {
        if (currentPage > grids.size - 1) currentPage = grids.size - 1
        applyInsets()
        settle()
        requestLayout()
    }

    /** Top inset (the edit bar) for every page; with two or more pages every page also keeps the dots strip free. */
    fun setTopInset(px: Int) {
        topInset = px
        applyInsets()
    }

    private fun applyInsets() {
        val all = grids
        val bottom = if (all.size >= 2) strip else 0
        for (g in all) {
            if (g.paddingTop != topInset || g.paddingBottom != bottom) g.setPadding(0, topInset, 0, bottom)
        }
    }

    fun goTo(index: Int, animate: Boolean) {
        val target = index.coerceIn(0, (grids.size - 1).coerceAtLeast(0))
        val changed = target != currentPage
        currentPage = target
        if (animate && width > 0 && scrollX != target * width) slideTo(target) else {
            animator?.cancel()
            scrollTo(target * width, 0)
            settle()
        }
        if (changed) onPageChanged(target)
    }

    private fun slideTo(page: Int) {
        animator?.cancel()
        for (g in grids) g.visibility = VISIBLE
        val a = ValueAnimator.ofInt(scrollX, page * width).setDuration(SLIDE_MS)
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
        a.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) { cancelled = true }
            override fun onAnimationEnd(animation: Animator) {
                if (animator === a) animator = null
                if (!cancelled) {
                    scrollTo(currentPage * width, 0)
                    settle()
                }
            }
        })
        animator = a
        a.start()
    }

    /** Only the current page is visible when nothing moves. */
    private fun settle() {
        if (animator != null || dragging) return
        grids.forEachIndexed { i, g -> g.visibility = if (i == currentPage) VISIBLE else INVISIBLE }
    }

    // ---- layout ------------------------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = getDefaultSize(suggestedMinimumHeight, heightMeasureSpec)
        setMeasuredDimension(w, h)
        val ws = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        for (g in grids) g.measure(ws, hs)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        grids.forEachIndexed { i, g -> g.layout(i * w, 0, (i + 1) * w, b - t) }
        if (animator == null && !dragging) scrollTo(currentPage * w, 0)
    }

    // ---- touch -------------------------------------------------------------------------------------

    private var downX = 0f
    private var downY = 0f
    private var startScroll = 0
    private var blocked = false
    private var vertical = false
    private var dragging = false
    private val times = LongArray(SAMPLES)
    private val xs = FloatArray(SAMPLES)
    private var samples = 0

    private fun canSwipe() = swipeEnabled && grids.size >= 2 && width > 0

    private fun record(ev: MotionEvent) {
        if (samples < SAMPLES) {
            times[samples] = ev.eventTime
            xs[samples] = ev.rawX
            samples++
        } else {
            System.arraycopy(times, 1, times, 0, SAMPLES - 1)
            System.arraycopy(xs, 1, xs, 0, SAMPLES - 1)
            times[SAMPLES - 1] = ev.eventTime
            xs[SAMPLES - 1] = ev.rawX
        }
    }

    /** px/s over the last 100 ms of samples. */
    private fun velocityX(): Float {
        if (samples < 2) return 0f
        val last = samples - 1
        var first = last
        while (first > 0 && times[last] - times[first - 1] <= VELOCITY_WINDOW_MS) first--
        val dt = times[last] - times[first]
        return if (dt <= 0) 0f else (xs[last] - xs[first]) * 1000f / dt
    }

    private fun begin(ev: MotionEvent) {
        downX = ev.x
        downY = ev.y
        startScroll = scrollX
        vertical = false
        dragging = false
        samples = 0
        record(ev)
        val g = grids.getOrNull(currentPage)
        blocked = !canSwipe() || (g != null && blockSwipeAt(ev.x + scrollX - g.left, ev.y + scrollY - g.top))
    }

    private fun maybeStartDrag(ev: MotionEvent): Boolean {
        if (blocked || vertical || dragging) return dragging
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (abs(dx) > slop && abs(dx) > 1.5f * abs(dy)) {
            dragging = true
            animator?.cancel()
            animator = null
            for (g in grids) g.visibility = VISIBLE
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        if (abs(dy) > slop) vertical = true // a vertical gesture never turns into a page swipe
        return false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(ev)
            MotionEvent.ACTION_MOVE -> {
                record(ev)
                return maybeStartDrag(ev)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> samples = 0
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(ev)
                return !blocked
            }
            MotionEvent.ACTION_MOVE -> {
                record(ev)
                if (!dragging && !maybeStartDrag(ev)) return !blocked
                val max = ((grids.size - 1) * width)
                scrollTo((startScroll - (ev.x - downX)).toInt().coerceIn(0, max), 0)
            }
            MotionEvent.ACTION_UP -> {
                record(ev)
                if (dragging) finishDrag(ev.x - downX) else return !blocked
            }
            MotionEvent.ACTION_CANCEL -> if (dragging) finishDrag(0f)
        }
        return true
    }

    private fun finishDrag(dx: Float) {
        val v = velocityX()
        dragging = false
        samples = 0
        var target = currentPage
        if (abs(v) > flingPx && abs(dx) > slop) target += if (v < 0) 1 else -1
        else if (abs(dx) > width / 3f) target += if (dx < 0) 1 else -1
        target = target.coerceIn(0, grids.size - 1)
        val changed = target != currentPage
        currentPage = target
        slideTo(target)
        if (changed) onPageChanged(target)
    }

    companion object {
        const val SLIDE_MS = 250L
        private const val SAMPLES = 16
        private const val VELOCITY_WINDOW_MS = 100L
    }
}
