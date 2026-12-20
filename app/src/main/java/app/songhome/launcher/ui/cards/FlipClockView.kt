package app.songhome.launcher.ui.cards

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.TextView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.roundRect

/** Two split-flap style tiles (hours, minutes) and an optional AM/PM label. Only a changed tile folds, and only while shown. */
class FlipClockView(ctx: Context) : ViewGroup(ctx) {
    private fun tile() = TextView(context).apply {
        typeface = Style.typeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        setTextColor(Palette.textPrimary)
        includeFontPadding = false
        gravity = Gravity.CENTER
        maxLines = 1
        background = roundRect(Palette.placeholder, context.dp(12f))
    }

    val hours = tile()
    val minutes = tile()
    val ampm = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        includeFontPadding = false
        visibility = GONE
    }

    /** Folds started (tests). */
    var animationsRun = 0

    private val tiles = arrayOf(hours, minutes)
    private val target = arrayOf("", "")
    private val gap = ctx.dp(8f).toInt()
    private val hinge = Paint().apply { color = 0x99000000.toInt(); strokeWidth = ctx.dp(2f) }

    init {
        addView(hours)
        addView(minutes)
        addView(ampm)
    }

    fun setTime(h: String, m: String, ampm: String?, animate: Boolean) {
        setTile(0, hours, h, animate)
        setTile(1, minutes, m, animate)
        if (ampm == null) this.ampm.visibility = GONE else {
            this.ampm.visibility = VISIBLE
            if (this.ampm.text.toString() != ampm) this.ampm.text = ampm
        }
    }

    private fun setTile(i: Int, tv: TextView, text: String, animate: Boolean) {
        if (target[i] == text) return
        val had = target[i].isNotEmpty()
        target[i] = text
        if (animate && had && isShown) {
            animationsRun++
            tv.animate().cancel()
            tv.animate().scaleY(0f).setDuration(125).withEndAction {
                tv.text = target[i]
                tv.animate().scaleY(1f).setDuration(125).start()
            }.start()
        } else {
            tv.animate().cancel()
            tv.scaleY = 1f
            tv.text = text
        }
    }

    /** Width that suits a flip clock [h] px tall (tiles about 0.85 as wide as tall). */
    fun preferredWidth(h: Int): Int {
        val tiles = (h * 1.7f).toInt() + gap
        return if (ampm.visibility == VISIBLE) tiles + gap + (h * 0.4f).toInt() else tiles
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val ampmW = if (ampm.visibility == VISIBLE) (h * 0.4f).toInt() else 0
        val tileW = maxOf(0, (w - ampmW - (if (ampmW > 0) gap else 0) - gap) / 2)
        val exact = { x: Int, y: Int -> MeasureSpec.makeMeasureSpec(maxOf(0, x), MeasureSpec.EXACTLY) to MeasureSpec.makeMeasureSpec(maxOf(0, y), MeasureSpec.EXACTLY) }
        val (tw, th) = exact(tileW, h)
        val size = minOf(h * 0.62f, tileW * 0.72f)
        for (t in tiles) {
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, maxOf(1f, size))
            t.measure(tw, th)
        }
        ampm.setTextSize(TypedValue.COMPLEX_UNIT_PX, maxOf(1f, minOf(h * 0.18f, ampmW * 0.6f)))
        val (aw, ah) = exact(ampmW, (h * 0.3f).toInt())
        ampm.measure(aw, ah)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hours.layout(0, 0, hours.measuredWidth, hours.measuredHeight)
        val mx = hours.measuredWidth + gap
        minutes.layout(mx, 0, mx + minutes.measuredWidth, minutes.measuredHeight)
        if (ampm.visibility == VISIBLE) {
            val ax = mx + minutes.measuredWidth + gap
            ampm.layout(ax, b - t - ampm.measuredHeight, ax + ampm.measuredWidth, b - t)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        for (t in tiles) {
            val y = t.top + t.height / 2f
            canvas.drawLine(t.left.toFloat(), y, t.right.toFloat(), y, hinge)
        }
    }
}
