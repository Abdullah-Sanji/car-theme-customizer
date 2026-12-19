package app.songhome.launcher

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import app.songhome.launcher.safety.CrashRecorder

class SongHomeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashRecorder.install(this) // every process, :guard included; no disk work here
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectAll().penaltyDeath().build()
            )
        }
    }
}
