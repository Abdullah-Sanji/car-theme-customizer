package app.songhome.launcher.ui.cards

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp

/** A 6 dp rounded track with an accent fill; [fraction] is 0..1. */
class ProgressBarView(ctx: Context) : View(ctx) {
    var fraction: Float = 0f
        set(v) {
            val f = v.coerceIn(0f, 1f)
            if (f != field) { field = f; invalidate() }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = Palette.placeholder
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, r, r, paint)
        if (fraction > 0f) {
            paint.color = Palette.accent
            rect.set(0f, 0f, maxOf(height.toFloat(), width * fraction), height.toFloat())
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    companion object {
        fun heightPx(ctx: Context) = ctx.dp(6f).toInt()
    }
}
