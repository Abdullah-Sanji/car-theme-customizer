package app.songhome.launcher.apps

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import app.songhome.launcher.ui.IconShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** Clips app icons to a shape. Pure drawing: no I/O. */
object IconShapes {
    /** The outline of [shape] in a [size] px square, or null for the original icon. */
    fun path(shape: IconShape, size: Int): Path? {
        val r = size / 2f
        return when (shape) {
            IconShape.ORIGINAL -> null
            IconShape.ROUND -> Path().apply { addCircle(r, r, r, Path.Direction.CW) }
            IconShape.SQUARE -> Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), 0.08f * size, 0.08f * size, Path.Direction.CW) }
            IconShape.SQUIRCLE -> Path().apply {
                for (i in 0 until 64) {
                    val t = 2.0 * PI * i / 64
                    val c = cos(t)
                    val s = sin(t)
                    val x = (r + r * sign(c) * sqrt(abs(c))).toFloat()
                    val y = (r + r * sign(s) * sqrt(abs(s))).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        }
    }

    /** [d] drawn into a [size] px bitmap, clipped to [shape]. The drawable's bounds are put back. */
    fun render(d: Drawable, shape: IconShape, size: Int): Bitmap {
        val path = path(shape, size) ?: return d.toBitmap(size, size, Bitmap.Config.ARGB_8888)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.clipPath(path)
        val old = d.copyBounds()
        try {
            if (d is AdaptiveIconDrawable) {
                val q = size / 4
                for (layer in listOfNotNull(d.background, d.foreground)) {
                    val lo = layer.copyBounds()
                    layer.setBounds(-q, -q, size + q, size + q)
                    layer.draw(canvas)
                    layer.bounds = lo
                }
            } else {
                d.setBounds(0, 0, size, size)
                d.draw(canvas)
            }
        } finally {
            d.bounds = old
        }
        return bmp
    }
}
