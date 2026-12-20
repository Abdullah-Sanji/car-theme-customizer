package app.songhome.launcher.e2e

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.LayoutSaves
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

/** v0.3.1 data (layout files without the new fields, prefs without the Hijri keys) keeps working in v0.4. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpgradeFromV031Test {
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

    /** Exactly what v0.3.1 wrote (compact, no v0.4 keys). */
    private fun v031Json(o: Orientation): String {
        val l = DefaultLayouts.forOrientation(o)
        val cards = l.cards.joinToString(",") { c ->
            val apps = if (c.apps.isEmpty()) "" else ""","apps":[${c.apps.joinToString(",") { "\"$it\"" }}]"""
            """{"id":"${c.id}","type":"${c.type.name}","col":${c.col},"row":${c.row},"w":${c.w},"h":${c.h}$apps}"""
        }
        return """{"cards":[$cards],"dock":[${l.dock.joinToString(",") { "\"$it\"" }}]}"""
    }

    @Test fun v031DataKeepsWorkingAndIsNotRewritten() {
        val dir = io { File(app.filesDir, "layouts") }
        val land = io { v031Json(Orientation.LANDSCAPE) }
        val port = io { v031Json(Orientation.PORTRAIT) }
        io {
            dir.deleteRecursively()
            dir.mkdirs()
            File(dir, "layout-landscape.json").writeText(land)
            File(dir, "layout-portrait.json").writeText(port)
            // v0.3.1 prefs: no showHijri / hijriAdjust
            assertTrue(app.getSharedPreferences(Prefs.NAME, 0).edit().clear()
                .putBoolean("firstRunDone", true).putInt("cardTransparency", 40).commit())
            app.getSharedPreferences(Prefs.FLAG_NAME, 0).edit().clear().commit()
        }
        Prefs.resetForTest()
        TestSupport.syncBackground()

        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        TestSupport.idleMain()
        val a = c.get()
        val grid = a.findViewById<CardGridView>(R.id.card_area)
        assertEquals(DefaultLayouts.forOrientation(Orientation.LANDSCAPE).cards.size, grid.childCount)
        val p = Prefs.get(app)!!
        assertTrue(p.showHijri)
        assertEquals(0, p.hijriAdjust)
        assertEquals(40, p.cardTransparency)
        assertEquals(land, io { File(dir, "layout-landscape.json").readText() })
        assertEquals(port, io { File(dir, "layout-portrait.json").readText() })
        assertEquals("no pre-v0.4 copy without an edit", emptyList<String>(),
            io { dir.list()!!.filter { it.contains("pre-v0.4") } })
    }
}
