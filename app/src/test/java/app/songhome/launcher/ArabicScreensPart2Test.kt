package app.songhome.launcher

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.note.NoteEditActivity
import app.songhome.launcher.people.ContactsEditActivity
import app.songhome.launcher.photos.PhotoFrameEditActivity
import app.songhome.launcher.settings.HomeOptionsActivity
import app.songhome.launcher.settings.Lock
import app.songhome.launcher.settings.PersonalActivity
import app.songhome.launcher.settings.PinDialog
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.Valet
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.timer.TimerBeep
import app.songhome.launcher.timer.Timers
import app.songhome.launcher.ui.AppDrawerActivity
import app.songhome.launcher.ui.CardStyleActivity
import app.songhome.launcher.ui.cards.GreetingCardView
import app.songhome.launcher.ui.cards.TimerCardView
import app.songhome.launcher.util.Lang
import kotlinx.serialization.json.Json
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
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Part 2 of the Arabic screens: Style, Home screen options, PIN, pages, folders, Personal, cards, valet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class ArabicScreensPart2Test {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val savedTz = TimeZone.getDefault()
    private lateinit var activity: Activity

    private fun setLanguage(lang: String, digits: String = "latn") {
        TestSupport.offMain { File(app.filesDir, "language.json").writeText("{\"lang\":\"$lang\",\"digits\":\"$digits\"}") }
        Lang.resetForTest()
    }

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        Lang.resetForTest()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Amman"))
        TestSupport.offMain {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true
        }
        activity = TestSupport.setUp(Activity::class.java).get()
    }

    @After fun tearDown() {
        TestSupport.offMain { File(app.filesDir, "language.json").delete() }
        Lang.resetForTest()
        TestSupport.reset()
        TimeZone.setDefault(savedTz)
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun shown(a: Activity) = texts(a.window.decorView).map { it.text.toString() }

    private fun arabic(digits: String = "latn"): Context {
        setLanguage("ar", digits)
        return Lang.wrap(app)
    }

    private fun <T : Activity> open(c: Class<T>, intent: Intent? = null): T {
        val ctl = if (intent == null) Robolectric.buildActivity(c) else Robolectric.buildActivity(c, intent)
        TestSupport.track(ctl)
        ctl.setup()
        TestSupport.idleMain()
        return ctl.get()
    }

    @Test fun styleScreenInArabic() {
        setLanguage("ar")
        val a = open(StyleActivity::class.java)
        val all = shown(a)
        for (s in listOf("النمط", "استدارة الزوايا", "مربعة", "صغيرة", "متوسطة", "كبيرة", "البطاقات", "الخط")) assertTrue("$s in $all", s in all)
        assertEquals(listOf("مربعة", "صغيرة", "متوسطة", "كبيرة"), a.chipsForTest("استدارة الزوايا").map { it.text.toString() })
        assertEquals(listOf("1 د", "5 د", "15 د", "1 س"), a.run { texts(window.decorView).map { it.text.toString() }.filter { it.endsWith(" د") || it.endsWith(" س") } })
    }

    @Test fun cardStyleInArabic() {
        setLanguage("ar")
        val card = Card("clk", CardType.CLOCK, 0, 0, 2, 2, transparency = 20)
        val intent = Intent(app, CardStyleActivity::class.java)
            .putExtra(CardStyleActivity.EXTRA_CARD, Json.encodeToString(Card.serializer(), card))
            .putExtra(CardStyleActivity.EXTRA_CARD_ID, card.id)
            .putExtra(CardStyleActivity.EXTRA_ORIENTATION, Orientation.LANDSCAPE.name)
        val a = open(CardStyleActivity::class.java, intent)
        val all = shown(a)
        for (s in listOf("نمط البطاقة", "الشفافية  20%", "اللون", "نمط الساعة", "رقمية", "منطقة زمنية ثانية", "لندن", "حفظ", "إلغاء")) assertTrue("$s in $all", s in all)
        assertEquals(
            listOf("افتراضي", "لون التمييز", "كحلي", "فيروزي", "أخضر", "برقوقي", "خمري", "بني", "رمادي داكن", "أسود"),
            a.swatchesForTest().map { it.contentDescription.toString() },
        )
    }

    @Test fun homeOptionsInArabic() {
        setLanguage("ar")
        val a = open(HomeOptionsActivity::class.java)
        val all = shown(a)
        for (s in listOf("خيارات الشاشة الرئيسية", "الإيماءات", "قفل التخطيط", "الشريط", "قائمة التطبيقات", "القفل", "أبجدي", "الأكثر استخداماً", "التطبيقات المخفية (0)")) assertTrue("$s in $all", s in all)
        assertEquals(listOf("4", "5", "6", "7", "8"), listOf("4", "5", "6", "7", "8").filter { a.chipForTest(it) != null })
    }

    @Test fun pinDialogInArabicButLtrDigits() {
        setLanguage("ar", "arab")
        val a = open(HomeOptionsActivity::class.java)
        val d = PinDialog.show(a, PinDialog.Mode.ENTER) { }
        TestSupport.idleMain()
        val all = texts(d.window!!.decorView)
        assertTrue(all.map { it.text.toString() }.toString(), all.any { it.text.toString() == "أدخل رمز PIN" })
        val field = all.filterIsInstance<EditText>().first()
        assertEquals(View.TEXT_DIRECTION_LTR, field.textDirection)
        assertEquals("رمز PIN", field.contentDescription.toString())
        assertTrue(Lang.isRtl(a))
        field.setText("1234") // the PIN regex stays ^[0-9]{4}$: Western digits only
        assertTrue(app.getString(R.string.pin_enter_4).isNotEmpty())
        assertTrue(Lock.isValidPin("1234"))
        d.dismiss()
    }

    @Test fun folderMenuInArabic() {
        setLanguage("ar")
        TestSupport.installApp(app, "b.app", label = "Beta")
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main"))))
        val a = open(AppDrawerActivity::class.java)
        a.grid.measure(0, 0)
        a.grid.onItemLongClickListener.onItemLongClick(a.grid, null, 0, 0)
        TestSupport.idleMain()
        val items = texts(a.longPressMenuForTest()!!.contentView).map { it.text.toString() }
        assertEquals(listOf("إعادة التسمية", "حذف المجلد"), items)
        assertEquals("البحث في التطبيقات", a.search.hint.toString())
    }

    @Test fun personalScreenInArabic() {
        setLanguage("ar")
        val a = open(PersonalActivity::class.java)
        val all = shown(a)
        for (s in listOf("شخصي", "وضع الفاليه", "التحية", "حكمة اليوم", "المؤقّت", "ساعة الخمول", "اسمك", "بدون", "التاريخ", "الصلاة القادمة", "الكل", "أمثال عربية", "آيات من القرآن الكريم", "نص القرآن: مشروع تنزيل (\u2066tanzil.net\u2069)", "إيقاف", "1 د", "30 د", "البطاقات المخفية", "الأشخاص المفضّلون")) {
            assertTrue("$s in $all", s in all)
        }
        assertTrue(all.toString(), all.any { it.startsWith("التطبيقات المخفية (") })
        assertEquals("يظهر على بطاقة التحية", a.nameFieldForTest().hint.toString())
    }

    @Test fun greetingInArabic() {
        val ctx = arabic()
        val at = LocalDateTime.of(2026, 12, 21, 8, 0).atZone(ZoneId.of("Asia/Amman")).toInstant().toEpochMilli()
        val v = GreetingCardView(ctx, "سامي", "none") { at }
        activity.setContentView(FrameLayout(activity).apply { addView(v, 900, 300) })
        TestSupport.idleMain()
        assertEquals(listOf("صباح الخير، سامي"), v.lines())
        assertEquals(R.string.greet_morning, GreetingCardView.greeting(8))
        assertEquals("مساء الخير", ctx.getString(GreetingCardView.greeting(20)))
    }

    @Test fun timerChipsInArabic() {
        var prefs: Prefs? = null
        TestSupport.offMain { prefs = Prefs.load(app) }
        val timers = Timers { prefs!! }
        TimerBeep.executor = java.util.concurrent.Executor { it.run() }
        try {
            fun chips(digits: String): List<String> {
                val v = TimerCardView(arabic(digits), "t1", timers, { 1_000_000_000L }, { true }, { false }) { }
                activity.setContentView(FrameLayout(activity).apply { addView(v, 400, 400) })
                TestSupport.idleMain()
                return texts(v).map { it.text.toString() }
            }
            val west = chips("latn")
            for (s in listOf("15 د", "30 د", "60 د", "مخصّص")) assertTrue("$s in $west", s in west)
            val arab = chips("arab")
            assertTrue(arab.toString(), "١٥ د" in arab)
            timers.start("t1", 5, 1_000_000_000L)
            val running = chips("latn")
            assertTrue(running.toString(), "+5 د" in running && "إيقاف" in running)
            assertEquals("+5 min", app.getString(R.string.timer_plus_min, 5))
        } finally {
            TimerBeep.resetForTest()
        }
    }

    @Test fun photoCountInArabic() {
        assertEquals("الصور: 12", arabic().getString(R.string.photos_count, 12))
        assertEquals("الصور: ١٢", Lang.digits(arabic("arab"), arabic("arab").getString(R.string.photos_count, 12)))
        assertEquals("12 photos", app.getString(R.string.photos_count, 12))
    }

    @Test fun valetToastInArabic() {
        val ctx = arabic()
        assertEquals("وضع الفاليه مفعّل", ctx.getString(Valet.VALET_ON))
        assertEquals("Valet mode is on", app.getString(Valet.VALET_ON))
        assertEquals(
            listOf("الأشخاص المفضّلون", "إطار الصور", "ملاحظة لاصقة", "التحية", "الوجهات", "الأدوات", "الاختصارات", "تطبيقات الموسيقى"),
            Valet.CARD_CHOICES.map { ctx.getString(it.second) },
        )
    }

    private val brand = setOf("English")
    private val englishWords = Regex("^[A-Za-z][a-z]+( [a-z]+)*$")

    @Test fun everyActivityHasArabicTitle() {
        setLanguage("ar")
        val activities = listOf<Class<out Activity>>(
            SettingsActivity::class.java, StyleActivity::class.java, HomeOptionsActivity::class.java, PersonalActivity::class.java,
            AppDrawerActivity::class.java, NoteEditActivity::class.java, ContactsEditActivity::class.java, PhotoFrameEditActivity::class.java,
            WallpaperPickerActivity::class.java,
        )
        for (c in activities) {
            val a = open(c)
            val bad = texts(a.window.decorView).filter { it.visibility == View.VISIBLE }.map { it.text.toString() }
                .filter { englishWords.matches(it) && it !in brand }
            assertTrue("${c.simpleName}: English text in Arabic: $bad", bad.isEmpty())
            assertTrue("${c.simpleName} has no Arabic text", texts(a.window.decorView).any { t -> t.text.any { it in '\u0600'..'\u06FF' } })
            TestSupport.reset()
            activity = TestSupport.setUp(Activity::class.java).get()
        }
    }
}
