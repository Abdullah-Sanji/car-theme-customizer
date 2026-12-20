package app.songhome.launcher

import android.app.Application
import android.graphics.SurfaceTexture
import android.os.Looper
import android.os.StrictMode
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.FakePlayer
import app.songhome.launcher.ui.TestSurfaces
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** Home's video wallpaper: gate, lifecycle, failure memory. Fake player, fake executors, no sleeps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeActivityVideoTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val bgQueue = ArrayDeque<() -> Unit>()
    private val verdictQueue = ArrayDeque<() -> Unit>()
    private val players = ArrayList<FakePlayer>()
    private val factoryOnMain = ArrayList<Boolean>()
    private lateinit var video: File
    private val surfaces = TestSurfaces()

    @Before fun setUp() {
        TestSupport.reset()
        Background.executor = Executor { r -> bgQueue.addLast { r.run() } }
        VideoFiles.executor = Background.executor
        NowPlaying.factory = { FakeMediaSource() }
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { verdictQueue.addLast(it) }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        VideoBackgroundView.playerFactory = {
            factoryOnMain.add(Looper.myLooper() == Looper.getMainLooper())
            FakePlayer().also { synchronized(players) { players.add(it) } }
        }
        io { SafetyLog.forContext(app).clear() }
        video = io { File(app.filesDir, VideoFiles.STORED_NAME).apply { writeBytes(ByteArray(64)) } }
    }

    @After fun tearDown() {
        TestSupport.reset()
        surfaces.releaseAll()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        io {
            SafetyLog.forContext(app).clear()
            File(app.filesDir, VideoFiles.STORED_NAME).delete()
        }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    private fun drain(q: ArrayDeque<() -> Unit>) {
        while (q.isNotEmpty()) {
            val t = q.removeFirst()
            Thread { t() }.apply { start(); join() }
            idle()
        }
    }

    /** Layout, prefs and video-thread work (not the verdict). */
    private fun runBackground() { drain(bgQueue); idle() }

    /** The startup verdict, then whatever it set off. */
    private fun runVerdict() { drain(verdictQueue); runBackground() }

    private fun prefsWith(block: (Prefs) -> Unit = {}): Prefs = io {
        app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
        Prefs.load(app).also { it.firstRunDone = true; it.setWallpaper(video.path, isVideo = true); block(it) }
    }

    private fun videoView(a: HomeActivity) = a.findViewById<VideoBackgroundView>(R.id.video_wallpaper)

    /** Robolectric draws no hardware layers: hand the TextureView a surface as the platform would. */
    private fun surface(a: HomeActivity) =
        videoView(a).texture.surfaceTextureListener!!.onSurfaceTextureAvailable(SurfaceTexture(0), 1920, 1080)

    private fun home(): ActivityController<HomeActivity> {
        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).create())
        surface(c.get())
        c.start().resume().visible()
        return c
    }

    private fun livePlayers() = players.filter { !it.released }

    /** The newest player prepares and draws its first frame. */
    private fun firstFrame(): FakePlayer {
        val p = players.last()
        p.callbacks!!.onPrepared()
        runBackground()
        p.callbacks!!.onRenderingStart()
        idle()
        return p
    }

    private fun prefs() = Prefs.get(app)!!

    @Test fun startsOnlyWhenGateAllows() {
        prefsWith()
        val a = home().get()
        runBackground()
        assertEquals(StartupState.PENDING, a.startupState)
        assertTrue("no player while the decision is pending", players.isEmpty())
        runVerdict()
        assertEquals(1, players.size)
        val p = firstFrame()
        assertTrue(p.playing)
        assertTrue(videoView(a).showingVideo)
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
    }

    @Test fun noVideoInSafeMode() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        prefsWith()
        val a = home().get()
        runVerdict()
        advance(10_000)
        runBackground()
        assertTrue(a.safeMode)
        assertTrue(players.isEmpty())
        assertEquals(View.GONE, videoView(a).visibility)
    }

    @Test fun videoNeverStartsWhenGateDeniesThenStopped() {
        prefsWith()
        val c = home()
        runBackground()
        advance(HomeActivity.HEAVY_GATE_TIMEOUT_MS) // denied for now
        assertTrue(players.isEmpty())
        c.pause().stop()
        runVerdict() // NORMAL arrives while hidden
        advance(10_000)
        runBackground()
        assertTrue(players.isEmpty())
    }

    @Test fun lateNormalWhileVisibleStartsVideo() {
        prefsWith()
        home()
        runBackground()
        advance(HomeActivity.HEAVY_GATE_TIMEOUT_MS)
        assertTrue(players.isEmpty())
        runVerdict()
        assertEquals(1, players.size)
    }

    @Test fun releasesOnStopAndReplaysOnStart() {
        // Stop releases the player (fewest resources on the head unit); start plays afresh.
        prefsWith()
        val c = home()
        runVerdict()
        val first = firstFrame()
        c.pause().stop()
        runBackground()
        assertTrue(first.released)
        assertTrue(livePlayers().isEmpty())
        assertEquals(View.GONE, videoView(c.get()).visibility)
        c.start().resume()
        runBackground()
        assertEquals(2, players.size)
        val second = firstFrame()
        assertTrue(second.playing)
        assertTrue(videoView(c.get()).showingVideo)
    }

    @Test fun surfaceLostBeforeStopThenStartPlaysAgain() {
        // Real-device order: the window stop destroys the surface, then onStop, then onStart.
        prefsWith()
        val c = home()
        runVerdict()
        val first = firstFrame()
        videoView(c.get()).texture.surfaceTextureListener!!.onSurfaceTextureDestroyed(SurfaceTexture(0))
        runBackground()
        assertTrue(first.released)
        assertEquals(View.GONE, videoView(c.get()).visibility)
        assertFalse("a lost surface is not a failure", prefs().videoAttemptInFlight)
        assertEquals(0, prefs().videoFailures)
        c.pause().stop()
        runBackground()
        surface(c.get()) // new surface for the next start
        c.start().resume()
        runBackground()
        assertEquals(2, players.size)
        assertTrue(firstFrame().playing)
        assertTrue(videoView(c.get()).showingVideo)
    }

    @Test fun surfaceLostWhileStartedResetsFlagsSoLaterStartPlays() {
        prefsWith()
        val c = home()
        runVerdict()
        firstFrame()
        videoView(c.get()).texture.surfaceTextureListener!!.onSurfaceTextureDestroyed(SurfaceTexture(0))
        runBackground()
        assertFalse(prefs().videoAttemptInFlight)
        surface(c.get())
        c.pause().stop().start().resume()
        runBackground()
        assertEquals(2, players.size)
    }

    @Test fun safeModeThenBannerTapStartsVideoExactlyOnce() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        prefsWith()
        val c = home()
        runVerdict()
        advance(10_000)
        runBackground()
        assertTrue(c.get().safeMode)
        assertTrue(players.isEmpty())
        videoView(c.get()).let { c.get().findViewById<View>(R.id.safe_banner).performClick() }
        runBackground()
        assertEquals(1, players.size)
        assertEquals(1, players.single().calls.count { it == "setDataSource" })
        advance(10_000)
        runBackground()
        assertEquals("a later consider must not start a second player", 1, players.size)
    }

    @Test fun releasesOnDestroy() {
        prefsWith()
        val c = home()
        runVerdict()
        val p = firstFrame()
        c.pause().stop().destroy()
        runBackground()
        assertTrue(p.released)
        assertTrue(livePlayers().isEmpty())
    }

    @Test fun rapidStartStopReleasesCleanly() {
        prefsWith()
        val c = home()
        runVerdict()
        repeat(6) { i ->
            c.pause().stop()
            if (i % 2 == 0) runBackground() // sometimes the video thread catches up, sometimes not
            c.start().resume()
            if (i % 3 == 0) runBackground()
        }
        runBackground()
        assertEquals("at most one live player", 1, livePlayers().size)
        c.pause().stop()
        runBackground()
        assertTrue(livePlayers().isEmpty())
        assertTrue(players.none { it.playing })
        advance(10_000)
        assertEquals("stopping is not a failure", 0, prefs().videoFailures)
        assertFalse(prefs().videoAttemptInFlight)
    }

    @Test fun slowReleaseOnRestartIsNotAFailure() {
        prefsWith()
        val c = home()
        runVerdict()
        firstFrame()
        c.pause().stop() // release queued on the video thread, which is busy (not run yet)
        c.start().resume() // new attempt queued behind it
        advance(VideoBackgroundView.PREPARE_TIMEOUT_MS * 2)
        assertEquals(0, prefs().videoFailures)
        runBackground()
        assertEquals(2, players.size)
        assertTrue(players[0].released)
        firstFrame()
        assertEquals(0, prefs().videoFailures)
    }

    @Test fun playerErrorFallsBackToPlainBackground() {
        prefsWith()
        val a = home().get()
        runVerdict()
        val p = firstFrame()
        p.callbacks!!.onError(100, 0)
        runBackground()
        assertTrue(p.released)
        assertEquals(View.GONE, videoView(a).visibility)
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
        assertEquals(1, prefs().videoFailures)
        assertFalse(prefs().videoAttemptInFlight)
        assertFalse(prefs().videoDisabled)
        assertFalse(a.isFinishing)
        assertEquals(3, a.findViewById<CardGridView>(R.id.card_area).childCount)
    }

    @Test fun prepareTimeoutAfter5sFallsBack() {
        prefsWith()
        val a = home().get()
        runVerdict()
        // Robolectric's clock may tick a few ms while the activity settles: check the 5 s mark with a margin.
        advance(VideoBackgroundView.PREPARE_TIMEOUT_MS - 100)
        assertEquals(0, prefs().videoFailures)
        assertTrue(prefs().videoAttemptInFlight)
        advance(200)
        runBackground()
        assertEquals(1, prefs().videoFailures)
        assertFalse(prefs().videoAttemptInFlight)
        assertTrue(players.single().released)
        assertEquals(View.GONE, videoView(a).visibility)
    }

    @Test fun twoFailuresDisableVideoAndSettingsShowsMessage() {
        prefsWith()
        val c = home()
        runVerdict()
        players.last().callbacks!!.onError(1, 0)
        runBackground()
        assertFalse(prefs().videoDisabled)
        c.pause().stop()
        c.start().resume()
        runBackground()
        assertEquals(2, players.size)
        players.last().callbacks!!.onError(1, 0)
        runBackground()
        assertEquals(2, prefs().videoFailures)
        assertTrue(prefs().videoDisabled)
        c.pause().stop()
        c.start().resume()
        runBackground()
        assertEquals("no attempt while disabled", 2, players.size)

        val s = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java)).setup()
        runBackground()
        assertTrue(texts(s.get().window.decorView).contains("Video couldn't be played — choose another wallpaper"))
    }

    @Test fun threeSecondsPlayingResetsFailures() {
        prefsWith { it.videoFailures = 1 }
        home()
        runVerdict()
        assertTrue(prefs().videoAttemptInFlight)
        firstFrame()
        advance(2_999)
        assertEquals(1, prefs().videoFailures)
        assertTrue(prefs().videoAttemptInFlight)
        advance(1)
        assertEquals(0, prefs().videoFailures)
        assertFalse(prefs().videoAttemptInFlight)
    }

    @Test fun inFlightFromDeadProcessCountsAsFailure() {
        prefsWith { it.videoFailures = 1; it.videoAttemptInFlight = true }
        val a = home().get()
        runVerdict()
        assertEquals(2, prefs().videoFailures)
        assertTrue(prefs().videoDisabled)
        assertTrue(players.isEmpty())
        assertEquals(View.GONE, videoView(a).visibility)
    }

    @Test fun inFlightFromDeadProcessOnceThenTries() {
        prefsWith { it.videoAttemptInFlight = true }
        val c = home()
        runVerdict()
        assertEquals(1, prefs().videoFailures)
        assertEquals("one failure is not enough to give up", 1, players.size)
        // Rotation / restart in the same process does not count it again.
        c.pause().stop()
        c.start().resume()
        runBackground()
        assertEquals(1, prefs().videoFailures)
    }

    // ---- deaths during playback ---------------------------------------------------------------------

    private fun flagFile() = app.getSharedPreferences(Prefs.FLAG_NAME, 0)

    /**
     * Simulates the process dying with the activity still running: the flag file keeps what it holds now,
     * the in-memory state (Prefs cache, once-per-process guard) is gone, and a fresh Prefs reads the files.
     */
    private fun dieNow(c: ActivityController<HomeActivity>): Long {
        val (inFlight, onScreen) = io {
            flagFile().getBoolean("videoAttemptInFlight", false) to flagFile().getBoolean("videoOnScreen", false)
        }
        val since = io { flagFile().getLong("videoOnScreenSince", 0L) }
        c.destroy() // tidies the Robolectric activity; its clean-up writes are undone just below
        Prefs.resetForTest()
        Prefs.flagExecutor = Executor { r -> Thread(r).apply { start(); join() } }
        HomeActivity.resetForTest()
        io {
            flagFile().edit().putBoolean("videoAttemptInFlight", inFlight).putBoolean("videoOnScreen", onScreen)
                .apply { if (onScreen) putLong("videoOnScreenSince", since) }.commit()
        }
        players.clear()
        bgQueue.clear()
        return since
    }

    /** What the guard / crash handler would have recorded. */
    private fun logEvent(kind: EventKind, atMillis: Long) {
        io { SafetyLog.forContext(app).record(SafetyEvent(kind, atMillis)) }
    }

    /** A death while the video was on screen, with the safety log recording [kind] at the time of death. */
    private fun dieNow(c: ActivityController<HomeActivity>, kind: EventKind) {
        val since = dieNow(c)
        logEvent(kind, since + 500)
    }

    /** One run of Home that plays to the first frame and then dies. */
    private fun playThenDie(kind: EventKind = EventKind.FREEZE) {
        val c = home()
        runVerdict()
        firstFrame()
        assertTrue(io { flagFile().getBoolean("videoOnScreen", false) })
        dieNow(c, kind)
    }

    @Test fun deathDuringPlaybackCountsOneDeath() {
        prefsWith()
        playThenDie()
        home()
        runVerdict()
        assertEquals(1, prefs().videoDeaths)
        assertEquals(0, prefs().videoFailures)
        assertFalse(prefs().videoDisabled)
        assertFalse(prefs().videoOnScreen)
        assertEquals("one death is not enough to give up", 1, players.size)
    }

    @Test fun twoDeathsDisableVideo() {
        prefsWith()
        playThenDie()
        val c = home()
        runVerdict()
        assertEquals(1, prefs().videoDeaths)
        firstFrame()
        dieNow(c, EventKind.CRASH)
        home()
        runVerdict()
        assertEquals(2, prefs().videoDeaths)
        assertTrue(prefs().videoDisabled)
        assertTrue("no attempt once disabled", players.isEmpty())

        val s = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java)).setup()
        runBackground()
        assertTrue(texts(s.get().window.decorView).contains("Video couldn't be played — choose another wallpaper"))
    }

    @Test fun successAfterThreeSecondsDoesNotResetDeaths() {
        prefsWith { it.videoDeaths = 1; it.videoFailures = 1 }
        home()
        runVerdict()
        firstFrame()
        advance(VideoBackgroundView.PREPARE_TIMEOUT_MS) // longer than the 3 s success mark
        assertEquals(0, prefs().videoFailures)
        assertEquals(1, prefs().videoDeaths)
        assertTrue("still on screen", prefs().videoOnScreen)
    }

    @Test fun backgroundKillAfterStopIsNotADeath() {
        prefsWith()
        val c = home()
        runVerdict()
        firstFrame()
        c.pause().stop()
        runBackground()
        assertFalse(prefs().videoOnScreen)
        dieNow(c)
        home()
        runVerdict()
        assertEquals(0, prefs().videoDeaths)
        assertEquals(0, prefs().videoFailures)
    }

    @Test fun deathBeforeFirstFrameCountsOnlyAsStartFailure() {
        prefsWith()
        val c = home()
        runVerdict()
        assertEquals(1, players.size) // play() was called, no first frame yet
        assertTrue(prefs().videoAttemptInFlight)
        assertFalse(prefs().videoOnScreen)
        dieNow(c)
        home()
        runVerdict()
        assertEquals(1, prefs().videoFailures)
        assertEquals(0, prefs().videoDeaths)
    }

    @Test fun deathBetweenFirstFrameAndThreeSecondsCountsOnlyDeath() {
        prefsWith()
        val c = home()
        runVerdict()
        firstFrame()
        advance(1_000)
        assertTrue(prefs().videoAttemptInFlight)
        assertTrue(prefs().videoOnScreen)
        dieNow(c, EventKind.FREEZE)
        home()
        runVerdict()
        assertEquals(1, prefs().videoDeaths)
        assertEquals(0, prefs().videoFailures)
        assertFalse("the new run has not shown a frame yet", prefs().videoOnScreen)
        assertEquals("one death is not enough to give up", 1, players.size)
    }

    @Test fun surfaceLossAndHandledFailureClearOnScreen() {
        prefsWith()
        val c = home()
        runVerdict()
        firstFrame()
        assertTrue(prefs().videoOnScreen)
        videoView(c.get()).texture.surfaceTextureListener!!.onSurfaceTextureDestroyed(SurfaceTexture(0))
        runBackground()
        assertFalse(prefs().videoOnScreen)
        surface(c.get())
        c.pause().stop().start().resume()
        runBackground()
        firstFrame()
        assertTrue(prefs().videoOnScreen)
        players.last().callbacks!!.onError(1, 0)
        runBackground()
        assertFalse(prefs().videoOnScreen)
        assertEquals(1, prefs().videoFailures)
    }

    @Test fun newPickResetsDeaths() {
        prefsWith { it.videoDeaths = 2; it.videoDisabled = true; it.videoOnScreen = true }
        io { prefs().setWallpaper(video.path, true) }
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
        assertFalse(prefs().videoDisabled)
    }

    @Test fun upgradeFromV02HasNoDeath() {
        prefsWith()
        io { flagFile().edit().clear().commit() } // a v0.2 flag file has no videoOnScreen key
        Prefs.resetForTest()
        Prefs.flagExecutor = Executor { r -> Thread(r).apply { start(); join() } }
        home()
        runVerdict()
        assertEquals(0, prefs().videoDeaths)
        assertEquals(1, players.size)
        assertTrue(firstFrame().playing)
    }

    // ---- a stale mark counts only with a recorded freeze or crash ----------------------------------

    private fun playThenDieWithoutLog(): Long {
        val c = home()
        runVerdict()
        firstFrame()
        return dieNow(c)
    }

    private fun restartAndCheck() {
        home()
        runVerdict()
        advance(HomeActivity.DEATH_RECHECK_MS) // a first read that finds nothing is repeated once
        runBackground()
    }

    @Test fun staleMarkWithFreezeEventCountsDeath() {
        prefsWith()
        playThenDie(EventKind.FREEZE)
        restartAndCheck()
        assertEquals(1, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun staleMarkWithCrashEventCountsDeath() {
        prefsWith()
        playThenDie(EventKind.CRASH)
        restartAndCheck()
        assertEquals(1, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun staleMarkWithoutSafetyEventIsNotADeath() { // car power-off, suspend, adb reinstall, low-memory kill
        prefsWith()
        playThenDieWithoutLog()
        restartAndCheck()
        assertEquals(0, prefs().videoDeaths)
        assertEquals(0, prefs().videoFailures)
        assertFalse("cleared silently", prefs().videoOnScreen)
        assertEquals("the video plays again", 1, players.size)
    }

    @Test fun staleMarkWithOnlyOlderSafetyEventIsNotADeath() {
        prefsWith()
        val since = playThenDieWithoutLog()
        logEvent(EventKind.FREEZE, since - 60_000) // an old freeze from an earlier run
        restartAndCheck()
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun eventJustBeforeTheMarkWithinSlackCounts() {
        prefsWith()
        val since = playThenDieWithoutLog()
        logEvent(EventKind.CRASH, since - 1_000)
        restartAndCheck()
        assertEquals(1, prefs().videoDeaths)
    }

    @Test fun markFromV03DevWithoutTimeIsNotCounted() {
        prefsWith()
        io { flagFile().edit().putBoolean("videoOnScreen", true).remove("videoOnScreenSince").commit() }
        Prefs.resetForTest()
        Prefs.flagExecutor = Executor { r -> Thread(r).apply { start(); join() } }
        logEvent(EventKind.FREEZE, System.currentTimeMillis())
        restartAndCheck()
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun twoRealFreezesDuringPlaybackDisable() {
        prefsWith()
        playThenDie(EventKind.FREEZE)
        val c = home()
        runVerdict()
        assertEquals(1, prefs().videoDeaths)
        firstFrame()
        dieNow(c, EventKind.FREEZE)
        restartAndCheck()
        assertEquals(2, prefs().videoDeaths)
        assertTrue(prefs().videoDisabled)
    }

    @Test fun twoPowerOffsDoNotDisable() {
        prefsWith()
        repeat(2) {
            val c = home()
            runVerdict()
            advance(HomeActivity.DEATH_RECHECK_MS)
            runBackground()
            firstFrame()
            dieNow(c)
        }
        restartAndCheck()
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoDisabled)
    }

    /** Not a StrictMode proof (Robolectric does not hook file IO): the read is queued for a background thread. */
    @Test fun startupDeathCheckRunsOffTheMainThread() {
        prefsWith()
        playThenDie(EventKind.FREEZE)
        home()
        assertTrue("created and started on main: nothing decided or played yet", players.isEmpty())
        assertTrue("the safety-log read is queued for a background thread", bgQueue.isNotEmpty())
        runBackground() // runs the queue on real non-main threads
        assertEquals(1, prefs().videoDeaths)
        runVerdict()
        assertEquals(1, players.size)
    }

    @Test fun freezeLoggedAfterFirstReadStillCountsDeath() {
        prefsWith()
        val since = playThenDieWithoutLog()
        home()
        runVerdict() // first read: the guard has not recorded yet
        assertEquals(0, prefs().videoDeaths)
        assertTrue("mark kept for the recheck", prefs().videoOnScreen)
        assertTrue("no video before the decision", players.isEmpty())
        logEvent(EventKind.FREEZE, since + 500)
        advance(HomeActivity.DEATH_RECHECK_MS)
        runBackground()
        assertEquals(1, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
        assertEquals(1, players.size)
    }

    @Test fun wallpaperChangeDuringRecheckDoesNotChargeNewWallpaper() {
        prefsWith()
        val since = playThenDieWithoutLog()
        home()
        runVerdict() // first read finds nothing; the recheck is pending
        io { prefs().setWallpaper(video.path, true) } // Settings: a new wallpaper clears the mark and the deaths
        logEvent(EventKind.FREEZE, since + 500)
        advance(HomeActivity.DEATH_RECHECK_MS)
        runBackground()
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoDisabled)
    }

    @Test fun powerOffStartsVideoAfterRecheck() {
        prefsWith()
        playThenDieWithoutLog()
        home()
        runVerdict()
        advance(HomeActivity.DEATH_RECHECK_MS - 100)
        runBackground()
        assertTrue("still waiting", players.isEmpty())
        advance(100)
        runBackground()
        assertEquals(1, players.size)
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun noDoubleCountWhenInstanceRecreatedDuringRecheck() {
        prefsWith()
        val since = playThenDieWithoutLog()
        val c = home()
        runVerdict()
        c.pause().stop().destroy()
        logEvent(EventKind.FREEZE, since + 500)
        home() // a second instance while the recheck is pending: it must neither re-check nor start early
        runVerdict()
        assertTrue(players.isEmpty())
        advance(HomeActivity.DEATH_RECHECK_MS)
        runBackground()
        assertEquals(1, prefs().videoDeaths)
        assertEquals("the new instance plays after the decision", 1, players.size)
    }

    @Test fun futureDatedEventDoesNotCount() {
        prefsWith()
        val since = playThenDieWithoutLog()
        logEvent(EventKind.FREEZE, since + 3_600_000L)
        restartAndCheck()
        assertEquals(0, prefs().videoDeaths)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun surfaceModeSurfaceLossBeforeStopIsNotADeath() {
        prefsWith { it.smootherVideo = true }
        val c = home()
        val v = videoView(c.get())
        runVerdict()
        val holder = surfaces.create(v.surfaceView!!)
        runBackground()
        firstFrame()
        assertTrue(prefs().videoOnScreen)
        // Android 10 destroys the SurfaceView's surface before onStop on every leave.
        surfaces.destroy(v.surfaceView!!, holder)
        runBackground()
        assertFalse("cleared by the surface loss itself", prefs().videoOnScreen)
        c.pause().stop()
        runBackground()
        dieNow(c, EventKind.FREEZE) // even with a freeze logged, nothing was on screen
        restartAndCheck()
        assertEquals(0, prefs().videoDeaths)
        assertEquals(0, prefs().videoFailures)
    }

    @Test fun hideShrinksTheSurfaceViewBackToOneByOne() {
        prefsWith { it.smootherVideo = true }
        val c = home()
        val v = videoView(c.get())
        runVerdict()
        surfaces.create(v.surfaceView!!)
        runBackground()
        firstFrame()
        val sv = v.surfaceView!!
        assertTrue("full size while playing", sv.width > 1)
        players.last().callbacks!!.onError(1, 0) // a handled failure: Home stays up, the video view hides
        runBackground()
        assertEquals(View.GONE, v.visibility)
        assertEquals(1, sv.layoutParams.width)
        assertEquals(1, sv.layoutParams.height)
        assertTrue("the layer itself is shrunk too: ${sv.width}x${sv.height}", sv.width <= 1 && sv.height <= 1)
    }

    @Test fun missingStoredVideoFallsBack() {
        prefsWith()
        io { video.delete() }
        val a = home().get()
        runVerdict()
        assertTrue(players.isEmpty())
        assertEquals(1, prefs().videoFailures)
        assertFalse(prefs().videoAttemptInFlight)
        assertEquals(View.GONE, videoView(a).visibility)
        assertFalse(a.isFinishing)
    }

    @Test fun noMainThreadIoOnVideoStart() {
        prefsWith()
        val violations = java.util.concurrent.CopyOnWriteArrayList<android.os.strictmode.Violation>()
        val old = StrictMode.getThreadPolicy()
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectAll()
                .penaltyListener({ it.run() }) { violations.add(it) }.build()
        )
        val p: FakePlayer
        try {
            val c = home()
            runVerdict()
            p = firstFrame()
            c.pause().stop()
            runBackground()
        } finally {
            StrictMode.setThreadPolicy(old)
        }
        assertEquals(listOf(false), factoryOnMain)
        assertTrue("player calls on main: ${p.mainThreadCalls}", p.mainThreadCalls.isEmpty())
        assertTrue(p.calls.containsAll(listOf("setDataSource", "prepareAsync", "start", "release")))
        assertEquals(emptyList<Any>(), violations)
    }

    @Test fun wallpaperChangeReleasesPlayer() {
        prefsWith()
        val c = home()
        runVerdict()
        val p = firstFrame()
        val before = c.get()
        val photo = io { File(tmp.root, "photo.png").apply { writeBytes(ByteArray(10)) } }
        prefs().setWallpaper(photo.path, isVideo = false) // Settings
        c.pause().stop()
        c.start() // the stale instance must not start the old video
        runBackground()
        assertEquals(1, players.size)
        c.resume() // recreates with the new wallpaper
        runBackground()
        assertTrue(before.isDestroyed || before.isFinishing)
        assertTrue(p.released)
        assertTrue(livePlayers().isEmpty())
        assertEquals(1, players.size)
    }

    @Test fun photoWallpaperUnaffected() {
        val pic = io {
            File(tmp.root, "wp.png").also { f ->
                val b = android.graphics.Bitmap.createBitmap(64, 32, android.graphics.Bitmap.Config.ARGB_8888)
                b.eraseColor(0xFF336699.toInt())
                f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        prefsWith { it.setWallpaper(pic.path, isVideo = false) }
        val a = home().get()
        runVerdict()
        advance(10_000)
        runBackground()
        assertTrue(players.isEmpty())
        assertEquals(View.VISIBLE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
        assertEquals(View.GONE, videoView(a).visibility)
    }

    // ---- "Smoother video" (SurfaceView) ------------------------------------------------------------

    @Test fun smootherVideoPrefSelectsSurfaceMode() {
        prefsWith { it.smootherVideo = true }
        val c = home()
        val v = videoView(c.get())
        assertEquals(VideoBackgroundView.DisplayMode.SURFACE, v.displayMode)
        runVerdict()
        assertEquals(1, players.size)
        surfaces.create(v.surfaceView!!)
        runBackground()
        val p = firstFrame()
        assertTrue(p.playing)
        assertTrue(v.showingVideo)
        assertTrue(prefs().videoOnScreen)
        assertTrue(factoryOnMain.none { it })
        assertTrue(p.mainThreadCalls.isEmpty())
        c.pause().stop()
        runBackground()
        assertTrue(p.released)
        assertFalse(prefs().videoOnScreen)
    }

    @Test fun toggleWhilePlayingAppliesNextStart() {
        prefsWith()
        val c = home()
        runVerdict()
        val p = firstFrame()
        val v = videoView(c.get())
        val version = Prefs.version
        prefs().smootherVideo = true
        assertEquals("not a look change: Home is not rebuilt for it", version, Prefs.version)
        c.pause().resume() // anything that runs while started must not switch or interrupt the playing video
        advance(10_000)
        runBackground()
        assertEquals(VideoBackgroundView.DisplayMode.TEXTURE, v.displayMode)
        assertFalse(p.released)
        assertTrue(v.showingVideo)
        assertEquals(1, players.size)
        assertFalse(c.get().isFinishing)
        c.pause().stop()
        runBackground()
        c.start().resume()
        runBackground()
        assertEquals(VideoBackgroundView.DisplayMode.SURFACE, v.displayMode)
        assertEquals(2, players.size)
        surfaces.create(v.surfaceView!!)
        runBackground()
        assertTrue(firstFrame().playing)
        assertTrue(v.showingVideo)
        // and back off: the next start is a TextureView again
        prefs().smootherVideo = false
        c.pause().stop()
        runBackground()
        surface(c.get())
        c.start().resume()
        runBackground()
        assertEquals(VideoBackgroundView.DisplayMode.TEXTURE, v.displayMode)
        assertNull(v.surfaceView)
        assertTrue(firstFrame().playing)
    }

    @Test fun upgradeFromV02DefaultsToTexture() {
        prefsWith()
        io { assertFalse(app.getSharedPreferences(Prefs.NAME, 0).contains("smootherVideo")) }
        Prefs.resetForTest()
        Prefs.flagExecutor = Executor { r -> Thread(r).apply { start(); join() } }
        val c = home()
        runBackground()
        assertFalse(prefs().smootherVideo)
        runVerdict()
        val v = videoView(c.get())
        assertEquals(VideoBackgroundView.DisplayMode.TEXTURE, v.displayMode)
        assertNull(v.surfaceView)
        assertTrue(firstFrame().playing)
        assertTrue(v.showingVideo)
    }

    private fun texts(v: View): List<String> =
        if (v is TextView) listOf(v.text.toString())
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
}
