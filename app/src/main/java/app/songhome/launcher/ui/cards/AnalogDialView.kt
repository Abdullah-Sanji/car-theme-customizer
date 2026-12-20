package app.songhome.launcher.ui.cards

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp

/** A plain analog dial: ring, 12 ticks, hour and minute hands. Paints are allocated once; it redraws only when the minute changes. */
class AnalogDialView(ctx: Context) : View(ctx) {
    private var hour = 0
    private var minute = 0

    /** How many times [setTime] asked for a redraw (tests). */
    internal var invalidations = 0
        private set

    private fun stroke(color: Int, widthDp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = context.dp(widthDp)
        strokeCap = Paint.Cap.ROUND
    }

    private val ring = stroke(Palette.textSecondary, 2f)
    private val tick = stroke(Palette.textSecondary, 2f)
    private val hourHand = stroke(Palette.textPrimary, 5f)
    private val minuteHand = stroke(Palette.textPrimary, 3f)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.accent; style = Paint.Style.FILL }

    internal fun paintsForTest(): List<Paint> = listOf(ring, tick, hourHand, minuteHand, dot)

    fun setTime(hour: Int, minute: Int) {
        if (hour == this.hour && minute == this.minute) return
        this.hour = hour
        this.minute = minute
        invalidations++
        invalidate()
    }

    internal fun handAngles(): Pair<Float, Float> = ((hour % 12) * 30f + minute * 0.5f) to (minute * 6f)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - ring.strokeWidth
        if (r <= 0f) return
        canvas.drawCircle(cx, cy, r, ring)
        for (i in 0 until 12) {
            canvas.save()
            canvas.rotate(i * 30f, cx, cy)
            val len = if (i % 3 == 0) r * 0.14f else r * 0.07f
            canvas.drawLine(cx, cy - r + ring.strokeWidth, cx, cy - r + ring.strokeWidth + len, tick)
            canvas.restore()
        }
        val (ha, ma) = handAngles()
        canvas.save()
        canvas.rotate(ha, cx, cy)
        canvas.drawLine(cx, cy, cx, cy - r * 0.5f, hourHand)
        canvas.restore()
        canvas.save()
        canvas.rotate(ma, cx, cy)
        canvas.drawLine(cx, cy, cx, cy - r * 0.78f, minuteHand)
        canvas.restore()
        canvas.drawCircle(cx, cy, hourHand.strokeWidth, dot)
    }
}
