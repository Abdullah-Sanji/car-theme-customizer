package app.songhome.launcher.settings

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class PersonalActivityTest {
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

    private fun open(): PersonalActivity {
        val c = Robolectric.buildActivity(PersonalActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        return c.get()
    }

    private fun chip(a: PersonalActivity, row: String, label: String) =
        a.chipsForTest(row).first { it.text.toString() == label }

    @Test fun showsTitleAndSections() {
        val all = texts(open().window.decorView).map { it.text.toString() }
        for (t in listOf("Personal", "Greeting", "Your name", "Second line", "None", "Date", "Next prayer",
            "Quote of the day", "All", "English", "Arabic proverbs")) assertTrue("missing '$t'", t in all)
    }

    @Test fun openingWritesNothing() {
        val v0 = Prefs.version
        open()
        TestSupport.idleMain()
        assertEquals(v0, Prefs.version)
    }

    @Test fun greetingNameSaves() {
        val a = open()
        a.nameFieldForTest().setText("  Sami ")
        TestSupport.idleMain()
        assertEquals("Sami", Prefs.get(app)!!.greetingName)
        a.nameFieldForTest().setText("y".repeat(40))
        assertEquals(24, a.nameFieldForTest().text.length)
        assertEquals(24, Prefs.get(app)!!.greetingName.length)
    }

    @Test fun showsStoredName() {
        Prefs.get(app) ?: io { Prefs.load(app) }
        io { Prefs.load(app).greetingName = "Layla" }
        Prefs.resetForTest()
        val a = open()
        assertEquals("Layla", a.nameFieldForTest().text.toString())
    }

    @Test fun secondLineChipsStore() {
        val a = open()
        assertEquals("date", Prefs.get(app)!!.greetingLine)
        assertTrue(chip(a, "Second line", "Date").isSelected)
        chip(a, "Second line", "None").performClick()
        assertEquals("none", Prefs.get(app)!!.greetingLine)
        assertTrue(chip(a, "Second line", "None").isSelected)
        assertFalse(chip(a, "Second line", "Date").isSelected)
        chip(a, "Second line", "Next prayer").performClick()
        assertEquals("prayer", Prefs.get(app)!!.greetingLine)
        chip(a, "Second line", "Date").performClick()
        assertEquals("date", Prefs.get(app)!!.greetingLine)
    }

    @Test fun quoteSetChipsStore() {
        val a = open()
        assertEquals("all", Prefs.get(app)!!.quoteSet)
        assertTrue(chip(a, "Quote of the day", "All").isSelected)
        chip(a, "Quote of the day", "English").performClick()
        assertEquals("en", Prefs.get(app)!!.quoteSet)
        chip(a, "Quote of the day", "Arabic proverbs").performClick()
        assertEquals("ar", Prefs.get(app)!!.quoteSet)
        assertTrue(chip(a, "Quote of the day", "Arabic proverbs").isSelected)
        chip(a, "Quote of the day", "Quran verses").performClick()
        assertEquals("quran", Prefs.get(app)!!.quoteSet)
        assertTrue(chip(a, "Quote of the day", "Quran verses").isSelected)
        chip(a, "Quote of the day", "All").performClick()
        assertEquals("all", Prefs.get(app)!!.quoteSet)
    }

    @Test fun quranCreditCaptionShown() {
        val a = open()
        assertTrue(texts(a.window.decorView).any { it.text.toString() == "Quran text: Tanzil Project (tanzil.net)" })
    }

    @Test fun chipChangeBumpsVersion() {
        val a = open()
        val v0 = Prefs.version
        chip(a, "Quote of the day", "English").performClick()
        assertTrue(Prefs.version > v0)
    }

    @Test fun controlsDisabledUntilPrefsLoad() {
        Prefs.resetForTest()
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        val a = open()
        assertFalse(a.nameFieldForTest().isEnabled)
        assertFalse(a.chipsForTest("Second line").any { it.isEnabled })
        assertFalse(a.chipsForTest("Quote of the day").any { it.isEnabled })
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(a.nameFieldForTest().isEnabled)
        assertTrue(a.chipsForTest("Second line").all { it.isEnabled })
        assertNotNull(a.chipsForTest("Quote of the day").firstOrNull())
    }

    @Test fun beepSwitchStores() {
        val a = open()
        val sw = a.switchForTest("Beep when a timer ends")!!
        assertTrue(sw.isChecked)
        sw.isChecked = false
        assertFalse(Prefs.get(app)!!.timerBeep)
        sw.isChecked = true
        assertTrue(Prefs.get(app)!!.timerBeep)
    }

    @Test fun idleChipsStore() {
        val a = open()
        val row = "Show a dim clock after"
        assertEquals(listOf("Off", "1 min", "5 min", "10 min", "30 min"), a.chipsForTest(row).map { it.text.toString() })
        assertTrue(chip(a, row, "Off").isSelected)
        chip(a, row, "5 min").performClick()
        assertEquals(5, Prefs.get(app)!!.idleMinutes)
        assertTrue(chip(a, row, "5 min").isSelected)
        chip(a, row, "Off").performClick()
        assertEquals(0, Prefs.get(app)!!.idleMinutes)
    }

    @Test fun showsTimerAndIdleSections() {
        val all = texts(open().window.decorView).map { it.text.toString() }
        for (t in listOf("Timer", "Beep when a timer ends", "Idle clock", "Show a dim clock after",
            "Only while Song Home is on screen. Touch to wake.")) assertTrue("missing '$t'", t in all)
    }

    // ---- valet mode ----

    private fun dialog() = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()

    private fun editIn(v: View): android.widget.EditText? =
        if (v is android.widget.EditText) v
        else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { editIn(v.getChildAt(it)) } else null

    private fun enterPin(pin: String) {
        val d = dialog()
        editIn(d.window!!.decorView)!!.setText(pin)
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
    }

    private fun setPin(pin: String) {
        Prefs.get(app) ?: io { Prefs.load(app) }
        Lock.setPin(app, pin) {}
        TestSupport.idleMain()
    }

    private fun button(a: PersonalActivity, label: String) =
        texts(a.window.decorView).firstOrNull { it.text.toString() == label && it !is android.widget.Switch }

    private fun click(a: PersonalActivity, label: String) { button(a, label)!!.performClick(); TestSupport.idleMain() }

    private fun shownButton(a: PersonalActivity, label: String) = button(a, label)?.takeIf { it.visibility == View.VISIBLE }

    @Test fun valetSectionTexts() {
        val a = open()
        val all = texts(a.window.decorView).map { it.text.toString() }
        for (t in listOf("Valet mode", "Hidden cards", "Hidden apps (2)", "Choose",
            "Hides the apps and cards you choose, and locks the layout. Set a PIN in Home screen options so only you can turn it off.",
            "Favourite people", "Photo frame", "Sticky note", "Greeting", "Destinations", "Widgets", "Shortcuts", "Music apps")) assertTrue("missing '$t'", t in all)
        assertEquals(8, a.cardChecksForTest().size)
        assertEquals(setOf("Favourite people", "Photo frame", "Sticky note", "Greeting", "Destinations"), a.cardChecksForTest().filter { it.isChecked }.map { it.text.toString() }.toSet())
        assertNull(shownButton(a, "Unlock settings"))
    }

    @Test fun valetOnWithoutPin() {
        val a = open()
        assertFalse(a.valetSwitchForTest().isChecked)
        a.valetSwitchForTest().isChecked = true
        TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.valetOn)
        a.valetSwitchForTest().isChecked = false
        TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.valetOn)
    }

    @Test fun valetOffNeedsPinWhenSet() {
        io { Prefs.load(app).valetOn = true }
        Prefs.resetForTest()
        setPin("1234")
        val a = open()
        assertTrue(a.valetSwitchForTest().isChecked)
        a.valetSwitchForTest().isChecked = false
        TestSupport.idleMain()
        assertEquals("Enter PIN", org.robolectric.Shadows.shadowOf(dialog()).title.toString())
        assertTrue("switch snaps back", a.valetSwitchForTest().isChecked)
        enterPin("4321")
        assertTrue(Prefs.get(app)!!.valetOn)
        assertTrue(texts(dialog().window!!.decorView).any { it.text.toString() == "Wrong PIN" })
        enterPin("1234")
        assertFalse(Prefs.get(app)!!.valetOn)
        assertFalse(a.valetSwitchForTest().isChecked)
    }

    @Test fun holdToClearRefreshesSwitches() {
        io { Prefs.load(app).valetOn = true }
        Prefs.resetForTest()
        setPin("1234")
        val a = open()
        assertTrue(a.valetSwitchForTest().isChecked)
        a.valetSwitchForTest().isChecked = false
        TestSupport.idleMain()
        val d = dialog()
        texts(d.window!!.decorView).first { it.text.toString() == "Forgot PIN?" }.performClick()
        val hold = texts(d.window!!.decorView).first { it.text.toString() == "Hold for 10 seconds to clear the PIN" }
        fun touch(action: Int) {
            val e = android.view.MotionEvent.obtain(0, 0, action, 1f, 1f, 0)
            hold.dispatchTouchEvent(e); e.recycle()
        }
        touch(android.view.MotionEvent.ACTION_DOWN)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(10))
        dialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.valetOn)
        assertFalse("switch follows prefs", a.valetSwitchForTest().isChecked)
    }

    @Test fun valetOffCancelKeepsItOn() {
        io { Prefs.load(app).valetOn = true }
        Prefs.resetForTest()
        setPin("1234")
        val a = open()
        a.valetSwitchForTest().isChecked = false
        TestSupport.idleMain()
        dialog().getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.valetOn)
        assertTrue(a.valetSwitchForTest().isChecked)
    }

    @Test fun valetOnNeverNeedsPin() {
        setPin("1234")
        org.robolectric.shadows.ShadowDialog.reset()
        val a = open()
        a.valetSwitchForTest().isChecked = true
        TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.valetOn)
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
    }

    @Test fun cardChecksNeedPinWhenSet() {
        setPin("1234")
        val a = open()
        assertTrue(a.cardChecksForTest().none { it.isEnabled })
        assertFalse(button(a, "Choose")!!.isEnabled)
        assertNotNull(shownButton(a, "Unlock settings"))
        click(a, "Unlock settings")
        enterPin("4321")
        assertTrue(a.cardChecksForTest().none { it.isEnabled })
        enterPin("1234")
        assertTrue(a.cardChecksForTest().all { it.isEnabled })
        assertTrue(button(a, "Choose")!!.isEnabled)
        assertNull(shownButton(a, "Unlock settings"))
        a.cardChecksForTest().first { it.text.toString() == "Shortcuts" }.isChecked = true
        assertTrue("SHORTCUTS" in Prefs.get(app)!!.valetCards)
        a.cardChecksForTest().first { it.text.toString() == "Greeting" }.isChecked = false
        assertFalse("GREETING" in Prefs.get(app)!!.valetCards)
    }

    @Test fun appChooserListsInstalledAppsExceptOwn() {
        TestSupport.installApp(app, "com.spotify.music", "com.spotify.music.Main", "Spotify")
        TestSupport.installApp(app, "com.whatsapp", "com.whatsapp.Main", "WhatsApp")
        val a = open()
        click(a, "Choose")
        val d = a.appsDialogOrNull()!!
        val names = (0 until d.listView.count).map { d.listView.adapter.getItem(it).toString() }
        assertTrue("Spotify" in names)
        assertFalse("Song Home" in names)
        val whatsapp = names.indexOf("WhatsApp")
        assertTrue("stored apps are ticked", d.listView.isItemChecked(whatsapp))
        assertFalse(d.listView.isItemChecked(names.indexOf("Spotify")))
        d.listView.performItemClick(null, names.indexOf("Spotify"), 0)
        assertTrue("com.spotify.music" in Prefs.get(app)!!.valetApps)
        d.listView.performItemClick(null, whatsapp, 0)
        assertFalse("com.whatsapp" in Prefs.get(app)!!.valetApps)
    }
}
