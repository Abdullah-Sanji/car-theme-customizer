package app.songhome.launcher.ui.cards

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class AnalogDialViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() { activity = TestSupport.setUp(Activity::class.java).get() }
    @After fun tearDown() { TestSupport.reset() }

    @Test fun handAnglesAtTenTen() {
        val v = AnalogDialView(activity)
        v.setTime(10, 10)
        assertEquals(305f to 60f, v.handAngles())
        v.setTime(0, 0)
        assertEquals(0f to 0f, v.handAngles())
        v.setTime(15, 30)
        assertEquals(105f to 180f, v.handAngles())
    }

    @Test fun noRedrawWithoutChange() {
        val v = AnalogDialView(activity)
        v.setTime(10, 10)
        val n = v.invalidations
        v.setTime(10, 10)
        assertEquals(n, v.invalidations)
        v.setTime(10, 11)
        assertEquals(n + 1, v.invalidations)
    }

    @Test fun drawsWithoutAllocatingPaints() {
        val v = AnalogDialView(activity)
        v.layout(0, 0, 200, 200)
        v.setTime(10, 10)
        val before = v.paintsForTest()
        val c = Canvas(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888))
        v.draw(c)
        v.setTime(11, 11)
        v.draw(c)
        val after = v.paintsForTest()
        assertEquals(before.size, after.size)
        before.indices.forEach { assertSame(before[it], after[it]) }
    }
}
