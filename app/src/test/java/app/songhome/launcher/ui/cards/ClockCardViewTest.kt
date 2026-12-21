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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class ClockCardViewTest {
    private lateinit var activity: Activity
    private var now = at(14, 5)
    private val savedTz = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    private fun at(h: Int, m: Int): Long = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(2026, Calendar.DECEMBER, 19, h, m)
    }.timeInMillis

    @Before fun setUp() {
        Style.resetForTest() // no Style state left over from an earlier test
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() {
        TestSupport.reset()
        TimeZone.setDefault(savedTz)
        Locale.setDefault(savedLocale)
    }

    private fun attached(): ClockCardView {
        val v = ClockCardView(activity, { now })
        activity.setContentView(FrameLayout(activity).apply { addView(v, 600, 420) })
        TestSupport.idleMain()
        return v
    }

    private fun use24h(on: Boolean) =
        Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, if (on) "24" else "12")

    @Test fun updatesTextOnTimeTick() {
        use24h(true)
        val v = attached()
        assertEquals("14:05", v.timeView.text.toString())
        val date = v.dateView.text.toString()
        assert(date.contains("Saturday") && date.contains("December") && date.contains("19")) { date }
        now = at(14, 6)
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        TestSupport.idleMain()
        assertEquals("14:06", v.timeView.text.toString())
    }

    @Test fun twelveHourFormatShowsAmPm() {
        use24h(false)
        val v = attached()
        assertEquals("2:05 PM", v.timeView.text.toString())
    }

    @Test fun timeZoneChangeUpdates() {
        use24h(true)
        val v = attached()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Amman")) // UTC+3
        TestSupport.deliver(activity, Intent.ACTION_TIMEZONE_CHANGED)
        TestSupport.idleMain()
        assertEquals("17:05", v.timeView.text.toString())
    }

    @Test fun stopsListeningWhenDetached() {
        use24h(true)
        val v = attached()
        (v.parent as FrameLayout).removeView(v)
        now = at(15, 0)
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        TestSupport.idleMain()
        assertEquals("14:05", v.timeView.text.toString())
        assertEquals(0, shadowOf(activity.application).registeredReceivers.count { it.broadcastReceiver.javaClass.enclosingClass == ClockCardView::class.java })
    }

    @Test fun timeFitsInsideTheCard() {
        use24h(false)
        val v = attached()
        assertEquals(View.VISIBLE, v.timeView.visibility)
        assert(v.timeView.right <= v.width) { "time ${v.timeView.right} > card ${v.width}" }
        assert(v.dateView.bottom <= v.height)
    }

    @Test fun oneRowClockKeepsDateAtLeast16spAndInsideCard() {
        val v = ClockCardView(activity, { now })
        // Portrait Frame 4x1 on the 1080x1920 screen is about 1032 x 170 px at hdpi (1.5).
        activity.setContentView(FrameLayout(activity).apply { addView(v, 1032, 170) })
        TestSupport.idleMain()
        val sp16 = 16 * activity.resources.displayMetrics.scaledDensity
        assertTrue(v.dateView.textSize >= sp16 - 0.5f)
        assertTrue(v.timeView.bottom <= v.height && v.dateView.bottom <= v.height)
        assertTrue(v.dateView.right <= v.width)
        // It fits beside the time here, so the date shares the time's line.
        assertTrue(v.dateView.left >= v.timeView.right)
        // A narrow 1-row card puts the date below, still >= 16 sp and inside.
        val n = ClockCardView(activity, { now })
        activity.setContentView(FrameLayout(activity).apply { addView(n, 330, 170) })
        TestSupport.idleMain()
        assertTrue(n.dateView.textSize >= sp16 - 0.5f)
        assertTrue(n.dateView.right <= n.width)
    }

    private fun clockOf(h: HijriSetting, w: Int = 600, ht: Int = 420): ClockCardView {
        val v = ClockCardView(activity, { now }, h)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, ht) })
        TestSupport.idleMain()
        return v
    }

    @Test fun hijriLineShownByDefault() {
        val v = clockOf(HijriSetting())
        assertEquals(View.VISIBLE, v.hijriView.visibility)
        assertTrue(v.hijriView.text.toString(), v.hijriView.text.toString().endsWith(" AH"))
    }

    @Test fun hijriHiddenWhenOff() {
        assertEquals(View.GONE, clockOf(HijriSetting(show = false)).hijriView.visibility)
        val v = clockOf(HijriSetting())
        v.setHijri(HijriSetting(show = false))
        v.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY))
        assertEquals(View.GONE, v.hijriView.visibility)
    }

    @Test fun hijriHiddenOnOneRowCard() {
        assertEquals(View.GONE, clockOf(HijriSetting(), 600, 150).hijriView.visibility)
    }

    @Test fun hijriAdjustShiftsDay() {
        val a = clockOf(HijriSetting(adjust = 0)).hijriView.text.toString()
        val b = clockOf(HijriSetting(adjust = 1)).hijriView.text.toString()
        assertEquals(a.substringBefore(' ').toInt() + 1, b.substringBefore(' ').toInt())
    }

    private fun sized(w: Int, h: Int): ClockCardView {
        val v = ClockCardView(activity, { now })
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    @Test fun fontAppliesToCardText() {
        Style.font = Font.SERIF
        val v = sized(600, 420)
        val ts = StyleCheck.visibleTexts(v)
        assertTrue(ts.size >= 2)
        for (t in ts) assertEquals("serif", StyleCheck.family(t.typeface))
    }

    @Test fun defaultFontKeepsLightClock() {
        val v = sized(600, 420)
        assertEquals("sans-serif-light", StyleCheck.family(v.timeView.typeface))
    }

    @Test fun extraLargeTextStaysInsideCard() {
        Style.textSize = TextSize.XLARGE
        for ((w, h) in listOf(210 to 200, 240 to 200)) StyleCheck.assertChildrenInside(sized(w, h))
        for ((w, h) in listOf(420 to 150, 900 to 120)) StyleCheck.assertChildrenInside(sized(w, h))
    }

    // ---- faces and second zone ----

    private fun face(f: ClockFace, w: Int = 600, h: Int = 420, zone: String = "", hijri: HijriSetting = HijriSetting()): ClockCardView {
        val v = ClockCardView(activity, { now }, hijri, f, zone)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    private fun kids(v: ClockCardView) = (0 until v.childCount).map { v.getChildAt(it) }

    @Test fun digitalFaceUnchanged() {
        val v = face(ClockFace.DIGITAL)
        val d = sized(600, 420)
        assertEquals(d.childCount, v.childCount)
        assertEquals(listOf(v.timeView, v.dateView, v.hijriView), kids(v).filter { it.visibility == View.VISIBLE })
        assertEquals(View.VISIBLE, v.timeView.visibility)
        assertEquals(View.GONE, v.zoneView.visibility)
        assertEquals(d.timeView.text.toString(), v.timeView.text.toString())
        assertEquals(d.dateView.text.toString(), v.dateView.text.toString())
        assertEquals(View.VISIBLE, v.hijriView.visibility)
        assertEquals(View.GONE, v.dial.visibility)
        assertEquals(View.GONE, v.flip.visibility)
    }

    @Test fun analogFaceShowsDialAndDate() {
        use24h(true)
        val v = face(ClockFace.ANALOG, 420, 420)
        assertEquals(View.VISIBLE, v.dial.visibility)
        assertEquals(View.GONE, v.timeView.visibility)
        assertTrue(v.dial.width > 0 && v.dial.right <= v.width && v.dial.bottom <= v.height)
        assertEquals("14:05", v.dial.contentDescription.toString())
        assertEquals(View.VISIBLE, v.dateView.visibility)
        StyleCheck.assertChildrenInside(v)
    }

    @Test fun analogWideCardPutsDialLeft() {
        val v = face(ClockFace.ANALOG, 900, 330)
        assertEquals(View.VISIBLE, v.dial.visibility)
        assertTrue(v.dateView.left >= v.dial.right)
        StyleCheck.assertChildrenInside(v)
    }

    @Test fun flipFaceShowsTiles() {
        use24h(true)
        val v = face(ClockFace.FLIP)
        assertEquals(View.VISIBLE, v.flip.visibility)
        assertEquals(View.GONE, v.timeView.visibility)
        assertEquals("14", v.flip.hours.text.toString())
        assertEquals("05", v.flip.minutes.text.toString())
        StyleCheck.assertChildrenInside(v)
    }

    @Test fun zoneLineShownWhenSet() {
        val v = face(ClockFace.DIGITAL, 600, 420, "Europe/London")
        assertEquals(View.VISIBLE, v.zoneView.visibility)
        assertTrue(v.zoneView.text.toString(), v.zoneView.text.toString().startsWith("London"))
        StyleCheck.assertChildrenInside(v)
    }

    @Test fun zoneDroppedBeforeHijriOnShortCards() {
        // Room for date + one extra line only: the zone goes, Hijri stays.
        var found = false
        for (h in 200..330 step 5) {
            val v = face(ClockFace.DIGITAL, 600, h, "Europe/London")
            if (v.zoneView.visibility == View.GONE && v.hijriView.visibility == View.VISIBLE) found = true
            // Hijri never goes while the zone stays visible the other way round.
            assertTrue(!(v.zoneView.visibility == View.VISIBLE && v.hijriView.visibility == View.GONE))
        }
        assertTrue(found)
    }

    @Test fun oneRowCardHidesZone() {
        assertEquals(View.GONE, face(ClockFace.DIGITAL, 600, 150, "Europe/London").zoneView.visibility)
        assertEquals(View.GONE, face(ClockFace.ANALOG, 600, 150, "Europe/London").zoneView.visibility)
    }

    @Test fun unknownFaceIsDigital() {
        assertEquals(ClockFace.DIGITAL, ClockFace.of("sundial"))
        assertEquals(ClockFace.ANALOG, ClockFace.of("analog"))
        assertEquals(ClockFace.FLIP, ClockFace.of("flip"))
        assertEquals(View.VISIBLE, face(ClockFace.of("sundial")).timeView.visibility)
    }

    @Test fun facesStayInsideCardAtXLarge() {
        Style.textSize = TextSize.XLARGE
        for (f in ClockFace.values()) for ((w, h) in listOf(210 to 200, 240 to 200, 420 to 150, 900 to 120, 600 to 420)) {
            StyleCheck.assertChildrenInside(face(f, w, h, "Asia/Tokyo"))
        }
    }

    @Test fun updateRefreshesDialFlipAndZone() {
        use24h(true)
        val v = face(ClockFace.FLIP, 600, 420, "Europe/London")
        now = at(15, 6)
        v.update()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS) // the fold finishes
        assertEquals("15", v.flip.hours.text.toString())
        assertEquals("06", v.flip.minutes.text.toString())
        assertEquals("London 15:06", v.zoneView.text.toString())
        val a = face(ClockFace.ANALOG, 420, 420)
        assertEquals(93f, a.dial.handAngles().first, 0.01f)
    }
}
