package app.songhome.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutEngine

/**
 * Lays cards out on a [grid]: the space inside the padding is split into equal cells with a 16 dp gutter
 * between cards and around the edge. Card views come from the factory passed to [bind].
 */
class CardGridView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    init { forceLtr() } // the grid is the same in every language: column 0 is on the left

    var grid: GridSpec = GridSpec.LANDSCAPE
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** While true the free cells are outlined faintly. Editing itself lives in [EditController]. */
    var editMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Sees every touch first; returning true takes the rest of the gesture from the cards. */
    var touchInterceptor: ((MotionEvent) -> Boolean)? = null
    private val steal = TouchSteal()

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        steal.dispatch(ev, touchInterceptor) { super.dispatchTouchEvent(it) }

    var onLayoutChanged: (HomeLayout) -> Unit = {}

    var layout: HomeLayout? = null
        private set

    val gutterPx: Int = dpi(16)

    /** Cards that stay in the layout but are not built (valet mode). Home sets it; the default hides nothing. */
    var skip: (Card) -> Boolean = { false }

    /**
     * Shows [layout]. A card whose content (everything but position and size) is unchanged keeps its view (only its position is
     * updated), so moving or resizing does not rebuild cards or restart their media/icon loading.
     */
    fun bind(layout: HomeLayout, factory: (Card) -> View) {
        this.layout = layout
        val skipped = skip
        val keep = HashMap<String, View>()
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            val old = cardOf(child)
            val now = old?.let { o -> layout.cards.firstOrNull { it.id == o.id } }
            if (old != null && now != null && !skipped(now) && now.copy(col = 0, row = 0, w = 0, h = 0) == old.copy(col = 0, row = 0, w = 0, h = 0) && old.id !in keep) {
                keep[old.id] = child
            } else {
                removeViewAt(i)
            }
        }
        for (card in layout.cards) {
            if (skipped(card)) continue // valet mode: stays in the layout, just not built
            val existing = keep[card.id]
            if (existing != null) {
                existing.layoutParams = LayoutParams(card)
                continue
            }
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

    /** The card whose view covers ([x], [y]) in this view's coordinates; null over empty space. */
    fun cardAt(x: Float, y: Float): Card? {
        for (i in childCount - 1 downTo 0) {
            val c = getChildAt(i)
            val card = cardOf(c) ?: continue
            if (c.width > 0 && x >= c.left && x < c.right && y >= c.top && y < c.bottom) return card
        }
        return null
    }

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

    private fun cellW(width: Int) = ((width - paddingLeft - paddingRight) - gutterPx * (grid.cols + 1f)) / grid.cols
    private fun cellH(height: Int) = ((height - paddingTop - paddingBottom) - gutterPx * (grid.rows + 1f)) / grid.rows

    /** The cell whose top-left corner is nearest to ([x], [y]); may lie outside the grid. */
    fun nearestCell(x: Float, y: Float): Point = Point(
        Math.round((x - paddingLeft - gutterPx) / (cellW(width) + gutterPx)),
        Math.round((y - paddingTop - gutterPx) / (cellH(height) + gutterPx)),
    )

    /** How many cells (rounded, at least 1) a card [w] x [h] px large spans. */
    fun spanFor(w: Float, h: Float): Point = Point(
        maxOf(1, Math.round((w + gutterPx) / (cellW(width) + gutterPx))),
        maxOf(1, Math.round((h + gutterPx) / (cellH(height) + gutterPx))),
    )

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpi(1).toFloat()
        color = Color.parseColor("#2A313B")
    }
    private val cellRectF = RectF()

    override fun dispatchDraw(canvas: Canvas) {
        if (editMode) {
            val radius = dpi(12).toFloat()
            val cards = layout?.cards.orEmpty()
            for (row in 0 until grid.rows) for (col in 0 until grid.cols) {
                val cell = Card("", CardType.CLOCK, col, row, 1, 1)
                if (cards.any { LayoutEngine.overlaps(it, cell) }) continue // only free cells are outlined
                cellRectF.set(cardRect(cell, out = tmp))
                canvas.drawRoundRect(cellRectF, radius, radius, gridPaint)
            }
        }
        super.dispatchDraw(canvas)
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
