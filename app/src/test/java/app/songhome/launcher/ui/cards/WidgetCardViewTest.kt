package app.songhome.launcher.ui.cards

import android.app.Activity
import android.content.ComponentName
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.StartupState
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.widgets.Widgets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class WidgetCardViewTest {
    private lateinit var activity: Activity
    private val fake = FakeWidgetBackend()
    private val cn = ComponentName("com.example.clock", "com.example.clock.Widget")
    private val card = Card("w", CardType.WIDGET, 0, 0, 2, 2, widgetId = 7, provider = cn.flattenToString())

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() {
        assertEquals(emptyList<String>(), fake.wrongThread)
        TestSupport.reset()
    }

    private fun attached(state: StartupState, w: Int = 600, h: Int = 400): WidgetCardView {
        val v = WidgetCardView(activity, card, state, fake)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    @Test fun normalCreatesHostView() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        val v = attached(StartupState.NORMAL)
        TestSupport.idleMain()
        val host = v.hostView!!
        assertSame(v, host.parent)
        assertEquals(listOf(7), fake.created)
        assertEquals(View.GONE, v.message.visibility)
    }

    @Test fun missingProviderShowsUnavailable() {
        val v = attached(StartupState.NORMAL)
        assertNull(v.hostView)
        assertEquals(activity.getString(Widgets.WIDGET_UNAVAILABLE), v.message.text.toString())
        assertEquals(View.VISIBLE, v.message.visibility)
        assertTrue(fake.created.isEmpty())
    }

    @Test fun idZeroShowsNotRestored() {
        fake.infos[0] = FakeWidgetBackend.info(cn)
        val v = WidgetCardView(activity, card.copy(widgetId = 0), StartupState.NORMAL, fake)
        activity.setContentView(FrameLayout(activity).apply { addView(v, 600, 400) })
        TestSupport.idleMain()
        assertNull(v.hostView)
        assertEquals(activity.getString(R.string.widget_not_restored), v.message.text.toString())
        assertEquals(View.VISIBLE, v.message.visibility)
        assertTrue(fake.created.isEmpty())
    }

    @Test fun createViewFailureShowsError() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        fake.createViewResult = { null }
        val v = attached(StartupState.NORMAL)
        assertNull(v.hostView)
        assertEquals(activity.getString(Widgets.WIDGET_ERROR), v.message.text.toString())
    }

    @Test fun safeModeShowsPausedAndCreatesNoView() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        val v = attached(StartupState.SAFE_MODE)
        assertNull(v.hostView)
        assertEquals(activity.getString(Widgets.WIDGETS_PAUSED), v.message.text.toString())
        assertEquals(View.VISIBLE, v.message.visibility)
        assertTrue(fake.created.isEmpty())
    }

    @Test fun safeModeAfterNormalDropsTheWidget() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        val v = attached(StartupState.NORMAL)
        val host = v.hostView!!
        v.setState(StartupState.SAFE_MODE)
        assertNull(v.hostView)
        assertNull(host.parent)
        assertEquals(activity.getString(Widgets.WIDGETS_PAUSED), v.message.text.toString())
    }

    @Test fun pendingShowsNothingThenNormalHosts() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        val v = attached(StartupState.PENDING)
        assertNull(v.hostView)
        assertTrue(v.message.visibility != View.VISIBLE || v.message.text.isEmpty())
        assertTrue(fake.created.isEmpty())
        v.setState(StartupState.NORMAL)
        TestSupport.idleMain()
        assertEquals(listOf(7), fake.created)
        assertSame(v, v.hostView!!.parent)
    }

    @Test fun reloadRecreatesTheHostView() {
        val v = attached(StartupState.NORMAL)
        assertEquals(activity.getString(Widgets.WIDGET_UNAVAILABLE), v.message.text.toString())
        fake.infos[7] = FakeWidgetBackend.info(cn) // the provider came back
        v.reload()
        TestSupport.idleMain()
        assertEquals(listOf(7), fake.created)
        assertSame(v, v.hostView!!.parent)
    }

    @Test fun sizeChangeSendsDpSizeOffMain() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        attached(StartupState.NORMAL, 600, 400)
        TestSupport.idleMain()
        val s = fake.sizes.last()
        assertEquals(7, s[0])
        assertEquals(400, s[1])
        assertTrue("height ${s[2]}", s[2] in 265..267)
        assertEquals(s[1], s[3])
        assertEquals(s[2], s[4])
    }

    @Test fun editModeInterceptsTouches() {
        fake.infos[7] = FakeWidgetBackend.info(cn)
        val v = attached(StartupState.NORMAL)
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        assertFalse(v.onInterceptTouchEvent(e))
        v.onEditModeChanged(true)
        assertTrue(v.onInterceptTouchEvent(e))
        v.onEditModeChanged(false)
        assertFalse(v.onInterceptTouchEvent(e))
        e.recycle()
    }
}
