package app.songhome.launcher.widgets

import app.songhome.launcher.HomeActivity
import app.songhome.launcher.StartupState
import app.songhome.launcher.ui.HomePager
import app.songhome.launcher.personal.PersonalFiles
import app.songhome.launcher.ui.cards.PhotoFrameCardView
import app.songhome.launcher.ui.cards.WidgetCardView
import java.io.File

/**
 * HomeActivity's widget duties: listen for widget updates only while the activity is started AND the startup
 * state is NORMAL, pass the startup state to widget cards, and run [WidgetCleanup] on the first NORMAL.
 * Main thread only.
 */
class HomeWidgets(
    private val activity: HomeActivity,
    private val pager: HomePager,
    private val backend: () -> WidgetBackend,
) {
    private var started = false
    private var listening = false

    fun onStart() {
        started = true
        if (activity.startupState == StartupState.NORMAL && !listening) startListening()
    }

    fun onStop() {
        started = false
        if (listening) stopListening()
    }

    fun onDecision(state: StartupState) {
        for (grid in pager.grids) for (i in 0 until grid.childCount) {
            val v = grid.getChildAt(i)
            (v as? WidgetCardView)?.setState(state)
            (v as? PhotoFrameCardView)?.setState(state)
        }
        if (state == StartupState.NORMAL) {
            if (started && !listening) startListening()
            WidgetCleanup.runOnce(activity, backend())
            val app = activity.applicationContext
            PersonalFiles.cleanupOnce(app, { WidgetCleanup.defaultLayouts(File(app.filesDir, "layouts")) })
        } else if (listening) {
            stopListening()
        }
    }

    /** The package [pkg] was installed, removed or updated: its widget cards ask again. */
    fun onPackageChanged(pkg: String?) {
        if (pkg == null) return
        for (grid in pager.grids) for (i in 0 until grid.childCount) {
            val v = grid.getChildAt(i) as? WidgetCardView ?: continue
            if (v.card.provider.substringBefore('/') == pkg) v.reload()
        }
    }

    private fun startListening() {
        listening = true
        backend().startListening()
    }

    private fun stopListening() {
        listening = false
        backend().stopListening()
    }
}
