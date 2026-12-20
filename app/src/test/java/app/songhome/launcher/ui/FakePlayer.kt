package app.songhome.launcher.ui

import android.os.Looper
import android.view.Surface
import java.io.FileDescriptor

/** Records calls (and whether they ran on the main thread); tests drive the callbacks. */
class FakePlayer : MediaPlayerLike {
    val calls = ArrayList<String>()
    val mainThreadCalls = ArrayList<String>()
    var callbacks: MediaPlayerLike.Callbacks? = null
        private set
    var volume: Pair<Float, Float>? = null
    var looping = false
        private set
    var surface: Surface? = null
        private set
    val released get() = "release" in calls
    val playing get() = "start" in calls && !released && calls.lastIndexOf("pause") < calls.lastIndexOf("start")
    var failDataSource: Exception? = null

    private fun rec(name: String) {
        calls.add(name)
        if (Looper.myLooper() == Looper.getMainLooper()) mainThreadCalls.add(name)
    }

    override fun setCallbacks(callbacks: MediaPlayerLike.Callbacks) { rec("setCallbacks"); this.callbacks = callbacks }
    override fun setDataSource(fd: FileDescriptor) {
        rec("setDataSource")
        failDataSource?.let { throw it }
    }
    override fun setSurface(surface: Surface?) { rec("setSurface"); this.surface = surface }
    override fun setVolume(left: Float, right: Float) { rec("setVolume"); volume = left to right }
    override fun setLooping(looping: Boolean) { rec("setLooping"); this.looping = looping }
    override fun prepareAsync() = rec("prepareAsync")
    override fun start() = rec("start")
    override fun pause() = rec("pause")
    override fun release() = rec("release")
}
