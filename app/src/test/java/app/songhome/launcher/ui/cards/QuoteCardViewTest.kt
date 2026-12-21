package app.songhome.launcher.ui.cards

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.quotes.Quote
import app.songhome.launcher.quotes.Quotes
import app.songhome.launcher.quotes.QuranVerses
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
        val before = v.shown
        now = d.plusDays(1).atTime(0, 1).atZone(amman).toInstant().toEpochMilli()
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        assertNotEquals(before, v.shown)
        assertEquals(Quotes.forDate(d.plusDays(1), "all"), v.shown)
    }

    @Test fun sameItemAllDay() {
        val d = LocalDate.of(2026, 12, 21)
        now = noon(d)
        val v = attached()
        val t = v.shown
        now = d.atTime(23, 58).atZone(amman).toInstant().toEpochMilli()
        TestSupport.deliver(activity, Intent.ACTION_TIME_TICK)
        assertEquals(t, v.shown)
    }

    @Test fun fitsInsideTheCardAtOneRow() {
        now = noon(dateOf(Quotes.ALL[40]))
        val v = attached("all", 900, 150)
        StyleCheck.assertChildrenInside(v)
    }

    private fun dayOf(sura: Int, ayah: Int): LocalDate {
        var d = LocalDate.of(2026, 12, 21)
        while (!Quotes.forDate(d, "quran").let { it.sura == sura && it.ayah == ayah }) d = d.plusDays(1)
        return d
    }

    private fun assertNotCut(v: QuoteCardView) {
        val l = v.arabicView.layout!!
        for (i in 0 until l.lineCount) assertEquals(0, l.getEllipsisCount(i))
        assertEquals(v.shown.arabic, v.arabicView.text.toString())
        assertTrue("measured ${v.arabicView.measuredHeight} layout ${l.height} lines ${l.lineCount} max ${v.arabicView.maxLines} size ${v.arabicView.textSize} card ${v.height}", v.arabicView.measuredHeight >= l.height)
    }

    @Test fun shortVerseShowsWholeWithReference() {
        now = noon(dayOf(94, 6))
        val v = attached("quran", 900, 300)
        assertEquals(View.VISIBLE, v.arabicView.visibility)
        assertEquals(View.GONE, v.textView.visibility)
        assertEquals(QuranVerses.ALL.first { it.sura == 94 && it.ayah == 6 }.text, v.arabicView.text.toString())
        assertEquals("\u2067سورة الشرح 94:6\u2069", v.byView.text.toString())
        assertEquals(View.TEXT_DIRECTION_RTL, raw(v.arabicView, "getRawTextDirection"))
        assertTrue(v.arabicView.typeface == null || v.arabicView.typeface == Typeface.DEFAULT)
        assertNotCut(v)
    }

    @Test fun verseKeepsSystemFontWhateverTheStyle() {
        Style.font = Font.MONO
        now = noon(dayOf(94, 6))
        val v = attached("quran")
        assertTrue(v.arabicView.typeface == null || v.arabicView.typeface == Typeface.DEFAULT)
    }

    @Test fun referenceUsesTheDigitSetting() {
        val q = Quotes.QURAN.first { it.sura == 2 && it.ayah == 152 }
        assertEquals("\u2067سورة البقرة 2:152\u2069", QuoteCardView.reference(activity, q))
    }

    @Test fun longVerseOnBigCardIsWhole() {
        now = noon(dayOf(21, 87))
        val v = attached("quran", 900, 400)
        assertEquals(21, v.shown.sura)
        assertNotCut(v)
    }

    @Test fun longVerseOnSmallCardIsNeverTruncated() {
        now = noon(dayOf(21, 87))
        for ((w, h) in listOf(380 to 260, 300 to 200, 260 to 150, 240 to 120)) {
            val v = attached("quran", w, h)
            assertTrue("a Quran verse or a proverb", v.shown.isQuran || v.shown.arabic.isNotEmpty())
            assertNotCut(v)
            StyleCheck.assertChildrenInside(v)
            if (v.shown.isQuran) assertEquals(QuranVerses.ALL.first { it.sura == v.shown.sura && it.ayah == v.shown.ayah }.text, v.arabicView.text.toString())
        }
        // on a really small card the long verse is swapped for a shorter one that fits, deterministically
        val a = attached("quran", 240, 120).shown
        val b = attached("quran", 240, 120).shown
        assertEquals(a, b)
        assertTrue(a.sura != 21 || a.ayah != 87)
        assertTrue(a.isQuran)
        assertNotCut(attached("quran", 240, 120))
    }

    @Test fun verseHeaderReadsVerseOfTheDay() {
        now = noon(dayOf(94, 6))
        assertEquals("Verse of the day", attached("quran", 900, 300).headerView.text.toString())
        now = noon(dateOf(Quotes.ALL[0]))
        assertEquals("Quote of the day", attached("all", 900, 300).headerView.text.toString())
    }

    @Test fun referenceWrapsOnNarrowCardWithoutClipping() {
        now = noon(dayOf(3, 139))
        val v = attached("quran", 200, 400)
        assertTrue(v.shown.isQuran)
        val l = v.byView.layout!!
        assertEquals(0, l.getEllipsisCount(l.lineCount - 1))
        assertTrue(v.byView.measuredHeight >= l.height)
        assertNotCut(v)
        StyleCheck.assertChildrenInside(v)
    }

    @Test fun allSetCanShowVerses() {
        var d = LocalDate.of(2026, 12, 21)
        while (!Quotes.forDate(d, "all").isQuran) d = d.plusDays(1)
        now = noon(d)
        val v = attached("all", 900, 400)
        assertEquals(Quotes.forDate(d, "all").arabic, v.arabicView.text.toString())
        assertEquals(View.GONE, v.textView.visibility)
    }

    @Test fun setChangeToQuranSwitchesCard() {
        now = noon(dayOf(94, 6))
        val v = attached("en", 900, 300)
        v.setSet("quran")
        TestSupport.idleMain()
        assertTrue(v.shown.isQuran)
    }
}
