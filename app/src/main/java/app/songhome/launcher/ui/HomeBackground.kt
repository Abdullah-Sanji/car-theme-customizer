package app.songhome.launcher.ui

import android.view.View
import android.widget.ImageView
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.settings.BackgroundChoice
import app.songhome.launcher.ui.scenes.SceneView
import app.songhome.launcher.ui.scenes.Scenes

/**
 * Runs the moving backgrounds of Home: a scene, or the slideshow (on the wallpaper picture view, crossfading through
 * the view above it). Each starts only through Home's heavy-feature gate (so never in safe mode or before a normal
 * start), and stops when Home is not on screen. Pictures (day or night) are not run here: Home shows them itself.
 */
class HomeBackground(
    private val activity: HomeActivity,
    private val sceneView: SceneView,
    private val pictureView: ImageView? = null,
    private val nextView: ImageView? = null,
) {
    private var wanted: BackgroundChoice = BackgroundChoice.Plain
    private var gate: Any? = null
    private var running: String? = null
    private var player: SlideshowPlayer? = null
    private var slideshowOn = false

    /** [choice] is what the prefs and startup state call for; [started] is whether Home is started. */
    fun apply(choice: BackgroundChoice, started: Boolean) {
        wanted = choice
        when {
            choice is BackgroundChoice.Scene && started -> startScene(choice.id)
            choice is BackgroundChoice.Slideshow && started && pictureView != null && nextView != null -> startSlideshow(choice)
            else -> halt()
        }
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

    private fun startSlideshow(choice: BackgroundChoice.Slideshow) {
        val key = "slideshow:${choice.dir.path}:${choice.minutes}"
        if (running == key && gate == null) return
        halt()
        running = key
        gate = activity.whenHeavyFeaturesAllowed(
            onAllowed = {
                gate = null
                val p = player ?: SlideshowPlayer(pictureView!!, nextView!!).also { player = it }
                slideshowOn = true
                p.start(choice.dir, choice.minutes)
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
        if (slideshowOn) {
            // Only what the slideshow put there is taken away; a picture Home shows itself stays.
            slideshowOn = false
            player?.stop()
            pictureView?.setImageDrawable(null)
            pictureView?.visibility = View.GONE
            nextView?.visibility = View.GONE
        }
    }
}
