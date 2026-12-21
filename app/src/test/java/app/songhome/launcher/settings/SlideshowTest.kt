package app.songhome.launcher.settings

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlideshowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val filesDir: File by lazy { io { app.filesDir } }
    private lateinit var folder: File

    @Before fun setUp() {
        TestSupport.reset()
        folder = File(tmp.root, "trip").apply { mkdirs() }
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            File(filesDir, "slideshow").deleteRecursively()
            filesDir.listFiles { f -> f.name.startsWith("slideshow.") || f.name.startsWith("wallpaper") }?.forEach { it.deleteRecursively() }
        }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun jpeg(name: String, w: Int, h: Int, dir: File = folder): File = io {
        val f = File(dir, name)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        f
    }

    private fun install(choice: Int = WallpaperFiles.newChoice(), progress: (Int, Int) -> Unit = { _, _ -> }): Int =
        io { Slideshow.install(app, folder, choice, progress) }

    private fun slideDir() = File(filesDir, "slideshow")

    @Test fun installsUpTo30ResizedJpegs() {
        val src = jpeg("src.jpg", 3000, 2000, tmp.root)
        repeat(35) { src.copyTo(File(folder, "p%02d.jpg".format(it))) }
        val n = install()
        assertEquals(30, n)
        val slides = io { Slideshow.slides(slideDir()) }
        assertEquals(30, slides.size)
        assertEquals("slide-00.jpg", slides.first().name)
        assertEquals("slide-29.jpg", slides.last().name)
        for (s in slides) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            io { BitmapFactory.decodeFile(s.path, o) }
            assertEquals("image/jpeg", o.outMimeType)
            assertTrue("${o.outWidth}x${o.outHeight}", maxOf(o.outWidth, o.outHeight) <= 1920)
        }
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("slideshow.") })
    }

    @Test fun skipsUnusableFiles() {
        jpeg("a.jpg", 400, 300)
        jpeg("b.jpg", 400, 300)
        File(folder, "c.jpg").writeText("this is not a picture")
        assertEquals(2, install())
        assertEquals(2, io { Slideshow.slides(slideDir()) }.size)
    }

    @Test fun fewerThanTwoUsableThrowsNoUsable() {
        io { Prefs.load(app).setWallpaper("/x/wallpaper", false) }
        val old = File(slideDir(), "slide-00.jpg").also { io { it.parentFile!!.mkdirs(); it.writeText("old") } }
        jpeg("a.jpg", 400, 300)
        File(folder, "b.jpg").writeText("junk")
        val e = assertThrows(IOException::class.java) { install() }
        assertEquals(Slideshow.NO_USABLE_ERROR, e.message)
        assertEquals("No usable pictures in this folder.", app.getString(Slideshow.NO_USABLE))
        assertEquals("old", old.readText())
        assertEquals("", Prefs.get(app)!!.wallpaperMode)
        assertEquals("/x/wallpaper", Prefs.get(app)!!.wallpaperPath)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("slideshow.") })
    }

    @Test fun cancelledSlideshowChangesNothing() {
        repeat(4) { jpeg("p$it.jpg", 400, 300) }
        io { Prefs.load(app).setWallpaperMode("scene:stars") }
        val c = WallpaperFiles.newChoice()
        var calls = 0
        assertThrows(WallpaperCancelledException::class.java) {
            install(c) { _, _ -> if (++calls == 2) WallpaperFiles.newChoice() }
        }
        assertFalse(slideDir().exists())
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("slideshow.") })
        assertEquals("scene:stars", Prefs.get(app)!!.wallpaperMode)
    }

    @Test fun commitSetsModeAndDeletesStoredPhoto() {
        io {
            File(filesDir, "wallpaper").writeText("photo")
            File(filesDir, "wallpaper.mp4").writeText("video")
            Prefs.load(app).setWallpaper(File(filesDir, "wallpaper").path, false)
        }
        repeat(4) { jpeg("p$it.jpg", 400, 300) }
        assertEquals(4, install())
        val p = Prefs.get(app)!!
        assertEquals("slideshow", p.wallpaperMode)
        assertNull(p.wallpaperPath)
        assertFalse(File(filesDir, "wallpaper").exists())
        assertFalse(File(filesDir, "wallpaper.mp4").exists())
        assertEquals(4, io { Slideshow.slides(slideDir()) }.size)
    }

    @Test fun reinstallReplacesOldSlides() {
        repeat(5) { jpeg("p$it.jpg", 400, 300) }
        install()
        folder.listFiles()!!.sorted().drop(2).forEach { it.delete() }
        assertEquals(2, install())
        assertEquals(2, io { Slideshow.slides(slideDir()) }.size)
    }

    @Test fun progressReportsEachFile() {
        repeat(3) { jpeg("p$it.jpg", 400, 300) }
        val seen = ArrayList<Pair<Int, Int>>()
        install { a, b -> seen.add(a to b) }
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), seen)
    }

    @Test fun scaledSizeKeepsAspect() {
        assertEquals(1920 to 1440, Slideshow.scaledSize(4000, 3000, 1920))
        assertEquals(1440 to 1920, Slideshow.scaledSize(3000, 4000, 1920))
        assertEquals(800 to 600, Slideshow.scaledSize(800, 600, 1920))
        assertEquals(1920 to 1080, Slideshow.scaledSize(1920, 1080, 1920))
    }

    @Test fun exifRotationReadsOrientation() {
        val f = jpeg("r.jpg", 64, 32)
        io {
            ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
        }
        assertEquals(90, io { Slideshow.exifRotation(f.path) })
        io { ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "3"); saveAttributes() } }
        assertEquals(180, io { Slideshow.exifRotation(f.path) })
        io { ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "8"); saveAttributes() } }
        assertEquals(270, io { Slideshow.exifRotation(f.path) })
        val plain = jpeg("plain.jpg", 64, 32)
        assertEquals(0, io { Slideshow.exifRotation(plain.path) })
        assertEquals(0, io { Slideshow.exifRotation(File(tmp.root, "missing.jpg").path) })
    }

    @Test fun rotatedPictureIsStoredUpright() {
        val f = jpeg("r.jpg", 600, 300)
        io { ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() } }
        jpeg("b.jpg", 600, 300)
        install()
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        io { BitmapFactory.decodeFile(File(slideDir(), "slide-00.jpg").path, o) } // b.jpg sorts after r? names: b, r
        // b.jpg is slide-00 (landscape), r.jpg is slide-01 (rotated to portrait)
        assertEquals(600, o.outWidth)
        val o2 = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        io { BitmapFactory.decodeFile(File(slideDir(), "slide-01.jpg").path, o2) }
        assertEquals(300, o2.outWidth)
        assertEquals(600, o2.outHeight)
    }

    @Test fun indexFromClock() {
        val five = 5 * 60_000L
        assertEquals(0, Slideshow.index(0, 5, 3))
        assertEquals(1, Slideshow.index(five, 5, 3))
        assertEquals(0, Slideshow.index(3 * five, 5, 3))
        assertEquals(1, Slideshow.index(five + 1234, 5, 3))
    }
}
