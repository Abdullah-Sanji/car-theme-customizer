package app.songhome.launcher.apps

import android.content.Context
import android.content.Intent

/** Finds the music apps on the device for the "Music apps" card's picker group. */
object MusicApps {
    const val SERVICE_ACTION = "android.media.browse.MediaBrowserService"
    val KNOWN: Set<String> = setOf("com.anghami", "com.spotify.music", "com.google.android.apps.youtube.music", "com.ilv.vradio")

    /** Packages that offer a MediaBrowserService, plus the [KNOWN] ones that are installed. PackageManager: off main only. */
    fun listBlocking(ctx: Context): Set<String> {
        val pm = ctx.packageManager
        val found = LinkedHashSet<String>()
        try {
            pm.queryIntentServices(Intent(SERVICE_ACTION), 0).forEach { r -> r.serviceInfo?.packageName?.let { found.add(it) } }
        } catch (e: RuntimeException) {
            // keep what the known list gives
        }
        for (pkg in KNOWN) {
            try {
                pm.getApplicationInfo(pkg, 0)
                found.add(pkg)
            } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
                // not installed
            }
        }
        found.remove(ctx.packageName)
        return found
    }
}
