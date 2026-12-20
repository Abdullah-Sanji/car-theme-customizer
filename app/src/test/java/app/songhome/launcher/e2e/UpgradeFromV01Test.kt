package app.songhome.launcher.e2e

import android.app.Application
import android.graphics.Bitmap
import android.view.View
import android.widget.ImageView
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
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.FakePlayer
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.VideoBackgroundView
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

/** v0.1 data (only `wallpaperPath` = filesDir/wallpaper, a photo; no v0.2 keys) keeps working in v0.2. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpgradeFromV01Test {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val players = ArrayList<FakePlayer>()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        NowPlaying.factory = { FakeMediaSource() }
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { Thread(it).apply { start(); join() } }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "rescue")) }
        LayoutSaves.resetForTest()
        VideoBackgroundView.playerFactory = { FakePlayer().also { synchronized(players) { players.add(it) } } }
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.resetForTest()
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Test fun v01PhotoWallpaperSurvivesReconcileAndShowsOnHome() {
        val photo = io {
            val f = File(app.filesDir, WallpaperFiles.STORED_NAME)
            File(app.filesDir, "wallpaper.mp4").delete()
            File(app.filesDir, "layouts").deleteRecursively()
            val b = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // Exactly what v0.1 wrote: no v0.2 keys at all.
            val ok = app.getSharedPreferences(Prefs.NAME, 0).edit().clear().putString("wallpaperPath", f.path)
                .putBoolean("firstRunDone", true).commit()
            assertTrue(ok)
            app.getSharedPreferences(Prefs.FLAG_NAME, 0).edit().clear().commit()
            f
        }
        Prefs.resetForTest()
        TestSupport.syncBackground()
        io { WallpaperFiles.reconcile(app, Prefs.load(app)) }
        assertTrue("reconcile keeps the v0.1 photo", photo.isFile)
        val p = Prefs.get(app)!!
        assertEquals(photo.path, p.wallpaperPath)
        assertFalse(p.wallpaperIsVideo)
        assertEquals(25, p.cardTransparency)

        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        TestSupport.idleMain()
        val a = c.get()
        val view = a.findViewById<ImageView>(R.id.wallpaper)
        assertEquals(View.VISIBLE, view.visibility)
        assertNotNull(view.drawable)
        assertTrue("no player for a photo", players.isEmpty())
        assertEquals(View.GONE, a.findViewById<View>(R.id.video_wallpaper).visibility)
        assertEquals(25, Prefs.get(app)!!.cardTransparency)
        val grid = a.findViewById<CardGridView>(R.id.card_area)
        assertEquals(DefaultLayouts.forOrientation(Orientation.LANDSCAPE).cards.size, grid.childCount)
    }
}
