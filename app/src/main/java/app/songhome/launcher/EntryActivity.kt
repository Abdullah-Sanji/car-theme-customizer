package app.songhome.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import app.songhome.launcher.safety.HomeSwitch

/**
 * The one "Song Home" icon. Never disabled. Asks (off the main thread) whether Song Home is switched on:
 * on, it opens Home exactly as v0.3.0 did; off, or if anything fails, it opens Settings. Then it finishes.
 */
class EntryActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private var routed = false
    private val timeout = Runnable { route(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Invisible window: never swallow touches meant for the launcher underneath while we wait.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        Background.runSwitch(onError = { route(false) }) {
            val on = homeEnabled(applicationContext)
            Background.post { route(on) }
        }
        // Fail closed: if the check has not answered in time, open Settings.
        Background.main.postDelayed(timeout, TIMEOUT_MS)
    }

    override fun onDestroy() {
        Background.main.removeCallbacks(timeout)
        super.onDestroy()
    }

    private fun route(on: Boolean) {
        if (routed || isDestroyed) return
        routed = true
        Background.main.removeCallbacks(timeout)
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
        const val TIMEOUT_MS = 1500L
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
