package app.songhome.launcher.ui.cards

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class FlipClockViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() { activity = TestSupport.setUp(Activity::class.java).get() }
    @After fun tearDown() { TestSupport.reset() }

    private fun shown(): FlipClockView {
        val v = FlipClockView(activity)
        activity.setContentView(FrameLayout(activity).apply { addView(v, 400, 200) })
        TestSupport.idleMain()
        return v
    }

    @Test fun setsDigits() {
        val v = shown()
        v.setTime("12", "34", null, false)
        assertEquals("12", v.hours.text.toString())
        assertEquals("34", v.minutes.text.toString())
    }

    @Test fun animatesOnlyChangedTile() {
        val v = shown()
        v.setTime("12", "34", null, false)
        assertEquals(0, v.animationsRun)
        assertEquals(true, v.isShown)
        v.setTime("12", "35", null, true)
        assertEquals(1, v.animationsRun)
        TestSupport.idleMain()
        android.os.SystemClock.sleep(50)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("12", v.hours.text.toString())
        assertEquals("35", v.minutes.text.toString())
        assertEquals(1f, v.minutes.scaleY, 0.01f)
    }

    @Test fun noAnimationWhenNotShown() {
        val v = FlipClockView(activity) // not attached
        v.setTime("12", "34", null, false)
        v.setTime("12", "35", null, true)
        assertEquals(0, v.animationsRun)
        assertEquals("35", v.minutes.text.toString())
    }

    @Test fun ampmOnlyIn12h() {
        val v = shown()
        v.setTime("2", "05", "PM", false)
        assertEquals(View.VISIBLE, v.ampm.visibility)
        assertEquals("PM", v.ampm.text.toString())
        v.setTime("14", "05", null, false)
        assertEquals(View.GONE, v.ampm.visibility)
    }
}
