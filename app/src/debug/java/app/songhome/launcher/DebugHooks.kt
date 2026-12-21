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
    const val PROP_SHARE_DIR = "debug.songhome.sharedir"

    /**
     * `adb shell setprop debug.songhome.sharedir <path>` makes Themes and backup use that folder as its USB stick (for an
     * emulator without a USB volume). Reads the property with a short `getprop` child process: off the main thread only
     * (the share screen scans on Background). Null when unset or unreadable.
     */
    fun shareDirOverride(): java.io.File? = try {
        val p = ProcessBuilder("getprop", PROP_SHARE_DIR).redirectErrorStream(true).start()
        val v = p.inputStream.bufferedReader().use { it.readText() }.trim()
        p.waitFor()
        if (v.startsWith("/")) java.io.File(v).takeIf { it.isDirectory || it.mkdirs() } else null
    } catch (e: Exception) {
        null
    }

    const val PROP_CRASH_AFTER = "debug.songhome.crashafter"

    /**
     * `adb shell setprop debug.songhome.crashafter swap2` makes the next theme apply / restore / undo kill the process after
     * the second file was swapped (a power cut, to check recovery). Off the main thread only. Null when unset.
     */
    fun shareCrashAfter(): Int? = try {
        val p = ProcessBuilder("getprop", PROP_CRASH_AFTER).redirectErrorStream(true).start()
        val v = p.inputStream.bufferedReader().use { it.readText() }.trim()
        p.waitFor()
        Regex("^swap([1-9][0-9]?)$").matchEntire(v)?.groupValues?.get(1)?.toInt()
    } catch (e: Exception) {
        null
    }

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
