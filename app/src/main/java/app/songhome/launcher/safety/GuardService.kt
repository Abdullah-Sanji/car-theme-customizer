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
import android.util.Log
import java.io.File

/**
 * Runs in the separate `:guard` process. The UI process binds (from SongHomeApp), says HELLO and
 * sends heartbeats; a tick every second on our own thread lets [GuardMonitor] kill a frozen UI and,
 * after repeated trouble, hand HOME back to BYD. Messages and ticks share one HandlerThread, so the
 * monitor needs no locks and nothing here touches the disk on the main thread. USB file IO never runs
 * on that thread (see [startStartupScan]).
 */
class GuardService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var messenger: Messenger
    private lateinit var monitor: GuardMonitor

    internal val workLooper: Looper get() = thread.looper
    internal val monitorForTest: GuardMonitor get() = monitor
    /** The start-up USB scan's thread, so tests can wait for it. */
    @Volatile internal var startupScanThread: Thread? = null
        private set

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
                // Receipt is stamped with uptimeMillis, the same clock the monitor ticks on.
                when (msg.what) {
                    MSG_HELLO -> {
                        Log.d(TAG, "armed: UI pid ${msg.arg1} connected")
                        monitor.onHello(msg.arg1, SystemClock.uptimeMillis())
                    }
                    MSG_HEARTBEAT -> monitor.onHeartbeat(msg.arg1, SystemClock.uptimeMillis())
                }
            }
        }
        messenger = Messenger(handler)
        // Built on the guard thread (filesDir touches the disk). Posted before any binder message
        // can arrive, so the monitor exists before the first HELLO is handled.
        handler.post {
            monitor = GuardMonitor(
                clock = SystemClock::uptimeMillis,
                killUi = ::killUi,
                log = SafetyLog.forContext(this),
                handBack = { reason ->
                    Log.d(TAG, "hand-back to BYD home: $reason")
                    HomeSwitch.handBackToByd(applicationContext, reason)
                },
                isAlive = { pid -> File("/proc/$pid").exists() },
            )
            handler.postDelayed(tick, TICK_MS)
        }
        startStartupScan()
    }

    /**
     * A stick already plugged in when the guard starts counts too. The scan lists USB volumes, which can
     * hang on a bad stick, so it runs on its own daemon thread: never on the guard thread, where a hung
     * listFiles() would stop the ticks and blind the watchdog.
     */
    private fun startStartupScan() {
        val ctx = applicationContext
        startupScanThread = Thread({
            try {
                UsbRescue.scanAndHandBack(ctx, RescueScanner.factory())
            } catch (t: Throwable) {
                Log.w(TAG, "start-up USB rescue scan failed", t)
            }
        }, "songhome-guard-usb-scan").apply {
            isDaemon = true
            start()
        }
    }

    private fun killUi(pid: Int) {
        if (pid <= 0 || pid == Process.myPid()) return
        Log.d(TAG, "FREEZE: killing UI pid $pid")
        Process.killProcess(pid)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely() // a tick already running (kill → hand back → record) finishes first
        super.onDestroy()
    }

    companion object {
        const val TAG = "SongHomeGuard"
        const val MSG_HEARTBEAT = 1
        const val MSG_HELLO = 3
        const val TICK_MS = GuardMonitor.TICK_MS
    }
}
