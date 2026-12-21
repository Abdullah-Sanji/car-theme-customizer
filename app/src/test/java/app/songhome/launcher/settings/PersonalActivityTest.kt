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
        chip(a, "Quote of the day", "All").performClick()
        assertEquals("all", Prefs.get(app)!!.quoteSet)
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
}
