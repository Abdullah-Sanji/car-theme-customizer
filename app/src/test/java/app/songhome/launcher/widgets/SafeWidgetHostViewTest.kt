package app.songhome.launcher.widgets

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class SafeWidgetHostViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() {
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() = TestSupport.reset()

    private class Bomb(ctx: Context, val where: String) : View(ctx) {
        override fun onMeasure(w: Int, h: Int) {
            if (where == "measure") throw IllegalStateException("measure boom")
            super.onMeasure(w, h)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            if (where == "layout") throw IllegalStateException("layout boom")
        }
        override fun draw(canvas: Canvas) {
            if (where == "draw") throw RuntimeException("Canvas: trying to draw too large bitmap")
            super.draw(canvas)
        }
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (where == "touch") throw IllegalStateException("touch boom")
            return super.dispatchTouchEvent(event)
        }
    }

    private fun measureAndLayout(v: View, w: Int = 400, h: Int = 300) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }

    private fun assertErrorShown(v: SafeWidgetHostView) {
        assertTrue(v.failed)
        assertEquals(1, v.childCount)
        assertEquals(activity.getString(Widgets.WIDGET_ERROR), (v.getChildAt(0) as TextView).text.toString())
    }

    @Test fun drawCrashShowsErrorView() {
        val v = SafeWidgetHostView(activity)
        v.addView(Bomb(activity, "draw"))
        measureAndLayout(v)
        v.draw(Canvas(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)))
        assertErrorShown(v)
    }

    @Test fun measureAndLayoutCrashesAreCaught() {
        val m = SafeWidgetHostView(activity)
        m.addView(Bomb(activity, "measure"))
        measureAndLayout(m)
        assertEquals(400, m.measuredWidth)
        assertEquals(300, m.measuredHeight)
        assertErrorShown(m)

        val l = SafeWidgetHostView(activity)
        l.addView(Bomb(activity, "layout"))
        measureAndLayout(l)
        assertErrorShown(l)
    }

    @Test fun touchCrashIsCaught() {
        val v = SafeWidgetHostView(activity)
        v.addView(Bomb(activity, "touch"))
        measureAndLayout(v)
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
        assertErrorShown(v)
    }

    @Test fun updateCrashShowsErrorView() {
        val v = SafeWidgetHostView(activity)
        v.updateAppWidget(RemoteViews(activity.packageName, 0x7f999999))
        assertErrorShown(v)
    }

    @Test fun afterFailureUpdatesAreIgnored() {
        val v = SafeWidgetHostView(activity)
        v.updateAppWidget(RemoteViews(activity.packageName, 0x7f999999))
        val error = v.getChildAt(0)
        v.updateAppWidget(RemoteViews(activity.packageName, android.R.layout.simple_list_item_1))
        assertEquals(1, v.childCount)
        assertSame(error, v.getChildAt(0))
    }

    @Test fun healthyUpdateIsNotAnError() {
        val v = SafeWidgetHostView(activity)
        v.updateAppWidget(RemoteViews(activity.packageName, android.R.layout.simple_list_item_1))
        assertFalse(v.failed)
    }

    private val pflagInvalidated = 0x80000000.toInt()
    private val privateFlags = View::class.java.getDeclaredField("mPrivateFlags").apply { isAccessible = true }

    @Test fun descendantInvalidationRedrawsThroughTheHost() {
        // A hardware-accelerated child-only redraw would re-record the child without our dispatchDraw; the host
        // invalidating itself (PFLAG_INVALIDATED) makes its display list re-record through dispatchDraw.
        val v = SafeWidgetHostView(activity)
        val child = View(activity)
        v.addView(child)
        activity.setContentView(v)
        TestSupport.idleMain()
        privateFlags.setInt(v, privateFlags.getInt(v) and pflagInvalidated.inv())
        v.onDescendantInvalidated(child, child)
        assertTrue(privateFlags.getInt(v) and pflagInvalidated != 0)
    }

    @Test fun usesWidgetExecutor() {
        val v = SafeWidgetHostView(activity)
        assertSame(SafeWidgetHostView.WIDGET_EXECUTOR, v.executorForTest)
        var name = ""
        val latch = java.util.concurrent.CountDownLatch(1)
        SafeWidgetHostView.WIDGET_EXECUTOR.execute { name = Thread.currentThread().name; latch.countDown() }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("songhome-widgets", name)
    }
}
