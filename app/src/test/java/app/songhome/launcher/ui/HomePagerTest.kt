package app.songhome.launcher.ui

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The pager and its dots on the car's landscape screen (1920 x 1080 px at hdpi). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class HomePagerTest {
    private lateinit var activity: Activity
    private val density get() = activity.resources.displayMetrics.density
    private val W = 1920
    private val H = 900

    /** A card view that records every action it is sent and consumes the gesture. */
    private class Probe(ctx: Context) : View(ctx) {
        val actions = ArrayList<Int>()
        override fun onTouchEvent(event: MotionEvent): Boolean {
            actions.add(event.actionMasked)
            return true
        }
    }

    @Before fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    private fun pager(pages: Int): HomePager {
        val p = HomePager(activity)
        p.addView(CardGridView(activity), android.view.ViewGroup.LayoutParams(-1, -1))
        p.setPageCount(pages) { CardGridView(activity) }
        p.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY))
        p.layout(0, 0, W, H)
        return p
    }

    private fun probeOn(p: HomePager, page: Int = 0): Probe {
        val probe = Probe(activity)
        p.grids[page].bind(HomeLayout(listOf(Card("c", CardType.CLOCK, 0, 0, 8, 4)), emptyList())) { probe }
        p.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY))
        p.layout(0, 0, W, H)
        return probe
    }

    private var t = 1000L

    /** One finger from ([x0], [y0]) by ([dx], [dy]) in [ms], in 8 moves. */
    private fun drag(p: HomePager, x0: Float, y0: Float, dx: Float, dy: Float = 0f, ms: Long = 400) {
        val start = t
        fun ev(action: Int, x: Float, y: Float, time: Long) =
            MotionEvent.obtain(start, time, action, x, y, 0).also { p.dispatchTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, x0, y0, start)
        for (i in 1..8) ev(MotionEvent.ACTION_MOVE, x0 + dx * i / 8, y0 + dy * i / 8, start + ms * i / 8)
        ev(MotionEvent.ACTION_UP, x0 + dx, y0 + dy, start + ms)
        t = start + ms + 10
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))

    @Test fun singlePageHasNoDotsAndNoExtraPadding() {
        val p = pager(1)
        val dots = PageDots(activity)
        dots.set(p.grids.size, p.currentPage)
        assertEquals(View.GONE, dots.visibility)
        assertEquals(0, p.grids[0].paddingBottom)
        assertEquals(0, p.grids[0].paddingTop)
        val three = pager(3)
        dots.set(three.grids.size, 0)
        assertEquals(View.VISIBLE, dots.visibility)
        assertEquals((24 * density).toInt(), three.grids[0].paddingBottom)
    }

    @Test fun swipeLeftGoesToNextPage() {
        val p = pager(3)
        val seen = ArrayList<Int>()
        p.onPageChanged = { seen.add(it) }
        drag(p, W * 0.9f, 400f, -W * 0.5f)
        assertEquals(1, p.currentPage)
        assertEquals(listOf(1), seen)
        settle()
        assertEquals(W, p.scrollX)
    }

    @Test fun shortSwipeSnapsBack() {
        val p = pager(3)
        drag(p, W * 0.9f, 400f, -W * 0.2f, ms = 1200)
        settle()
        assertEquals(0, p.currentPage)
        assertEquals(0, p.scrollX)
    }

    @Test fun flingChangesPage() {
        val p = pager(3)
        // 10 % of the width (192 px = 128 dp) in 60 ms is over 2000 dp/s.
        drag(p, W * 0.9f, 400f, -W * 0.1f, ms = 60)
        assertEquals(1, p.currentPage)
    }

    @Test fun noSwipePastEnds() {
        val p = pager(2)
        drag(p, W * 0.1f, 400f, W * 0.6f)
        settle()
        assertEquals(0, p.currentPage)
        assertEquals(0, p.scrollX)
        p.goTo(1, false)
        drag(p, W * 0.9f, 400f, -W * 0.6f)
        settle()
        assertEquals(1, p.currentPage)
        assertEquals(W, p.scrollX)
    }

    @Test fun swipeNeverStartsOnWidget() {
        val p = pager(3)
        val probe = probeOn(p)
        p.blockSwipeAt = { _, _ -> true }
        drag(p, W * 0.9f, 400f, -W * 0.6f)
        settle()
        assertEquals(0, p.currentPage)
        assertEquals(MotionEvent.ACTION_DOWN, probe.actions.first())
        assertEquals(MotionEvent.ACTION_UP, probe.actions.last())
        assertFalse(probe.actions.contains(MotionEvent.ACTION_CANCEL))
        assertEquals(10, probe.actions.size)
    }

    @Test fun verticalDragIsNotAPageSwipe() {
        val p = pager(3)
        val probe = probeOn(p)
        drag(p, W * 0.5f, 100f, -100f, 300f)
        settle()
        assertEquals(0, p.currentPage)
        assertFalse(probe.actions.contains(MotionEvent.ACTION_CANCEL))
        assertEquals(MotionEvent.ACTION_UP, probe.actions.last())
    }

    @Test fun swipeTakesTheGestureFromTheCardWithACancel() {
        val p = pager(2)
        val probe = probeOn(p)
        drag(p, W * 0.9f, 400f, -W * 0.5f)
        assertTrue(probe.actions.contains(MotionEvent.ACTION_CANCEL))
    }

    @Test fun swipeDisabledDoesNothing() {
        val p = pager(2)
        p.swipeEnabled = false
        drag(p, W * 0.9f, 400f, -W * 0.6f)
        settle()
        assertEquals(0, p.currentPage)
    }

    @Test fun hiddenPagesAreInvisible() {
        val p = pager(3)
        assertEquals(listOf(View.VISIBLE, View.INVISIBLE, View.INVISIBLE), p.grids.map { it.visibility })
        drag(p, W * 0.9f, 400f, -W * 0.5f)
        settle()
        assertEquals(listOf(View.INVISIBLE, View.VISIBLE, View.INVISIBLE), p.grids.map { it.visibility })
    }

    @Test fun removePageKeepsPageOneAndClampsCurrent() {
        val p = pager(3)
        p.goTo(2, false)
        p.removePage(2)
        assertEquals(2, p.grids.size)
        assertEquals(1, p.currentPage)
        p.removePage(0) // page 1 never goes
        assertEquals(2, p.grids.size)
    }

    @Test fun dotTapGoesToPage() {
        val dots = PageDots(activity)
        dots.set(3, 0)
        dots.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((24 * density).toInt(), View.MeasureSpec.EXACTLY))
        dots.layout(0, 0, W, (24 * density).toInt())
        var tapped = -1
        dots.onDot = { tapped = it }
        val pitch = 28 * density
        val x = W / 2f + pitch // the third dot's centre
        val y = dots.height / 2f
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(1, 2, a, x, y, 0)
            dots.dispatchTouchEvent(e)
            e.recycle()
        }
        assertEquals(2, tapped)
    }
}
