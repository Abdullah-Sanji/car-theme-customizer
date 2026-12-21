package app.songhome.launcher.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Mp4Fixtures
import app.songhome.launcher.Mp4Fixtures.box
import app.songhome.launcher.Mp4Fixtures.cat
import app.songhome.launcher.Mp4Fixtures.ftyp
import app.songhome.launcher.Mp4Fixtures.u32
import app.songhome.launcher.Mp4Fixtures.u64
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val filesDir: File by lazy { io { app.filesDir } }

    private val allDecoders = DecoderSupport { _, _, _, _ -> true }
    private val noDecoders = DecoderSupport { _, _, _, _ -> false }

    private fun info(
        w: Int = 1920, h: Int = 1080, durationMs: Long = 10_000, fps: Float? = 30f,
        mime: String? = "video/avc", size: Long = 50L * 1024 * 1024,
    ) = VideoInfo(w, h, durationMs, fps, mime, size)

    private fun probeOf(i: VideoInfo?) = VideoProbe { i }

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            filesDir.listFiles()?.filter { it.name.startsWith("wallpaper") }?.forEach { it.delete() }
        }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    /** A file with an ISO-BMFF `ftyp` box header followed by [payload]. */
    private fun mp4(name: String, payload: String = "body"): File = io {
        File(tmp.root, name).apply {
            parentFile!!.mkdirs()
            writeBytes(Mp4Fixtures.intact(payload.toByteArray()))
        }
    }

    private fun png(name: String): File = io {
        val f = File(tmp.root, name)
        val b = Bitmap.createBitmap(16, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        f
    }

    private val Throwable?.reasonText: String?
        get() = (this as? VideoRejectedException)?.reason?.let {
            androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(it)
        }

    private fun rejected(text: String): VideoCheck.Rejected {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val id = listOf(
            VideoRules.UNREADABLE, VideoRules.TOO_LARGE, VideoRules.TOO_FAST, VideoRules.FILE_TOO_BIG, VideoRules.TOO_SHORT, VideoRules.UNSUPPORTED,
        ).first { ctx.getString(it) == text }
        return VideoCheck.Rejected(id)
    }

    @Test fun acceptsValid1080p30() {
        assertEquals(VideoCheck.Ok, VideoRules.check(info(), allDecoders))
        assertEquals(VideoCheck.Ok, VideoRules.check(info(fps = 29.97f), allDecoders))
    }

    @Test fun acceptsPortrait1080x1920() {
        assertEquals(VideoCheck.Ok, VideoRules.check(info(w = 1080, h = 1920), allDecoders))
    }

    @Test fun rejectsOver1080p() {
        assertEquals(rejected("Video is larger than 1920×1080."), VideoRules.check(info(w = 2560, h = 1440), allDecoders))
        assertEquals(rejected("Video is larger than 1920×1080."), VideoRules.check(info(w = 1080, h = 1921), allDecoders))
        assertEquals(rejected("Video is larger than 1920×1080."), VideoRules.check(info(w = 1440, h = 1440), allDecoders))
    }

    @Test fun rejectsOver30fps() {
        assertEquals(rejected("Video is faster than 30 fps."), VideoRules.check(info(fps = 60f), allDecoders))
        assertEquals(rejected("Video is faster than 30 fps."), VideoRules.check(info(fps = 31f), allDecoders))
    }

    @Test fun unknownFrameRateAccepted() {
        assertEquals(VideoCheck.Ok, VideoRules.check(info(fps = null), allDecoders))
    }

    @Test fun rejectsOver200MB() {
        assertEquals(VideoCheck.Ok, VideoRules.check(info(size = 200L * 1024 * 1024), allDecoders))
        assertEquals(
            rejected("Video file is larger than 200 MB."),
            VideoRules.check(info(size = 200L * 1024 * 1024 + 1, w = 3840, h = 2160, fps = 60f), allDecoders)
        )
    }

    @Test fun rejectsUnder1s() {
        assertEquals(VideoCheck.Ok, VideoRules.check(info(durationMs = 1000), allDecoders))
        assertEquals(rejected("Video is shorter than 1 second."), VideoRules.check(info(durationMs = 999, w = 3840, h = 2160), allDecoders))
    }

    @Test fun rejectsUnsupportedCodec() {
        assertEquals(rejected("This head unit can't play this video format."), VideoRules.check(info(), noDecoders))
        assertEquals(rejected("This head unit can't play this video format."), VideoRules.check(info(mime = null), allDecoders))
        val asked = ArrayList<List<Any?>>()
        val recording = DecoderSupport { m, w, h, fps -> asked.add(listOf(m, w, h, fps)); true }
        VideoRules.check(info(mime = "video/hevc", w = 1280, h = 720, fps = 25f), recording)
        VideoRules.check(info(mime = "video/avc", w = 1080, h = 1920, fps = null), recording)
        assertEquals(listOf(listOf("video/hevc", 1280, 720, 25.0), listOf("video/avc", 1080, 1920, null)), asked)
        // Size is fine but not at this frame rate.
        assertEquals(
            rejected("This head unit can't play this video format."),
            VideoRules.check(info(fps = 30f), DecoderSupport { _, _, _, fps -> fps == null })
        )
    }

    @Test fun corruptMp4IsRejected() {
        val unreadable = "This video can't be read."
        assertEquals(rejected(unreadable), VideoRules.check(null, allDecoders))
        assertEquals(rejected(unreadable), VideoRules.check(info(w = 0, h = 0), allDecoders))
        // Passes the magic check but the probe cannot read it.
        val truncated = mp4("cut.mp4")
        assertEquals(unreadable, io { VideoFiles.install(app, truncated, probeOf(null), allDecoders) }.exceptionOrNull().reasonText)
        // Not even an MP4 container: rejected before probing.
        val junk = io { File(tmp.root, "junk.mp4").apply { writeBytes(ByteArray(64) { (it * 7).toByte() }) } }
        var probed = false
        val r = io { VideoFiles.install(app, junk, VideoProbe { probed = true; info() }, allDecoders) }
        assertEquals(unreadable, r.exceptionOrNull().reasonText)
        assertFalse(probed)
        // Missing file.
        assertEquals(unreadable, io { VideoFiles.install(app, File(tmp.root, "gone.mp4"), probeOf(info()), allDecoders) }.exceptionOrNull().reasonText)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun installIsAtomicAndReplacesPhoto() {
        io { WallpaperFiles.install(app, png("a.png")) }
        assertTrue(File(filesDir, "wallpaper").isFile)
        // Stale temps from a crashed install of either kind are cleaned up.
        io {
            File(filesDir, "wallpaper.mp4.123.tmp").writeText("stale")
            File(filesDir, "wallpaper.456.tmp").writeText("stale")
        }
        val src = mp4("clip.mp4", "first")
        val stored = io { VideoFiles.install(app, src, probeOf(info()), allDecoders) }.getOrThrow()
        assertEquals(File(filesDir, VideoFiles.STORED_NAME), stored)
        assertEquals("wallpaper.mp4", VideoFiles.STORED_NAME)
        assertArrayEquals(src.readBytes(), stored.readBytes())
        assertEquals(listOf("wallpaper.mp4"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
        assertTrue("source untouched", src.isFile)

        // A rejected video keeps the current one.
        val before = stored.readBytes()
        val big = mp4("big.mp4", "second")
        val r = io { VideoFiles.install(app, big, probeOf(info(w = 3840, h = 2160)), allDecoders) }
        assertEquals("Video is larger than 1920×1080.", r.exceptionOrNull().reasonText)
        assertArrayEquals(before, stored.readBytes())
        assertEquals(listOf("wallpaper.mp4"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun rejectedVideoKeepsThePhoto() {
        val photo = io { WallpaperFiles.install(app, png("a.png")) }
        val before = photo.readBytes()
        io { VideoFiles.install(app, mp4("slow.mp4"), probeOf(info(fps = 60f)), allDecoders) }
        assertArrayEquals(before, photo.readBytes())
        assertEquals(listOf("wallpaper"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun photoInstallDeletesStoredVideo() {
        io { VideoFiles.install(app, mp4("clip.mp4"), probeOf(info()), allDecoders) }.getOrThrow()
        assertTrue(File(filesDir, "wallpaper.mp4").isFile)
        io { WallpaperFiles.install(app, png("a.png")) }
        assertEquals(listOf("wallpaper"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
        // A failed photo install keeps the video.
        io { VideoFiles.install(app, mp4("clip2.mp4"), probeOf(info()), allDecoders) }.getOrThrow()
        val junk = io { File(tmp.root, "bad.png").apply { writeText("not a picture") } }
        assertThrows(Exception::class.java) { io { WallpaperFiles.install(app, junk) } }
        assertEquals(listOf("wallpaper.mp4"), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun deleteStoredRemovesBoth() {
        io { WallpaperFiles.install(app, png("a.png")) }
        io { File(filesDir, "wallpaper.mp4").writeText("v") }
        io { WallpaperFiles.deleteStored(app) }
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun newPickResetsFailureState() {
        val p = io { Prefs.load(app) }
        assertFalse(p.wallpaperIsVideo)
        assertEquals(0, p.videoFailures)
        assertFalse(p.videoDisabled)
        assertFalse(p.videoAttemptInFlight)
        p.setWallpaper("/data/x/wallpaper.mp4", isVideo = true)
        assertEquals("/data/x/wallpaper.mp4", p.wallpaperPath)
        assertTrue(p.wallpaperIsVideo)
        p.videoFailures = 2
        p.videoDisabled = true
        p.videoAttemptInFlight = true
        Prefs.resetForTest()
        val again = io { Prefs.load(app) }
        assertEquals(2, again.videoFailures)
        assertTrue(again.videoDisabled)
        assertTrue(again.videoAttemptInFlight)
        val v = Prefs.version
        again.setWallpaper("/data/x/wallpaper", isVideo = false) // a photo pick
        assertTrue(Prefs.version > v)
        assertFalse(again.wallpaperIsVideo)
        assertEquals(0, again.videoFailures)
        assertFalse(again.videoDisabled)
        assertFalse(again.videoAttemptInFlight)
        again.setWallpaper("/v", isVideo = true)
        again.videoDisabled = true
        again.setWallpaper(null, isVideo = true) // default wallpaper
        assertNull(again.wallpaperPath)
        assertFalse(again.wallpaperIsVideo)
        assertFalse(again.videoDisabled)
    }

    @Test fun oversizeFileIsRejectedWithoutProbing() {
        val big = io {
            File(tmp.root, "huge.mp4").apply {
                java.io.RandomAccessFile(this, "rw").use { f ->
                    f.write(cat(ftyp(), box("moov"), u32(0) + "mdat".toByteArray())) // a valid walk: mdat runs to the end
                    f.setLength(200L * 1024 * 1024 + 1) // sparse
                }
            }
        }
        var probed = false
        val r = io { VideoFiles.install(app, big, VideoProbe { probed = true; info(size = 1000) }, allDecoders) }
        assertEquals("Video file is larger than 200 MB.", r.exceptionOrNull().reasonText)
        assertFalse(probed)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("wallpaper") })
        io { big.delete() }
    }


    private fun file(name: String, bytes: ByteArray): File = io { File(tmp.root, name).apply { writeBytes(bytes) } }
    private val moov get() = box("moov", ByteArray(16))
    private val mdat get() = box("mdat", ByteArray(32))

    @Test fun intactFaststartPasses() = assertTrue(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov, mdat))) })
    @Test fun intactMoovLastPasses() = assertTrue(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), mdat, moov))) })
    @Test fun freeAndUuidBoxesPass() =
        assertTrue(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), box("free", ByteArray(5)), moov, box("uuid", ByteArray(20)), mdat))) })
    @Test fun lastMdatSizeZeroPasses() =
        assertTrue(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov, u32(0) + "mdat".toByteArray() + ByteArray(100)))) })
    @Test fun largesizeMdatPasses() {
        val payload = ByteArray(40)
        val big = u32(1) + "mdat".toByteArray() + u64(16L + payload.size) + payload
        assertTrue(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov, big))) })
    }

    @Test fun truncatedMdatRejected() {
        val m = mdat
        assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov, m.copyOf(m.size - 10)))) })
    }
    @Test fun truncatedMoovRejected() {
        val m = moov
        assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), mdat, m.copyOf(m.size - 4)))) })
    }
    @Test fun missingMoovRejected() = assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), mdat))) })
    @Test fun missingMdatRejected() = assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov))) })
    @Test fun partialHeaderRejected() =
        assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov, mdat, byteArrayOf(0, 0, 0, 1, 'm'.code.toByte())))) })
    @Test fun trailingZeroPaddingUnderEightBytesPasses() {
        for (n in 1..7) assertTrue("$n zero bytes", io { VideoFiles.boxesIntact(file("a$n.mp4", cat(ftyp(), moov, mdat, ByteArray(n)))) })
    }
    @Test fun trailingZeroTerminatorBeforeMoovStillNeedsBoxes() =
        assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), mdat, ByteArray(4)))) })
    @Test fun truncatedMdatWithZeroTailStillRejected() {
        val m = mdat
        assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), moov, m.copyOf(m.size - 10), ByteArray(3)))) })
    }
    @Test fun sizeSmallerThanHeaderRejected() =
        assertFalse(io { VideoFiles.boxesIntact(file("a.mp4", cat(ftyp(), u32(4) + "free".toByteArray(), moov, mdat))) })

    @Test fun installRejectsTruncatedWithUnreadableMessage() {
        val m = mdat
        val cut = file("cut.mp4", cat(ftyp(), moov, m.copyOf(m.size - 10)))
        var probed = false
        val r = io { VideoFiles.install(app, cut, VideoProbe { probed = true; info() }, allDecoders) }
        assertEquals("This video can't be read.", r.exceptionOrNull().reasonText)
        assertFalse(probed)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    private fun stored(vararg names: String) = names.toList().sorted()
    private fun storedNow() = io { filesDir.list()!!.filter { it.startsWith("wallpaper") }.sorted() }

    @Test fun reconcileClearsMissingWallpaper() {
        val p = io { Prefs.load(app) }
        p.setWallpaper(File(filesDir, "wallpaper.mp4").path, isVideo = true)
        p.videoDisabled = true
        io { File(filesDir, "wallpaper").writeText("orphan photo") }
        io { WallpaperFiles.reconcile(app, p) }
        assertNull(p.wallpaperPath)
        assertFalse(p.wallpaperIsVideo)
        assertFalse(p.videoDisabled)
        assertEquals(stored(), storedNow())
    }

    @Test fun reconcileDeletesOrphanOtherKind() {
        val p = io { Prefs.load(app) }
        io {
            File(filesDir, "wallpaper").writeText("photo")
            File(filesDir, "wallpaper.mp4").writeText("video")
        }
        p.setWallpaper(File(filesDir, "wallpaper.mp4").path, isVideo = true)
        io { WallpaperFiles.reconcile(app, p) }
        assertEquals(stored("wallpaper.mp4"), storedNow())
        assertEquals(File(filesDir, "wallpaper.mp4").path, p.wallpaperPath)

        io { File(filesDir, "wallpaper.mp4").writeText("video again") }
        io { File(filesDir, "wallpaper").writeText("photo") }
        p.setWallpaper(File(filesDir, "wallpaper").path, isVideo = false)
        io { WallpaperFiles.reconcile(app, p) }
        assertEquals(stored("wallpaper"), storedNow())

        p.setWallpaper(null, isVideo = false) // default, both files left behind
        io { File(filesDir, "wallpaper.mp4").writeText("video") }
        io { WallpaperFiles.reconcile(app, p) }
        assertEquals(stored(), storedNow())
    }

    @Test fun reconcileDeletesStaleTemps() {
        val p = io { Prefs.load(app) }
        io {
            File(filesDir, "wallpaper.123.tmp").writeText("x")
            File(filesDir, "wallpaper.mp4.456.tmp").writeText("x")
        }
        io { WallpaperFiles.reconcile(app, p) }
        assertEquals(stored(), storedNow())
    }

    @Test fun reconcileKeepsConsistentState() {
        val p = io { Prefs.load(app) }
        io { File(filesDir, "wallpaper").writeText("photo") }
        p.setWallpaper(File(filesDir, "wallpaper").path, isVideo = false)
        val v = Prefs.version
        io { WallpaperFiles.reconcile(app, p) }
        assertEquals(stored("wallpaper"), storedNow())
        assertEquals(File(filesDir, "wallpaper").path, p.wallpaperPath)
        assertEquals("no prefs change", v, Prefs.version)
    }

    @Test fun reconcileStandsDownAfterAnInstallInThisProcess() {
        val p = io { Prefs.load(app) }
        p.setWallpaper(File(filesDir, "wallpaper").path, isVideo = false)
        // A video install finished but its prefs write has not happened yet.
        io { VideoFiles.install(app, mp4("clip.mp4"), probeOf(info()), allDecoders) }.getOrThrow()
        io { WallpaperFiles.reconcile(app, p) }
        assertEquals(stored("wallpaper.mp4"), storedNow())
        assertEquals(File(filesDir, "wallpaper").path, p.wallpaperPath)
    }

    @Test fun startupReconcileRunsOffMainAfterPrefsLoad() {
        val p = io { Prefs.load(app) }
        p.setWallpaper(File(filesDir, "wallpaper").path, isVideo = false) // file never written
        WallpaperFiles.startupReconcileEnabled = true
        WallpaperFiles.scheduleStartupReconcile(app)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNull(p.wallpaperPath)
    }

    @Test fun systemProbeReturnsNullForUnreadableFile() {
        val junk = mp4("junk.mp4")
        assertNull(io { SystemVideoProbe.probe(junk) })
        assertNull(io { SystemVideoProbe.probe(File(tmp.root, "missing.mp4")) })
    }
}
