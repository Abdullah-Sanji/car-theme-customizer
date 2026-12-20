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
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.scenes.SceneView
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

/** v0.4 data (layout files with a Places and a Prayer card, prefs without any v0.5 key) looks and behaves the same in v0.5. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpgradeFromV04Test {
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
        io { File(app.filesDir, "layouts").deleteRecursively() }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    /** What v0.4 wrote: no colour, transparency, face or zone2 keys. */
    private val landscape = """{"cards":[""" +
        """{"id":"clock","type":"CLOCK","col":0,"row":0,"w":3,"h":2},""" +
        """{"id":"music","type":"MUSIC","col":3,"row":0,"w":5,"h":2},""" +
        """{"id":"places","type":"PLACES","col":0,"row":2,"w":4,"h":2,"places":[{"label":"Home","icon":"🏠","query":"Amman"}]},""" +
        """{"id":"prayer","type":"PRAYER","col":4,"row":2,"w":4,"h":2}""" +
        """],"dock":[]}"""

    @Test fun v04DataLooksTheSameAndIsNotRewritten() {
        val defaultSignature = run { Style.resetForTest(); Style.signature() }
        val dir = io { File(app.filesDir, "layouts") }
        io {
            dir.deleteRecursively()
            dir.mkdirs()
            File(dir, "layout-landscape.json").writeText(landscape)
            // v0.4 prefs: no style, scene, slideshow or night keys
            assertTrue(app.getSharedPreferences(Prefs.NAME, 0).edit().clear()
                .putBoolean("firstRunDone", true).putInt("cardTransparency", 30).commit())
            app.getSharedPreferences(Prefs.FLAG_NAME, 0).edit().clear().commit()
        }
        Prefs.resetForTest()
        TestSupport.syncBackground()
        val before = io { dir.listFiles()!!.associate { it.name to it.readBytes().toList() } }

        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        TestSupport.idleMain()
        val a = c.get()
        assertEquals(StartupState.NORMAL, a.startupState)
        val grid = a.findViewById<CardGridView>(R.id.card_area)
        assertEquals(4, grid.childCount)
        val types = (0 until grid.childCount).map { (grid.getChildAt(it).layoutParams as CardGridView.LayoutParams).card!!.type }
        assertTrue(types.containsAll(listOf(CardType.PLACES, CardType.PRAYER, CardType.CLOCK, CardType.MUSIC)))

        // every card is the v0.4 surface: default colour at the global see-through, 24 dp corners
        for (id in listOf("clock", "music", "places", "prayer")) {
            val bg = grid.viewFor(id)!!.background as GradientDrawable
            assertEquals(id, Palette.cardColor(), bg.color!!.defaultColor)
            assertEquals(id, a.resources.displayMetrics.density * 24f, bg.cornerRadius, 0.001f)
            assertEquals(id, 0f, grid.viewFor(id)!!.elevation, 0f)
        }
        assertEquals(30, Prefs.get(app)!!.cardTransparency)
        assertEquals(defaultSignature, Style.signature())
        assertEquals("", Prefs.get(app)!!.wallpaperMode)
        val scene = a.findViewById<SceneView>(R.id.scene_wallpaper)
        assertEquals(View.GONE, scene.visibility)
        assertFalse(scene.isStarted)
        assertEquals("files byte-identical after start", before,
            io { dir.listFiles()!!.associate { it.name to it.readBytes().toList() } })
    }
}
