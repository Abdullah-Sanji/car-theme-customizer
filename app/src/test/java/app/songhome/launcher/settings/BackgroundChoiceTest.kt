package app.songhome.launcher.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BackgroundChoiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dir = File("/tmp/none")

    @Before fun setUp() {
        TestSupport.reset()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit() }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun prefs(block: (Prefs) -> Unit = {}) = io { Prefs.load(app).also(block) }

    private fun resolve(p: Prefs, safe: Boolean = false) = BackgroundResolver.resolve(p, 0L, safe, dir)

    @Test fun safeModeIsPlain() {
        val p = prefs { it.setWallpaperMode("scene:stars") }
        assertEquals(BackgroundChoice.Plain, resolve(p, safe = true))
        val q = prefs { it.setWallpaper("/x/wallpaper", false) }
        assertEquals(BackgroundChoice.Plain, resolve(q, safe = true))
    }

    @Test fun sceneModeGivesScene() {
        val p = prefs { it.setWallpaperMode("scene:aurora") }
        assertEquals(BackgroundChoice.Scene("aurora"), resolve(p))
    }

    @Test fun unknownSceneIsPlain() {
        val p = prefs { it.setWallpaperMode("scene:fireworks") }
        assertEquals(BackgroundChoice.Plain, resolve(p))
    }

    @Test fun v04PrefsGiveV04Choices() {
        assertEquals(BackgroundChoice.Plain, resolve(prefs()))
        val pic = prefs { it.setWallpaper("/x/wallpaper", false) }
        assertEquals(BackgroundChoice.Picture("/x/wallpaper"), resolve(pic))
        val vid = prefs { it.setWallpaper("/x/wallpaper.mp4", true) }
        assertEquals(BackgroundChoice.Video("/x/wallpaper.mp4"), resolve(vid))
    }

    @Test fun disabledVideoIsPlain() {
        val p = prefs { it.setWallpaper("/x/wallpaper.mp4", true); it.videoDisabled = true }
        assertEquals(BackgroundChoice.Plain, resolve(p))
    }
}
