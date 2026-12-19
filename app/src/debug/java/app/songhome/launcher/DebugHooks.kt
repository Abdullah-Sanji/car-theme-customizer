package app.songhome.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * DEBUG BUILDS ONLY (this source set is not in release). Lets a developer freeze the UI's main
 * thread to exercise the guard:
 *   adb shell am broadcast -a app.songhome.launcher.DEBUG_FREEZE
 * Only senders holding android.permission.DUMP (adb shell, system) can trigger it.
 */
object DebugHooks {
    const val ACTION_FREEZE = "app.songhome.launcher.DEBUG_FREEZE"

    // Export flags don't exist on API 29; the DUMP broadcast permission is what restricts senders.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun install(ctx: Context) {
        val main = Handler(Looper.getMainLooper())
        ctx.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                Log.d("SongHomeGuard", "DEBUG_FREEZE: blocking the main thread for 60 s")
                main.post { Thread.sleep(60_000) }
            }
        }, IntentFilter(ACTION_FREEZE), android.Manifest.permission.DUMP, main)
    }
}
