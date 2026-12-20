package app.songhome.launcher.ui.scenes

import android.view.Choreographer

/** Display frame callbacks; a seam so tests drive frames by hand. At most one callback is pending. */
interface FrameSource {
    fun post(cb: (Long) -> Unit)
    fun cancel()
}

class ChoreographerFrameSource : FrameSource {
    private val choreographer = Choreographer.getInstance()
    private var pending: Choreographer.FrameCallback? = null

    override fun post(cb: (Long) -> Unit) {
        cancel()
        val fc = Choreographer.FrameCallback { nanos -> pending = null; cb(nanos) }
        pending = fc
        choreographer.postFrameCallback(fc)
    }

    override fun cancel() {
        pending?.let { choreographer.removeFrameCallback(it) }
        pending = null
    }
}
