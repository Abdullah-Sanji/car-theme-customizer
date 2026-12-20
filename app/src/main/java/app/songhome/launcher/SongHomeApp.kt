package app.songhome.launcher

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import app.songhome.launcher.safety.CrashRecorder
import app.songhome.launcher.safety.GuardClient
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperFiles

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
            Prefs.ensureLoading(this) // off the main thread; sets the accent when done
            WallpaperFiles.scheduleStartupReconcile(this) // off the main thread, after the prefs load
        }
    }
}
