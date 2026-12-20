package app.songhome.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.songhome.launcher.safety.HomeSwitch

/**
 * The one "Song Home" icon. Never disabled. Asks (off the main thread) whether Song Home is switched on:
 * on, it opens Home exactly as v0.3.0 did; off, or if anything fails, it opens Settings. Then it finishes.
 */
class EntryActivity : Activity() {
    private var routed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Background.run(onError = { route(false) }) {
            val on = homeEnabled(applicationContext)
            Background.post { route(on) }
        }
    }

    private fun route(on: Boolean) {
        if (routed || isDestroyed) return
        routed = true
        if (on) {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(packageName, ALIAS))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            try {
                starter(this, home)
            } catch (e: ActivityNotFoundException) {
                openSettings()
            } catch (e: SecurityException) {
                openSettings()
            } catch (e: IllegalArgumentException) {
                openSettings()
            }
        } else {
            openSettings()
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        const val ALIAS = "app.songhome.launcher.HomeAlias"

        /** Test seam; restore with [resetForTest]. */
        @Volatile
        var homeEnabled: (Context) -> Boolean = { HomeSwitch.isOurHomeEnabled(it) }

        /** Test seam for the Home start; restore with [resetForTest]. */
        @Volatile
        internal var starter: (Activity, Intent) -> Unit = { a, i -> a.startActivity(i) }

        fun resetForTest() {
            homeEnabled = { HomeSwitch.isOurHomeEnabled(it) }
            starter = { a, i -> a.startActivity(i) }
        }
    }
}
