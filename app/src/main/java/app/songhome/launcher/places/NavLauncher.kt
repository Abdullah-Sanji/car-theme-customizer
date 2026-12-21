package app.songhome.launcher.places

import app.songhome.launcher.util.Lang
import app.songhome.launcher.R
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place

/** Starts turn-by-turn navigation to a [Place] in Google Maps or Waze, falling back to any geo: handler. */
object NavLauncher {
    val NO_MAPS = R.string.nav_no_maps
    val NO_WAZE = R.string.nav_no_waze
    const val MAPS_PACKAGE = "com.google.android.apps.maps"
    const val WAZE_PACKAGE = "com.waze"
    private val COORDS = Regex("""^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$""")

    internal fun coords(q: String): Pair<String, String>? =
        COORDS.matchEntire(q)?.let { it.groupValues[1] to it.groupValues[2] }

    /** `[preferred app intent, geo fallback]`. */
    fun intents(place: Place): List<Intent> {
        val q = place.query.trim()
        val preferred = when (place.app) {
            NavApp.MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(q))).setPackage(MAPS_PACKAGE)
            NavApp.WAZE -> {
                val c = coords(q)
                val uri = if (c != null) "https://waze.com/ul?ll=${c.first},${c.second}&navigate=yes"
                else "https://waze.com/ul?q=" + Uri.encode(q) + "&navigate=yes"
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(WAZE_PACKAGE)
            }
        }
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q)))
        return listOf(preferred, geo).map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    fun navigate(ctx: Context, place: Place): Boolean {
        for (intent in intents(place)) {
            try {
                ctx.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                // try the next one
            } catch (e: SecurityException) {
                // try the next one
            }
        }
        val msg = if (place.app == NavApp.WAZE) NO_WAZE else NO_MAPS
        Toast.makeText(Lang.wrap(ctx), msg, Toast.LENGTH_SHORT).show()
        return false
    }
}
