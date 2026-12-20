package app.songhome.launcher.widgets

import android.os.StrictMode

/**
 * The one documented exception to "no disk or binder work on the main thread": the AppWidgetHost calls that
 * must run on main (start/stop listening, createView, the configure screen) run inside this scope, which
 * allows disk reads for [block] only and restores the thread's policy afterwards.
 */
object StrictModeScope {
    inline fun <T> allowDiskReads(block: () -> T): T {
        val old = StrictMode.allowThreadDiskReads()
        try {
            return block()
        } finally {
            StrictMode.setThreadPolicy(old)
        }
    }
}
