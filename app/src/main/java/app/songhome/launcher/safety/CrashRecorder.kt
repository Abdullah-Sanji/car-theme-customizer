package app.songhome.launcher.safety

import android.content.Context
import android.os.StrictMode

/**
 * Records a CRASH event before the process dies and, if that makes 2 recent problems, hands HOME back
 * to BYD right here, so a crash loop never depends on HomeActivity getting far enough to do it. Then
 * the previous handler does its job.
 */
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
                val log = SafetyLog.forContext(appContext)
                log.record(SafetyEvent(EventKind.CRASH, System.currentTimeMillis()))
                if (SafetyPolicy.verdict(log.events(), System.currentTimeMillis()) == Verdict.HAND_BACK) {
                    try {
                        HomeSwitch.handBackToByd(appContext, REASON)
                    } catch (ignored: Throwable) {
                        // handBackToByd never throws; belt and braces inside a dying process
                    }
                }
            } catch (ignored: Throwable) {
                // never let recording get in the way of the normal crash handling
            } finally {
                previous?.uncaughtException(t, e)
            }
        }
    }

    const val REASON = "Song Home crashed repeatedly"

    /** Idempotent. Does no disk work now: the log file is resolved only when a crash happens. */
    fun install(ctx: Context) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(ctx.applicationContext ?: ctx, current))
    }
}
