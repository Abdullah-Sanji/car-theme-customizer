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

    // ---- v0.5 task 6: night picture and slideshow ----

    private val dec21 = java.time.LocalDate.of(2026, 12, 21)
    private fun at(h: Int) = dec21.atTime(h, 0).toInstant(java.time.ZoneOffset.ofHours(3)).toEpochMilli()
    private val night = at(21)
    private val noon = at(12)

    private fun nightFile() = File.createTempFile("night", ".jpg").apply { writeText("x"); deleteOnExit() }

    @Test fun nightPictureAtNight() {
        val f = nightFile()
        val p = prefs { it.dayNight = true; it.setNightWallpaper(f.path); it.setWallpaperMode("scene:stars") }
        assertEquals(BackgroundChoice.Picture(f.path), BackgroundResolver.resolve(p, night, false, dir))
    }

    @Test fun nightPictureMissingFileIgnored() {
        val p = prefs { it.dayNight = true; it.setNightWallpaper("/nope/wallpaper.night"); it.setWallpaperMode("scene:stars") }
        assertEquals(BackgroundChoice.Scene("stars"), BackgroundResolver.resolve(p, night, false, dir))
    }

    @Test fun dayUsesNormalChoice() {
        val f = nightFile()
        val p = prefs { it.dayNight = true; it.setNightWallpaper(f.path); it.setWallpaper("/x/wallpaper", false) }
        assertEquals(BackgroundChoice.Picture("/x/wallpaper"), BackgroundResolver.resolve(p, noon, false, dir))
        val off = prefs { it.dayNight = false; it.setNightWallpaper(f.path); it.setWallpaper("/x/wallpaper", false) }
        assertEquals("dayNight off: never night", BackgroundChoice.Picture("/x/wallpaper"), BackgroundResolver.resolve(off, night, false, dir))
    }

    @Test fun slideshowNeedsTwoSlides() {
        val files = java.nio.file.Files.createTempDirectory("files").toFile()
        val show = File(files, "slideshow").apply { mkdirs() }
        val p = prefs { it.setWallpaperMode("slideshow"); it.slideshowMinutes = 15 }
        File(show, "slide-00.jpg").writeText("a")
        assertEquals(BackgroundChoice.Plain, BackgroundResolver.resolve(p, noon, false, files))
        File(show, "slide-01.jpg").writeText("b")
        assertEquals(BackgroundChoice.Slideshow(show, 15), BackgroundResolver.resolve(p, noon, false, files))
        files.deleteRecursively()
    }

    @Test fun safeModeBeatsNight() {
        val f = nightFile()
        val p = prefs { it.dayNight = true; it.setNightWallpaper(f.path) }
        assertEquals(BackgroundChoice.Plain, BackgroundResolver.resolve(p, night, true, dir))
    }
}
