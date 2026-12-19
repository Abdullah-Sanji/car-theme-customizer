package app.songhome.launcher.safety

import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process

/**
 * Sends a heartbeat (what=[GuardService.MSG_HEARTBEAT], arg1=our pid) to the guard every second from
 * the given (main) looper. If the main thread freezes, the beats stop and the guard kills us.
 * Call [start] from onStart / onServiceConnected and [stop] from onStop, both on the main thread.
 */
class Heartbeat(looper: Looper) {
    private val handler = Handler(looper)
    private var guard: Messenger? = null

    private val beat = object : Runnable {
        override fun run() {
            send(GuardService.MSG_HEARTBEAT)
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start(binder: IBinder) {
        handler.removeCallbacks(beat)
        guard = Messenger(binder)
        handler.post(beat)
    }

    /** Tells the guard we're going to the background so it stops watching; safe to call when not started. */
    fun stop() {
        handler.removeCallbacks(beat)
        if (guard != null) send(GuardService.MSG_STOP)
        guard = null
    }

    private fun send(what: Int) {
        try {
            guard?.send(Message.obtain(null, what, Process.myPid(), 0))
        } catch (t: Throwable) {
            // guard died (DeadObjectException); the binding reconnects and calls start() again
        }
    }

    companion object {
        const val INTERVAL_MS = 1_000L
    }
}
