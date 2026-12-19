package app.songhome.launcher.safety

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Registered by [GuardService] (in `:guard`) for ACTION_MEDIA_MOUNTED. The scan is file IO, so it
 * always runs on [handler]'s thread (the guard HandlerThread), never on the thread that delivers
 * the broadcast.
 */
class UsbRescueReceiver(private val handler: Handler) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_MOUNTED) return
        val ctx = context.applicationContext ?: context
        if (Thread.currentThread() === handler.looper.thread) scan(ctx) else handler.post { scan(ctx) }
    }

    private fun scan(ctx: Context) {
        UsbRescue.scanAndHandBack(ctx, RescueScanner.factory())
    }

    companion object {
        fun filter() = IntentFilter(Intent.ACTION_MEDIA_MOUNTED).apply { addDataScheme("file") }
    }
}

/** The check shared by the guard's start-up scan and the mount receiver. Call off the main thread. */
object UsbRescue {
    private val loggedNoPermission = AtomicBoolean(false)

    internal fun resetForTest() = loggedNoPermission.set(false)

    fun scanAndHandBack(ctx: Context, scanner: RescueScanner) {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                if (loggedNoPermission.compareAndSet(false, true)) {
                    Log.w(GuardService.TAG, "USB rescue scan skipped: READ_EXTERNAL_STORAGE not granted")
                }
                return
            }
            if (scanner.findRescueFile() == null) return
            if (!HomeSwitch.isOurHomeEnabled(ctx)) return // already handed back: no second notification
            Log.d(GuardService.TAG, "USB rescue file found")
            HomeSwitch.handBackToByd(ctx, "USB rescue file found")
        } catch (t: Throwable) {
            Log.w(GuardService.TAG, "USB rescue scan failed", t)
        }
    }
}
