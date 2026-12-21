package app.songhome.launcher.e2e

import android.app.Application
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.StartupState
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.DockView
import app.songhome.launcher.ui.HomePager
import app.songhome.launcher.settings.Lock
import app.songhome.launcher.look.CardColors
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.scenes.SceneView
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.widgets.Widgets
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v0.6 data (two pages, a folder in the dock, a styled card, a WIDGET card, prefs without any v0.7 key) looks and behaves the same in v0.7. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpgradeFromV06Test {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        NowPlaying.factory = { FakeMediaSource() }
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { Thread(it).apply { start(); join() } }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "rescue")) }
        LayoutSaves.resetForTest()
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.resetForTest()
        Widgets.resetForTest()
        io { File(app.filesDir, "layouts").deleteRecursively(); File(app.filesDir, "folders.json").delete() }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    /** What v0.5 wrote: a styled card (colour, transparency), a widget card, a dock. */
    private val landscape = """{"cards":[""" +
        """{"id":"clock","type":"CLOCK","col":0,"row":0,"w":3,"h":2,"color":"navy","transparency":40},""" +
        """{"id":"music","type":"MUSIC","col":3,"row":0,"w":5,"h":2},""" +
        """{"id":"widget","type":"WIDGET","col":0,"row":2,"w":4,"h":2,"widgetId":42,"provider":"com.example.clock/com.example.clock.Widget"}""" +
        """],"dock":["app.a/app.a.Main","folder:abc12345"]}"""
    private val page2 = """{"cards":[{"id":"p2clock","type":"CLOCK","col":0,"row":0,"w":2,"h":2}],"dock":[]}"""

    @Test fun v06DataLooksTheSameAndIsNotRewritten() {
        val fake = FakeWidgetBackend()
        Widgets.backend = fake
        TestSupport.installApp(app, "app.a", label = "A")
        TestSupport.installApp(app, "app.b", label = "B")
        TestSupport.writeFolders(app, listOf(Folder("abc12345", "Tools", listOf("app.b/app.b.Main"))))
        val dir = io { File(app.filesDir, "layouts") }
        io {
            dir.deleteRecursively()
            dir.mkdirs()
            File(dir, "layout-landscape.json").writeText(landscape)
            File(dir, "pages-landscape.json").writeText("""{"pages":["page0002"]}""")
            File(dir, "page-landscape-page0002.json").writeText(page2)
            assertTrue(app.getSharedPreferences(Prefs.NAME, 0).edit().clear()
                .putBoolean("firstRunDone", true).putInt("cardTransparency", 30).commit())
            app.getSharedPreferences(Prefs.FLAG_NAME, 0).edit().clear().commit()
        }
        Prefs.resetForTest()
        TestSupport.syncBackground()
        val before = io { dir.listFiles()!!.associate { it.name to it.readBytes().toList() } }
        val foldersBefore = io { File(app.filesDir, "folders.json").readBytes().toList() }

        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        TestSupport.idleMain()
        val a = c.get()
        assertEquals(StartupState.NORMAL, a.startupState)

        // two pages, dots
        val pager = a.findViewById<HomePager>(R.id.home_pager)
        assertEquals(2, pager.grids.size)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.page_dots).visibility)
        assertEquals(1, pager.grids[1].childCount)
        val grid = a.findViewById<CardGridView>(R.id.card_area)
        assertEquals(3, grid.childCount)
        val types = (0 until grid.childCount).map { (grid.getChildAt(it).layoutParams as CardGridView.LayoutParams).card!!.type }
        assertTrue(types.containsAll(listOf(CardType.CLOCK, CardType.MUSIC, CardType.WIDGET)))

        // no badge, idle clock off, no timer, nothing locked or hidden
        assertFalse(a.valetBadgeShown())
        assertEquals(View.GONE, a.findViewById<View>(R.id.valet_badge).visibility)
        val p = Prefs.get(app)!!
        assertFalse(p.valetOn)
        assertEquals(0, p.idleMinutes)
        assertEquals("", p.timers)
        assertEquals("", p.greetingName)
        assertEquals("date", p.greetingLine)
        assertEquals("all", p.quoteSet)
        assertTrue(p.timerBeep)
        assertFalse(Lock.isLocked(app))
        assertFalse(a.idleShowing)
        assertEquals(30, p.cardTransparency)
        assertEquals(StyleOf06.navy, (grid.viewFor("clock")!!.background as GradientDrawable).color!!.defaultColor and 0xFFFFFF)

        assertEquals("layout and page files byte-identical after start", before,
            io { dir.listFiles()!!.associate { it.name to it.readBytes().toList() } })
        assertEquals(foldersBefore, io { File(app.filesDir, "folders.json").readBytes().toList() })
        assertFalse("no people folder", io { File(app.filesDir, "people").exists() })
        assertFalse("no frames folder", io { File(app.filesDir, "frames").exists() })
    }
}

private object StyleOf06 {
    val navy = CardColors.resolve("navy", Palette.accent) and 0xFFFFFF
}
