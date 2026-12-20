package app.songhome.launcher

import app.songhome.launcher.apps.FakeIconPackSource
import app.songhome.launcher.apps.IconPackInfo
import app.songhome.launcher.apps.IconPacks
import app.songhome.launcher.apps.AppFilterParser
import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Style
import android.app.AlertDialog
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.TextSize
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class StyleActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true
        }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun open(): StyleActivity {
        val c = Robolectric.buildActivity(StyleActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        return c.get()
    }

    @Test fun opensWithWrongTypedWallpaperMode() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("wallpaperMode", 7).putLong("nightWallpaperPath", 1L).commit() }
        Prefs.resetForTest()
        assertNotNull(open())
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun chip(a: StyleActivity, row: String, label: String) =
        a.chipsForTest(row).first { it.text.toString() == label }

    private fun click(v: View) { v.performClick(); TestSupport.idleMain() }

    private fun prefs() = Prefs.get(app)!!

    @Test fun showsTitleAndSections() {
        val a = open()
        val all = texts(a.window.decorView).map { it.text.toString() }
        for (t in listOf("Style", "Cards", "Text on cards", "Corner roundness", "Border glow", "Shadow", "Font", "Text size", "Reset style",
            "Shadows show on cards that are at most 40 % see-through.",
            "To change one card's colour or see-through: long-press Home, then tap Style on the card.")) {
            assertTrue("missing $t", t in all)
        }
        assertEquals(listOf("Square", "Small", "Medium", "Large"), a.chipsForTest("Corner roundness").map { it.text.toString() })
        assertEquals(listOf("Default", "Light", "Medium", "Condensed", "Serif", "Mono"), a.chipsForTest("Font").map { it.text.toString() })
        assertEquals(listOf("Normal", "Large", "Extra large"), a.chipsForTest("Text size").map { it.text.toString() })
        // Defaults are selected.
        assertTrue(chip(a, "Corner roundness", "Medium").isSelected)
        assertFalse(chip(a, "Corner roundness", "Large").isSelected)
    }

    @Test fun cornerChipsStorePref() {
        val a = open()
        click(chip(a, "Corner roundness", "Large"))
        assertEquals(Corner.LARGE, prefs().cardCorner)
        assertEquals(Corner.LARGE, Style.corner)
        assertTrue(chip(a, "Corner roundness", "Large").isSelected)
        assertFalse(chip(a, "Corner roundness", "Medium").isSelected)
    }

    @Test fun glowAndShadowSwitchesStore() {
        val a = open()
        a.switchForTest("Border glow").isChecked = true
        assertTrue(prefs().cardGlow)
        a.switchForTest("Shadow").isChecked = true
        assertTrue(prefs().cardShadow)
        a.switchForTest("Border glow").isChecked = false
        assertFalse(prefs().cardGlow)
    }

    @Test fun fontChipsStore() {
        val a = open()
        click(chip(a, "Font", "Mono"))
        assertEquals(Font.MONO, prefs().cardFont)
        assertEquals(Font.MONO, Style.font)
    }

    @Test fun textSizeChipsStore() {
        val a = open()
        click(chip(a, "Text size", "Extra large"))
        assertEquals(TextSize.XLARGE, prefs().cardTextSize)
    }

    @Test fun controlsDisabledUntilPrefsLoad() {
        Prefs.resetForTest()
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        val a = open()
        assertTrue(a.chipsForTest("Corner roundness").none { it.isEnabled })
        assertFalse(a.switchForTest("Border glow").isEnabled)
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(a.chipsForTest("Corner roundness").all { it.isEnabled })
        assertTrue(a.switchForTest("Border glow").isEnabled)
    }

    @Test fun resetAsksThenResets() {
        val a = open()
        click(chip(a, "Corner roundness", "Square"))
        click(chip(a, "Font", "Serif"))
        assertNull(a.resetDialogOrNull())
        click(texts(a.window.decorView).first { it.text.toString() == "Reset style" })
        val d = a.resetDialogOrNull()!!
        assertTrue(d.isShowing)
        assertEquals("Reset all style settings to the original look? Wallpaper, layouts and single-card colours are kept.",
            texts(d.window!!.decorView).map { it.text.toString() }.first { it.startsWith("Reset all") })
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        TestSupport.idleMain()
        assertEquals(Corner.SQUARE, prefs().cardCorner)
        assertEquals(Font.SERIF, prefs().cardFont)

        click(texts(a.window.decorView).first { it.text.toString() == "Reset style" })
        a.resetDialogOrNull()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertEquals(Corner.MEDIUM, prefs().cardCorner)
        assertEquals(Font.DEFAULT, prefs().cardFont)
        assertTrue(chip(a, "Corner roundness", "Medium").isSelected)
        assertTrue(chip(a, "Font", "Default").isSelected)
    }

    private fun withPack(): FakeIconPackSource {
        val f = FakeIconPackSource()
        f.packs = listOf(IconPackInfo("com.pack.one", "Pack One"))
        IconPacks.source = { f }
        return f
    }

    private fun dialogRows(d: AlertDialog): List<String> =
        (0 until d.listView.count).map { d.listView.adapter.getItem(it).toString() }

    @Test fun iconSizeAndShapeChipsStore() {
        val a = open()
        click(chip(a, "Icon size", "Large"))
        assertEquals(IconSize.LARGE, prefs().iconSize)
        click(chip(a, "Icon shape", "Squircle"))
        assertEquals(IconShape.SQUIRCLE, prefs().iconShape)
        assertEquals(IconShape.SQUIRCLE, Style.iconShape)
    }

    @Test fun labelsSwitchStores() {
        val a = open()
        assertTrue(a.switchForTest("Show app names").isChecked)
        click(a.switchForTest("Show app names"))
        assertFalse(prefs().iconLabels)
    }

    @Test fun iconPackDialogListsPacksAndStores() {
        withPack()
        val a = open()
        click(texts(a.window.decorView).first { it.text.toString() == "Choose" })
        val d = a.iconPackDialogOrNull()!!
        assertEquals(listOf("None (app icons)", "Pack One"), dialogRows(d))
        d.listView.performItemClick(null, 1, 1)
        TestSupport.idleMain()
        assertEquals("com.pack.one", prefs().iconPack)
        assertEquals("Pack One", a.iconPackStatusForTest())
    }

    @Test fun noPacksShowsEmptyText() {
        IconPacks.source = { FakeIconPackSource() }
        val a = open()
        click(texts(a.window.decorView).first { it.text.toString() == "Choose" })
        val d = a.iconPackDialogOrNull()!!
        assertEquals("No icon packs installed. Icon packs that support Nova or ADW launcher work here.",
            d.findViewById<TextView>(android.R.id.message).text.toString())
    }

    @Test fun missingPackShowsFallbackText() {
        withPack()
        prefs().iconPack = "com.gone"
        val a = open()
        assertEquals("Icon pack not installed — using app icons", a.iconPackStatusForTest())
    }

    // ---- v0.5 task 6: slideshow and day/night ----

    private fun allTexts(a: StyleActivity) = texts(a.window.decorView).filter { it.visibility == View.VISIBLE && isShown(it) }.map { it.text.toString() }

    private fun isShown(v: View): Boolean {
        var p: View? = v
        while (p != null) { if (p.visibility != View.VISIBLE) return false; p = p.parent as? View }
        return true
    }

    @Test fun slideshowSectionOnlyForSlideshow() {
        val a = open()
        assertFalse(allTexts(a).contains("Slideshow"))
        assertFalse(allTexts(a).contains("Slideshow interval"))
        a.finish()
        prefs().setWallpaperMode("slideshow")
        val b = open()
        assertTrue(allTexts(b).contains("Slideshow"))
        assertEquals(listOf("1 min", "5 min", "15 min", "1 hour"), b.chipsForTest("Slideshow interval").map { it.text.toString() })
        assertTrue(chip(b, "Slideshow interval", "5 min").isSelected)
    }

    @Test fun intervalChipsStore() {
        prefs().setWallpaperMode("slideshow")
        val a = open()
        click(chip(a, "Slideshow interval", "15 min"))
        assertEquals(15, prefs().slideshowMinutes)
        click(chip(a, "Slideshow interval", "1 hour"))
        assertEquals(60, prefs().slideshowMinutes)
        click(chip(a, "Slideshow interval", "1 min"))
        assertEquals(1, prefs().slideshowMinutes)
        assertTrue(chip(a, "Slideshow interval", "1 min").isSelected)
    }

    @Test fun dayNightSwitchStores() {
        val a = open()
        assertTrue(allTexts(a).contains("Day and night"))
        assertFalse(a.switchForTest("Change look at sunset").isChecked)
        click(a.switchForTest("Change look at sunset"))
        assertTrue(prefs().dayNight)
        click(a.switchForTest("Change look at sunset"))
        assertFalse(prefs().dayNight)
    }

    @Test fun sunLineShowsAmmanTimes() {
        val a = open()
        val line = allTexts(a).first { it.startsWith("Today in Amman: sunrise ") }
        assertTrue(line, Regex("Today in Amman: sunrise .+, sunset .+").matches(line))
    }

    @Test fun nightAccentSwatchesStore() {
        val a = open()
        val swatches = a.nightAccentSwatchesForTest()
        assertEquals(listOf("Same as day") + Prefs.ACCENTS.map { it.name }, swatches.map { it.contentDescription.toString() })
        click(swatches[3]) // Amber... index 3 = Amber (0 = same as day, 1 Blue, 2 Teal, 3 Amber)
        assertEquals(Prefs.ACCENTS[2].color, prefs().nightAccent)
        click(swatches[0])
        assertEquals(0, prefs().nightAccent)
    }

    @Test fun nightPictureStatusAndRemove() {
        val a = open()
        assertEquals("None", a.nightPictureStatusForTest())
        io {
            val f = java.io.File(app.filesDir, "wallpaper.night").apply { writeText("n") }
            prefs().setNightWallpaper(f.path)
        }
        a.finish()
        val b = open()
        assertEquals("Set", b.nightPictureStatusForTest())
        click(texts(b.window.decorView).first { it.text.toString() == "Remove" })
        TestSupport.idleMain()
        assertNull(prefs().nightWallpaperPath)
        assertEquals("None", b.nightPictureStatusForTest())
    }

    @Test fun nightPictureChooseOpensPickerInNightMode() {
        val a = open()
        val rows = texts(a.window.decorView).filter { it.text.toString() == "Choose" }
        // the second "Choose" belongs to "Night picture" (the first to "Icon pack")
        click(rows.last())
        val started = org.robolectric.Shadows.shadowOf(a).nextStartedActivity
        assertEquals(WallpaperPickerActivity::class.java.name, started.component!!.className)
        assertEquals("night", started.getStringExtra(WallpaperPickerActivity.EXTRA_TARGET))
    }

    @Test fun resetStyleResetsDayNightButKeepsNightPicture() {
        prefs().setNightWallpaper("/x/wallpaper.night")
        val a = open()
        click(a.switchForTest("Change look at sunset"))
        click(texts(a.window.decorView).first { it.text.toString() == "Reset style" })
        a.resetDialogOrNull()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertFalse(prefs().dayNight)
        assertFalse(a.switchForTest("Change look at sunset").isChecked)
        assertEquals("/x/wallpaper.night", prefs().nightWallpaperPath)
    }
}
