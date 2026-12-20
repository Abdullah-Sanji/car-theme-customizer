package app.songhome.launcher.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.AttributeSet
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import app.songhome.launcher.Background
import app.songhome.launcher.settings.VideoFiles
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/** The slice of [MediaPlayer] the video wallpaper uses; a seam so tests can fake the player. */
interface MediaPlayerLike {
    interface Callbacks {
        fun onPrepared()
        fun onError(what: Int, extra: Int)
        /** [MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START]: the first frame is on the surface. */
        fun onRenderingStart()
        fun onVideoSize(width: Int, height: Int)
    }

    fun setCallbacks(callbacks: Callbacks)
    fun setDataSource(fd: FileDescriptor)
    fun setSurface(surface: Surface?)
    fun setVolume(left: Float, right: Float)
    fun setLooping(looping: Boolean)
    fun prepareAsync()
    fun start()
    fun pause()
    fun release()
}

typealias PlayerFactory = () -> MediaPlayerLike

/**
 * Platform player. A MediaPlayer delivers its events on the Looper of the thread that built it (main when
 * that thread has none), and its prepared/info handlers make synchronous binder calls. So it is built on
 * the dedicated "songhome-video-events" looper thread via [create], never on main (the view also re-posts
 * every callback to main). Blocking calls still run on the video thread.
 */
class SystemMediaPlayer : MediaPlayerLike {
    private val mp = MediaPlayer()

    /** The Looper this player's events are delivered on (the thread it was built on). */
    val eventLooper: Looper? = Looper.myLooper()

    override fun setCallbacks(callbacks: MediaPlayerLike.Callbacks) {
        mp.setOnPreparedListener { callbacks.onPrepared() }
        mp.setOnErrorListener { _, what, extra -> callbacks.onError(what, extra); true }
        mp.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) callbacks.onRenderingStart()
            false
        }
        mp.setOnVideoSizeChangedListener { _, w, h -> callbacks.onVideoSize(w, h) }
    }

    override fun setDataSource(fd: FileDescriptor) = mp.setDataSource(fd)
    override fun setSurface(surface: Surface?) = mp.setSurface(surface)
    override fun setVolume(left: Float, right: Float) = mp.setVolume(left, right)
    override fun setLooping(looping: Boolean) { mp.isLooping = looping }
    override fun prepareAsync() = mp.prepareAsync()
    override fun start() = mp.start()
    override fun pause() = mp.pause()
    override fun release() = mp.release()

    companion object {
        private val eventThread: HandlerThread by lazy {
            HandlerThread("songhome-video-events").apply { isDaemon = true; start() } // never quit: shared by all players
        }

        /** Builds a player on the event thread; call off main (blocks briefly for the hand-off). */
        fun create(): SystemMediaPlayer {
            val out = AtomicReference<Result<SystemMediaPlayer>>()
            val latch = CountDownLatch(1)
            Handler(eventThread.looper).post {
                out.set(runCatching { SystemMediaPlayer() })
                latch.countDown()
            }
            latch.await()
            return out.get().getOrThrow()
        }
    }
}

/**
 * Scales a TextureView showing a [videoW]x[videoH] video so it fills [viewW]x[viewH] without stretching
 * (center-crop). A TextureView stretches its content to the view, so the matrix undoes that stretch on one
 * axis and overflows the other, around the view's centre. Identity for unknown (zero) sizes.
 */
fun centerCropMatrix(viewW: Int, viewH: Int, videoW: Int, videoH: Int): Matrix {
    val m = Matrix()
    if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return m
    val scale = maxOf(viewW.toFloat() / videoW, viewH.toFloat() / videoH)
    val sx = videoW * scale / viewW
    val sy = videoH * scale / viewH
    m.setScale(sx, sy, viewW / 2f, viewH / 2f)
    return m
}

/**
 * Muted, looping, center-cropped video behind the cards. Every player call that can block (file open,
 * setDataSource, prepareAsync, start, release) runs on the video thread ([VideoFiles.run]); state lives on
 * the main thread. Nothing shows (GONE, then the TextureView at alpha 0) until the first frame renders, so
 * the plain background never flashes black. Any error, a missing file, or no prepare within
 * [PREPARE_TIMEOUT_MS] releases the player, hides the view and reports [Listener.onFailed] once.
 */
class VideoBackgroundView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {

    interface Listener {
        /** The first frame is on screen. */
        fun onPlaying()
        /** Playback gave up; the view is hidden and the player released. */
        fun onFailed(reason: String)
        /** The view lost its surface mid-session: it is hidden and the player released (not a failure). */
        fun onEnded() {}
    }

    val texture = TextureView(ctx)

    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var session: Session? = null
    private var videoW = 0
    private var videoH = 0

    /** True once the current video's first frame is showing. */
    val showingVideo: Boolean get() = visibility == VISIBLE && texture.alpha == 1f && session?.rendering == true

    /** True while a playback is set up or running. */
    val active: Boolean get() = session != null

