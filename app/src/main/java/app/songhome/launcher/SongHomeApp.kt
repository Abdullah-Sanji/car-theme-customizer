package app.songhome.launcher

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import app.songhome.launcher.safety.CrashRecorder
import app.songhome.launcher.safety.GuardClient
import app.songhome.launcher.safety.SafetyLog

class SongHomeApp : Application() {
    /** Non-null only in the main (UI) process. */
    var guardClient: GuardClient? = null
        private set

    override fun onCreate() {
        super.onCreate()
        CrashRecorder.install(this) // every process, :guard included; no disk work here
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectAll().penaltyDeath().build()
            )
        }
        if (getProcessName() == packageName) {
            // Watched for as long as this process lives, independent of any activity.
            guardClient = GuardClient(this).also { it.bind() }
            DebugHooks.install(this)
            // Class-load and JIT the safety-log reader off the main thread, so HomeActivity's 300 ms
            // verdict wait is not spent on cold-start work (slow head units, software emulators).
            Thread({
                try { SafetyLog.forContext(this).events() } catch (t: Throwable) { }
            }, "songhome-prewarm").apply { isDaemon = true }.start()
        }
    }
}
