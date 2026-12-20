package app.songhome.launcher.ui.scenes

import android.view.Choreographer

/** Display frame callbacks; a seam so tests drive frames by hand. At most one callback is pending. */
interface FrameSource {
    fun post(cb: (Long) -> Unit)
    fun cancel()
}

class ChoreographerFrameSource : FrameSource {
    private val choreographer = Choreographer.getInstance()
    private var cb: ((Long) -> Unit)? = null
    private var scheduled = false
    private val frameCallback = Choreographer.FrameCallback { nanos ->
        scheduled = false
        val c = cb
        cb = null
        c?.invoke(nanos)
    }

    override fun post(cb: (Long) -> Unit) {
        cancel()
        this.cb = cb
        scheduled = true
        choreographer.postFrameCallback(frameCallback)
    }

    override fun cancel() {
        if (scheduled) choreographer.removeFrameCallback(frameCallback)
        scheduled = false
        cb = null
    }
}
