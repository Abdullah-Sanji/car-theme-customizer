package app.songhome.launcher.ui

import android.app.Activity
import android.graphics.SurfaceTexture
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.VideoFiles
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
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class VideoBackgroundViewTest {
    @get:Rule val tmp = TemporaryFolder()
    private val videoQueue = ArrayDeque<Runnable>()
    private val players = ArrayList<FakePlayer>()
    private val events = ArrayList<String>()
    private lateinit var view: VideoBackgroundView
    private lateinit var file: File

    private val listener = object : VideoBackgroundView.Listener {
        override fun onPlaying() { events.add("playing") }
        override fun onFailed(reason: String) { events.add("failed: $reason") }
    }

    @Before fun setUp() {
        TestSupport.reset()
        VideoFiles.executor = Executor { videoQueue.addLast(it) }
        VideoBackgroundView.playerFactory = { FakePlayer().also { players.add(it) } }
        file = tmp.newFile("wallpaper.mp4").apply { writeBytes(ByteArray(64)) }
        val a = TestSupport.setUp(Activity::class.java).get()
        view = VideoBackgroundView(a)
        a.setContentView(FrameLayout(a).apply { addView(view, FrameLayout.LayoutParams(-1, -1)) })
        idle()
    }

    @After fun tearDown() {
        // Hand the surface back as the platform would, so it is released (no CloseGuard warning).
        view.texture.surfaceTextureListener!!.onSurfaceTextureDestroyed(SurfaceTexture(0))
        runVideo()
        TestSupport.reset()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    /** Runs queued video-thread work on a real helper thread, delivering main posts after each task. */
    private fun runVideo() {
        while (videoQueue.isNotEmpty()) {
            val r = videoQueue.removeFirst()
            Thread { r.run() }.apply { start(); join() }
            idle()
        }
        idle()
    }

    private fun surfaceReady() =
        view.texture.surfaceTextureListener!!.onSurfaceTextureAvailable(SurfaceTexture(0), 1920, 1080)

    /** play → setup → prepared → started → first frame. */
    private fun playToFirstFrame(): FakePlayer {
        surfaceReady()
        view.play(file, listener)
        runVideo()
        val p = players.single()
        p.callbacks!!.onPrepared()
        runVideo()
        p.callbacks!!.onRenderingStart()
        idle()
        return p
    }

    @Test fun mutedAndLooping() {
        val p = playToFirstFrame()
        assertEquals(0f to 0f, p.volume)
        assertTrue(p.looping)
        assertTrue(p.playing)
        assertNotNull(p.surface)
        assertEquals(listOf("playing"), events)
        assertFalse("prepare() is never called synchronously", p.calls.contains("prepare"))
        assertTrue(p.calls.indexOf("setDataSource") < p.calls.indexOf("prepareAsync"))
    }

    @Test fun noBlackFlashBeforeFirstFrame() {
        surfaceReady()
        view.play(file, listener)
        assertFalse(view.showingVideo)
        assertEquals(0f, view.texture.alpha)
        runVideo()
        players.single().callbacks!!.onPrepared()
        runVideo()
        assertTrue(players.single().playing)
        assertFalse("started but no frame yet: still the plain background", view.showingVideo)
        assertEquals(0f, view.texture.alpha)
        players.single().callbacks!!.onRenderingStart()
        idle()
        assertTrue(view.showingVideo)
        assertEquals(1f, view.texture.alpha)
        assertEquals(View.VISIBLE, view.visibility)
    }

    @Test fun startsOnlyWhenSurfaceArrives() {
        view.play(file, listener)
        runVideo()
        players.single().callbacks!!.onPrepared()
        runVideo()
        assertFalse(players.single().calls.contains("start"))
        surfaceReady()
        runVideo()
        assertTrue(players.single().playing)
    }

    @Test fun playerErrorFallsBackToPlainBackground() {
        val p = playToFirstFrame()
        p.callbacks!!.onError(1, -1004)
        runVideo()
        assertTrue(p.released)
        assertEquals(View.GONE, view.visibility)
        assertFalse(view.active)
        assertEquals(listOf("playing", "failed: player error 1/-1004"), events)
        // a late callback from the dead player changes nothing
        p.callbacks!!.onError(1, 0)
        p.callbacks!!.onRenderingStart()
        idle()
        assertEquals(2, events.size)
    }

    @Test fun setDataSourceExceptionFallsBack() {
        VideoBackgroundView.playerFactory = { FakePlayer().also { it.failDataSource = java.io.IOException("bad"); players.add(it) } }
        view.play(file, listener)
        runVideo()
        assertTrue(players.single().released)
        assertEquals(View.GONE, view.visibility)
        assertTrue(events.single().startsWith("failed: setup failed"))
    }

    @Test fun prepareTimeoutAfter5sFallsBack() {
        surfaceReady()
        view.play(file, listener)
        runVideo()
        advance(VideoBackgroundView.PREPARE_TIMEOUT_MS - 1)
        assertTrue(events.isEmpty())
        advance(1)
        runVideo()
        assertEquals(listOf("failed: prepare timeout"), events)
        assertTrue(players.single().released)
        assertEquals(View.GONE, view.visibility)
        // prepared too late: ignored
        players.single().callbacks!!.onPrepared()
        runVideo()
        assertFalse(players.single().calls.contains("start"))
    }

    @Test fun waitingBehindASlowReleaseIsNotATimeout() {
        // Rotation: the old player's release is still running on the video thread; the new setup waits.
        surfaceReady()
        view.play(file, listener)
        advance(VideoBackgroundView.PREPARE_TIMEOUT_MS * 3)
        assertTrue(events.isEmpty())
        runVideo() // setup runs now: the 5 s start here
        advance(VideoBackgroundView.PREPARE_TIMEOUT_MS - 1)
        assertTrue(events.isEmpty())
        advance(1)
        assertEquals(listOf("failed: prepare timeout"), events)
    }

    @Test fun preparedInTimeCancelsTimeout() {
        playToFirstFrame()
        advance(60_000)
        assertEquals(listOf("playing"), events)
    }

    @Test fun missingStoredVideoFallsBack() {
        file.delete()
        view.play(file, listener)
        runVideo()
        assertTrue("no player for a missing file", players.isEmpty())
        assertEquals(1, events.size)
        assertTrue(events.single(), events.single().contains("missing"))
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun releaseBeforeSetupRunsCreatesNoPlayer() {
        view.play(file, listener)
        view.release()
        runVideo()
        assertTrue(players.isEmpty())
        advance(10_000)
        assertTrue(events.isEmpty())
    }

    @Test fun releaseIsOffMainAndIdempotent() {
        val p = playToFirstFrame()
        view.release()
        view.release()
        assertFalse("release runs on the video thread", p.released)
        runVideo()
        assertEquals(1, p.calls.count { it == "release" })
        assertTrue(p.mainThreadCalls.isEmpty())
        assertEquals(View.GONE, view.visibility)
    }

    @Test fun surfaceDestroyedReleasesPlayerAndEndsSession() {
        val p = playToFirstFrame()
        val ended = ArrayList<String>()
        view.play(file, object : VideoBackgroundView.Listener {
            override fun onPlaying() {}
            override fun onFailed(reason: String) { ended.add("failed") }
            override fun onEnded() { ended.add("ended") }
        })
        runVideo()
        val st = SurfaceTexture(0)
        assertFalse(view.texture.surfaceTextureListener!!.onSurfaceTextureDestroyed(st))
        runVideo()
        assertTrue(p.released)
        assertFalse(view.active)
        assertEquals(View.GONE, view.visibility)
        assertEquals(0f, view.texture.alpha)
        assertEquals(listOf("ended"), ended)
    }

    @Test fun surfaceDestroyedWithNoSessionNotifiesNobody() {
        view.texture.surfaceTextureListener!!.onSurfaceTextureDestroyed(SurfaceTexture(0))
        runVideo()
        assertTrue(events.isEmpty())
    }

    @Test fun noFirstFrameWithin5sOfStartFailsAndReleases() {
        surfaceReady()
        view.play(file, listener)
        runVideo()
        val p = players.single()
        p.callbacks!!.onPrepared()
        runVideo()
        assertTrue(p.playing)
        advance(VideoBackgroundView.FIRST_FRAME_TIMEOUT_MS - 1)
        assertTrue(events.isEmpty())
        advance(1)
        runVideo()
        assertEquals(listOf("failed: first frame timeout"), events)
        assertTrue(p.released)
        assertEquals(View.GONE, view.visibility)
        assertFalse(view.active)
    }

    @Test fun firstFrameInTimeCancelsWatchdog() {
        surfaceReady()
        view.play(file, listener)
        runVideo()
        val p = players.single()
        p.callbacks!!.onPrepared()
        runVideo()
        advance(4_000)
        p.callbacks!!.onRenderingStart()
        idle()
        advance(60_000)
        assertEquals(listOf("playing"), events)
        assertFalse(p.released)
    }

    @Test fun systemFactoryBuildsPlayerOnANonMainLooperThread() {
        var player: SystemMediaPlayer? = null
        var onMain = true
        Thread {
            onMain = Looper.myLooper() == Looper.getMainLooper()
            player = SystemMediaPlayer.create() // as the video thread does
        }.apply { start(); join() }
        val looper = player!!.eventLooper
        assertNotNull("events need a Looper of their own", looper)
        assertNotSame(Looper.getMainLooper(), looper)
        assertEquals("songhome-video-events", looper!!.thread.name)
        assertTrue(onMain.not())
        assertNotSame(Looper.getMainLooper().thread, looper.thread)
        // one shared thread for every player
        var second: SystemMediaPlayer? = null
        Thread { second = SystemMediaPlayer.create() }.apply { start(); join() }
        assertSame(looper, second!!.eventLooper)
        player!!.release(); second!!.release()
    }

    @Test fun playAgainReplacesPlayer() {
        val first = playToFirstFrame()
        view.play(file, listener)
        runVideo()
        assertTrue(first.released)
        assertEquals(2, players.size)
        assertFalse(players[1].released)
    }

    @Test fun centerCropMatrixForPortraitVideoInLandscape() {
        // 1080x1920 video on a 1920x1080 screen: full width, cropped top and bottom, no stretch.
        val m = centerCropMatrix(1920, 1080, 1080, 1920)
        val pts = floatArrayOf(0f, 0f, 1920f, 1080f)
        m.mapPoints(pts)
        val w = pts[2] - pts[0]
        val h = pts[3] - pts[1]
        assertEquals(1920f, w, 0.5f)
        assertEquals(1920f * 1920f / 1080f, h, 1f) // scaled by 1920/1080 like the width
        assertEquals(1080f / 1920f, w / h, 0.001f) // video aspect kept
        assertEquals(0f, pts[0], 0.5f)
        assertEquals(540f, (pts[1] + pts[3]) / 2, 0.5f) // centred
        assertTrue(pts[1] < 0 && pts[3] > 1080)
    }

    @Test fun centerCropMatrixForLandscapeVideoInPortrait() {
        val m = centerCropMatrix(1080, 1920, 1920, 1080)
        val pts = floatArrayOf(0f, 0f, 1080f, 1920f)
        m.mapPoints(pts)
        val w = pts[2] - pts[0]
        val h = pts[3] - pts[1]
        assertEquals(1920f, h, 0.5f)
        assertEquals(1920f / 1080f, w / h, 0.001f)
        assertEquals(540f, (pts[0] + pts[2]) / 2, 0.5f)
        assertTrue(pts[0] < 0 && pts[2] > 1080)
    }

    @Test fun centerCropMatrixSameAspectIsIdentityAndZeroSizesAreSafe() {
        assertTrue(centerCropMatrix(1920, 1080, 1280, 720).isIdentity)
        assertTrue(centerCropMatrix(0, 0, 1280, 720).isIdentity)
        assertTrue(centerCropMatrix(1920, 1080, 0, 0).isIdentity)
    }

    @Test fun pauseKeepsPlayerOffMain() {
        val p = playToFirstFrame()
        view.pause()
        runVideo()
        assertEquals("pause", p.calls.last())
        assertFalse(p.released)
        assertTrue(p.mainThreadCalls.isEmpty())
    }
}
