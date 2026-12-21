package app.songhome.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * The page indicator strip (24 dp tall): one 8 dp dot per page, the current one in the accent colour, the others
 * in [Palette.textSecondary]. GONE with fewer than two pages. Tapping a dot calls [onDot].
 */
class PageDots @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    init { forceLtr() }
    private var count = 0
    private var current = 0
    var onDot: (Int) -> Unit = {}

    private val dot = dpi(DOT_DP).toFloat()
    private val pitch = dpi(PITCH_DP).toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(count: Int, current: Int) {
        this.count = count
        this.current = current
        visibility = if (count < 2) GONE else VISIBLE
        invalidate()
    }

    private fun startX() = (width - pitch * count) / 2f

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        for (i in 0 until count) {
            paint.color = if (i == current) Palette.accent else Palette.textSecondary
            canvas.drawCircle(startX() + pitch * (i + 0.5f), cy, dot / 2f, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (count < 2) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val i = ((event.x - startX()) / pitch).toInt().coerceIn(0, count - 1)
                if (abs(event.x - (startX() + pitch * (i + 0.5f))) <= pitch) onDot(i)
                return true
            }
        }
        return true
    }

    companion object {
        const val STRIP_DP = 24
        const val DOT_DP = 8
        const val PITCH_DP = 28
    }
}
