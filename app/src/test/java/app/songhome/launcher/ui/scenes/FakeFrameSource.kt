package app.songhome.launcher.ui.scenes

/** A frame source the test drives by hand: [pending] is the one callback posted, if any. */
class FakeFrameSource : FrameSource {
    var pending: ((Long) -> Unit)? = null
    var posts = 0

    override fun post(cb: (Long) -> Unit) { pending = cb; posts++ }
    override fun cancel() { pending = null }

    /** Delivers a frame at [nanos]; the callback may post the next one. */
    fun fire(nanos: Long) {
        val cb = pending ?: return
        pending = null
        cb(nanos)
    }
}
