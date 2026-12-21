package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class GreetingCardViewTest {
    private lateinit var activity: Activity
    private val amman = ZoneId.of("Asia/Amman")
    private val savedTz = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private var now = at(9, 0)

    private fun at(h: Int, m: Int): Long =
        LocalDateTime.of(2026, 12, 21, h, m).atZone(amman).toInstant().toEpochMilli()

    @Before fun setUp() {
        TestSupport.reset()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Amman"))
        Locale.setDefault(Locale.US)
        activity = TestSupport.setUp(Activity::class.java).get()
        Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, "24")
    }

    @After fun tearDown() {
        TestSupport.reset()
        TimeZone.setDefault(savedTz)
        Locale.setDefault(savedLocale)
    }

    private fun attached(name: String, line: String, w: Int = 900, h: Int = 300): GreetingCardView {
        val v = GreetingCardView(activity, name, line) { now }
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    @Test fun bands() {
        assertEquals(R.string.greet_evening, GreetingCardView.greeting(4))
        assertEquals(R.string.greet_morning, GreetingCardView.greeting(5))
        assertEquals(R.string.greet_morning, GreetingCardView.greeting(11))
        assertEquals(R.string.greet_afternoon, GreetingCardView.greeting(12))
        assertEquals(R.string.greet_afternoon, GreetingCardView.greeting(16))
        assertEquals(R.string.greet_evening, GreetingCardView.greeting(17))
        assertEquals(R.string.greet_evening, GreetingCardView.greeting(23))
        assertEquals(R.string.greet_evening, GreetingCardView.greeting(0))
    }

    @Test fun nameAppended() {
        assertEquals("Good morning, Sami", attached("Sami", "none").lines().first())
    }

    @Test fun blankNameNoComma() {
        assertEquals("Good morning", attached("   ", "none").lines().first())
        assertEquals("Good morning", attached("", "none").lines().first())
    }

    @Test fun usesTheClockHour() {
        now = at(13, 0)
        assertEquals("Good afternoon", attached("", "none").lines().first())
        now = at(20, 0)
        assertEquals("Good evening", attached("", "none").lines().first())
    }

    @Test fun dateLine() {
        val v = attached("Sami", "date")
        assertEquals(listOf("Good morning, Sami", "December 21, 2026"), v.lines())
    }

    @Test fun prayerLine() {
        now = at(13, 0)
        val l = attached("Sami", "prayer").lines()
        assertEquals(2, l.size)
        assertTrue(l[1], l[1] in listOf("Next prayer: Asr 15:17", "Next prayer: Asr 15:18", "Next prayer: Asr 15:19"))
    }

    @Test fun noneHidesLine() {
        assertEquals(1, attached("Sami", "none").lines().size)
    }

    @Test fun oneRowCardHidesLine() {
        val v = attached("Sami", "date", 900, 150) // 100 dp tall: under 100 dp of content
        assertEquals(listOf("Good morning, Sami"), v.lines())
        assertEquals(View.GONE, v.lineView.visibility)
    }

    @Test fun updatesOnTimeTick() {
        val v = attached("", "none")
        now = at(13, 0)
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        assertEquals("Good afternoon", v.lines().first())
    }

    @Test fun lineDirectionIsFirstStrong() {
        val v = attached("سامي", "date")
        assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, v.titleView.textDirection)
        assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, v.lineView.textDirection)
    }
}
