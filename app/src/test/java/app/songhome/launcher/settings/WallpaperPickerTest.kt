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

    private fun writePng(path: String, w: Int, h: Int, withPixels: Boolean): File {
        val f = File(tmp.root, path).apply { parentFile!!.mkdirs() }
        val ihdr = java.io.ByteArrayOutputStream().also { o ->
            java.io.DataOutputStream(o).apply { writeInt(w); writeInt(h); writeByte(8); writeByte(0); writeByte(0); writeByte(0); writeByte(0) }
        }.toByteArray()
        fun chunk(out: java.io.DataOutputStream, type: String, data: ByteArray) {
            out.writeInt(data.size)
            out.writeBytes(type)
            out.write(data)
            val crc = java.util.zip.CRC32().apply { update(type.toByteArray()); update(data) }
            out.writeInt(crc.value.toInt())
        }
        java.io.DataOutputStream(f.outputStream()).use { o ->
            o.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            chunk(o, "IHDR", ihdr)
            if (withPixels) {
                val z = java.io.ByteArrayOutputStream()
                java.util.zip.DeflaterOutputStream(z).use { d ->
                    val row = ByteArray(w + 1) // filter 0 + grey pixels
                    repeat(h) { d.write(row) }
                }
                chunk(o, "IDAT", z.toByteArray())
            }
            chunk(o, "IEND", ByteArray(0))
        }
        return f
    }

    /** A real, fully decodable grey PNG (uniform: tiny on disk). */
    private fun bigPng(path: String, w: Int, h: Int) = writePng(path, w, h, true)

    // Robolectric screen for these tests: 1920 x 1080, so the side cap is 3840.
    private val dm get() = app.resources.displayMetrics

    @Test fun panoramaIsDownsampledWithinCap() {
        val p = bigPng("pano.png", 20000, 3000)
        val s = WallpaperFiles.plan(p.path, dm.widthPixels, dm.heightPixels)!!
        assertEquals(8, s) // 2500 x 375
        assertTrue(20000 / s <= 2 * 1920)
        val real = bigPng("pano_real.png", 12000, 1500)
        val bmp = io { WallpaperFiles.decode(real.path, dm.widthPixels, dm.heightPixels) }!!
        assertEquals(3000, bmp.width)
        assertEquals(375, bmp.height)
    }

    @Test fun tallImageIsDownsampledWithinCap() {
        val p = bigPng("tall.png", 3000, 20000)
        assertEquals(8, WallpaperFiles.plan(p.path, dm.widthPixels, dm.heightPixels))
        val real = bigPng("tall_real.png", 1500, 12000)
        val bmp = io { WallpaperFiles.decode(real.path, dm.widthPixels, dm.heightPixels) }!!
        assertEquals(375, bmp.width)
        assertEquals(3000, bmp.height)
    }

    @Test fun ordinaryLargePhotoIsDownsampled() {
        val p = bigPng("photo.png", 3800, 2100)
        val s = WallpaperFiles.plan(p.path, dm.widthPixels, dm.heightPixels)!!
        assertTrue("sample $s", s >= 2)
        assertTrue(3800 / s >= dm.widthPixels / 2 && 2100 / s >= dm.heightPixels / 2)
        assertTrue((3800 / s).toLong() * (2100 / s) * 4 <= WallpaperFiles.MAX_BITMAP_BYTES)
        val real = bigPng("photo_real.png", 3800, 2100)
        val bmp = io { WallpaperFiles.decode(real.path, dm.widthPixels, dm.heightPixels) }!!
        assertEquals(1900, bmp.width)
        assertEquals(1050, bmp.height)
    }

    @Test fun screenSizedImageIsNotSampled() {
        assertEquals(1, WallpaperFiles.plan(bigPng("hd.png", 1920, 1080).path, dm.widthPixels, dm.heightPixels))
    }

    @Test fun sourceOver100MegapixelsIsRejected() {
        val p = bigPng("huge.png", 12000, 9000)
        assertNull(WallpaperFiles.plan(p.path, dm.widthPixels, dm.heightPixels))
        assertNull(io { WallpaperFiles.decode(p.path, dm.widthPixels, dm.heightPixels) })
        assertThrows(Exception::class.java) { io { WallpaperFiles.install(app, p) } }
        assertFalse(File(filesDir, "wallpaper").exists())
    }

    @Test fun staleTempFilesAreDeletedOnInstall() {
        val stale = io { File(filesDir, "wallpaper.123.tmp").apply { writeText("half a copy") } }
        io { WallpaperFiles.install(app, png("a.png", 8, 8)) }
        assertFalse(stale.exists())
        assertEquals(listOf("wallpaper"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun decodeOfGarbageIsNull() {
        assertNull(io { WallpaperFiles.decode(file("x.png", "nope nope nope nope").path, 1920, 1080) })
        assertNull(io { WallpaperFiles.decode(File(tmp.root, "missing.png").path, 1920, 1080) })
    }

    @Test fun concurrentInstallsLeaveOneCompleteFile() {
        val a = png("a.png", 300, 200, 0xFFFF0000.toInt())
        val b = png("b.png", 200, 300, 0xFF00FF00.toInt())
        val threads = (0 until 8).map { i ->
            Thread { WallpaperFiles.install(app, if (i % 2 == 0) a else b) }.apply { start() }
        }
        threads.forEach { it.join() }
        val final = File(filesDir, "wallpaper").readBytes()
        assertTrue(final.contentEquals(a.readBytes()) || final.contentEquals(b.readBytes()))
        assertEquals(listOf("wallpaper"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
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

    @Test fun pickerNoDiskIoOnMain() {
        io { Prefs.load(app) }
        val src = png("storage/ABCD-1234/a.png", 32, 16)
        val main = android.os.Looper.getMainLooper()
        val onMain = java.util.concurrent.CopyOnWriteArrayList<String>()
        WallpaperFiles.factory = {
            object : WallpaperFiles(storage, pictures) {
                override fun list(): List<File> {
                    if (android.os.Looper.myLooper() == main) onMain.add("list")
                    return super.list()
                }
            }
        }
        val violations = java.util.concurrent.CopyOnWriteArrayList<android.os.strictmode.Violation>()
        val old = android.os.StrictMode.getThreadPolicy()
        android.os.StrictMode.setThreadPolicy(
            android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                .penaltyListener({ it.run() }) { violations.add(it) }.build()
        )
        try {
            val a = TestSupport.setUp(WallpaperPickerActivity::class.java).get()
            TestSupport.idleMain()
            a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
            TestSupport.idleMain()
            assertTrue(a.isFinishing)
        } finally {
            android.os.StrictMode.setThreadPolicy(old)
        }
        assertEquals(emptyList<String>(), onMain)
        assertEquals(emptyList<Any>(), violations)
        assertTrue(src.isFile)
    }
}
