package app.songhome.launcher.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSurfaceView

/**
 * Robolectric's SurfaceView never creates a surface (its fake holder returns null). Tests hand the view's
 * SurfaceHolder.Callback a holder with a real [Surface], as the platform would; [releaseAll] frees them.
 */
class TestSurfaces {
    private val made = ArrayList<Pair<Surface, SurfaceTexture>>()

    inner class Holder : ShadowSurfaceView.FakeSurfaceHolder() {
        private val s: Surface = SurfaceTexture(0).let { st -> Surface(st).also { made.add(it to st) } }
        override fun getSurface(): Surface = s
    }

    fun callback(sv: SurfaceView): SurfaceHolder.Callback = shadowOf(sv).fakeSurfaceHolder.callbacks.single()

    /** surfaceCreated + surfaceChanged on [sv]'s callback; returns the holder used. */
    fun create(sv: SurfaceView, w: Int = 1, h: Int = 1): Holder {
        val holder = Holder()
        callback(sv).surfaceCreated(holder)
        callback(sv).surfaceChanged(holder, 0, w, h)
        return holder
    }

    fun destroy(sv: SurfaceView, holder: SurfaceHolder) = callback(sv).surfaceDestroyed(holder)

    fun releaseAll() {
        for ((s, st) in made) { s.release(); st.release() }
        made.clear()
    }
}
