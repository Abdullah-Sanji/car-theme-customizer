package app.songhome.launcher.ui.cards

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import app.songhome.launcher.layout.Card
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.followLanguage

/**
 * Base of every card: a rounded surface (#1A1F27, 24 dp corners unless styled, see [CardSurface]). [pad] is 24 dp on normal cards and shrinks
 * (down to 12 dp) on small ones so content still fits. Subclasses measure and place their children
 * themselves from the card's exact size.
 */
abstract class CardView(ctx: Context) : ViewGroup(ctx) {
    protected val radius: Float = Style.cornerPx(ctx)

    /** Inner padding for the current size; valid from onMeasure on. */
    protected var pad: Int = ctx.dp(24f).toInt()
        private set

    init {
        background = CardSurface.build(ctx, null)
        clipToPadding = false
        followLanguage() // the home grid is left-to-right; what is inside a card follows the app language
    }

    /** The card's content runs right-to-left: [place], [placeBox] and [placeRow] mirror x about the card's centre. */
    protected val rtl: Boolean get() = layoutDirection == LAYOUT_DIRECTION_RTL

    /** The card this view was last styled for (tests). */
    var styledCard: Card? = null
        private set

    /** Colour, see-through, glow and shadow from the card's own fields and the global style. */
    fun applyStyle(card: Card) {
        styledCard = card
        background = CardSurface.build(context, card)
        elevation = CardSurface.elevationPx(context, card)
        outlineProvider = ViewOutlineProvider.BACKGROUND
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

    protected fun View.place(x: Int, y: Int) = placeBox(x, y, measuredWidth, measuredHeight)

    /** Puts the view in the box whose left-to-right x is [x] (mirrored in a right-to-left card). */
    protected fun View.placeBox(x: Int, y: Int, w: Int, h: Int) {
        val left = if (rtl) this@CardView.width - x - w else x
        layout(left, y, left + w, y + h)
    }

    /** A group that stays left-to-right inside (media buttons): the group is anchored by [x] like [place], its order never flips. */
    protected fun placeRow(views: List<View>, x: Int, y: Int, step: (View) -> Int = { it.measuredWidth }) {
        val total = views.sumOf(step)
        var left = if (rtl) width - x - total else x
        for (v in views) {
            v.layout(left, y, left + v.measuredWidth, y + v.measuredHeight)
            left += step(v)
        }
    }

    /** Edit mode started or ended; the edit buttons are drawn over the card by the edit overlay. */
    open fun onEditModeChanged(editing: Boolean) {}

    override fun shouldDelayChildPressedState() = false
}