    private class Session(val file: File, val listener: Listener) {
        val player = AtomicReference<MediaPlayerLike?>()
        @Volatile var done = false
        var prepared = false
        var started = false
        var rendering = false
        var timeout: Runnable? = null
    }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        texture.alpha = 0f
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                surfaceTexture = st
                surface = Surface(st)
                applyTransform()
                session?.let { maybeStart(it) }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = applyTransform()

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                // The player must not outlive its surface: release it, then the surface, on the video thread.
                val s = session
                val p = s?.let { detach(it) }
                if (s != null) { hide(); s.listener.onEnded() }
                val surf = surface
                surface = null
                surfaceTexture = null
                VideoFiles.run {
                    p?.release()
                    surf?.release()
                    st.release()
                }
                return false // released above, after the player
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Plays [file] muted and looping, replacing anything playing. Main thread only. */
    fun play(file: File, listener: Listener) {
        release()
        val s = Session(file, listener)
        session = s
        videoW = 0
        videoH = 0
        texture.alpha = 0f
        visibility = VISIBLE
        val factory = playerFactory
        val cb = callbacksFor(s)
        VideoFiles.run(onError = { e -> fail(s, "setup failed: ${e.javaClass.simpleName}: ${e.message}") }) {
            if (s.done) return@run
            // The 5 s budget starts when this attempt's setup runs, not while it waits behind an earlier
            // player's release (slow on a busy unit, e.g. on rotation). It covers setDataSource and prepare.
            Background.post { startTimeout(s) }
            if (!s.file.isFile) throw FileNotFoundException("video missing: ${s.file.name}")
            val p = factory()
            s.player.set(p)
            if (s.done) { s.player.getAndSet(null)?.release(); return@run }
            p.setCallbacks(cb)
            FileInputStream(s.file).use { p.setDataSource(it.fd) } // the player dups the fd
            p.setVolume(0f, 0f)
            p.setLooping(true)
            p.prepareAsync()
        }
    }

    private fun startTimeout(s: Session) {
        if (session !== s || s.done || s.prepared || s.timeout != null) return
        val t = Runnable { fail(s, "prepare timeout") }
        s.timeout = t
        Background.main.postDelayed(t, PREPARE_TIMEOUT_MS)
    }

    /** First-frame budget: starts when [Session.player] has been told to start, ends at rendering start. */
    private fun startRenderTimeout(s: Session) {
        if (session !== s || s.done || s.rendering || s.timeout != null) return
        val t = Runnable { fail(s, "first frame timeout") }
        s.timeout = t
        Background.main.postDelayed(t, FIRST_FRAME_TIMEOUT_MS)
    }

    /** Pauses the current video, keeping the player. Main thread only. */
    fun pause() {
        val s = session ?: return
        val p = s.player.get() ?: return
        if (!s.started) return
        VideoFiles.run { if (!s.done) p.pause() }
    }

    /** Stops and releases the player (on the video thread) and hides the view. Idempotent. Main thread only. */
    fun release() {
        val s = session ?: run { hide(); return }
        val p = detach(s)
        if (p != null) VideoFiles.run { p.release() }
        hide()
    }

    /** Ends [s] (main thread) and hands back its player, if any, for the caller to release. */
    private fun detach(s: Session): MediaPlayerLike? {
        s.done = true
        s.timeout?.let { Background.main.removeCallbacks(it) }
        s.timeout = null
        if (session === s) session = null
        return s.player.getAndSet(null)
    }

    private fun hide() {
        texture.alpha = 0f
        visibility = GONE
    }

    private fun fail(s: Session, reason: String) {
        if (session !== s || s.done) return
        Log.w(TAG, "video wallpaper failed: $reason")
        release()
        s.listener.onFailed(reason)
    }

    private fun maybeStart(s: Session) {
        if (session !== s || s.done || !s.prepared || s.started) return
        val surf = surface ?: return // starts when the surface arrives
        val p = s.player.get() ?: return
        s.started = true
        VideoFiles.run(onError = { e -> fail(s, "start failed: ${e.javaClass.simpleName}") }) {
            if (s.done) return@run
            p.setSurface(surf)
            p.start()
            Background.post { startRenderTimeout(s) }
        }
    }

    private fun onMain(r: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) r() else Background.post(r)
    }

    private fun callbacksFor(s: Session) = object : MediaPlayerLike.Callbacks {
        override fun onPrepared() = onMain {
            if (session !== s || s.done) return@onMain
            s.prepared = true
            s.timeout?.let { Background.main.removeCallbacks(it) }
            s.timeout = null
            maybeStart(s)
        }

        override fun onError(what: Int, extra: Int) = onMain { fail(s, "player error $what/$extra") }

        override fun onRenderingStart() = onMain {
            if (session !== s || s.done || s.rendering) return@onMain
            s.rendering = true
            s.timeout?.let { Background.main.removeCallbacks(it) }
            s.timeout = null
            texture.alpha = 1f
            s.listener.onPlaying()
        }

        override fun onVideoSize(width: Int, height: Int) = onMain {
            if (session !== s || s.done || width <= 0 || height <= 0) return@onMain
            videoW = width
            videoH = height
            applyTransform()
        }
    }

    private fun applyTransform() {
        texture.setTransform(centerCropMatrix(texture.width, texture.height, videoW, videoH))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) applyTransform()
    }

    companion object {
        const val TAG = "SongHome"
        const val PREPARE_TIMEOUT_MS = 5_000L
        /** No first frame this long after start() (a decoder that prepares but never renders) is a failure. */
        const val FIRST_FRAME_TIMEOUT_MS = 5_000L

        /** Test seam; restored by [resetForTest]. */
        @Volatile
        var playerFactory: PlayerFactory = { SystemMediaPlayer.create() }

        internal fun resetForTest() { playerFactory = { SystemMediaPlayer.create() } }
    }
}
