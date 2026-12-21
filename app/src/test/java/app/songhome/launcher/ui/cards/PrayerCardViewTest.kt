package app.songhome.launcher.ui.cards

import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.Font
import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.islamic.Prayer
import app.songhome.launcher.islamic.PrayerTimes
import app.songhome.launcher.ui.Palette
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
class PrayerCardViewTest {
    private lateinit var activity: Activity
    private val amman = ZoneId.of("Asia/Amman")
    private val savedTz = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private var now = at(14, 13)

    private fun at(h: Int, m: Int): Long =
        LocalDateTime.of(2026, 12, 21, h, m).atZone(amman).toInstant().toEpochMilli()

    @Before fun setUp() {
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

    private fun attached(w: Int = 600, h: Int = 420): PrayerCardView {
        val v = PrayerCardView(activity, { now })
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    private fun hhmm(ms: Long): String =
        java.time.Instant.ofEpochMilli(ms).atZone(amman).toLocalTime().toString().substring(0, 5)

    private fun today() = PrayerTimes.forDate(PrayerTimes.cityDate(now)).times

    @Test fun showsNextPrayerAndCountdown() {
        val v = attached()
        val asr = today().getValue(Prayer.ASR)
        assertEquals("Asr ${hhmm(asr)}", v.nextView.text.toString())
        assertEquals(PrayerCardView.countdownText(activity, now, asr), v.countdown.text.toString())
        assertTrue(v.countdown.text.toString().startsWith("in "))
    }

    @Test fun countdownRoundsUp() {
        assertEquals("in 2 min", PrayerCardView.countdownText(activity, 0, 61_000))
        assertEquals("in 1 min", PrayerCardView.countdownText(activity, 0, 59_000))
        assertEquals("in 1 h 00 min", PrayerCardView.countdownText(activity, 0, 3_600_000))
        assertEquals("in 1 h 05 min", PrayerCardView.countdownText(activity, 0, 65 * 60_000L))
    }

    @Test fun afterIshaShowsTomorrowsFajr() {
        now = at(22, 0)
        val v = attached()
        assertTrue(v.nextView.text.toString(), v.nextView.text.toString().startsWith("Fajr"))
    }

    @Test fun sunriseListedButNeverNext() {
        now = at(6, 30)
        val v = attached()
        assertTrue(v.nextView.text.toString(), v.nextView.text.toString().startsWith("Dhuhr"))
        assertTrue(v.rows.any { it.first.text.toString() == "Sunrise" })
    }

    @Test fun nextRowIsAccent() {
        val v = attached()
        val asrTime = hhmm(today().getValue(Prayer.ASR))
        val row = v.rows.first { it.first.text.toString() == "Asr" }
        assertEquals(asrTime, row.second.text.toString())
        assertEquals(Palette.accent, row.second.currentTextColor)
        val other = v.rows.first { it.first.text.toString() == "Fajr" }
        assertTrue(other.second.currentTextColor != Palette.accent)
    }

    @Test fun oneRowCardShowsSingleLine() {
        val v = attached(600, 150)
        assertEquals(View.GONE, v.header.visibility)
        v.rows.forEach {
            assertEquals(View.GONE, it.first.visibility)
            assertEquals(View.GONE, it.second.visibility)
        }
        assertTrue(v.nextView.text.toString().contains("·"))
        assertTrue(v.nextView.text.toString().startsWith("Asr "))
    }

    @Test fun bigCardShowsAllSixRows() {
        val v = attached(600, 1000)
        assertEquals(6, v.rows.size)
        for ((n, t) in v.rows) {
            assertEquals(View.VISIBLE, n.visibility)
            assertEquals(View.VISIBLE, t.visibility)
            assertTrue(n.top >= 0 && n.bottom <= v.height)
            assertTrue(t.top >= 0 && t.bottom <= v.height && t.right <= v.width)
        }
    }

    @Test fun tickUpdates() {
        val v = attached()
        val before = v.countdown.text.toString()
        now += 2 * 60_000
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        TestSupport.idleMain()
        assertTrue(v.countdown.text.toString() != before)
    }

    @Test fun headerSaysAmman() {
        assertEquals("Prayer times · Amman · calculated", attached().header.text.toString())
    }

    @Test fun afterIshaFajrRowShowsTomorrow() {
        now = at(22, 30)
        val v = attached()
        val tomorrow = PrayerTimes.forDate(PrayerTimes.cityDate(now).plusDays(1)).times.getValue(Prayer.FAJR)
        assertEquals(hhmm(tomorrow), v.rows[0].second.text.toString())
        assertTrue(v.nextView.text.toString().endsWith(hhmm(tomorrow)))
    }

    private fun sized(w: Int, h: Int): PrayerCardView {
        val v = PrayerCardView(activity, { now })
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    @Test fun fontAppliesToCardText() {
        Style.font = Font.SERIF
        val v = sized(600, 700)
        val ts = StyleCheck.visibleTexts(v)
        assertTrue(ts.size >= 4)
        for (t in ts) assertEquals("serif", StyleCheck.family(t.typeface))
    }

    @Test fun extraLargeTextStaysInsideCard() {
        Style.textSize = TextSize.XLARGE
        for ((w, h) in listOf(210 to 200, 240 to 200)) StyleCheck.assertChildrenInside(sized(w, h))
        for ((w, h) in listOf(600 to 700, 600 to 420, 900 to 120)) StyleCheck.assertChildrenInside(sized(w, h))
    }
}
