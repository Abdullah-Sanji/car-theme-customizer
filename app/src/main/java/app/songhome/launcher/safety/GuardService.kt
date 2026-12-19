package app.songhome.launcher.safety

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock

/**
 * Runs in the separate `:guard` process. The UI binds and sends heartbeats; a tick every second on
 * our own thread lets [GuardMonitor] kill a frozen UI and, after repeated trouble, hand HOME back
 * to BYD. Everything (messages and ticks) runs on one HandlerThread, so the monitor needs no locks
 * and nothing here touches the disk on the main thread.
 */
class GuardService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var messenger: Messenger
    private lateinit var monitor: GuardMonitor

    internal val workLooper: Looper get() = thread.looper
    internal val monitorForTest: GuardMonitor get() = monitor

    private val tick = object : Runnable {
        override fun run() {
            monitor.tick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("songhome-guard").apply { start() }
        handler = object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    MSG_HEARTBEAT -> monitor.onHeartbeat(msg.arg1, SystemClock.elapsedRealtime())
                    MSG_STOP -> monitor.onStop()
                }
            }
        }
        messenger = Messenger(handler)
        // Built on the guard thread (filesDir touches the disk). Posted before any binder message
        // can arrive, so the monitor exists before the first heartbeat is handled.
        handler.post {
            monitor = GuardMonitor(
                clock = SystemClock::elapsedRealtime,
                killUi = { pid -> if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid) },
                log = SafetyLog.forContext(this),
                handBack = { reason -> HomeSwitch.handBackToByd(applicationContext, reason) },
            )
            handler.postDelayed(tick, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely() // a tick already running (kill → record → hand back) finishes first
        super.onDestroy()
    }

    companion object {
        const val MSG_HEARTBEAT = 1
        const val MSG_STOP = 2
        const val TICK_MS = 1_000L
    }
}
