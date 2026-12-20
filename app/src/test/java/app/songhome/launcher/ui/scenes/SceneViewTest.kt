package app.songhome.launcher.ui.scenes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneViewTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val source = FakeFrameSource()
    private var nanos = 0L
    private val canvas = Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))

    private class CountingScene(val onDraw: () -> Unit = {}) : Scene {
        var draws = 0
        override fun size(w: Int, h: Int) {}
        override fun draw(c: Canvas, tSec: Float) { draws++; onDraw() }
    }

    @Before fun setUp() {
        SceneView.resetForTest()
        SceneView.frameSourceFactory = { source }
        SceneView.nanoClock = { nanos }
    }

    @After fun tearDown() = SceneView.resetForTest()

    private fun view() = SceneView(ctx, null)

    /** One display frame at [nanos]; draws the view if the frame callback asked for it. */
    private fun frame(v: SceneView, at: Long) {
        source.fire(at)
        if (v.drawRequested) v.draw(canvas)
    }

    private fun run(v: SceneView, frames: Int, startNanos: Long, stepNanos: Long = 16_666_667L): Long {
        var t = startNanos
        repeat(frames) { frame(v, t); t += stepNanos }
        return t
    }

    @Test fun frameRateCappedAt30() {
        val v = view()
        v.start(CountingScene())
        run(v, 60, 1_000_000_000L)
        assertTrue("drawn ${v.drawnFrames}", v.drawnFrames in 29..31)
    }

    @Test fun slowFramesDropTo15() {
        val v = view()
        v.start(CountingScene { nanos += 15_000_000L }) // each draw "takes" 15 ms
        var t = run(v, 130, 1_000_000_000L)
        assertEquals(66.667, v.frameIntervalMs, 0.01)
        val before = v.drawnFrames
        run(v, 60, t)
        assertTrue("drawn ${v.drawnFrames - before}", v.drawnFrames - before <= 16)
    }

    @Test fun stopLeavesNoPendingFrame() {
        val v = view()
        v.start(CountingScene())
        assertNotNull(source.pending)
        v.stop()
        assertNull(source.pending)
    }

    @Test fun hiddenWindowPauses() {
        val v = view()
        v.start(CountingScene())
        v.dispatchWindowVisibilityChanged(View.GONE)
        assertNull(source.pending)
        v.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertNotNull(source.pending)
    }

    @Test fun detachPauses() {
        val v = view()
        v.start(CountingScene())
        v.onDetachedFromWindow()
        assertNull(source.pending)
        v.onAttachedToWindow()
        assertNotNull(source.pending)
    }

    @Test fun drawErrorStopsAndHides() {
        val v = view()
        v.start(CountingScene { throw IllegalStateException("boom") })
        frame(v, 1_000_000_000L)
        assertEquals(View.GONE, v.visibility)
        assertNull(source.pending)
        assertFalse(v.isStarted)
        val again = view()
        again.start(CountingScene())
        assertFalse("start is refused after a failure", again.isStarted)
        assertNull(source.pending)
    }
}
