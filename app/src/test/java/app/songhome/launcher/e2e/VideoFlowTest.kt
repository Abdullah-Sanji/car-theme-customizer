package app.songhome.launcher.e2e

import app.songhome.launcher.Mp4Fixtures
import android.app.Activity
import android.app.Application
import android.graphics.SurfaceTexture
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.StartupState
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.LayoutPreset
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.settings.DecoderSupport
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.settings.VideoInfo
import app.songhome.launcher.settings.VideoProbe
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.EditOverlay
import app.songhome.launcher.ui.FakePlayer
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.Palette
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.concurrent.Executor

/**
 * Whole-flow checks for the v0.2 video wallpaper through the real picker, Settings, HomeActivity, Prefs,
 * VideoFiles, LayoutStore and safety policy. Only the video probe/decoder query, the player and threads are
 * faked (never a real MediaPlayer): every background task runs to completion on a helper thread, except the
 * startup verdict, which a test releases by hand to observe the PENDING state.
 */
@RunWith(RobolectricTestRunner::class)
abstract class VideoFlowTestBase {
    @get:Rule val tmp = TemporaryFolder()
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val orientation: Orientation

    private val offMain = Executor { r -> Thread(r).apply { start(); join() } }
    private val verdictQueue = ArrayDeque<() -> Unit>()
    private val players = ArrayList<FakePlayer>()
    private val defaultWriter = LayoutSaves.writer
    private lateinit var ctl: ActivityController<HomeActivity>
    private val home get() = ctl.get()
    private lateinit var storage: File
    private lateinit var pictures: File
    private val filesDir: File by lazy { io { app.filesDir } }

    private val ownQualifiers get() =
        if (orientation == Orientation.LANDSCAPE) "w1280dp-h720dp-land-hdpi" else "w720dp-h1280dp-port-hdpi"
    private val otherQualifiers get() =
        if (orientation == Orientation.LANDSCAPE) "w720dp-h1280dp-port-hdpi" else "w1280dp-h720dp-land-hdpi"
    private val other get() = if (orientation == Orientation.LANDSCAPE) Orientation.PORTRAIT else Orientation.LANDSCAPE

