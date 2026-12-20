package app.songhome.launcher.ui.scenes

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import app.songhome.launcher.ui.Palette

/** A slowly turning diagonal gradient of the accent colour into the home background. */
class GradientScene(private val accent: Int) : Scene {
    private val paint = Paint()
    private val matrix = Matrix()
    private var shader: LinearGradient? = null
    private var w = 0
    private var h = 0

    override fun size(w: Int, h: Int) {
        this.w = w
        this.h = h
        if (w <= 0 || h <= 0) { shader = null; return }
        // Long enough that turning it never shows an edge: the gradient line is as long as the diagonal.
        val d = Math.hypot(w.toDouble(), h.toDouble()).toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val s = LinearGradient(
            cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2,
            intArrayOf(Scenes.hsv(accent, 0f, 0.45f), Scenes.hsv(accent, 40f, 0.35f), Palette.background),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        shader = s
        paint.shader = s
    }

    override fun draw(c: Canvas, tSec: Float) {
        val s = shader ?: return
        matrix.setRotate((tSec * 6f) % 360f, w / 2f, h / 2f)
        s.setLocalMatrix(matrix)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }
}
