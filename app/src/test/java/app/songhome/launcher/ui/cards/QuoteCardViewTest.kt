package app.songhome.launcher.ui.cards

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.quotes.Quote
import app.songhome.launcher.quotes.Quotes
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.Style
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuoteCardViewTest {
    private lateinit var activity: Activity
    private val amman = ZoneId.of("Asia/Amman")
    private val savedTz = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private var now = 0L

    private fun noon(d: LocalDate) = d.atTime(12, 0).atZone(amman).toInstant().toEpochMilli()
    private fun dateOf(q: Quote): LocalDate {
        var d = LocalDate.of(2026, 12, 21)
        while (Quotes.forDate(d, "all") != q) d = d.plusDays(1)
        return d
    }

    @Before fun setUp() {
        TestSupport.reset()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Amman"))
        Locale.setDefault(Locale.US)
        activity = TestSupport.setUp(Activity::class.java).get()
        now = noon(LocalDate.of(2026, 12, 21))
    }

    @After fun tearDown() {
        TestSupport.reset()
        TimeZone.setDefault(savedTz)
        Locale.setDefault(savedLocale)
    }

    private fun attached(set: String = "all", w: Int = 900, h: Int = 300): QuoteCardView {
        val v = QuoteCardView(activity, set) { now }
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    /** The value set on the view: View.getTextDirection()/getTextAlignment() return the resolved ones, and the app has no RTL support. */
    private fun raw(v: View, getter: String): Int = View::class.java.getMethod(getter).invoke(v) as Int

    @Test fun headerAndByLineFormat() {
        now = noon(dateOf(Quotes.ALL[0]))
        val v = attached()
        assertEquals("Quote of the day", v.headerView.text.toString())
        assertEquals("— Lao Tzu", v.byView.text.toString())
        assertEquals(Quotes.ALL[0].text, v.textView.text.toString())
    }

    @Test fun englishItemHidesArabicView() {
        now = noon(dateOf(Quotes.ALL[1]))
        assertEquals(View.GONE, attached().arabicView.visibility)
    }

    @Test fun arabicItemShowsArabicAndMeaning() {
        val q = Quotes.ALL[40]
        now = noon(dateOf(q))
        val v = attached()
        assertEquals(View.VISIBLE, v.arabicView.visibility)
        assertEquals(q.arabic, v.arabicView.text.toString())
        assertEquals(q.text, v.textView.text.toString())
        assertEquals("— Arabic proverb", v.byView.text.toString())
    }

    @Test fun arabicLineIsRtl() {
        Style.font = Font.MONO
        now = noon(dateOf(Quotes.ALL[40]))
        val v = attached()
        assertEquals(View.TEXT_DIRECTION_RTL, raw(v.arabicView, "getRawTextDirection"))
        assertEquals(View.TEXT_ALIGNMENT_CENTER, raw(v.arabicView, "getRawTextAlignment"))
        assertEquals(android.view.Gravity.CENTER_HORIZONTAL, v.arabicView.gravity and android.view.Gravity.HORIZONTAL_GRAVITY_MASK)
        val tf = v.arabicView.typeface
        assertTrue("arabic must keep the system font", tf == null || tf == Typeface.DEFAULT)
        assertEquals(Typeface.create("monospace", Typeface.NORMAL), v.textView.typeface) // English parts follow the style
    }

    @Test fun setsAreHonoured() {
        assertTrue(attached("ar").arabicView.visibility == View.VISIBLE)
        assertEquals(View.GONE, attached("en").arabicView.visibility)
    }

    @Test fun changesAtMidnight() {
        val d = LocalDate.of(2026, 12, 21)
        now = noon(d)
        val v = attached()
        val before = v.textView.text.toString()
        now = d.plusDays(1).atTime(0, 1).atZone(amman).toInstant().toEpochMilli()
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        assertNotEquals(before, v.textView.text.toString())
        assertEquals(Quotes.forDate(d.plusDays(1), "all").text, v.textView.text.toString())
    }

    @Test fun sameItemAllDay() {
        val d = LocalDate.of(2026, 12, 21)
        now = noon(d)
        val v = attached()
        val t = v.textView.text.toString()
        now = d.atTime(23, 58).atZone(amman).toInstant().toEpochMilli()
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        assertEquals(t, v.textView.text.toString())
    }

    @Test fun fitsInsideTheCardAtOneRow() {
        now = noon(dateOf(Quotes.ALL[40]))
        val v = attached("all", 900, 150)
        StyleCheck.assertChildrenInside(v)
    }
}
