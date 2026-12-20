package app.songhome.launcher.settings

import app.songhome.launcher.Mp4Fixtures
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.Verdict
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Last choice wins, and wallpaper work never blocks anything else. These tests use the REAL executors (the
 * wallpaper thread, the shared pool, the switch thread) and a probe that blocks, to stand in for a slow USB copy.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperChoiceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val filesDir: File by lazy { io { app.filesDir } }
    private val entered = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val probeCalls = java.util.concurrent.atomic.AtomicInteger()
    private val result = AtomicReference<Result<File>>()

    @Before fun setUp() {
        TestSupport.reset() // real executors
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            File(filesDir, WallpaperFiles.STORED_NAME).delete()
            File(filesDir, VideoFiles.STORED_NAME).delete()
            filesDir.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
            Prefs.load(app).firstRunDone = true
        }
        HomeSwitch.enableOurHome(app)
    }

    @After fun tearDown() {
        release.countDown()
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

    private fun mp4(name: String) = io {
        File(tmp.root, name).apply {
            writeBytes(Mp4Fixtures.intact())
        }
    }

    /** Blocks on its [blockOnCall]th call until [release]; that call is the stand-in for "a slow copy is in progress". */
    private fun blockingProbe(blockOnCall: Int) = VideoProbe {
        if (probeCalls.incrementAndGet() == blockOnCall) {
            entered.countDown()
            release.await(15, TimeUnit.SECONDS)
        }
        VideoInfo(1280, 720, 5000, 30f, "video/avc", it.length())
    }

    private val allDecoders = DecoderSupport { _, _, _, _ -> true }

    /** Starts a video install the way the picker does and waits until it is blocked inside the probe. */
    private fun startBlockedInstall(blockOnCall: Int = 1): Int {
        val src = mp4("clip.mp4")
        val choice = WallpaperFiles.newChoice()
        val probe = blockingProbe(blockOnCall)
        WallpaperFiles.run { result.set(VideoFiles.install(app, src, probe, allDecoders, choice)) }
        assertTrue("install should be blocked in the probe", entered.await(10, TimeUnit.SECONDS))
        return choice
    }

    private fun finishInstall() {
        release.countDown()
        drainWallpaperThread()
    }

    private fun drainWallpaperThread() {
        val done = CountDownLatch(1)
        WallpaperFiles.run { done.countDown() }
        assertTrue("wallpaper thread should drain", done.await(10, TimeUnit.SECONDS))
        TestSupport.idleMain()
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun click(a: android.app.Activity, label: String) {
        texts(a.window.decorView).first { it.text.toString() == label }.performClick()
        TestSupport.idleMain()
    }

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) { Thread.sleep(10); TestSupport.idleMain() }
        assertTrue(what, cond())
    }

    private fun openSettings(): SettingsActivity {
        val c = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java).setup())
        TestSupport.idleMain()
        return c.get()
    }

    @Test fun defaultDuringBlockedInstallWinsAndLateInstallDoesNotSetTheVideo() {
        startBlockedInstall()
        val a = openSettings()
        click(a, "Default wallpaper")
        val p = Prefs.get(app)!!
        assertNull(p.wallpaperPath)
        assertFalse(p.wallpaperIsVideo)
        finishInstall()
        assertTrue(result.get().exceptionOrNull() is WallpaperCancelledException)
        assertNull("the late install must not set the wallpaper", p.wallpaperPath)
        assertFalse(p.wallpaperIsVideo)
        assertFalse(File(filesDir, VideoFiles.STORED_NAME).exists())
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.endsWith(".tmp") })
    }

    @Test fun aNewerPickSupersedesAnOlderInstall() {
        startBlockedInstall()
        WallpaperFiles.newChoice() // a second pick started
        finishInstall()
        assertTrue(result.get().exceptionOrNull() is WallpaperCancelledException)
        assertNull(Prefs.get(app)!!.wallpaperPath)
    }

    @Test fun theLastInstallCommitsAndRecordsItselfInPrefs() {
        startBlockedInstall()
        finishInstall()
        val stored = result.get().getOrThrow()
        assertEquals(File(filesDir, VideoFiles.STORED_NAME).path, stored.path)
        assertTrue(stored.isFile)
        val p = Prefs.get(app)!!
        assertEquals(stored.path, p.wallpaperPath)
        assertTrue(p.wallpaperIsVideo)
    }

    @Test fun useBydStillRunsWhileAnInstallIsBlockedAndThePoolIsBusy() {
        startBlockedInstall()
        // Both shared-pool threads are busy too: Use BYD must not need either of them.
        val hold = CountDownLatch(1)
        repeat(2) { Background.run { hold.await(15, TimeUnit.SECONDS) } }
        val a = openSettings()
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        click(a, "Use BYD home screen")
        try {
            waitUntil("alias disabled") {
                app.packageManager.getComponentEnabledSetting(ComponentName(app, "app.songhome.launcher.HomeAlias")) ==
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        } finally {
            hold.countDown()
            finishInstall()
        }
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun backCancelsAnInstallInProgress() {
        val src = mp4("clip.mp4")
        val storage = File(tmp.root, "storage").apply { mkdirs() }
        File(storage, "ABCD-1234").mkdirs()
        src.copyTo(File(storage, "ABCD-1234/clip.mp4"))
        WallpaperFiles.factory = { WallpaperFiles(storage, File(tmp.root, "Pictures")) }
        VideoFiles.defaultProbe = blockingProbe(1)
        VideoFiles.defaultDecoders = allDecoders
        val c = TestSupport.track(Robolectric.buildActivity(WallpaperPickerActivity::class.java).setup())
        waitUntil("list shown") { c.get().adapter.count == 5 }
        val a = c.get()
        a.list.performItemClick(a.adapter.getView(4, null, a.list), 4, 4)
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        assertTrue(texts(a.window.decorView).any { it.text == "Checking video…" })
        // Back: the picker finishes and is destroyed while the install is still running.
        a.finish()
        c.pause().stop().destroy()
        finishInstall()
        assertFalse(File(filesDir, VideoFiles.STORED_NAME).exists())
        val p = Prefs.get(app)!!
        assertNull(p.wallpaperPath)
        assertFalse(p.wallpaperIsVideo)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.endsWith(".tmp") })
    }

    @Test fun staleTempSweepDuringAnInstallLeavesTheActiveTemp() {
        // Block on the SECOND probe call: the temp copy exists by then.
        startBlockedInstall(blockOnCall = 2)
        val temps = filesDir.listFiles { f -> f.name.startsWith("wallpaper.mp4.") && f.name.endsWith(".tmp") }!!
        assertEquals(1, temps.size)
        val stale = io { File(filesDir, "wallpaper.zzzz.tmp").apply { writeText("old") } }
        io { WallpaperFiles.reconcile(app, Prefs.get(app)!!) } // sweeps stale temps
        io { synchronized(WallpaperFiles.installLock) { WallpaperFiles.deleteStaleTemps(filesDir) } }
        assertTrue("the active temp must survive the sweep", temps[0].exists())
        assertFalse("a real stale temp is still removed", stale.exists())
        finishInstall()
        assertTrue(result.get().isSuccess)
        assertTrue(File(filesDir, VideoFiles.STORED_NAME).isFile)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.endsWith(".tmp") })
    }

    @Test fun homeLoadsItsLayoutWhileAnInstallIsBlocked() {
        startBlockedInstall()
        NowPlaying.factory = { FakeMediaSource() }
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { Thread(it).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "rescue")) }
        LayoutSaves.resetForTest()
        io { File(filesDir, "layouts").deleteRecursively() }
        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        val grid = c.get().findViewById<CardGridView>(R.id.card_area)
        try {
            waitUntil("cards loaded") { grid.childCount == DefaultLayouts.forOrientation(Orientation.LANDSCAPE).cards.size }
        } finally {
            finishInstall()
        }
    }

    @Test fun mainThreadNeverWaitsForACommitInProgress() {
        val inHook = CountDownLatch(1)
        val go = CountDownLatch(1)
        WallpaperFiles.commitHook = { inHook.countDown(); go.await(15, TimeUnit.SECONDS) } // "blocked mid-rename"
        val src = mp4("clip.mp4")
        val choice = WallpaperFiles.newChoice()
        val probe = blockingProbe(0) // never blocks
        WallpaperFiles.run { result.set(VideoFiles.install(app, src, probe, allDecoders, choice)) }
        assertTrue(inHook.await(10, TimeUnit.SECONDS))
        val prefs = Prefs.get(app)!!
        val t0 = System.nanoTime()
        WallpaperFiles.newChoice()
        WallpaperFiles.chooseDefault(app, prefs) // this test thread is the main thread
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("main must not wait for the commit ($ms ms)", ms < 2000)
        go.countDown()
        drainWallpaperThread()
        assertTrue(result.get().isSuccess) // it had passed its check before the bump
        assertNull(prefs.wallpaperPath) // the queued Default step undoes it
        assertFalse(prefs.wallpaperIsVideo)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.startsWith("wallpaper") })
    }

    @Test fun backStillCancelsAfterThePickerIsRecreated() {
        val src = mp4("clip.mp4")
        val storage = File(tmp.root, "storage").apply { mkdirs() }
        File(storage, "ABCD-1234").mkdirs()
        src.copyTo(File(storage, "ABCD-1234/clip.mp4"))
        WallpaperFiles.factory = { WallpaperFiles(storage, File(tmp.root, "Pictures")) }
        VideoFiles.defaultProbe = blockingProbe(1)
        VideoFiles.defaultDecoders = allDecoders
        val c = TestSupport.track(Robolectric.buildActivity(WallpaperPickerActivity::class.java).setup())
        waitUntil("list shown") { c.get().adapter.count == 5 }
        val first = c.get()
        first.list.performItemClick(first.adapter.getView(4, null, first.list), 4, 4)
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        c.recreate() // rotation: a new instance, the install keeps running
        val second = c.get()
        assertNotSame(first, second)
        second.finish() // Back in the new instance
        c.pause().stop().destroy()
        finishInstall()
        assertFalse(File(filesDir, VideoFiles.STORED_NAME).exists())
        assertNull(Prefs.get(app)!!.wallpaperPath)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.endsWith(".tmp") })
    }

    private fun png(name: String): File = io {
        File(tmp.root, name).apply {
            val b = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
            outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun sceneChoiceSupersedesInstallInFlight() {
        startBlockedInstall()
        val prefs = Prefs.get(app)!!
        WallpaperFiles.chooseScene(app, prefs, "stars")
        finishInstall()
        assertTrue(result.get().exceptionOrNull() is WallpaperCancelledException)
        assertEquals("scene:stars", prefs.wallpaperMode)
        assertNull(prefs.wallpaperPath)
        assertFalse(File(filesDir, VideoFiles.STORED_NAME).exists())
        assertFalse(File(filesDir, WallpaperFiles.STORED_NAME).exists())
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.endsWith(".tmp") })
    }

    @Test fun sceneChoiceDeletesStoredFiles() {
        val prefs = Prefs.get(app)!!
        io { WallpaperFiles.install(app, png("a.png"), WallpaperFiles.newChoice()) }
        assertTrue(File(filesDir, WallpaperFiles.STORED_NAME).isFile)
        WallpaperFiles.chooseScene(app, prefs, "aurora")
        drainWallpaperThread()
        assertFalse(File(filesDir, WallpaperFiles.STORED_NAME).exists())
        assertEquals("scene:aurora", prefs.wallpaperMode)
        assertNull(prefs.wallpaperPath)
    }

    @Test fun pictureAfterSceneClearsMode() {
        val prefs = Prefs.get(app)!!
        WallpaperFiles.chooseScene(app, prefs, "gradient")
        drainWallpaperThread()
        assertEquals("scene:gradient", prefs.wallpaperMode)
        io { WallpaperFiles.install(app, png("b.png"), WallpaperFiles.newChoice()) }
        assertEquals("", prefs.wallpaperMode)
        assertNotNull(prefs.wallpaperPath)
    }

    // ---- v0.5 task 6: slideshow and night picture files ----

    private fun slides(n: Int) = io {
        File(filesDir, "slideshow").apply { mkdirs() }.also { d -> repeat(n) { File(d, "slide-%02d.jpg".format(it)).writeText("x$it") } }
    }

    private fun reconcile() = io { WallpaperFiles.reconcile(app, Prefs.get(app)!!) }

    @Test fun reconcileKeepsNightAndSlideshow() {
        val prefs = Prefs.get(app)!!
        val d = slides(3)
        val night = io { File(filesDir, "wallpaper.night").apply { writeText("n") } }
        prefs.setWallpaperMode("slideshow")
        prefs.setNightWallpaper(night.path)
        reconcile()
        assertEquals(3, d.listFiles()!!.size)
        assertTrue(night.isFile)
        assertEquals("slideshow", prefs.wallpaperMode)
        assertEquals(night.path, prefs.nightWallpaperPath)
    }

    @Test fun reconcileDropsUnreferencedSlideshowAndNight() {
        val prefs = Prefs.get(app)!!
        val d = slides(3)
        val night = io { File(filesDir, "wallpaper.night").apply { writeText("n") } }
        prefs.setWallpaperMode("scene:stars")
        reconcile()
        assertFalse(d.exists())
        assertFalse(night.exists())
    }

    @Test fun reconcileClearsMissingNightPath() {
        val prefs = Prefs.get(app)!!
        prefs.setNightWallpaper(File(filesDir, "wallpaper.night").path)
        reconcile()
        assertNull(prefs.nightWallpaperPath)
    }

    @Test fun reconcileResetsEmptySlideshowMode() {
        val prefs = Prefs.get(app)!!
        slides(1)
        prefs.setWallpaperMode("slideshow")
        reconcile()
        assertEquals("", prefs.wallpaperMode)
        assertFalse(File(filesDir, "slideshow").exists())
    }

    @Test fun staleSlideshowTempDirsRemoved() {
        val stale = io { File(filesDir, "slideshow.123.tmpdir").apply { mkdirs(); File(this, "slide-00.jpg").writeText("x") } }
        reconcile()
        assertFalse(stale.exists())
    }

    @Test fun nightInstallDoesNotTouchDayWallpaper() {
        val prefs = Prefs.get(app)!!
        io { WallpaperFiles.install(app, png("day.png"), WallpaperFiles.newChoice()) }
        val dayPath = prefs.wallpaperPath
        val dayBytes = File(filesDir, WallpaperFiles.STORED_NAME).readBytes()
        val night = io { WallpaperFiles.installNight(app, png("night.png"), WallpaperFiles.newNightChoice()) }
        assertEquals(File(filesDir, "wallpaper.night"), night)
        assertEquals(night.path, prefs.nightWallpaperPath)
        assertEquals(dayPath, prefs.wallpaperPath)
        assertArrayEquals(dayBytes, File(filesDir, WallpaperFiles.STORED_NAME).readBytes())
        // and a new day choice does not cancel a night install (own counters)
        val c = WallpaperFiles.newNightChoice()
        WallpaperFiles.newChoice()
        io { WallpaperFiles.installNight(app, png("night2.png"), c) }
        assertTrue(File(filesDir, "wallpaper.night").isFile)
        assertEquals(emptyList<String>(), filesDir.list()!!.filter { it.endsWith(".tmp") })
    }

    @Test fun nightInstallRejectsJunkAndSupersededChoice() {
        val prefs = Prefs.get(app)!!
        val junk = io { File(tmp.root, "junk.png").apply { writeText("nope") } }
        assertThrows(Exception::class.java) { io { WallpaperFiles.installNight(app, junk, WallpaperFiles.newNightChoice()) } }
        val stale = WallpaperFiles.newNightChoice()
        WallpaperFiles.newNightChoice()
        assertThrows(WallpaperCancelledException::class.java) { io { WallpaperFiles.installNight(app, png("n.png"), stale) } }
        assertNull(prefs.nightWallpaperPath)
        assertFalse(File(filesDir, "wallpaper.night").exists())
    }

    @Test fun removeNightDeletesFile() {
        val prefs = Prefs.get(app)!!
        io { WallpaperFiles.installNight(app, png("night.png"), WallpaperFiles.newNightChoice()) }
        assertTrue(File(filesDir, "wallpaper.night").isFile)
        WallpaperFiles.removeNight(app, prefs)
        drainWallpaperThread()
        assertNull(prefs.nightWallpaperPath)
        assertFalse(File(filesDir, "wallpaper.night").exists())
    }

    @Test fun sceneChoiceRemovesTheSlideshow() {
        val d = slides(3)
        val prefs = Prefs.get(app)!!
        prefs.setWallpaperMode("slideshow")
        WallpaperFiles.chooseScene(app, prefs, "aurora")
        drainWallpaperThread()
        assertFalse(d.exists())
    }
}