    private val grid get() = home.findViewById<CardGridView>(R.id.card_area)
    private val overlay get() = home.findViewById<EditOverlay>(R.id.edit_overlay)
    private val banner get() = home.findViewById<View>(R.id.safe_banner)
    private val videoView get() = home.findViewById<VideoBackgroundView>(R.id.video_wallpaper)

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        NowPlaying.factory = { FakeMediaSource() }
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        HomeActivity.background = { verdictQueue.addLast(it) }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "rescue")) }
        LayoutSaves.resetForTest()
        LayoutSaves.executor = offMain
        storage = File(tmp.root, "storage").apply { mkdirs() }
        pictures = File(tmp.root, "Pictures").apply { mkdirs() }
        WallpaperFiles.factory = { WallpaperFiles(storage, pictures) }
        VideoFiles.defaultProbe = VideoProbe { VideoInfo(1920, 1080, 10_000, 30f, "video/avc", it.length()) }
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ -> true }
        VideoBackgroundView.playerFactory = { FakePlayer().also { synchronized(players) { players.add(it) } } }
        io {
            File(app.filesDir, "layouts").deleteRecursively()
            File(app.filesDir, VideoFiles.STORED_NAME).delete()
            SafetyLog.forContext(app).clear()
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true
        }
        HomeSwitch.enableOurHome(app)
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        HomeActivity.verdictProvider = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.writer = defaultWriter
        LayoutSaves.resetForTest()
        RuntimeEnvironment.setQualifiers(ownQualifiers)
        io {
            File(app.filesDir, "layouts").deleteRecursively()
            File(app.filesDir, VideoFiles.STORED_NAME).delete()
            SafetyLog.forContext(app).clear()
        }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun idle() = TestSupport.idleMain()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun store() = LayoutStore(File(app.filesDir, "layouts"))
    private fun stored(o: Orientation = orientation) = io { store().load(o) }
    private fun livePlayers() = synchronized(players) { players.filter { !it.released } }

    /** The startup verdict, then whatever it set off. */
    private fun runVerdict() {
        while (verdictQueue.isNotEmpty()) {
            val t = verdictQueue.removeFirst()
            Thread { t() }.apply { start(); join() }
            idle()
        }
        idle()
    }

    /** Robolectric draws no hardware layers: hand the TextureView a surface as the platform would. */
    private fun surface(a: HomeActivity) =
        a.findViewById<VideoBackgroundView>(R.id.video_wallpaper).texture.surfaceTextureListener!!
            .onSurfaceTextureAvailable(SurfaceTexture(0), 1920, 1080)

    private fun launch(): HomeActivity {
        ctl = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).create())
        surface(ctl.get())
        ctl.start().resume().visible()
        idle()
        return home
    }

    /** The newest player prepares and draws its first frame. */
    private fun firstFrame(): FakePlayer {
        val p = synchronized(players) { players.last() }
        p.callbacks!!.onPrepared()
        idle()
        p.callbacks!!.onRenderingStart()
        idle()
        return p
    }

    /** The picker lists the .mp4 in the USB stick root and a tap installs it as the wallpaper. */
    private fun pickVideo() {
        val src = File(storage, "ABCD-1234/clip.mp4").apply {
            parentFile!!.mkdirs()
            writeBytes(Mp4Fixtures.intact(ByteArray(256)))
        }
        val c = TestSupport.setUp(WallpaperPickerActivity::class.java)
        idle()
        val a = c.get()
        assertEquals(listOf(src), a.adapter.files)
        a.list.performItemClick(a.adapter.getView(0, null, a.list), 0, 0)
        idle()
        assertTrue(a.isFinishing)
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
        val p = Prefs.get(app)!!
        assertTrue(p.wallpaperIsVideo)
        assertEquals(File(filesDir, VideoFiles.STORED_NAME).path, p.wallpaperPath)
        assertEquals(0, p.videoFailures)
        assertFalse(p.videoDisabled)
    }

    private var downTime = 0L
    private fun send(target: View, action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        target.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun enterEdit() {
        val v = grid.viewFor("clock")!!
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val x = loc[0] + v.width / 2f
        val y = loc[1] + v.height / 2f
        val root = home.window.decorView
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(700)
        send(root, MotionEvent.ACTION_UP, x, y)
        idle()
        assertTrue(home.editController!!.editing)
    }

    private fun recordEvent(kind: EventKind) = io {
        SafetyLog.forContext(app).record(SafetyEvent(kind, System.currentTimeMillis() - 1_000L))
    }

    private fun flagFile() = app.getSharedPreferences(Prefs.FLAG_NAME, 0)

    /**
     * The process dies while the video is on screen: the flag file keeps what it holds now (the activity's
     * clean-up writes are undone), every in-memory cache is gone, and [kind] (if any) is what the guard or the
     * crash handler recorded at the time. Nothing is recorded for a power-off or a kill.
     */
    private fun die(kind: EventKind?) {
        val (inFlight, onScreen, since) = io {
            Triple(
                flagFile().getBoolean("videoAttemptInFlight", false),
                flagFile().getBoolean("videoOnScreen", false),
                flagFile().getLong("videoOnScreenSince", 0L),
            )
        }
        assertTrue("the video was on screen", onScreen)
        ctl.destroy()
        Prefs.resetForTest()
        Prefs.flagExecutor = Executor { r -> Thread(r).apply { start(); join() } }
        HomeActivity.resetForTest()
        io {
            flagFile().edit().putBoolean("videoAttemptInFlight", inFlight).putBoolean("videoOnScreen", true)
                .putLong("videoOnScreenSince", since).commit()
            if (kind != null) SafetyLog.forContext(app).record(SafetyEvent(kind, since))
            Prefs.load(app)
        }
    }

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun pickVideoThenHomePlaysAfterNormalDecision() {
        pickVideo()
        val a = launch()
        assertEquals(orientation, a.orientation)
        assertEquals("the verdict is still pending", StartupState.PENDING, a.startupState)
        assertTrue("no player before the decision", players.isEmpty())
        assertFalse(videoView.showingVideo)
        runVerdict()
        assertEquals(StartupState.NORMAL, a.startupState)
        assertEquals(1, players.size)
        val p = firstFrame()
        assertTrue(p.playing)
        assertTrue(p.looping)
        assertEquals(0f to 0f, p.volume)
        assertTrue(videoView.showingVideo)
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
        assertEquals(DefaultLayouts.forOrientation(orientation).cards.size, grid.childCount)
        // Leaving Home stops the video; coming back plays it again from the start.
        ctl.pause().stop()
        idle()
        assertTrue(livePlayers().isEmpty())
        ctl.start().resume()
        idle()
        assertEquals(2, players.size)
        assertTrue(firstFrame().playing)
        assertEquals(0, Prefs.get(app)!!.videoFailures)
    }

    @Test fun safeModeShowsNoVideoThenBannerTapStartsIt() {
        recordEvent(EventKind.FREEZE)
        pickVideo()
        val a = launch()
        runVerdict()
        idleFor(10_000)
        assertEquals(StartupState.SAFE_MODE, a.startupState)
        assertTrue(a.safeMode)
        assertEquals(View.VISIBLE, banner.visibility)
        assertTrue("no video in safe mode", players.isEmpty())
        assertEquals(View.GONE, videoView.visibility)
        banner.performClick()
        runVerdict()
        idle()
        assertFalse(a.safeMode)
        assertEquals(View.GONE, banner.visibility)
        assertEquals("the tap starts the video exactly once", 1, players.size)
        assertTrue(firstFrame().playing)
        assertTrue(videoView.showingVideo)
        idleFor(10_000)
        assertEquals(1, players.size)
        assertEquals(0, Prefs.get(app)!!.videoFailures)
    }

    @Test fun framePresetWithVideoAndTransparencyRoundTrip() {
        pickVideo()
        // Settings: 60 % card transparency.
        val s = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java)).setup()
        idle()
        val bar = (0 until 1).map { findSeek(s.get().window.decorView)!! }.single()
        bar.progress = 12
        val fld = SeekBar::class.java.getDeclaredField("mOnSeekBarChangeListener").apply { isAccessible = true }
        (fld.get(bar) as SeekBar.OnSeekBarChangeListener).onStopTrackingTouch(bar)
        idle()
        assertEquals(60, Prefs.get(app)!!.cardTransparency)
        assertEquals(Palette.alphaForTransparency(60), Palette.cardAlpha)
        s.pause().stop().destroy()

        val classicOther = DefaultLayouts.forOrientation(other)
        launch()
        runVerdict()
        assertTrue(firstFrame().playing)
        enterEdit()
        overlay.layoutsButton.performClick()
        home.editController!!.layoutsMenuItem(LayoutPreset.FRAME)!!.performClick()
        idle()
        val d = home.editController!!.confirmDialogOrNull()!!
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        overlay.doneButton.performClick()
        idle()
        val frame = DefaultLayouts.preset(LayoutPreset.FRAME, orientation).cards.map { it.copy(id = "") }
        assertEquals(frame, stored().cards.map { it.copy(id = "") })
        assertEquals("the video keeps playing through the edit", 1, livePlayers().size)
        assertTrue(videoView.showingVideo)

        // Leave and come back (fresh process state for the layout, same prefs): everything is still there.
        ctl.pause().stop().destroy()
        idle()
        assertTrue(livePlayers().isEmpty())
        Prefs.resetForTest()
        io { Prefs.load(app) }
        launch()
        runVerdict()
        assertEquals(frame, home.editController!!.layout!!.cards.map { it.copy(id = "") })
        assertEquals(60, Prefs.get(app)!!.cardTransparency)
        assertEquals(Palette.alphaForTransparency(60), Palette.cardAlpha)
        assertTrue(firstFrame().playing)
        assertTrue(videoView.showingVideo)

        // The other orientation was never touched.
        RuntimeEnvironment.setQualifiers(otherQualifiers)
        ctl.recreate()
        surface(home)
        idle()
        assertEquals(other, home.orientation)
        assertEquals(classicOther.cards.map { it.type to it.w }, home.editController!!.layout!!.cards.map { it.type to it.w })
        assertEquals(60, Prefs.get(app)!!.cardTransparency)
        assertEquals(classicOther.cards.size, stored(other).cards.size)
    }

    private fun settingsTexts(): List<String> {
        val s = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java)).setup()
        idle()
        return texts(s.get().window.decorView).also { s.pause().stop().destroy() }
    }

    @Test fun videoDeathLoopEndsDisabled() {
        pickVideo()
        launch()
        runVerdict()
        firstFrame()
        die(EventKind.FREEZE) // death 1: the watchdog killed Home during playback

        val a = launch()
        runVerdict()
        assertEquals(1, Prefs.get(app)!!.videoDeaths)
        assertEquals(StartupState.SAFE_MODE, a.startupState)
        assertEquals("safe mode shows no video", 1, players.size)
        banner.performClick()
        runVerdict()
        idle()
        assertEquals("the banner tap plays the video again", 2, players.size)
        firstFrame()
        assertTrue(videoView.showingVideo)
        die(EventKind.FREEZE) // death 2

        launch()
        runVerdict()
        idleFor(10_000)
        val p = Prefs.get(app)!!
        assertEquals(2, p.videoDeaths)
        assertTrue(p.videoDisabled)
        assertEquals("no third play", 2, players.size)
        assertFalse(videoView.showingVideo)
        assertTrue(settingsTexts().contains("Video couldn't be played — choose another wallpaper"))
    }

    @Test fun powerOffLoopNeverDisables() {
        pickVideo()
        launch()
        runVerdict()
        firstFrame()
        die(null) // the car was switched off: no freeze, no crash

        launch()
        runVerdict()
        idleFor(HomeActivity.DEATH_RECHECK_MS + 100)
        assertEquals(0, Prefs.get(app)!!.videoDeaths)
        assertEquals("the video plays again after the recheck", 2, players.size)
        firstFrame()
        die(null)

        launch()
        runVerdict()
        idleFor(HomeActivity.DEATH_RECHECK_MS + 100)
        val p = Prefs.get(app)!!
        assertEquals(0, p.videoDeaths)
        assertFalse(p.videoDisabled)
        assertEquals(3, players.size)
        assertFalse(settingsTexts().contains("Video couldn't be played — choose another wallpaper"))
    }

    private fun findSeek(v: View): SeekBar? = when {
        v is SeekBar && v.contentDescription == "Card transparency" -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { findSeek(v.getChildAt(it)) }
        else -> null
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoFlowLandscapeTest : VideoFlowTestBase() {
    override val orientation = Orientation.LANDSCAPE
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoFlowPortraitTest : VideoFlowTestBase() {
    override val orientation = Orientation.PORTRAIT
}
