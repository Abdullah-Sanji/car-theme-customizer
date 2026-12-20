package app.songhome.launcher.widgets

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class WidgetPickerActivityTest {
    private val fake = FakeWidgetBackend()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        Widgets.backend = fake
    }

    @After fun tearDown() {
        assertEquals(emptyList<String>(), fake.wrongThread)
        TestSupport.reset()
    }

    private fun open(): WidgetPickerActivity {
        val intent = Intent().putExtra(WidgetPickerActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        val a = TestSupport.track(Robolectric.buildActivity(WidgetPickerActivity::class.java, intent).setup()).get()
        TestSupport.idleMain()
        return a
    }

    private fun texts(v: View): List<String> =
        if (v is TextView) listOf(v.text.toString())
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun p(pkg: String, label: String, app: String, configure: Boolean = false) =
        WidgetProvider(ComponentName(pkg, "$pkg.W"), label, app, null, configure)

    @Test fun listsProvidersSorted() {
        // The backend sorts; the picker shows them in the order given.
        fake.providers = listOf(p("a", "Analog clock", "Clock"), p("a", "Digital clock", "Clock"), p("b", "Month", "Calendar"))
        val a = open()
        assertTrue(texts(a.window.decorView).contains("Choose a widget"))
        val rows = a.rowsForTest()
        assertEquals(3, rows.size)
        assertEquals(listOf("Analog clock", "Clock"), texts(rows[0]))
        assertEquals(listOf("Month", "Calendar"), texts(rows[2]))
    }

    @Test fun emptyShowsNoWidgetsFound() {
        val a = open()
        assertEquals(0, a.rowsForTest().size)
        assertTrue(texts(a.window.decorView).contains("No widgets found"))
    }

    @Test fun tapReturnsProviderAndOrientation() {
        fake.providers = listOf(p("a", "Analog clock", "Clock"), p("b", "Month", "Calendar", configure = true))
        val a = open()
        a.rowsForTest()[1].performClick()
        assertTrue(a.isFinishing)
        val res = shadowOf(a)
        assertEquals(Activity.RESULT_OK, res.resultCode)
        assertEquals("b/b.W", res.resultIntent.getStringExtra(WidgetPickerActivity.EXTRA_PROVIDER))
        assertEquals(true, res.resultIntent.getBooleanExtra(WidgetPickerActivity.EXTRA_HAS_CONFIGURE, false))
        assertEquals("LANDSCAPE", res.resultIntent.getStringExtra(WidgetPickerActivity.EXTRA_ORIENTATION))
    }

    @Test fun loadsOffMain() {
        fake.providers = listOf(p("a", "Analog clock", "Clock"))
        val a = open()
        assertEquals(listOf(a.resources.displayMetrics.densityDpi), fake.providerCalls)
    }
}
