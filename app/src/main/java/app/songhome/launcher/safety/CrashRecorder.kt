package app.songhome.launcher.safety

import android.content.Context
import android.os.StrictMode

/** Records a CRASH event before the process dies, then lets the previous handler do its job. */
object CrashRecorder {
    private class Handler(
        private val appContext: Context,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                // The process is dying: a small synchronous write is fine. Lift the debug StrictMode
                // policy first, otherwise penaltyDeath would abort the write and lose the event.
                StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
                SafetyLog.forContext(appContext).record(SafetyEvent(EventKind.CRASH, System.currentTimeMillis()))
            } catch (ignored: Throwable) {
                // never let recording get in the way of the normal crash handling
            } finally {
                previous?.uncaughtException(t, e)
            }
        }
    }

    /** Idempotent. Does no disk work now: the log file is resolved only when a crash happens. */
    fun install(ctx: Context) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(ctx.applicationContext ?: ctx, current))
    }
}
