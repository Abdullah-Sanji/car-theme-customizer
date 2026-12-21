package app.songhome.launcher.ui.scenes

import app.songhome.launcher.R
import android.graphics.Canvas
import android.graphics.Color

/**
 * An animated background drawn by Song Home. Allocate only in the constructor and [size]; [draw] runs up to
 * 30 times a second and must not create objects.
 */
interface Scene {
    fun size(w: Int, h: Int)
    fun draw(c: Canvas, tSec: Float)
}

object Scenes {
    val IDS = listOf("gradient", "stars", "aurora")

    val LABELS: Map<String, Int> = linkedMapOf(
        "gradient" to R.string.scene_gradient,
        "stars" to R.string.scene_stars,
        "aurora" to R.string.scene_aurora,
    )

    fun create(id: String, accent: Int, density: Float): Scene? = when (id) {
        "gradient" -> GradientScene(accent)
        "stars" -> StarfieldScene(density)
        "aurora" -> AuroraScene(accent)
        else -> null
    }

    /** [color] with its hue turned by [hueShift] degrees and its value scaled by [vScale]; opaque. */
    internal fun hsv(color: Int, hueShift: Float, vScale: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + hueShift + 360f) % 360f
        hsv[2] = (hsv[2] * vScale).coerceIn(0f, 1f)
        return Color.HSVToColor(0xFF, hsv)
    }
}
