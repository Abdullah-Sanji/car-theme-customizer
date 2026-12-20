package app.songhome.launcher.ui

import android.view.View
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.settings.BackgroundChoice
import app.songhome.launcher.ui.scenes.SceneView
import app.songhome.launcher.ui.scenes.Scenes

/**
 * Runs the animated background of Home. A scene starts only through Home's heavy-feature gate (so never in safe
 * mode or before a normal start), and stops when Home is not on screen.
 */
class HomeBackground(private val activity: HomeActivity, private val sceneView: SceneView) {
    private var wanted: BackgroundChoice = BackgroundChoice.Plain
    private var gate: Any? = null
    private var running: String? = null

    /** [choice] is what the prefs and startup state call for; [started] is whether Home is started. */
    fun apply(choice: BackgroundChoice, started: Boolean) {
        wanted = choice
        if (choice is BackgroundChoice.Scene && started) startScene(choice.id) else halt()
    }

    fun onStop() { halt() }

    private fun startScene(id: String) {
        if (running == id && gate == null) return
        halt()
        running = id
        gate = activity.whenHeavyFeaturesAllowed(
            onAllowed = {
                gate = null
                val scene = Scenes.create(id, Palette.accent, activity.resources.displayMetrics.density)
                if (scene == null) { plain() } else {
                    sceneView.visibility = View.VISIBLE
                    sceneView.start(scene)
                }
            },
            onDenied = { plain() },
        )
    }

    private fun halt() {
        activity.cancelHeavyFeatureGate(gate)
        gate = null
        running = null
        plain()
    }

    private fun plain() {
        sceneView.stop()
        sceneView.visibility = View.GONE
    }
}
