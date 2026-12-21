package app.songhome.launcher.ui

import android.app.Activity
import android.widget.FrameLayout
import app.songhome.launcher.SettingsActivity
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
import org.robolectric.RuntimeEnvironment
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
        assertEquals(listOf(dock.allApps, dock.settingsButton), slots())
    }

    @Test fun showsAtMostSixAppsPlusAllAppsLast() {
        dock.setApps((1..8).map { "app.n$it" })
        TestSupport.idleMain()
        assertEquals((1..6).map { "App $it" }, dock.apps.map(AppEntry::label))
        assertEquals(8, dock.childCount)
        assertSame(dock.settingsButton, slots().last())
        assertSame(dock.allApps, slots()[slots().size - 2])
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
        assertEquals(4, dock.childCount)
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
        assertEquals(listOf(dock.allApps, dock.settingsButton), slots())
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
        // Eight slots: 2 apps, 4 "+", All apps, settings; evenly spaced like normal mode.
        val icons = slots().filter { it !in dock.removeBadges }
        assertEquals(8, icons.size)
        assertSame(dock.allApps, icons[icons.size - 2])
        assertSame(dock.settingsButton, icons.last())
        dock.removeBadges[1].performClick()
        assertEquals(listOf("app.n2/app.n2.Main"), removed)
        dock.addSlots[0].performClick()
        assertEquals(1, adds)
        dock.editMode = false
        assertEquals(listOf(slots()[0], slots()[1], dock.allApps, dock.settingsButton), slots())
        assertTrue(dock.removeBadges.isEmpty() && dock.addSlots.isEmpty())
    }

    @Test fun tapLaunchesApp() {
        dock.setApps(listOf("app.n3"))
        TestSupport.idleMain()
        slots().first().performClick()
        assertEquals("app.n3/app.n3.Main", shadowOf(activity).nextStartedActivity.component?.flattenToString())
    }

    @Test fun settingsButtonIsLastAndAlwaysShown() {
        assertEquals(listOf(dock.allApps, dock.settingsButton), slots())
        dock.setApps((1..6).map { "app.n$it" })
        TestSupport.idleMain()
        assertEquals(8, dock.childCount)
        assertSame(dock.settingsButton, slots().last())
        val lefts = slots().map { it.left }
        assertEquals(lefts.sorted(), lefts)
        val steps = lefts.zipWithNext { a, b -> b - a }.toSet()
        assertTrue("even spacing $steps", steps.max() - steps.min() <= 1)
        assertTrue(slots().all { it.left >= 0 && it.right <= dock.width })
    }

    @Test fun settingsButtonOpensSongHomeSettings() {
        dock.settingsButton.performClick()
        val i = shadowOf(activity).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, i.component?.className)
        assertTrue(i.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun settingsButtonInertInEditMode() {
        var calls = 0
        dock.onSettings = { calls++ }
        dock.editMode = true
        dock.settingsButton.performClick()
        assertEquals(0, calls)
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    @Test fun settingsButtonLabelAndIcon() {
        assertEquals("Song Home settings", dock.settingsButton.contentDescription)
        assertTrue(dock.settingsButton.drawable != null)
        assertEquals(android.content.res.ColorStateList.valueOf(Palette.accent), dock.settingsButton.imageTintList)
    }

    @Test fun iconsStay72dpWithEightSlots() {
        for (q in listOf("w1280dp-h720dp-land-hdpi", "w720dp-h1280dp-port-hdpi")) {
            RuntimeEnvironment.setQualifiers(q)
            val a = TestSupport.setUp(Activity::class.java).get()
            val d = DockView(a)
            val w = a.resources.displayMetrics.widthPixels
            a.setContentView(FrameLayout(a).apply { addView(d, w, 168) })
            TestSupport.idleMain()
            d.setApps((1..6).map { "app.n$it" })
            TestSupport.idleMain()
            val px72 = (72 * a.resources.displayMetrics.density).toInt()
            for (i in 0 until d.childCount) assertEquals("$q $i", px72, d.getChildAt(i).width)
        }
    }

    private fun layOut(d: DockView, w: Int, h: Int) {
        d.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        d.layout(0, 0, w, h)
    }

    private fun portraitDock(apply: DockView.() -> Unit = {}): DockView {
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        val a = TestSupport.setUp(Activity::class.java).get()
        for (i in 1..8) TestSupport.installApp(a, "app.n$i", label = "App $i")
        val d = DockView(a)
        d.apply()
        a.setContentView(FrameLayout(a).apply { addView(d, 1080, 168) })
        TestSupport.idleMain()
        d.setApps((1..8).map { "app.n$it" })
        TestSupport.idleMain()
        layOut(d, 1080, 168)
        return d
    }

    private fun kids(d: DockView) = (0 until d.childCount).map { d.getChildAt(it) }

    @Test fun defaultGeometryUnchanged() {
        val d = portraitDock()
        assertEquals(6, d.maxApps)
        assertEquals(8, d.childCount)
        for (v in kids(d)) { assertEquals(108, v.width); assertEquals(108, v.height) }
        val lefts = kids(d).map { it.left }
        assertEquals(setOf(135), lefts.zipWithNext { a, b -> b - a }.toSet())
    }

    @Test fun eightSlotsShrinkIcons() {
        val d = portraitDock { maxApps = 8 }
        assertEquals(8, d.apps.size)
        val icons = kids(d)
        assertEquals(10, icons.size)
        val slot = 1080 / 10
        for (v in icons) {
            assertEquals((slot * 0.8f).toInt(), v.width)
            assertTrue(v.left >= 0 && v.right <= d.width && v.top >= 0 && v.bottom <= d.height)
        }
        icons.zipWithNext { a, b -> assertTrue(a.right <= b.left) }
    }

    @Test fun fourSlotsLandscape() {
        dock.maxApps = 4
        dock.setApps((1..8).map { "app.n$it" })
        TestSupport.idleMain()
        layOut(dock, 1920, 168)
        assertEquals(6, dock.childCount)
        for (v in slots()) assertEquals(108, v.width)
    }

    @Test fun fixedButtonsAlwaysLast() {
        for (q in listOf("w1280dp-h720dp-land-hdpi", "w720dp-h1280dp-port-hdpi")) for (n in 4..8) {
            RuntimeEnvironment.setQualifiers(q)
            val a = TestSupport.setUp(Activity::class.java).get()
            for (i in 1..8) TestSupport.installApp(a, "app.n$i", label = "App $i")
            val d = DockView(a)
            d.maxApps = n
            val w = a.resources.displayMetrics.widthPixels
            a.setContentView(FrameLayout(a).apply { addView(d, w, 168) })
            d.setApps((1..8).map { "app.n$it" })
            TestSupport.idleMain()
            layOut(d, w, 168)
            val k = kids(d)
            assertSame("$q $n", d.allApps, k[k.size - 2])
            assertSame("$q $n", d.settingsButton, k.last())
            assertEquals(n + 2, k.size)
            for (b in listOf(d.allApps, d.settingsButton)) {
                assertEquals(android.view.View.VISIBLE, b.visibility)
                assertTrue(b.isClickable && b.width > 0 && b.right <= w)
            }
        }
    }

    @Test fun fewerSlotsHideButKeepEntries() {
        val six = (1..6).map { "app.n$it" }
        dock.setApps(six)
        TestSupport.idleMain()
        dock.maxApps = 4
        TestSupport.idleMain()
        assertEquals(4, dock.apps.size)
        assertEquals(6, dock.resolvedEntriesFor(six)!!.size)
        dock.maxApps = 6
        TestSupport.idleMain()
        assertEquals(6, dock.apps.size)
    }

    @Test fun labelsShownWhenOn() {
        val d = portraitDock { showLabels = true }
        assertEquals(8, d.labels.size)
        assertEquals((1..6).map { "App $it" } + listOf("All apps", "Song Home"), d.labels.map { it.text.toString() })
        for (l in d.labels) {
            assertEquals(android.view.View.VISIBLE, l.visibility)
            assertEquals(1, l.maxLines)
            assertEquals(android.text.TextUtils.TruncateAt.END, l.ellipsize)
            assertTrue(l.bottom <= d.height)
            assertTrue(l.height > 0)
        }
        val icon56 = (56 * 1.5f).toInt()
        for (v in kids(d).filter { it !in d.labels }) assertTrue(v.width <= icon56)
        // The label sits under its icon.
        assertTrue(d.labels[0].top >= kids(d)[0].bottom)
    }

    @Test fun verticalLayoutTopToBottom() {
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        val a = TestSupport.setUp(Activity::class.java).get()
        for (i in 1..8) TestSupport.installApp(a, "app.n$i", label = "App $i")
        val d = DockView(a)
        d.vertical = true
        a.setContentView(FrameLayout(a).apply { addView(d, 168, 1200) })
        d.setApps((1..3).map { "app.n$it" })
        TestSupport.idleMain()
        d.editMode = true
        layOut(d, 168, 1200)
        val icons = kids(d).filter { it !in d.removeBadges }
        assertEquals(8, icons.size) // 3 apps, 3 "+", All apps, settings
        icons.zipWithNext { x, y -> assertTrue(x.bottom <= y.top) }
        assertSame(d.allApps, icons[6])
        assertSame(d.settingsButton, icons[7])
        assertTrue(d.settingsButton.bottom <= 1200)
        assertTrue(d.allApps.top > icons[5].bottom - 1)
        for ((i, b) in d.removeBadges.withIndex()) {
            val ic = icons[i]
            assertTrue(b.left >= 0 && b.right <= 168 && b.top >= 0)
            assertTrue(b.top <= ic.top && b.right >= ic.right - b.width / 2)
        }
    }

    @Test fun shrinkingShownAppsDetachesDroppedLabels() {
        dock.showLabels = true
        dock.setApps((1..6).map { "app.n$it" })
        TestSupport.idleMain()
        assertEquals(8, kids(dock).count { it is android.widget.TextView })
        dock.maxApps = 4
        TestSupport.idleMain()
        assertEquals(6, kids(dock).count { it is android.widget.TextView })
        assertEquals(6, dock.labels.size)
        assertTrue(kids(dock).filterIsInstance<android.widget.TextView>().all { it in dock.labels })
        dock.setApps(listOf("app.n1"))
        TestSupport.idleMain()
        assertEquals(3, kids(dock).count { it is android.widget.TextView })
    }

    @Test fun folderInDockOpensPanel() {
        app.songhome.launcher.apps.Folders.setForTest(
            listOf(app.songhome.launcher.apps.Folder("abcd1234", "Car", listOf("app.n1/app.n1.Main")))
        )
        dock.setApps(listOf("folder:abcd1234", "app.n2"))
        TestSupport.idleMain()
        assertEquals(listOf("Car", "App 2"), dock.apps.map(AppEntry::label))
        (slots()[0] as android.widget.ImageView).performClick()
        TestSupport.idleMain()
        assertTrue(FolderPanel.currentForTest()?.isShowing == true)
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    @Test fun folderCountsAsOneSlot() {
        app.songhome.launcher.apps.Folders.setForTest(
            listOf(app.songhome.launcher.apps.Folder("abcd1234", "Car", listOf("app.n1/app.n1.Main")))
        )
        dock.setApps(listOf("folder:abcd1234") + (2..8).map { "app.n$it" })
        TestSupport.idleMain()
        assertEquals(6, dock.apps.size)
        assertEquals("Car", dock.apps[0].label)
        assertEquals(8, dock.childCount)
        assertEquals("App 6", dock.apps.last().label)
    }

    @Test fun valetNeverHidesFixedDockButtonsOrSettings() {
        var loaded: app.songhome.launcher.settings.Prefs? = null
        Thread { loaded = app.songhome.launcher.settings.Prefs.load(activity) }.apply { start(); join() }
        val prefs = loaded!!
        prefs.valetApps = (1..8).map { "app.n$it" }.toSet()
        prefs.valetOn = true
        dock.setApps((1..8).map { "app.n$it" })
        TestSupport.idleMain()
        assertTrue(dock.apps.isEmpty())
        assertEquals(listOf(dock.allApps, dock.settingsButton), slots())
        assertEquals(android.view.View.VISIBLE, dock.allApps.visibility)
        assertEquals(android.view.View.VISIBLE, dock.settingsButton.visibility)
        dock.settingsButton.performClick()
        assertEquals(SettingsActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }
}
