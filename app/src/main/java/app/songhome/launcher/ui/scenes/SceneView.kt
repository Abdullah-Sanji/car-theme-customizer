package app.songhome.launcher.ui.scenes

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.View

/**
 * Draws a [Scene] at most 30 times a second (15 when drawing is slow). Runs only between [start] and [stop], and
 * pauses while detached or in a hidden window. A drawing error stops the scene, hides the view and keeps scenes
 * off for the rest of the process.
 */
class SceneView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    private var scene: Scene? = null
    private var source: FrameSource? = null
    private var started = false
    private var attached = true
    private var windowVisible = true
    private var startNanos = -1L
    private var frameNanos = 0L
    private var lastDrawnNanos = Long.MIN_VALUE
    private val samples = LongArray(SLOW_WINDOW)
    private var sampleCount = 0
    private var sampleIndex = 0
    private var sampleSum = 0L

    var drawnFrames = 0
        private set

    /** Milliseconds between drawn frames: 33.333 normally, 66.667 once drawing proved slow. */
    var frameIntervalMs = FRAME_MS_30
        private set

    /** The frame callback asked for a draw that has not happened yet. */
    internal var drawRequested = false
        private set

    val isStarted: Boolean get() = started

    private val frameCallback: (Long) -> Unit = { now -> onFrame(now) }

    fun start(scene: Scene) {
        if (failedThisProcess) return
        stopInternal()
        this.scene = scene
        if (width > 0 && height > 0) scene.size(width, height)
        started = true
        startNanos = -1L
        lastDrawnNanos = Long.MIN_VALUE
        sampleCount = 0; sampleIndex = 0; sampleSum = 0L
        frameIntervalMs = FRAME_MS_30
        resumeIfAllowed()
    }

    fun stop() {
        stopInternal()
        scene = null
    }

    private fun stopInternal() {
        started = false
        drawRequested = false
        source?.cancel()
    }

    private fun canRun() = started && attached && windowVisible

    private fun resumeIfAllowed() {
        if (!canRun()) return
        val src = source ?: frameSourceFactory().also { source = it }
        src.post(frameCallback)
    }

    private fun pause() { source?.cancel() }

    private fun onFrame(now: Long) {
        if (!canRun()) return
        frameNanos = now
        if (startNanos < 0) startNanos = now
        if (lastDrawnNanos == Long.MIN_VALUE || (now - lastDrawnNanos) / 1e6 >= frameIntervalMs - SLACK_MS) {
            lastDrawnNanos = now
            drawRequested = true
            invalidate()
        }
        source?.post(frameCallback)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        scene?.size(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        drawRequested = false
        val s = scene ?: return
        if (!started) return
        try {
            val t0 = nanoClock()
            s.draw(canvas, (frameNanos - startNanos) / 1e9f)
            val took = nanoClock() - t0
            drawnFrames++
            recordDuration(took)
        } catch (e: RuntimeException) {
            Log.w("SongHome", "scene failed; stopping animated backgrounds", e)
            failedThisProcess = true
            stop()
            visibility = GONE
        }
    }

    private fun recordDuration(took: Long) {
        sampleSum += took - samples[sampleIndex]
        samples[sampleIndex] = took
        sampleIndex = (sampleIndex + 1) % SLOW_WINDOW
        if (sampleCount < SLOW_WINDOW) sampleCount++
        if (sampleCount == SLOW_WINDOW && sampleSum / SLOW_WINDOW / 1e6 > SLOW_FRAME_MS) frameIntervalMs = FRAME_MS_15
    }

    public override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        resumeIfAllowed()
    }

    public override fun onDetachedFromWindow() {
        attached = false
        pause()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowVisible = visibility == VISIBLE
        if (windowVisible) resumeIfAllowed() else pause()
    }

    companion object {
        const val FRAME_MS_30 = 33.333
        const val FRAME_MS_15 = 66.667
        const val SLACK_MS = 2.0
        const val SLOW_FRAME_MS = 12
        const val SLOW_WINDOW = 60

        @Volatile var failedThisProcess = false
        var frameSourceFactory: () -> FrameSource = { ChoreographerFrameSource() }
        var nanoClock: () -> Long = { SystemClock.elapsedRealtimeNanos() }

        internal fun resetForTest() {
            failedThisProcess = false
            frameSourceFactory = { ChoreographerFrameSource() }
            nanoClock = { SystemClock.elapsedRealtimeNanos() }
        }
    }
}
