package app.songhome.launcher.settings

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.TextView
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperPickerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var storage: File
    private lateinit var pictures: File
    private val filesDir: File by lazy { io { app.filesDir } }

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        storage = File(tmp.root, "storage").apply { mkdirs() }
        pictures = File(tmp.root, "Pictures").apply { mkdirs() }
        WallpaperFiles.factory = { WallpaperFiles(storage, pictures) }
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            File(filesDir, WallpaperFiles.STORED_NAME).delete()
        }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun file(path: String, content: String = "x"): File =
        File(tmp.root, path).apply { parentFile!!.mkdirs(); writeText(content) }

    private fun png(path: String, w: Int, h: Int, color: Int = 0xFF336699.toInt()): File = io {
        val f = File(tmp.root, path).apply { parentFile!!.mkdirs() }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        f
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Test fun listsImagesInUsbRootsAndPicturesOnly() {
        val a = file("storage/ABCD-1234/a.png")
        val b = file("storage/ABCD-1234/B.JPG")
        val c = file("storage/ABCD-1234/trips/c.webp")
        val d = file("storage/ABCD-1234/trips/d.jpeg")
        val p = file("Pictures/p.jpg")
        val p2 = file("Pictures/2020/q.png")
        file("storage/ABCD-1234/notes.txt")
        file("storage/ABCD-1234/movie.mp4")
        file("storage/ABCD-1234/trips/deep/too_deep.png")
        file("storage/ABCD-1234/.hidden.png")
        file("storage/emulated/0/internal.png")
        file("storage/self/me.png")
        file("storage/EFGH-5678/x.webp")
        val found = io { WallpaperFiles(storage, pictures).list() }
        assertEquals(
            setOf(a, b, c, d, p, p2, File(storage, "EFGH-5678/x.webp")),
            found.toSet()
        )
    }

    @Test fun missingFoldersGiveEmptyList() {
        val found = io { WallpaperFiles(File(tmp.root, "nope"), File(tmp.root, "nada")).list() }
        assertEquals(emptyList<File>(), found)
    }

    @Test fun installCopiesAtomicallyAndLeavesNoTempFile() {
        val src = png("storage/ABCD-1234/a.png", 32, 16)
        val stored = io { WallpaperFiles.install(app, src) }
        assertEquals(File(filesDir, "wallpaper"), stored)
        assertArrayEquals(src.readBytes(), stored.readBytes())
        assertEquals(listOf("wallpaper"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
        assertTrue("source untouched", src.isFile)
    }

    @Test fun failedInstallKeepsTheCurrentWallpaper() {
        val good = png("storage/ABCD-1234/a.png", 32, 16)
        val stored = io { WallpaperFiles.install(app, good) }
        val before = stored.readBytes()
        val bad = file("storage/ABCD-1234/broken.png", "this is not a picture")
        assertThrows(Exception::class.java) { io { WallpaperFiles.install(app, bad) } }
        assertThrows(Exception::class.java) { io { WallpaperFiles.install(app, File(tmp.root, "gone.png")) } }
        assertArrayEquals(before, stored.readBytes())
        assertEquals(listOf("wallpaper"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun replacingOverwritesThePreviousWallpaper() {
        io { WallpaperFiles.install(app, png("a.png", 8, 8, 0xFFFF0000.toInt())) }
        val second = png("b.png", 16, 8, 0xFF00FF00.toInt())
        val stored = io { WallpaperFiles.install(app, second) }
        assertArrayEquals(second.readBytes(), stored.readBytes())
    }

    @Test fun decodeDownsamplesTowardsScreenSize() {
        val big = png("big.png", 1920, 1080)
        val bmp = io { WallpaperFiles.decode(big.path, 480, 270) }!!
        assertEquals(480, bmp.width) // 1920 / 4: the largest step that stays >= the target
        assertEquals(270, bmp.height)
        val small = png("small.png", 100, 50)
        val same = io { WallpaperFiles.decode(small.path, 480, 270) }!!
        assertEquals(100, same.width) // never upsampled
    }

    @Test fun decodeOfGarbageIsNull() {
        assertNull(io { WallpaperFiles.decode(file("x.png", "nope").path, 480, 270) })
        assertNull(io { WallpaperFiles.decode(File(tmp.root, "missing.png").path, 480, 270) })
    }

    @Test fun pickerListsFilesAndTapInstallsSetsPrefAndFinishes() {
        io { Prefs.load(app) }
        val src = png("storage/ABCD-1234/a.png", 32, 16)
        val c = TestSupport.setUp(WallpaperPickerActivity::class.java)
        TestSupport.idleMain()
        val a = c.get()
        assertEquals(listOf(src), a.adapter.files)
        assertEquals(1, a.list.adapter.count)
        val row = a.adapter.getView(0, null, a.list) as TextView
        assertTrue(row.text.startsWith("a.png"))
        a.list.performItemClick(row, 0, 0)
        TestSupport.idleMain()
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        assertEquals(File(filesDir, "wallpaper").path, Prefs.get(app)!!.wallpaperPath)
        assertTrue(File(filesDir, "wallpaper").isFile)
    }

    @Test fun pickerShowsHintWhenNothingFound() {
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        assertEquals(0, a.adapter.count)
    }

    @Test fun pickerBadFileShowsErrorAndStays() {
        io { Prefs.load(app) }
        file("storage/ABCD-1234/bad.png", "not a picture")
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        TestSupport.idleMain()
        assertFalse(a.isFinishing)
        assertNull(Prefs.get(app)!!.wallpaperPath)
    }
}
