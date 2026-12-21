package app.songhome.launcher.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.Place
import app.songhome.launcher.media.NowPlayingState
import app.songhome.launcher.people.ContactsEditActivity
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.settings.PinDialog
import app.songhome.launcher.ui.cards.ClockCardView
import app.songhome.launcher.ui.cards.ClockFace
import app.songhome.launcher.ui.cards.MusicCardView
import app.songhome.launcher.ui.cards.NoteCardView
import app.songhome.launcher.ui.cards.PlacesCardView
import app.songhome.launcher.util.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.text.Collator
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Right-to-left Song Home: the home grid, pages, dock, media controls and clocks stay left-to-right, card contents mirror. */
@RunWith(RobolectricTestRunner::class)
abstract class RtlBase {
    protected val app: Application = ApplicationProvider.getApplicationContext()
    private val savedTz = TimeZone.getDefault()

    protected fun setLanguage(lang: String, digits: String = "latn") {
        TestSupport.offMain { File(app.filesDir, "language.json").writeText("{\"lang\":\"$lang\",\"digits\":\"$digits\"}") }
        Lang.resetForTest()
    }

    protected fun ar(digits: String = "latn"): Context {
        setLanguage("ar", digits)
        return Lang.wrap(app)
    }

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        Lang.resetForTest()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Amman"))
    }

    @After fun tearDown() {
        AppCatalog.collatorFactory = { Collator.getInstance(it) }
        TestSupport.offMain { File(app.filesDir, "language.json").delete() }
        Lang.resetForTest()
        TestSupport.reset()
        TimeZone.setDefault(savedTz)
    }

    protected fun layoutOut(v: View, w: Int, h: Int) {
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }

    /** What the system does in Arabic: every window root is right-to-left, so views without their own direction inherit it. */
    protected fun <T : View> inRtl(ctx: Context, v: T): T {
        FrameLayout(ctx).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(v) }
        return v
    }

    protected fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    protected fun rect(v: View) = Rect(v.left, v.top, v.right, v.bottom)

    private val portrait get() = app.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    protected val spec get() = if (portrait) GridSpec.PORTRAIT else GridSpec.LANDSCAPE

    @Test fun gridStaysLtrInArabic() {
        val card = Card("c", CardType.CLOCK, col = 0, row = 0, w = 1, h = 1)
        fun grid(ctx: Context) = CardGridView(ctx).also {
            it.grid = spec
            it.bind(HomeLayout(listOf(card), emptyList())) { View(ctx) }
            if (ctx !== app) inRtl(ctx, it)
            layoutOut(it, 1920, 912)
        }
        val en = grid(app)
        val arGrid = grid(ar())
        assertEquals(View.LAYOUT_DIRECTION_LTR, arGrid.layoutDirection)
        assertEquals(arGrid.gutterPx, arGrid.getChildAt(0).left)
        assertEquals(rect(en.getChildAt(0)), rect(arGrid.getChildAt(0)))
    }

    @Test fun pagesAndDotsNotMirrored() {
        val ctx = ar()
        val p = HomePager(ctx)
        inRtl(ctx, p)
        p.addView(CardGridView(ctx), ViewGroup.LayoutParams(-1, -1))
        p.setPageCount(3) { CardGridView(ctx) }
        layoutOut(p, 1000, 800)
        assertEquals(View.LAYOUT_DIRECTION_LTR, p.layoutDirection)
        assertEquals(View.LAYOUT_DIRECTION_LTR, inRtl(ctx, PageDots(ctx)).layoutDirection)
        var t = 1000L
        fun ev(a: Int, x: Float, time: Long) = MotionEvent.obtain(t, time, a, x, 400f, 0).also { p.dispatchTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, 900f, t)
        for (i in 1..8) ev(MotionEvent.ACTION_MOVE, 900f - 500f * i / 8, t + 400L * i / 8)
        ev(MotionEvent.ACTION_UP, 400f, t + 400)
        assertEquals(1, p.currentPage) // swipe left goes to page 2, as in English
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(1000, p.scrollX)
    }

    @Test fun dockStaysLtrAndLeftSideStaysLeft() {
        TestSupport.syncBackground()
        val activity = TestSupport.setUp(Activity::class.java).get()
        val ctx = Lang.wrap(ar().let { activity })
        val dock = DockView(ctx)
        val frame = HomeFrame(ctx)
        inRtl(ctx, frame)
        frame.addView(View(ctx))
        frame.addView(dock)
        assertEquals(View.LAYOUT_DIRECTION_LTR, dock.layoutDirection)
        frame.dockLeft = true
        layoutOut(frame, 1080, 1920)
        assertEquals(0, dock.left)
        assertEquals(dock.right, frame.getChildAt(0).left)
    }

    @Test fun cardContentMirrors() {
        val places = listOf(Place("A", "🏠", "a"), Place("B", "🏢", "b"))
        fun card(ctx: Context) = PlacesCardView(ctx, places).also { layoutOut(it, 687, 300) }
        val en = card(app)
        val enA = en.buttons[0]; val enB = en.buttons[1]
        assertTrue(enA.left < enB.left)
        val a = card(ar())
        val first = a.buttons[0]; val second = a.buttons[1]
        assertTrue("first button is at the right in Arabic: ${rect(first)} ${rect(second)}", first.right > second.right)
        assertEquals(en.width - enA.right, first.left) // exact mirror
    }

    @Test fun musicControlsNotMirrored() {
        val card = inRtl(ar(), MusicCardView(ar(), FakeMediaSource()))
        card.measure(MeasureSpec.makeMeasureSpec(687, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(420, MeasureSpec.EXACTLY))
        card.render(NowPlayingState.Track("Song", "Artist", null, true))
        layoutOut(card, 687, 420)
        assertTrue(card.previous.left < card.playPause.left)
        assertTrue(card.playPause.left < card.next.left)
        assertEquals(View.LAYOUT_DIRECTION_LTR, card.previous.layoutDirection)
        assertEquals(View.LAYOUT_DIRECTION_LTR, card.progress.layoutDirection)
        assertEquals(View.TEXT_DIRECTION_LTR, card.times.textDirection)
    }

    @Test fun clockFaceLtrTimeDigits() {
        val at = LocalDateTime.of(2026, 12, 21, 0, 5).atZone(ZoneId.of("Asia/Amman")).toInstant().toEpochMilli()
        val western = ClockCardView(ar(), { at }).also { inRtl(app, it) }
        assertTrue(western.timeView.text.toString(), western.timeView.text.toString().startsWith("12:05"))
        assertEquals(View.LAYOUT_DIRECTION_LTR, western.timeView.layoutDirection)
        assertEquals(View.TEXT_DIRECTION_LTR, western.timeView.textDirection)
        val eastern = ClockCardView(ar("arab"), { at })
        assertTrue(eastern.timeView.text.toString(), eastern.timeView.text.toString().startsWith("١٢:٠٥"))
        val analog = ClockCardView(ar(), { at }, face = ClockFace.ANALOG).also { inRtl(app, it) }
        assertEquals(View.LAYOUT_DIRECTION_LTR, analog.dial.layoutDirection)
        val flip = ClockCardView(ar(), { at }, face = ClockFace.FLIP).also { inRtl(app, it) }
        assertEquals(View.LAYOUT_DIRECTION_LTR, flip.flip.layoutDirection)
    }

    @Test fun noteTextFirstStrong() {
        val ctx = ar()
        val en = NoteCardView(ctx, "Remember the milk").also { layoutOut(it, 600, 300) }
        val arabic = NoteCardView(ctx, "تذكر شراء الحليب").also { layoutOut(it, 600, 300) }
        for (v in listOf(en, arabic)) {
            assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, v.textView.textDirection)
            assertEquals(View.TEXT_ALIGNMENT_TEXT_START, v.textView.textAlignment)
        }
        val enLayout = en.textView.layout
        val arLayout = arabic.textView.layout
        assertEquals(0f, enLayout.getLineLeft(0), 0.5f) // English note stays at the left
        assertTrue(arLayout.getLineLeft(0) > 0f) // Arabic note sits at the right
    }

    @Test fun userTextHelperSetsTheRules() {
        val tv = TextView(app).also { it.userText() }
        assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, tv.textDirection)
        assertEquals(View.TEXT_ALIGNMENT_TEXT_START, tv.textAlignment)
        val v = View(app).also { it.forceLtr() }
        assertEquals(View.LAYOUT_DIRECTION_LTR, v.layoutDirection)
    }

    @Test fun appListSortedByArabicCollator() {
        val ctx = ar()
        val activity = TestSupport.setUp(Activity::class.java).get()
        for (l in listOf("ب", "أ", "Zed")) TestSupport.installApp(activity, "app.$l".replace(Regex("[^A-Za-z.]"), "x") + l.hashCode().toString().replace("-", "n"), label = l)
        val got = ArrayList<String>()
        val asked = ArrayList<java.util.Locale>()
        AppCatalog.collatorFactory = { loc -> asked.add(loc); Collator.getInstance(loc) }
        TestSupport.offMain { got.addAll(AppCatalog.get(ctx).launchable().map { it.label }.filter { it in setOf("ب", "أ", "Zed") }) }
        assertEquals(listOf("ar"), asked.map { it.language }.distinct())
        val collator = Collator.getInstance(Lang.locale(ctx))
        assertEquals(listOf("ب", "أ", "Zed").sortedWith { a, b -> collator.compare(a, b) }, got)
    }

    @Test fun settingsRowsMirror() {
        setLanguage("ar")
        val a = TestSupport.setUp(SettingsActivity::class.java).get()
        TestSupport.idleMain()
        val open = texts(a.window.decorView).first { it.text.toString() == a.getString(R.string.btn_open) }
        val row = open.parent as ViewGroup
        val label = row.getChildAt(0)
        assertTrue("button ${rect(open)} label ${rect(label)}", open.left < label.left)
    }

    @Test fun rescueHintKeepsFileNameLtr() {
        setLanguage("ar")
        val a = TestSupport.setUp(SettingsActivity::class.java).get()
        TestSupport.idleMain()
        val hint = texts(a.window.decorView).first { it.text.toString().contains(RescueScanner.RESCUE_FILE_NAME) }
        assertTrue(hint.text.toString(), hint.text.toString().contains("\u2066${RescueScanner.RESCUE_FILE_NAME}\u2069"))
    }

    @Test fun englishRescueHintUnchanged() {
        setLanguage("en")
        val a = TestSupport.setUp(SettingsActivity::class.java).get()
        TestSupport.idleMain()
        val hint = texts(a.window.decorView).first { it.text.toString().contains(RescueScanner.RESCUE_FILE_NAME) }
        assertEquals(a.getString(R.string.set_rescue_hint, RescueScanner.RESCUE_FILE_NAME), hint.text.toString())
    }

    @Test fun phoneAndPinFieldsLtr() {
        setLanguage("ar")
        val intent = Intent(app, ContactsEditActivity::class.java)
            .putExtra(ContactsEditActivity.EXTRA_CARD_ID, "c1")
            .putExtra(ContactsEditActivity.EXTRA_CONTACTS, "[]")
            .putExtra(ContactsEditActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        val a = TestSupport.track(Robolectric.buildActivity(ContactsEditActivity::class.java, intent)).setup().get()
        TestSupport.idleMain()
        val phone = texts(a.window.decorView).filterIsInstance<EditText>().first { (it.inputType and android.text.InputType.TYPE_MASK_CLASS) == android.text.InputType.TYPE_CLASS_PHONE }
        assertEquals(View.LAYOUT_DIRECTION_LTR, phone.layoutDirection)
        assertEquals(View.TEXT_DIRECTION_LTR, phone.textDirection)
        val home = TestSupport.setUp(SettingsActivity::class.java).get()
        val d = PinDialog.show(home, PinDialog.Mode.ENTER) { }
        TestSupport.idleMain()
        val pin = texts(d.window!!.decorView).filterIsInstance<EditText>().first()
        assertEquals(View.LAYOUT_DIRECTION_LTR, pin.layoutDirection)
        assertEquals(View.TEXT_DIRECTION_LTR, pin.textDirection)
        d.dismiss()
    }

    @Test fun userFolderNamesKeepTheirDigits() {
        val ctx = ar("arab")
        val s = Lang.format(ctx, R.string.wp_folder_row, "Trip 2024", "/sdcard/DCIM 5", 12)
        assertTrue(s, s.contains("Trip 2024") && s.contains("/sdcard/DCIM 5"))
        assertTrue(s, s.contains("١٢"))
        assertEquals("a 12 b", Lang.format(app, R.string.zone_line, "a", "12 b")) // English: unchanged
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class RtlTest : RtlBase() {
    /** Settings rows recorded from the v0.7 English screen (v0.8 Task 5 added the Themes and backup row above Language) (left, top relative to the first title, right, bottom). */
    @Test fun englishLayoutUnchanged() {
        setLanguage("en")
        val a = TestSupport.setUp(SettingsActivity::class.java).get()
        TestSupport.idleMain()
        fun abs(v: View): Rect {
            var l = 0; var t = 0; var p: View? = v
            while (p != null) {
                l += p.left; t += p.top
                val par = p.parent as? View
                if (par != null) { l -= par.scrollX; t -= par.scrollY }
                p = par
            }
            return Rect(l, t, l + v.width, t + v.height)
        }
        val all = texts(a.window.decorView).filter { it.text.isNotEmpty() && it.width > 0 }
        val t0 = abs(all[0]).top
        val got = all.take(40).associate {
            val r = abs(it); it.text.toString().take(30).replace("\n", " ") to listOf(r.left, r.top - t0, r.right, r.bottom - t0)
        }
        for ((k, v) in GOLDEN) assertEquals(k, v, got[k])
    }

    companion object {
        val GOLDEN = mapOf(
            "Song Home Settings" to listOf(390, 0, 1530, 41),
            "Home screen" to listOf(390, 89, 1530, 130),
            "Use BYD home screen" to listOf(444, 262, 588, 346),
            "Home screen options" to listOf(420, 389, 1332, 430),
            "Pages, gestures, dock, app lis" to listOf(420, 430, 1332, 471),
            "Personal" to listOf(420, 497, 1332, 538),
            "Themes and backup" to listOf(420, 605, 1332, 646),
            "Language" to listOf(390, 1619, 1530, 1660),
            "System" to listOf(420, 1696, 486, 1780),
            "English" to listOf(498, 1696, 565, 1780),
            "العربية" to listOf(577, 1696, 644, 1780),
        )
    }
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class RtlPortraitTest : RtlBase()
