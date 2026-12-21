package app.songhome.launcher.ui.cards

import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.Font
import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place
import app.songhome.launcher.places.NavLauncher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class PlacesCardViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() {
        Style.resetForTest() // no Style state left over from an earlier test
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() = TestSupport.reset()

    private fun place(n: Int, app: NavApp = NavApp.MAPS) = Place("P$n", "🏠", "Query $n", app)

    private fun card(places: List<Place>, w: Int = 924, h: Int = 198): PlacesCardView {
        val v = PlacesCardView(activity, places)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    @Test fun showsUpToFourButtons() {
        assertEquals(4, card((1..5).map { place(it) }).buttons.size)
    }

    @Test fun emptyShowsHint() {
        val v = card(emptyList())
        assertTrue(v.buttons.isEmpty())
        assertEquals("No destinations yet. Long-press, then Edit places.", activity.getString(PlacesCardView.EMPTY))
        assertEquals(View.VISIBLE, v.hint.visibility)
        assertEquals(activity.getString(PlacesCardView.EMPTY), v.hint.text.toString())
    }

    @Test fun tapNavigates() {
        val v = card(listOf(place(1)))
        v.buttons[0].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(NavLauncher.intents(place(1))[0].dataString, started.dataString)
    }

    @Test fun inertInEditMode() {
        val v = card(listOf(place(1)))
        v.onEditModeChanged(true)
        v.buttons[0].performClick()
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        v.onEditModeChanged(false)
        v.buttons[0].performClick()
        assertTrue(shadowOf(activity).nextStartedActivity != null)
    }

    private fun inside(v: PlacesCardView, b: View) =
        b.left >= 0 && b.top >= 0 && b.right <= v.width && b.bottom <= v.height

    @Test fun rowColumnAndGridLayouts() {
        val min = (64 * activity.resources.displayMetrics.density).toInt()
        val ps = (1..4).map { place(it, if (it % 2 == 0) NavApp.WAZE else NavApp.MAPS) }
        val row = card(ps, 924, 198)
        assertEquals(1, row.buttons.map { it.top }.toSet().size)
        assertEquals(4, row.buttons.map { it.left }.toSet().size)
        row.buttons.forEach { assertTrue(inside(row, it) && it.height >= min) }

        val col = card(ps, 198, 924)
        assertEquals(1, col.buttons.map { it.left }.toSet().size)
        assertEquals(4, col.buttons.map { it.top }.toSet().size)
        col.buttons.forEach { assertTrue(inside(col, it)) }

        val grid = card(ps, 462, 462)
        assertEquals(2, grid.buttons.map { it.left }.toSet().size)
        assertEquals(2, grid.buttons.map { it.top }.toSet().size)
        grid.buttons.forEach { assertTrue(inside(grid, it) && it.height >= min) }
    }

    @Test fun fontAppliesToCardText() {
        Style.font = Font.SERIF
        val v = card(listOf(place(1), place(2)), 924, 300)
        val ts = StyleCheck.visibleTexts(v)
        assertTrue(ts.size >= 4)
        for (t in ts) assertEquals("serif", StyleCheck.family(t.typeface))
    }

    @Test fun extraLargeTextStaysInsideCard() {
        Style.textSize = TextSize.XLARGE
        for ((w, h) in listOf(210 to 200, 240 to 200)) StyleCheck.assertChildrenInside(card(listOf(place(1), place(2), place(3), place(4)), w, h))
        for ((w, h) in listOf(924 to 198, 600 to 420)) StyleCheck.assertChildrenInside(card(listOf(place(1), place(2)), w, h))
    }
}
