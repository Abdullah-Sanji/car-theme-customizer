package app.songhome.launcher.ui

import android.app.Activity
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppEntry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class DockViewTest {
    private lateinit var activity: Activity
    private lateinit var dock: DockView

    @Before fun setUp() {
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
        for (i in 1..8) TestSupport.installApp(activity, "app.n$i", label = "App $i")
        dock = DockView(activity)
        activity.setContentView(FrameLayout(activity).apply { addView(dock, 1920, 168) })
        TestSupport.idleMain()
    }

    @After fun tearDown() = TestSupport.reset()

    private fun slots() = (0 until dock.childCount).map { dock.getChildAt(it) }

    @Test fun allAppsShownBeforeAnyEntries() {
        assertEquals(listOf(dock.allApps), slots())
    }

    @Test fun showsAtMostSixAppsPlusAllAppsLast() {
        dock.setApps((1..8).map { "app.n$it" })
        TestSupport.idleMain()
        assertEquals((1..6).map { "App $it" }, dock.apps.map(AppEntry::label))
        assertEquals(7, dock.childCount)
        assertSame(dock.allApps, slots().last())
        // Left to right, evenly spaced, inside the bar.
        val lefts = slots().map { it.left }
        assertEquals(lefts.sorted(), lefts)
        val steps = lefts.zipWithNext { a, b -> b - a }.toSet()
        assertTrue("even spacing $steps", steps.max() - steps.min() <= 1)
        assertTrue(slots().last().right <= dock.width)
    }

    @Test fun missingAppsAreDropped() {
        dock.setApps(listOf("com.google.android.apps.maps", "app.n2", "com.waze", "app.n1"))
        TestSupport.idleMain()
        assertEquals(listOf("App 2", "App 1"), dock.apps.map(AppEntry::label))
        assertEquals(3, dock.childCount)
    }

    @Test fun iconsAre72dpAndCentredInThe112dpBar() {
        dock.setApps(listOf("app.n1"))
        TestSupport.idleMain()
        val px72 = 108
        assertEquals(168, dock.height)
        for (v in slots()) {
            assertEquals(px72, v.width)
            assertEquals(px72, v.height)
            assertEquals(30, v.top)
        }
    }

    @Test fun refreshReloadsIconsEvenForTheSameApps() {
        dock.setApps(listOf("app.n1"))
        TestSupport.idleMain()
        val icon = slots().first() as android.widget.ImageView
        icon.setImageDrawable(null)
        dock.setApps(listOf("app.n1")) // same entries, no forced reload
        TestSupport.idleMain()
        assertEquals(null, icon.drawable)
        dock.catalog!!.invalidate("app.n1")
        dock.refresh()
        TestSupport.idleMain()
        assertTrue((slots().first() as android.widget.ImageView).drawable is android.graphics.drawable.BitmapDrawable)
    }

    @Test fun failedResolveKeepsAllApps() {
        app.songhome.launcher.apps.AppCatalog.onBlockingCall = { throw IllegalStateException("boom") }
        dock.setApps(listOf("app.n1"))
        TestSupport.idleMain()
        assertEquals(listOf(dock.allApps), slots())
    }

    @Test fun allAppsOpensDrawer() {
        dock.allApps.performClick()
        assertEquals(AppDrawerActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }

    @Test fun editModeAddsRemoveButtonsAndPlusSlotsThenRemovesThem() {
        dock.setApps(listOf("app.n1", "app.n2/.Main"))
        TestSupport.idleMain()
        val removed = ArrayList<String>()
        var adds = 0
        dock.onRemove = { removed.add(it) }
        dock.onAdd = { adds++ }
        dock.editMode = true
        dock.measure(android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(168, android.view.View.MeasureSpec.EXACTLY))
        dock.layout(0, 0, 1920, 168)
        assertEquals(2, dock.removeBadges.size)
        assertEquals(4, dock.addSlots.size)
        dock.removeBadges.forEach { assertEquals(96, it.width); assertEquals(96, it.height); assertTrue(it.top >= 0) }
        // Seven slots: 2 apps, 4 "+", All apps; evenly spaced like normal mode.
        val icons = slots().filter { it !in dock.removeBadges }
        assertEquals(7, icons.size)
        assertSame(dock.allApps, icons.last())
        dock.removeBadges[1].performClick()
        assertEquals(listOf("app.n2/app.n2.Main"), removed)
        dock.addSlots[0].performClick()
        assertEquals(1, adds)
        dock.editMode = false
        assertEquals(listOf(slots()[0], slots()[1], dock.allApps), slots())
        assertTrue(dock.removeBadges.isEmpty() && dock.addSlots.isEmpty())
    }

    @Test fun tapLaunchesApp() {
        dock.setApps(listOf("app.n3"))
        TestSupport.idleMain()
        slots().first().performClick()
        assertEquals("app.n3/app.n3.Main", shadowOf(activity).nextStartedActivity.component?.flattenToString())
    }
}
