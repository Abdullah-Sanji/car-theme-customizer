package app.songhome.launcher.safety

import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process

/**
 * Owned by the UI process (SongHomeApp), not by any activity: the guard watches the process for as
 * long as it lives. [start] is called when the guard connects (any thread): it says HELLO, then the
 * [looper]'s (main) thread sends a HEARTBEAT every second. If the main thread freezes, the beats stop.
 */
class Heartbeat(looper: Looper) {
    private val handler = Handler(looper)
    @Volatile private var guard: Messenger? = null

    private val beat = object : Runnable {
        override fun run() {
            send(guard ?: return, GuardService.MSG_HEARTBEAT)
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    /** Guard (re)connected. Safe from any thread; restarting never doubles the beat loop. */
    fun start(binder: IBinder) {
        val m = Messenger(binder)
        guard = m
        send(m, GuardService.MSG_HELLO) // before the first beat is even posted
        handler.removeCallbacks(beat)
        handler.post(beat)
    }

    /** Guard disconnected: stop sending until the next [start]. Safe from any thread. */
    fun stop() {
        guard = null
        handler.removeCallbacks(beat)
    }

    private fun send(to: Messenger, what: Int) {
        try {
            to.send(Message.obtain(null, what, Process.myPid(), 0))
        } catch (t: Throwable) {
            // guard died (DeadObjectException); the binding reconnects and calls start() again
        }
    }

    companion object {
        const val INTERVAL_MS = 1_000L
    }
}
