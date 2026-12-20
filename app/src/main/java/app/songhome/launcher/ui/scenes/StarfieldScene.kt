package app.songhome.launcher.ui.scenes

import android.graphics.Canvas
import android.graphics.Paint
import app.songhome.launcher.ui.Palette
import java.util.Random

/** Stars drifting toward the viewer. */
class StarfieldScene(density: Float) : Scene {
    private val xs = FloatArray(STAR_COUNT)
    private val ys = FloatArray(STAR_COUNT)
    private val zs = FloatArray(STAR_COUNT)
    private val random = Random(42)
    private val points = Array(3) { FloatArray(2 * STAR_COUNT) }
    private val counts = IntArray(3)
    private val paints = Array(3) { b ->
        Paint().apply {
            color = 0xFFFFFFFF.toInt()
            alpha = ALPHAS[b]
            strokeWidth = (b + 1) * density
            strokeCap = Paint.Cap.ROUND
        }
    }
    private var w = 0
    private var h = 0
    private var lastT = 0f

    init {
        for (i in 0 until STAR_COUNT) {
            xs[i] = random.nextFloat() * 2f - 1f
            ys[i] = random.nextFloat() * 2f - 1f
            zs[i] = 0.02f + random.nextFloat() * 0.98f
        }
    }

    override fun size(w: Int, h: Int) { this.w = w; this.h = h }

    override fun draw(c: Canvas, tSec: Float) {
        val dt = (tSec - lastT).coerceIn(0f, 0.1f)
        lastT = tSec
        c.drawColor(Palette.background)
        if (w <= 0 || h <= 0) return
        val cx = w / 2f
        val cy = h / 2f
        counts[0] = 0; counts[1] = 0; counts[2] = 0
        for (i in 0 until STAR_COUNT) {
            var z = zs[i] - 0.05f * dt
            if (z < 0.02f) {
                z = 1f
                xs[i] = random.nextFloat() * 2f - 1f
                ys[i] = random.nextFloat() * 2f - 1f
            }
            zs[i] = z
            val sx = cx + xs[i] / z * cx * 0.5f
            val sy = cy + ys[i] / z * cy * 0.5f
            if (sx < 0f || sx >= w || sy < 0f || sy >= h) continue
            val b = if (z > 0.66f) 0 else if (z > 0.33f) 1 else 2
            val arr = points[b]
            val n = counts[b]
            arr[2 * n] = sx
            arr[2 * n + 1] = sy
            counts[b] = n + 1
        }
        for (b in 0 until 3) if (counts[b] > 0) c.drawPoints(points[b], 0, counts[b] * 2, paints[b])
    }

    companion object {
        const val STAR_COUNT = 160
        private val ALPHAS = intArrayOf(0x66, 0xAA, 0xFF)
    }
}
