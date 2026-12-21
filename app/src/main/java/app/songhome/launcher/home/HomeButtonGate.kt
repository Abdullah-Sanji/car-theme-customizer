package app.songhome.launcher.home

import android.content.Intent
import android.os.SystemClock

/** Process-wide state shared by the accessibility service, Settings and the app launcher. */
object HomeButtonGate {
    @Volatile var policy: HomeButtonPolicy = HomeButtonPolicy(OWN_PACKAGE)
        private set
    @Volatile var connected: Boolean = false
    @Volatile var targetsAt: Long = 0L
    @Volatile var clock: () -> Long = { SystemClock.elapsedRealtime() }

    /** Main thread, in memory only: a deliberate open of BYD's launcher by the driver suppresses the redirect. */
    fun noteIfOtherHome(intent: Intent?, now: Long = clock()) {
        try {
            val pkg = intent?.component?.packageName ?: intent?.`package` ?: return
            if (policy.targets.any { it.pkg == pkg }) policy.noteDeliberate(now)
        } catch (t: Throwable) {
            // never throws
        }
    }

    fun resetForTest() {
        policy = HomeButtonPolicy(OWN_PACKAGE)
        connected = false
        targetsAt = 0L
        clock = { SystemClock.elapsedRealtime() }
    }

    const val ADB_A11Y_CHECK = "settings get secure enabled_accessibility_services"
    const val ADB_A11Y_ON =
        "settings put secure enabled_accessibility_services app.songhome.launcher/app.songhome.launcher.home.HomeButtonService"
    const val ADB_A11Y_ENABLE = "settings put secure accessibility_enabled 1"
    const val ADB_A11Y_OFF = "settings put secure enabled_accessibility_services \"\""
    const val LOG_TAG = "SongHomeHB"
    private const val OWN_PACKAGE = "app.songhome.launcher"
}
