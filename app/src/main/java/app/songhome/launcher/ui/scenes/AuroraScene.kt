package app.songhome.launcher.ui.scenes

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import app.songhome.launcher.ui.Palette

/** Three soft, waving bands of colour over the home background. */
class AuroraScene(private val accent: Int) : Scene {
    private val paint = Paint().apply { isAntiAlias = true }
    private val path = Path()
    private val ys = FloatArray(STEPS + 1)
    private var shaders: Array<LinearGradient>? = null
    private var w = 0
    private var h = 0

    override fun size(w: Int, h: Int) {
        this.w = w
        this.h = h
        if (w <= 0 || h <= 0) { shaders = null; return }
        val colors = intArrayOf(accent or 0xFF000000.toInt(), Scenes.hsv(accent, 60f, 1f), 0xFF1FC7B6.toInt())
        shaders = Array(3) { i ->
            val c = colors[i]
            LinearGradient(
                0f, 0f, 0f, 0.35f * h,
                (c and 0x00FFFFFF) or 0x66000000, c and 0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
        }
    }

    override fun draw(c: Canvas, tSec: Float) {
        c.drawColor(Palette.background)
        val sh = shaders ?: return
        val wf = w.toFloat()
        val hf = h.toFloat()
        val t = tSec
        val twoPi = (2.0 * Math.PI).toFloat()
        for (i in 0 until 3) {
            val base = hf * (0.25f + 0.12f * i)
            for (k in 0..STEPS) {
                val x = wf * k / STEPS
                ys[k] = base +
                    0.06f * hf * Math.sin((twoPi * 1.2f * x / wf + 0.4f * t + i).toDouble()).toFloat() +
                    0.03f * hf * Math.sin((twoPi * 2.7f * x / wf - 0.25f * t).toDouble()).toFloat()
            }
            // Shapes are drawn relative to the band's base so the shader (0..0.35h) travels with it.
            path.rewind()
            for (k in 0..STEPS) {
                val x = wf * k / STEPS
                if (k == 0) path.moveTo(x, ys[k] - base) else path.lineTo(x, ys[k] - base)
            }
            for (k in STEPS downTo 0) path.lineTo(wf * k / STEPS, ys[k] - base + 0.35f * hf)
            path.close()
            paint.shader = sh[i]
            val save = c.save()
            c.translate(0f, base)
            c.drawPath(path, paint)
            c.restoreToCount(save)
        }
    }

    companion object { private const val STEPS = 32 }
}
