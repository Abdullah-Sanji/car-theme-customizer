package app.songhome.launcher.safety

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Declared in the manifest in `:guard`, so Android starts that process for ACTION_MEDIA_MOUNTED even
 * when no Song Home process is alive (it is on the implicit-broadcast exemption list). The system
 * mounts a stick before its files are always readable, so the scan is retried at 0, 2 and 5 s, off
 * the main thread, while the broadcast is held open with goAsync().
 */
class UsbRescueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_MOUNTED) return
        val ctx = context.applicationContext ?: context
        val pending = goAsync() // null when invoked directly (tests)
        attempt(ctx, 0, pending)
    }

    private fun attempt(ctx: Context, index: Int, pending: PendingResult?) {
        val delay = if (index == 0) DELAYS_MS[0] else DELAYS_MS[index] - DELAYS_MS[index - 1]
        scheduler(delay) {
            var found = false
            try {
                found = UsbRescue.scanAndHandBack(ctx, RescueScanner.factory())
            } catch (t: Throwable) {
                Log.w(GuardService.TAG, "USB rescue attempt $index failed", t)
            }
            if (found || index == DELAYS_MS.lastIndex) {
                try { pending?.finish() } catch (t: Throwable) {
                    Log.w(GuardService.TAG, "finishing broadcast failed", t)
                }
            } else {
                attempt(ctx, index + 1, pending)
            }
        }
    }

    companion object {
        val DELAYS_MS = longArrayOf(0L, 2_000L, 5_000L)

        private val handler: Handler by lazy {
            Handler(HandlerThread("songhome-usb-rescue").apply { start() }.looper)
        }

        /** Runs the task after delayMs off the main thread. Replaceable so tests needn't sleep. */
        @Volatile
        var scheduler: (Long, () -> Unit) -> Unit = { delayMs, task -> handler.postDelayed(task, delayMs) }
    }
}

/** The check shared by the guard's start-up scan and the mount receiver. Call off the main thread. */
object UsbRescue {
    private val loggedNoPermission = AtomicBoolean(false)

    internal fun resetForTest() = loggedNoPermission.set(false)

    /** Returns true if a rescue file was found (whether or not a hand-back was still needed). */
    fun scanAndHandBack(ctx: Context, scanner: RescueScanner): Boolean {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                if (loggedNoPermission.compareAndSet(false, true)) {
                    Log.w(GuardService.TAG, "USB rescue scan skipped: READ_EXTERNAL_STORAGE not granted")
                }
                return false
            }
            if (scanner.findRescueFile() == null) return false
            if (!HomeSwitch.isOurHomeEnabled(ctx)) return true // already handed back: no second notification
            Log.d(GuardService.TAG, "USB rescue file found")
            HomeSwitch.handBackToByd(ctx, "USB rescue file found")
            return true
        } catch (t: Throwable) {
            Log.w(GuardService.TAG, "USB rescue scan failed", t)
            return false
        }
    }
}
