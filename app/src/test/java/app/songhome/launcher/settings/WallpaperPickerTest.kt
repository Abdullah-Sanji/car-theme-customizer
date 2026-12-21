package app.songhome.launcher.settings

import app.songhome.launcher.Mp4Fixtures
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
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
            File(filesDir, VideoFiles.STORED_NAME).delete()
        }
    }

    @After fun tearDown() = TestSupport.reset()

    /** Texts of the visible TextViews in [v], depth first. */
    private fun texts(v: android.view.View): List<String> = when {
        v.visibility != android.view.View.VISIBLE -> emptyList()
        v is TextView -> listOf(v.text.toString())
        v is android.view.ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun mp4(path: String, payload: String = "body"): File = io {
        File(tmp.root, path).apply {
            parentFile!!.mkdirs()
            writeBytes(Mp4Fixtures.intact(payload.toByteArray()))
        }
    }

    private fun goodVideo(size: Long = 1000) = VideoInfo(1280, 720, 5000, 30f, "video/avc", size)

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
        val movie = file("storage/ABCD-1234/movie.mp4")
        val clip = file("Pictures/clips/Clip.MP4")
        file("storage/ABCD-1234/movie.mkv")
        file("storage/ABCD-1234/.hidden.mp4")
        file("storage/ABCD-1234/trips/deep/too_deep.png")
        file("storage/ABCD-1234/.hidden.png")
        file("storage/emulated/0/internal.png")
        file("storage/self/me.png")
        file("storage/EFGH-5678/x.webp")
        val found = io { WallpaperFiles(storage, pictures).list() }
        assertEquals(
            setOf(a, b, c, d, p, p2, movie, clip, File(storage, "EFGH-5678/x.webp")),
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
        assertEquals(5, a.list.adapter.count)
        val row = a.adapter.getView(4, null, a.list)
        assertTrue(texts(row).first().startsWith("a.png"))
        assertFalse("no Video tag on pictures", texts(row).contains("Video"))
        a.list.performItemClick(row, 4, 4)
        TestSupport.idleMain()
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        assertEquals(File(filesDir, "wallpaper").path, Prefs.get(app)!!.wallpaperPath)
        assertTrue(File(filesDir, "wallpaper").isFile)
    }

    @Test fun pickerShowsHintWhenNothingFound() {
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        assertEquals(4, a.adapter.count)
    }

    @Test fun pickerBadFileShowsErrorAndStays() {
        io { Prefs.load(app) }
        file("storage/ABCD-1234/bad.png", "not a picture")
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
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
            a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
            TestSupport.idleMain()
            assertTrue(a.isFinishing)
        } finally {
            android.os.StrictMode.setThreadPolicy(old)
        }
        assertEquals(emptyList<String>(), onMain)
        assertEquals(emptyList<Any>(), violations)
        assertTrue(src.isFile)
    }

    @Test fun pickerListsMp4AndRoutesToVideoInstall() {
        io { Prefs.load(app) }
        val pic = png("storage/ABCD-1234/a.png", 32, 16)
        val vid = mp4("storage/ABCD-1234/b.mp4")
        val probed = java.util.concurrent.CopyOnWriteArrayList<File>()
        VideoFiles.defaultProbe = VideoProbe { probed.add(it); goodVideo(it.length()) }
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ -> true }
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        assertEquals(listOf(pic, vid), a.adapter.files)
        val row = a.adapter.getView(5, null, a.list)
        assertTrue(texts(row).first().startsWith("b.mp4"))
        assertTrue("Video tag", texts(row).contains("Video"))
        // Recycled from a video row into a picture row: tag hidden again.
        assertFalse(texts(a.adapter.getView(4, row, a.list)).contains("Video"))
        a.list.performItemClick(a.adapter.getView(5, null, a.list), 5, 5)
        TestSupport.idleMain()
        assertTrue(probed.isNotEmpty())
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        val prefs = Prefs.get(app)!!
        assertEquals(File(filesDir, "wallpaper.mp4").path, prefs.wallpaperPath)
        assertTrue(prefs.wallpaperIsVideo)
        assertArrayEquals(vid.readBytes(), File(filesDir, "wallpaper.mp4").readBytes())
    }

    @Test fun pickerPhotoAfterVideoClearsVideoFlag() {
        io { Prefs.load(app) }.setWallpaper(File(filesDir, "wallpaper.mp4").path, isVideo = true)
        io { File(filesDir, "wallpaper.mp4").writeText("v") }
        png("storage/ABCD-1234/a.png", 32, 16)
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
        TestSupport.idleMain()
        assertTrue(a.isFinishing)
        assertEquals(File(filesDir, "wallpaper").path, Prefs.get(app)!!.wallpaperPath)
        assertFalse(Prefs.get(app)!!.wallpaperIsVideo)
        assertFalse(File(filesDir, "wallpaper.mp4").exists())
    }

    @Test fun pickerShowsRejectionReasonAndKeepsCurrentWallpaper() {
        val prefs = io { Prefs.load(app) }
        val photo = io { WallpaperFiles.install(app, png("old.png", 8, 8)) }
        prefs.setWallpaper(photo.path, isVideo = false)
        val before = photo.readBytes()
        mp4("storage/ABCD-1234/fast.mp4")
        VideoFiles.defaultProbe = VideoProbe { VideoInfo(1920, 1080, 5000, 60f, "video/avc", it.length()) }
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ -> true }
        // Queue background work so the in-progress state can be seen.
        val queue = java.util.ArrayDeque<Runnable>()
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        WallpaperFiles.executor = java.util.concurrent.Executor { queue.addLast(it) }
        a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
        assertTrue(texts(a.window.decorView).contains("Checking video…"))
        a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4) // ignored while working
        assertEquals(1, queue.size)
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(texts(a.window.decorView).contains("Video is faster than 30 fps."))
        assertFalse(a.isFinishing)
        assertEquals(photo.path, Prefs.get(app)!!.wallpaperPath)
        assertFalse(Prefs.get(app)!!.wallpaperIsVideo)
        assertArrayEquals(before, photo.readBytes())
        assertFalse(File(filesDir, "wallpaper.mp4").exists())

        // Not busy any more: a fake mp4 can be tried and gets its own reason.
        TestSupport.syncBackground()
        val fake = io { File(tmp.root, "storage/ABCD-1234/fake.mp4").apply { writeBytes(ByteArray(64) { 3 }) } }
        a.adapter.set(listOf(fake))
        a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
        TestSupport.idleMain()
        assertTrue(texts(a.window.decorView).contains("This video can't be read."))
        assertEquals(photo.path, Prefs.get(app)!!.wallpaperPath)
    }

    @Test fun noMainThreadIoInVideoPick() {
        io { Prefs.load(app) }
        mp4("storage/ABCD-1234/b.mp4")
        val main = android.os.Looper.getMainLooper()
        val onMain = java.util.concurrent.CopyOnWriteArrayList<String>()
        VideoFiles.defaultProbe = VideoProbe {
            if (android.os.Looper.myLooper() == main) onMain.add("probe")
            goodVideo(it.length())
        }
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ ->
            if (android.os.Looper.myLooper() == main) onMain.add("decoders")
            true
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
            a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
            TestSupport.idleMain()
            assertTrue(a.isFinishing)
        } finally {
            android.os.StrictMode.setThreadPolicy(old)
        }
        assertEquals(emptyList<String>(), onMain)
        assertEquals(emptyList<Any>(), violations)
        assertTrue(File(filesDir, "wallpaper.mp4").isFile)
    }

    @Test fun videoPickDoesNotOccupySharedBackgroundPool() {
        io { Prefs.load(app) }
        mp4("storage/ABCD-1234/b.mp4")
        val release = java.util.concurrent.CountDownLatch(1)
        val probeThread = java.util.concurrent.atomic.AtomicReference<String>()
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        // Real executors from here on: the shared 2-thread pool and the wallpaper thread.
        Background.resetForTest()
        WallpaperFiles.resetForTest()
        VideoFiles.defaultProbe = VideoProbe {
            probeThread.set(Thread.currentThread().name)
            release.await(10, java.util.concurrent.TimeUnit.SECONDS)
            goodVideo(it.length())
        }
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ -> true }
        try {
            a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
            val deadline = System.currentTimeMillis() + 5000
            while (probeThread.get() == null && System.currentTimeMillis() < deadline) Thread.sleep(10)
            assertEquals("songhome-wallpaper", probeThread.get())
            // Both pool threads are free while the probe blocks: two tasks can meet at a barrier.
            val barrier = java.util.concurrent.CyclicBarrier(3)
            repeat(2) { Background.run { barrier.await(5, java.util.concurrent.TimeUnit.SECONDS) } }
            barrier.await(5, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            release.countDown()
        }
        val deadline = System.currentTimeMillis() + 5000
        while (!a.isFinishing && System.currentTimeMillis() < deadline) { Thread.sleep(10); TestSupport.idleMain() }
        assertTrue(a.isFinishing)
        assertTrue(Prefs.get(app)!!.wallpaperIsVideo)
    }

    @Test fun animatedRowsListedFirst() {
        io { Prefs.load(app) }
        png("storage/ABCD-1234/a.png", 32, 16)
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        val titles = (0..2).map { texts(a.adapter.getView(it, null, a.list)) }
        assertEquals(listOf("Moving gradient", "Starfield", "Aurora"), titles.map { it.first() })
        for (t in titles) assertTrue("Animated tag", t.contains("Animated"))
        assertTrue(texts(a.adapter.getView(4, null, a.list)).first().startsWith("a.png"))
    }

    @Test fun tapSceneSetsModeAndFinishes() {
        val prefs = io { Prefs.load(app) }
        prefs.setWallpaper("/x/wallpaper", false)
        val a = TestSupport.setUp(WallpaperPickerActivity::class.java).also { TestSupport.idleMain() }.get()
        a.list.performItemClick(a.adapter.getView(1, null, a.list), 1, 1)
        TestSupport.idleMain()
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        assertEquals("scene:stars", prefs.wallpaperMode)
        assertNull(prefs.wallpaperPath)
    }

    // ---- v0.5 task 6: slideshow folders and the night picture ----

    private fun withFolders(folders: List<Pair<File, Int>>) {
        WallpaperFiles.factory = {
            object : WallpaperFiles(storage, pictures) {
                override fun folders() = folders
            }
        }
    }

    private fun openPicker(night: Boolean = false): WallpaperPickerActivity {
        val intent = android.content.Intent().apply { if (night) putExtra(WallpaperPickerActivity.EXTRA_TARGET, "night") }
        val c = TestSupport.track(org.robolectric.Robolectric.buildActivity(WallpaperPickerActivity::class.java, intent).setup())
        TestSupport.idleMain()
        return c.get()
    }

    @Test fun slideshowRowAfterScenes() {
        io { Prefs.load(app) }
        png("storage/ABCD-1234/a.png", 32, 16)
        val a = openPicker()
        val row = texts(a.adapter.getView(3, null, a.list))
        assertEquals("Slideshow from a folder…", row.first())
        assertTrue(row.contains("Slideshow"))
        assertFalse(row.contains("Animated"))
        assertTrue(texts(a.adapter.getView(4, null, a.list)).first().startsWith("a.png"))
    }

    @Test fun folderModeListsFoldersWithCounts() {
        io { Prefs.load(app) }
        withFolders(listOf(File("/storage/ABCD-1234/trip") to 4, File("/storage/ABCD-1234/zoo") to 12))
        val a = openPicker()
        a.list.performItemClick(a.adapter.getView(3, null, a.list), 3, 3)
        TestSupport.idleMain()
        assertTrue(texts(a.window.decorView).contains("Choose a folder"))
        assertEquals(2, a.adapter.count)
        assertEquals("trip\n/storage/ABCD-1234 · 4 pictures", texts(a.adapter.getView(0, null, a.list)).first())
        assertEquals("zoo\n/storage/ABCD-1234 · 12 pictures", texts(a.adapter.getView(1, null, a.list)).first())
        assertFalse(a.isFinishing)
    }

    @Test fun folderTapInstallsAndFinishes() {
        val prefs = io { Prefs.load(app) }
        val dir = File(tmp.root, "storage/ABCD-1234/trip")
        repeat(3) { png("storage/ABCD-1234/trip/p$it.png", 64, 48) }
        withFolders(listOf(dir to 3))
        val a = openPicker()
        val queue = java.util.ArrayDeque<Runnable>()
        a.list.performItemClick(a.adapter.getView(3, null, a.list), 3, 3)
        TestSupport.idleMain()
        WallpaperFiles.executor = java.util.concurrent.Executor { queue.addLast(it) }
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        assertTrue(texts(a.window.decorView).any { it.startsWith("Copying") })
        assertEquals(1, queue.size)
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(texts(a.window.decorView).contains("Copying 3 of 3…"))
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        assertEquals("slideshow", prefs.wallpaperMode)
        assertEquals(3, io { Slideshow.slides(File(filesDir, "slideshow")) }.size)
    }

    @Test fun noUsableShowsMessage() {
        val prefs = io { Prefs.load(app) }
        val dir = File(tmp.root, "storage/ABCD-1234/junk")
        file("storage/ABCD-1234/junk/a.jpg", "no")
        file("storage/ABCD-1234/junk/b.jpg", "no")
        withFolders(listOf(dir to 2))
        val a = openPicker()
        a.list.performItemClick(a.adapter.getView(3, null, a.list), 3, 3)
        TestSupport.idleMain()
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        TestSupport.idleMain()
        assertTrue(texts(a.window.decorView).contains(app.getString(Slideshow.NO_USABLE)))
        assertFalse(a.isFinishing)
        assertEquals("", prefs.wallpaperMode)
        // not stuck busy: another tap is accepted
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        TestSupport.idleMain()
        assertTrue(texts(a.window.decorView).contains(app.getString(Slideshow.NO_USABLE)))
    }

    @Test fun nightModeListsPicturesOnly() {
        io { Prefs.load(app) }
        val pic = png("storage/ABCD-1234/a.png", 32, 16)
        mp4("storage/ABCD-1234/b.mp4")
        val a = openPicker(night = true)
        assertTrue(texts(a.window.decorView).contains("Choose night picture"))
        assertEquals(listOf(pic), a.adapter.files)
        assertEquals(1, a.adapter.count)
        assertTrue(texts(a.adapter.getView(0, null, a.list)).first().startsWith("a.png"))
        val all = texts(a.window.decorView)
        assertFalse(all.contains("Moving gradient"))
        assertFalse(all.contains("Slideshow from a folder…"))
    }

    @Test fun nightTapInstallsNight() {
        val prefs = io { Prefs.load(app) }
        prefs.setWallpaper("/x/wallpaper", false)
        png("storage/ABCD-1234/a.png", 32, 16)
        val a = openPicker(night = true)
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        TestSupport.idleMain()
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        assertEquals(File(filesDir, "wallpaper.night").path, prefs.nightWallpaperPath)
        assertTrue(File(filesDir, "wallpaper.night").isFile)
        assertEquals("/x/wallpaper", prefs.wallpaperPath)
    }

    // ---- v0.7 task 3: pick a picture for a favourite person ----

    private fun openPicking(): WallpaperPickerActivity {
        val intent = android.content.Intent().putExtra(WallpaperPickerActivity.EXTRA_TARGET, "pickPicture")
        val c = TestSupport.track(org.robolectric.Robolectric.buildActivity(WallpaperPickerActivity::class.java, intent).setup())
        TestSupport.idleMain()
        return c.get()
    }

    @Test fun pickPictureModeReturnsPath() {
        val prefs = io { Prefs.load(app) }
        prefs.setWallpaper("/x/wallpaper", false)
        val before = app.getSharedPreferences(Prefs.NAME, 0).all.toMap()
        val pic = png("storage/ABCD-1234/a.png", 32, 16)
        mp4("storage/ABCD-1234/b.mp4")
        val a = openPicking()
        val all = texts(a.window.decorView)
        assertTrue(all.contains("Choose a picture"))
        assertFalse(all.contains("Moving gradient"))
        assertFalse(all.contains("Slideshow from a folder…"))
        assertEquals(listOf(pic), a.adapter.files)
        assertEquals(1, a.adapter.count)
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        TestSupport.idleMain()
        assertTrue(a.isFinishing)
        assertEquals(android.app.Activity.RESULT_OK, shadowOf(a).resultCode)
        assertEquals(pic.path, shadowOf(a).resultIntent.getStringExtra(WallpaperPickerActivity.EXTRA_PICKED_PATH))
        assertFalse(File(filesDir, "wallpaper.night").exists())
        assertFalse(File(filesDir, "wallpaper").exists())
        assertEquals(before, app.getSharedPreferences(Prefs.NAME, 0).all.toMap())
        assertEquals("/x/wallpaper", prefs.wallpaperPath)
    }
}
