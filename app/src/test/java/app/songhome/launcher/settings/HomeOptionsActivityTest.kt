package app.songhome.launcher.settings

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.UsageCounts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class HomeOptionsActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true
        }
        Prefs.resetForTest()
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun open(): HomeOptionsActivity {
        val c = Robolectric.buildActivity(HomeOptionsActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        return c.get()
    }

    @Test fun showsTitleCaptionAndGestureSwitches() {
        val a = open()
        val all = texts(a.window.decorView).map { it.text.toString() }
        for (t in listOf(
            "Home screen options",
            "Add or remove pages from edit mode: long-press the home screen, then Pages.",
            "Gestures", "Swipe up for all apps", "Double-tap to dim",
            "Double-tap an empty spot to darken Song Home. Tap again to undo.",
            "Long-press a card for quick options",
        )) assertTrue("missing '$t'", t in all)
    }

    @Test fun gestureSwitchesWritePrefs() {
        val a = open()
        val p = Prefs.get(app)!!
        val checks = listOf<Pair<String, () -> Boolean>>(
            "Swipe up for all apps" to { p.swipeUpApps },
            "Double-tap to dim" to { p.doubleTapDim },
            "Long-press a card for quick options" to { p.cardQuickOptions },
        )
        for ((label, read) in checks) {
            assertFalse(label, read())
            val v0 = Prefs.version
            val sw = a.switchForTest(label)!!
            sw.performClick()
            TestSupport.idleMain()
            assertTrue(label, read())
            assertTrue(Prefs.version > v0)
            sw.performClick()
            TestSupport.idleMain()
            assertFalse(label, read())
        }
    }

    @Test fun dockSectionWritesPrefs() {
        val a = open()
        val p = Prefs.get(app)!!
        val all = texts(a.window.decorView).map { it.text.toString() }
        for (t in listOf("Dock", "App slots", "Show app names", "Dock position (portrait)", "4", "8", "Bottom", "Left side"))
            assertTrue("missing '$t'", t in all)
        a.chipForTest("8")!!.performClick()
        TestSupport.idleMain()
        assertEquals(8, p.dockSlots)
        assertTrue(a.chipForTest("8")!!.isSelected)
        assertFalse(a.chipForTest("6")!!.isSelected)
        a.switchForTest("Show app names")!!.performClick()
        TestSupport.idleMain()
        assertTrue(p.dockLabels)
        a.chipForTest("Left side")!!.performClick()
        TestSupport.idleMain()
        assertEquals("left", p.dockPortraitPosition)
        a.chipForTest("Bottom")!!.performClick()
        TestSupport.idleMain()
        assertEquals("bottom", p.dockPortraitPosition)
    }

    @Test fun switchesShowStoredValues() {
        io { Prefs.load(app).doubleTapDim = true }
        Prefs.resetForTest()
        val a = open()
        assertTrue(a.switchForTest("Double-tap to dim")!!.isChecked)
        assertFalse(a.switchForTest("Swipe up for all apps")!!.isChecked)
    }

    @Test fun controlsDisabledUntilPrefsLoad() {
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        val a = open()
        val sw = a.switchForTest("Swipe up for all apps")!!
        assertFalse(sw.isEnabled)
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(sw.isEnabled)
    }

    @Test fun rotationKeepsScreen() {
        val c = Robolectric.buildActivity(HomeOptionsActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        c.get().switchForTest("Double-tap to dim")!!.performClick()
        TestSupport.idleMain()
        val cfg = Configuration(app.resources.configuration).apply { orientation = Configuration.ORIENTATION_PORTRAIT }
        c.configurationChange(cfg)
        TestSupport.idleMain()
        val a = c.get()
        assertNotNull(a.switchForTest("Double-tap to dim"))
        assertTrue(a.switchForTest("Double-tap to dim")!!.isChecked)
    }

    private fun find(a: HomeOptionsActivity, label: String) = texts(a.window.decorView).filter { it.text.toString() == label }

    @Test fun sortChipsWritePref() {
        val a = open()
        val p = Prefs.get(app)!!
        assertEquals("az", p.appSort)
        assertTrue(a.chipForTest("A–Z")!!.isSelected)
        a.chipForTest("Most used")!!.performClick()
        TestSupport.idleMain()
        assertEquals("used", p.appSort)
        assertTrue(a.chipForTest("Most used")!!.isSelected)
        assertFalse(a.chipForTest("A–Z")!!.isSelected)
        a.chipForTest("A–Z")!!.performClick()
        TestSupport.idleMain()
        assertEquals("az", p.appSort)
    }

    @Test fun hiddenAppsListAndShow() {
        TestSupport.installApp(app, "m.app", label = "Maps")
        TestSupport.installApp(app, "g.app", label = "Gamma")
        io { Prefs.load(app).hiddenApps = setOf("m.app/m.app.Main", "g.app/g.app.Main") }
        Prefs.resetForTest()
        val a = open()
        for (t in listOf("App list", "Sort", "Hidden apps (2)", "Manage", "Clear launch counts", "Clear"))
            assertTrue("missing '$t'", find(a, t).isNotEmpty())
        assertTrue(find(a, "Show").isEmpty())
        find(a, "Manage")[0].performClick()
        TestSupport.idleMain()
        assertEquals(listOf("Gamma", "Maps"), texts(a.window.decorView).map { it.text.toString() }.filter { it == "Gamma" || it == "Maps" })
        assertEquals(2, find(a, "Show").size)
        find(a, "Show")[0].performClick() // Gamma (alphabetical)
        TestSupport.idleMain()
        assertEquals(setOf("m.app/m.app.Main"), Prefs.get(app)!!.hiddenApps)
        assertTrue(find(a, "Hidden apps (1)").isNotEmpty())
        assertEquals(1, find(a, "Show").size)
        assertTrue(find(a, "Gamma").isEmpty())
    }

    @Test fun clearLaunchCountsEmpties() {
        TestSupport.writeUsage(app, mapOf("a/a.Main" to 3))
        val a = open()
        find(a, "Clear")[0].performClick()
        TestSupport.idleMain()
        assertTrue(io { UsageCounts.countsBlocking(app) }.isEmpty())
    }
}
