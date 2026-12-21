package app.songhome.launcher.settings

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.SettingsActivity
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

    private var ctl: org.robolectric.android.controller.ActivityController<HomeOptionsActivity>? = null

    private fun open(): HomeOptionsActivity {
        val c = Robolectric.buildActivity(HomeOptionsActivity::class.java)
        ctl = c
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

    @Test fun openingAndRefreshingWritesNothing() {
        val v0 = Prefs.version
        val a = open()
        TestSupport.idleMain()
        assertEquals("no pref write, so Home isn't rebuilt", v0, Prefs.version)
        Prefs.get(app)!!.swipeUpApps = true
        val v1 = Prefs.version
        a.refreshForTest() // switches change without their listener writing back
        TestSupport.idleMain()
        assertTrue(a.switchForTest("Swipe up for all apps")!!.isChecked)
        assertEquals(v1, Prefs.version)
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

    // ---- lock ---------------------------------------------------------------------------------------

    private fun button(a: HomeOptionsActivity, label: String): TextView? =
        texts(a.window.decorView).firstOrNull { it.text.toString() == label && it !is android.widget.Switch }

    private fun visibleButton(a: HomeOptionsActivity, label: String) = button(a, label)?.takeIf { it.visibility == View.VISIBLE }

    private fun click(a: HomeOptionsActivity, label: String) {
        visibleButton(a, label)!!.performClick()
        TestSupport.idleMain()
    }

    private fun dialog() = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()

    private fun enterPin(pin: String) {
        val d = dialog()
        texts(d.window!!.decorView) // dialog is showing
        fun edit(v: View): android.widget.EditText? =
            if (v is android.widget.EditText) v
            else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { edit(v.getChildAt(it)) } else null
        edit(d.window!!.decorView)!!.setText(pin)
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
    }

    private fun setPinDirect(pin: String) {
        io { Prefs.load(app) }
        Lock.setPin(app, pin) {}
        TestSupport.idleMain()
    }

    @Test fun lockWithoutPinIsDirect() {
        val a = open()
        assertTrue("Lock" in texts(a.window.decorView).map { it.text.toString() })
        assertTrue(visibleButton(a, "Set PIN…") != null)
        assertTrue(visibleButton(a, "Unlock settings") == null)
        val sw = a.switchForTest("Lock layout")!!
        assertTrue(sw.isEnabled)
        sw.performClick()
        TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.layoutLocked)
        sw.performClick()
        TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.layoutLocked)
        assertTrue(texts(a.window.decorView).any { it.text.toString().startsWith("Stops edit mode and long-press menus.") })
    }

    @Test fun setPinThenSectionNeedsPin() {
        val a = open()
        click(a, "Set PIN…")
        enterPin("1234")
        assertTrue(texts(dialog().window!!.decorView).isNotEmpty() && dialog().isShowing) // asks again
        enterPin("1234") // repeat
        assertTrue(Prefs.get(app)!!.hasPin)
        assertTrue(visibleButton(a, "Change PIN…") != null)
        assertTrue(visibleButton(a, "Remove PIN") != null)
    }

    @Test fun lockSectionNeedsPinWhenSet() {
        setPinDirect("1234")
        val a = open()
        assertFalse(a.switchForTest("Lock layout")!!.isEnabled)
        assertFalse(visibleButton(a, "Change PIN…")!!.isEnabled)
        assertFalse(visibleButton(a, "Remove PIN")!!.isEnabled)
        assertTrue(visibleButton(a, "Unlock settings") != null)
        // the rest of the screen is not behind the PIN
        assertTrue(a.chipForTest("8")!!.isEnabled)
        assertTrue(a.switchForTest("Double-tap to dim")!!.isEnabled)

        click(a, "Unlock settings")
        enterPin("4321")
        assertTrue(texts(dialog().window!!.decorView).any { it.text.toString() == "Wrong PIN" })
        assertFalse(a.switchForTest("Lock layout")!!.isEnabled)
        enterPin("1234")
        assertTrue(a.switchForTest("Lock layout")!!.isEnabled)
        assertTrue(visibleButton(a, "Change PIN…")!!.isEnabled)
        assertTrue(visibleButton(a, "Remove PIN")!!.isEnabled)
        assertTrue(visibleButton(a, "Unlock settings") == null)

        click(a, "Remove PIN")
        assertFalse(Prefs.get(app)!!.hasPin)
        assertTrue(visibleButton(a, "Set PIN…") != null)
    }

    @Test fun forgotPinShowsCommandAndCopy() {
        setPinDirect("1234")
        val copied = ArrayList<String>()
        val real = SettingsActivity.clipboardWriter
        SettingsActivity.clipboardWriter = { _, t -> copied.add(t) }
        try {
            val a = open()
            click(a, "Unlock settings")
            val d = dialog()
            val forgot = texts(d.window!!.decorView).first { it.text.toString() == "Forgot PIN?" }
            forgot.performClick()
            val all = texts(d.window!!.decorView).map { it.text.toString() }
            assertTrue(app.getString(PinDialog.FORGOT_TEXT) in all)
            assertTrue("root", "root" in app.getString(PinDialog.FORGOT_TEXT))
            assertTrue("pm enable app.songhome.launcher/.PinReset" in all)
            assertTrue("hold button comes first, command after",
                all.indexOf("Hold for 10 seconds to clear the PIN") in 0 until all.indexOf(app.getString(PinDialog.FORGOT_TEXT)))
            assertEquals(Lock.RESET_COMMAND, "pm enable app.songhome.launcher/.PinReset")
            texts(d.window!!.decorView).first { it.text.toString() == "Copy" }.performClick()
            TestSupport.idleMain()
            assertEquals(listOf(Lock.RESET_COMMAND), copied)
        } finally {
            SettingsActivity.clipboardWriter = real
        }
    }

    @Test fun holdToClearFallbackClearsPinAfterHoldAndConfirm() {
        setPinDirect("1234")
        Prefs.get(app)!!.layoutLocked = true
        val a = open()
        click(a, "Unlock settings")
        val d = dialog()
        texts(d.window!!.decorView).first { it.text.toString() == "Forgot PIN?" }.performClick()
        val hold = texts(d.window!!.decorView).first { it.text.toString() == "Hold for 10 seconds to clear the PIN" }
        fun touch(action: Int) {
            val e = android.view.MotionEvent.obtain(0, 0, action, 1f, 1f, 0)
            hold.dispatchTouchEvent(e); e.recycle()
        }
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        touch(android.view.MotionEvent.ACTION_DOWN)
        looper.idleFor(java.time.Duration.ofSeconds(5))
        touch(android.view.MotionEvent.ACTION_UP) // released early: nothing
        looper.idleFor(java.time.Duration.ofSeconds(10))
        assertTrue(Prefs.get(app)!!.hasPin)
        touch(android.view.MotionEvent.ACTION_DOWN)
        looper.idleFor(java.time.Duration.ofSeconds(10))
        val confirm = dialog()
        assertTrue(texts(confirm.window!!.decorView).any { it.text.toString() == "Clear the PIN and unlock the layout?" })
        assertTrue(Prefs.get(app)!!.hasPin) // not yet
        confirm.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.hasPin)
        assertFalse(Prefs.get(app)!!.layoutLocked)
        assertTrue(a.switchForTest("Lock layout")!!.isEnabled)
        assertEquals("PIN cleared — layout unlocked", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun holdingTwiceDownPostsOnlyOneConfirm() {
        setPinDirect("1234")
        val a = open()
        click(a, "Unlock settings")
        val d = dialog()
        texts(d.window!!.decorView).first { it.text.toString() == "Forgot PIN?" }.performClick()
        val hold = texts(d.window!!.decorView).first { it.text.toString() == "Hold for 10 seconds to clear the PIN" }
        fun touch(action: Int) { val e = android.view.MotionEvent.obtain(0, 0, action, 1f, 1f, 0); hold.dispatchTouchEvent(e); e.recycle() }
        touch(android.view.MotionEvent.ACTION_DOWN)
        touch(android.view.MotionEvent.ACTION_DOWN)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(11))
        val confirms = org.robolectric.shadows.ShadowAlertDialog.getShownDialogs().filter { dlg ->
            dlg.isShowing && texts(dlg.window!!.decorView).any { it.text.toString() == "Clear the PIN and unlock the layout?" }
        }
        assertEquals(1, confirms.size)
    }

    @Test fun resetShowsToastOnResume() {
        setPinDirect("1234")
        Prefs.get(app)!!.layoutLocked = true
        val a = open()
        assertFalse(a.switchForTest("Lock layout")!!.isEnabled)
        app.packageManager.setComponentEnabledSetting(
            android.content.ComponentName(app, Lock.RESET_ALIAS), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0,
        )
        val c = ctl!!
        c.pause().resume()
        TestSupport.idleMain()
        assertEquals("PIN cleared — layout unlocked", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertFalse(Prefs.get(app)!!.layoutLocked)
        assertFalse(Prefs.get(app)!!.hasPin)
        assertTrue(a.switchForTest("Lock layout")!!.isEnabled)
        assertFalse(a.switchForTest("Lock layout")!!.isChecked)
    }
}
