package app.songhome.launcher.ui

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.ViewGroup
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout

/**
 * Lays cards out on a [grid]: the space inside the padding is split into equal cells with a 16 dp gutter
 * between cards and around the edge. Card views come from the factory passed to [bind].
 */
class CardGridView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    var grid: GridSpec = GridSpec.LANDSCAPE
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Task 8 implements editing; stored here so the activity can toggle it. */
    var editMode: Boolean = false

    var onLayoutChanged: (HomeLayout) -> Unit = {}

    var layout: HomeLayout? = null
        private set

    val gutterPx: Int = dpi(16)

    fun bind(layout: HomeLayout, factory: (Card) -> View) {
        this.layout = layout
        removeAllViews()
        for (card in layout.cards) {
            val v = try {
                factory(card)
            } catch (e: RuntimeException) {
                Log.w("SongHome", "card ${card.id} failed to build", e)
                continue
            }
            addView(v, LayoutParams(card))
        }
    }

    /** The card view bound for [id], if any. */
    fun viewFor(id: String): View? =
        (0 until childCount).map { getChildAt(it) }.firstOrNull { (it.layoutParams as? LayoutParams)?.card?.id == id }

    private fun cardOf(child: View): Card? = (child.layoutParams as? LayoutParams)?.card

    /** Pixel rect of [card] inside this view for a [width] x [height] view. */
    fun cardRect(card: Card, width: Int = this.width, height: Int = this.height, out: Rect = Rect()): Rect {
        val g = gutterPx.toFloat()
        val availW = (width - paddingLeft - paddingRight).toFloat()
        val availH = (height - paddingTop - paddingBottom).toFloat()
        val cellW = (availW - g * (grid.cols + 1)) / grid.cols
        val cellH = (availH - g * (grid.rows + 1)) / grid.rows
        fun x(col: Int) = paddingLeft + g + col * (cellW + g)
        fun y(row: Int) = paddingTop + g + row * (cellH + g)
        out.set(
            Math.round(x(card.col)),
            Math.round(y(card.row)),
            Math.round(x(card.col + card.w) - g),
            Math.round(y(card.row + card.h) - g),
        )
        return out
    }

    private fun fits(card: Card?) = card != null &&
        card.col >= 0 && card.row >= 0 && card.w >= 1 && card.h >= 1 &&
            card.col + card.w <= grid.cols && card.row + card.h <= grid.rows

    private val tmp = Rect()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = getDefaultSize(suggestedMinimumHeight, heightMeasureSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val card = cardOf(child)
            if (card == null || !fits(card)) {
                child.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY))
                continue
            }
            cardRect(card, w, h, tmp)
            child.measure(
                MeasureSpec.makeMeasureSpec(maxOf(0, tmp.width()), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(maxOf(0, tmp.height()), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val card = cardOf(child)
            if (card == null || !fits(card)) {
                child.layout(0, 0, 0, 0)
                continue
            }
            cardRect(card, r - l, b - t, tmp)
            child.layout(tmp.left, tmp.top, tmp.right, tmp.bottom)
        }
    }

    override fun shouldDelayChildPressedState() = false

    /** [card] is null for views added without one (they are not shown). */
    class LayoutParams(val card: Card?) : ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is LayoutParams
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = LayoutParams(null)
    override fun generateLayoutParams(attrs: AttributeSet?): ViewGroup.LayoutParams = LayoutParams(null)
    override fun generateLayoutParams(p: ViewGroup.LayoutParams?): ViewGroup.LayoutParams =
        LayoutParams((p as? LayoutParams)?.card)
}
