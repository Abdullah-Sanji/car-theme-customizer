package app.songhome.launcher

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode

class SongHomeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectAll().penaltyDeath().build()
            )
        }
    }
}
