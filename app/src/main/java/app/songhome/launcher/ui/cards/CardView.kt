package app.songhome.launcher.ui.cards

import android.content.Context
import android.view.View
import android.view.ViewGroup
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.roundRect

/**
 * Base of every card: rounded #1A1F27 surface, 24 dp corners. [pad] is 24 dp on normal cards and shrinks
 * (down to 12 dp) on small ones so content still fits. Subclasses measure and place their children
 * themselves from the card's exact size.
 */
abstract class CardView(ctx: Context) : ViewGroup(ctx) {
    protected val radius: Float = ctx.dp(24f)

    /** Inner padding for the current size; valid from onMeasure on. */
    protected var pad: Int = ctx.dp(24f).toInt()
        private set

    init {
        background = roundRect(Palette.cardColor(), radius)
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val minSide = minOf(w, h)
        pad = (minSide * 0.09f).toInt().coerceIn(context.dp(12f).toInt(), context.dp(24f).toInt())
        measureContent(maxOf(0, w - 2 * pad), maxOf(0, h - 2 * pad))
    }

    /** Measure children for a content box of [w] x [h] (inside [pad]). */
    protected abstract fun measureContent(w: Int, h: Int)

    protected fun View.measureExactly(w: Int, h: Int) =
        measure(MeasureSpec.makeMeasureSpec(maxOf(0, w), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxOf(0, h), MeasureSpec.EXACTLY))

    protected fun View.measureWrap(maxW: Int) =
        measure(MeasureSpec.makeMeasureSpec(maxOf(0, maxW), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))

    protected fun View.place(x: Int, y: Int) = layout(x, y, x + measuredWidth, y + measuredHeight)

    /** Edit mode started or ended; the edit buttons are drawn over the card by the edit overlay. */
    open fun onEditModeChanged(editing: Boolean) {}

    override fun shouldDelayChildPressedState() = false
}
