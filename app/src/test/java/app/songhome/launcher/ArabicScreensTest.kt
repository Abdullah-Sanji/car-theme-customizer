package app.songhome.launcher

import android.app.Activity
import android.app.Application
import app.songhome.launcher.home.HomeButtonGate
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.islamic.Hijri
import app.songhome.launcher.islamic.HijriDate
import app.songhome.launcher.islamic.Prayer
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.media.NowPlayingState
import app.songhome.launcher.places.PlacesEditActivity
import app.songhome.launcher.settings.VideoRules
import app.songhome.launcher.ui.EditController
import app.songhome.launcher.ui.EditOverlay
import app.songhome.launcher.ui.cards.ClockCardView
import app.songhome.launcher.ui.cards.MusicCardView
import app.songhome.launcher.ui.cards.PrayerCardView
import app.songhome.launcher.ui.cards.WidgetCardView
import app.songhome.launcher.util.Lang
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.widgets.Widgets
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Part 1 of the Arabic screens: Home, cards, Settings, wallpaper, destinations, prayer, widgets. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class ArabicScreensTest {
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

    private fun arabic(digits: String = "latn"): Context {
        setLanguage("ar", digits)
        return Lang.wrap(app)
    }

    @Test fun homeEditPillsInArabic() {
        val o = EditOverlay(arabic())
        assertEquals("+ إضافة بطاقة", o.addButton.text.toString())
        assertEquals("تم", o.doneButton.text.toString())
        assertEquals("التخطيطات", o.layoutsButton.text.toString())
        assertEquals("الصفحات", o.pagesButton.text.toString())
        assertTrue(texts(o).any { it.text.toString() == "تعديل الشاشة الرئيسية" })
    }

    @Test fun musicIdleInArabic() {
        val card = MusicCardView(arabic(), FakeMediaSource())
        card.render(NowPlayingState.Idle)
        assertEquals("لا شيء قيد التشغيل", card.title.text.toString())
        card.render(NowPlayingState.NoAccess)
        assertEquals("فعّل الوصول إلى الموسيقى من إعدادات Song Home", card.hint.text.toString())
        assertEquals("التالي", card.next.contentDescription.toString())
    }

    @Test fun settingsSectionsInArabic() {
        setLanguage("ar")
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        TestSupport.idleMain()
        val all = texts(a.window.decorView).map { it.text.toString() }
        for (s in listOf("المظهر", "الخلفية", "حالة الحماية", "الشاشة الرئيسية", "اختيار خلفية")) assertTrue("$s in $all", s in all)
        TestSupport.reset()
    }

    @Test fun homeButtonSectionInArabic() {
        setLanguage("ar")
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        TestSupport.idleMain()
        val all = texts(a.window.decorView)
        val strs = all.map { it.text.toString() }
        for (s in listOf("زر الرئيسية يفتح Song Home", "فتح إعدادات تسهيلات الاستخدام")) assertTrue("$s in $strs", s in strs)
        val h = HomeButtonGate
        for (c in listOf(h.ADB_A11Y_CHECK, h.ADB_A11Y_ON, h.ADB_A11Y_ENABLE, h.ADB_A11Y_OFF)) {
            val v = all.first { it.text.toString() == c }
            assertEquals(View.LAYOUT_DIRECTION_LTR, v.layoutDirection)
            assertEquals(View.TEXT_DIRECTION_LTR, v.textDirection)
        }
        TestSupport.reset()
    }

    @Test fun adbCommandStaysLtr() {
        setLanguage("ar")
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        TestSupport.idleMain()
        val cmd = texts(a.window.decorView).first { it.text.toString() == SettingsActivity.ADB_SET_HOME }
        assertEquals(View.TEXT_DIRECTION_LTR, cmd.textDirection)
        assertEquals(View.LAYOUT_DIRECTION_LTR, cmd.layoutDirection)
        assertEquals(SettingsActivity.ADB_SET_HOME, cmd.text.toString())
    }

    @Test fun prayerNamesInArabic() {
        val ctx = arabic()
        val v = PrayerCardView(ctx, { LocalDateTime.of(2026, 12, 21, 14, 13).atZone(ZoneId.of("Asia/Amman")).toInstant().toEpochMilli() })
        assertEquals(listOf("الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"), v.rows.map { it.first.text.toString() })
        assertTrue(v.header.text.toString().startsWith("مواقيت الصلاة · عمّان"))
        assertEquals("العصر", ctx.getString(Prayer.ASR.label))
    }

    @Test fun hijriInArabic() {
        assertEquals("1 رمضان 1446 هـ", Hijri.format(arabic(), HijriDate(1446, 9, 1)))
    }

    @Test fun countdownInArabic() {
        assertEquals("بعد 1 س 05 د", PrayerCardView.countdownText(arabic(), 0, 65 * 60_000L))
        assertEquals("بعد 7 د", PrayerCardView.countdownText(arabic(), 0, 7 * 60_000L))
        assertEquals("بعد ١ س ٠٥ د", PrayerCardView.countdownText(arabic("arab"), 0, 65 * 60_000L))
    }

    @Test fun clockDateInArabic() {
        val at = LocalDateTime.of(2026, 12, 21, 12, 0).atZone(ZoneId.of("Asia/Amman")).toInstant().toEpochMilli() // a Monday
        val v = ClockCardView(arabic(), { at })
        assertTrue(v.dateView.text.toString(), v.dateView.text.toString().contains("الاثنين"))
        assertTrue(v.dateView.text.toString().any { it in '0'..'9' })
        val v2 = ClockCardView(arabic("arab"), { at })
        assertTrue(v2.dateView.text.toString(), v2.dateView.text.toString().contains("٢١"))
        assertTrue(v2.dateView.text.toString().none { it in '0'..'9' })
    }

    @Test fun videoReasonInArabic() {
        val ctx = arabic()
        assertEquals("دقة الفيديو أكبر من 1920×1080.", ctx.getString(VideoRules.TOO_LARGE))
        assertEquals("لا يمكن قراءة هذا الفيديو.", ctx.getString(VideoRules.UNREADABLE))
    }

    @Test fun placesEditorInArabic() {
        setLanguage("ar")
        val ser = ListSerializer(Place.serializer())
        val intent = Intent(app, PlacesEditActivity::class.java)
            .putExtra(PlacesEditActivity.EXTRA_PLACES, Json.encodeToString(ser, listOf(Place("Home", "🏢", "Abdali", NavApp.WAZE))))
            .putExtra(PlacesEditActivity.EXTRA_CARD_ID, "card-1")
            .putExtra(PlacesEditActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        val a = Robolectric.buildActivity(PlacesEditActivity::class.java, intent).setup().get()
        val all = texts(a.window.decorView).map { it.text.toString() }
        assertTrue(all.toString(), "الوجهات" in all)
        val rows = a.rowsForTest()
        assertEquals("الاسم، مثل: المنزل", rows[1].name.hint.toString())
        assertEquals("العنوان أو اسم المكان أو الإحداثيات lat,lng", rows[1].address.hint.toString())
    }

    @Test fun widgetPlaceholdersInArabic() {
        val ctx = arabic()
        val fake = FakeWidgetBackend()
        val card = Card("w", CardType.WIDGET, 0, 0, 2, 2, widgetId = 7, provider = "com.example/.W")
        val v = WidgetCardView(ctx, card, StartupState.NORMAL, fake)
        activity.setContentView(android.widget.FrameLayout(activity).apply { addView(v, 600, 400) })
        TestSupport.idleMain()
        assertEquals("الأداة غير متوفرة — أزلها من وضع التعديل", v.message.text.toString())
        assertEquals("الأدوات متوقفة مؤقتاً في الوضع الآمن", ctx.getString(Widgets.WIDGETS_PAUSED))
    }

    @Test fun editControllerMessagesInArabic() {
        val ctx = arabic()
        assertEquals("لا توجد مساحة فارغة — أزل بطاقة أو صغّرها", ctx.getString(EditController.NO_SPACE))
        assertEquals("موجود في الشريط مسبقاً", ctx.getString(EditController.ALREADY_IN_DOCK))
    }

    @Test fun englishTextsUnchanged() {
        assertEquals("Nothing playing", app.getString(NowPlaying.NO_TITLE))
        assertEquals("No free space — remove or shrink a card", app.getString(EditController.NO_SPACE))
        assertEquals("Video is larger than 1920×1080.", app.getString(VideoRules.TOO_LARGE))
        assertEquals("Layout is locked — unlock it in Song Home settings", app.getString(EditController.LOCKED))
        assertEquals("Screen rotated — please choose again", app.getString(EditController.ROTATED))
        assertEquals("Already in the dock", app.getString(EditController.ALREADY_IN_DOCK))
        assertEquals("Up to 2 photo frames — remove one first", app.getString(EditController.PHOTO_LIMIT))
        assertEquals("Up to 4 widgets — remove one first", app.getString(Widgets.MAX_WIDGETS_MSG))
        assertEquals("Prayer times · Amman · calculated", app.getString(R.string.prayer_header_calculated))
        assertEquals("Card transparency  35%", app.getString(R.string.set_transparency_value, 35))
        assertEquals("Song Home version 0.8.1", app.getString(R.string.set_version, "0.8.1"))
        assertEquals("Android will not ask again. Grant it from a computer:\n", app.getString(R.string.set_storage_denied))
        assertEquals("1 Ramadan 1446 AH", Hijri.format(app, HijriDate(1446, 9, 1)))
    }
}
