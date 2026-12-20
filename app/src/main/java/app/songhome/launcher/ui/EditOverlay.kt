package app.songhome.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType

/**
 * Edit-mode layer over the [CardGridView] (same bounds): the top bar ("+ Add card", "Done"), and for every
 * card a remove button (top-right), a resize handle (bottom-right) and, on shortcuts cards, "Edit apps".
 * It swallows every touch over the grid, so card content cannot be used while editing; touches that miss
 * its buttons go to [touchHandler] (card dragging). Positions come from [CardGridView.cardRect].
 */
class EditOverlay @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    lateinit var grid: CardGridView

    var touchHandler: (MotionEvent) -> Unit = {}

    class Decor(val card: Card, val remove: View, val handle: View, val editApps: TextView?)

    val barHeight: Int = dpi(BAR_DP)
    private val touch = dpi(TOUCH_DP)

    val layoutsButton: TextView = pill("Layouts", filled = false)
    val addButton: TextView = pill("+ Add card", filled = false)
    val doneButton: TextView = pill("Done", filled = true)

    private val bar = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dpi(24), 0, dpi(16), 0)
        setBackgroundColor(Color.argb(0xF2, 0x0E, 0x11, 0x16))
        addView(TextView(ctx).apply {
            text = "Edit home screen"
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(layoutsButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, touch).apply { marginEnd = dpi(12) })
        addView(addButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, touch).apply { marginEnd = dpi(12) })
        addView(doneButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, touch))
        isClickable = true // touches on the bar's background are not drags
    }

    private val decors = LinkedHashMap<String, Decor>()

    init {
        addView(bar)
        isClickable = true
    }

    fun decorFor(id: String): Decor? = decors[id]

    /** Rebuilds the decorations for [cards]; [build] wires the listeners. */
    fun setCards(cards: List<Card>, build: (Decor) -> Unit) {
        clearCards()
        for (c in cards) {
            val d = Decor(
                card = c,
                remove = RemoveBadge(context).apply { contentDescription = "Remove card" },
                handle = ResizeHandle(context).apply { contentDescription = "Resize card" },
                editApps = when (c.type) {
                    CardType.SHORTCUTS -> pill("Edit apps", filled = false)
                    CardType.PLACES -> pill("Edit places", filled = false)
                    else -> null
                },
            )
            d.editApps?.let { addView(it) }
            addView(d.remove)
            addView(d.handle)
            decors[c.id] = d
            build(d)
        }
        requestLayout()
    }

    fun clearCards() {
        for (d in decors.values) {
            removeView(d.remove)
            removeView(d.handle)
            d.editApps?.let { removeView(it) }
        }
        decors.clear()
        preview = null
    }

    /** Moves card [id]'s decorations with the dragged card. */
    fun translate(id: String, dx: Float, dy: Float) {
        val d = decors[id] ?: return
        for (v in listOfNotNull(d.remove, d.handle, d.editApps)) {
            v.translationX = dx
            v.translationY = dy
        }
    }

    fun decorViews(id: String): List<View> = decors[id]?.let { listOfNotNull(it.remove, it.handle, it.editApps) } ?: emptyList()

    /** Where the card would land; null hides it. */
    var preview: Rect? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Resize ghost: the size the finger is asking for, before snapping. */
    var ghost: Rect? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    // Drags are not clicks; the overlay's buttons are ordinary clickable views.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        touchHandler(event)
        return true
    }

    private val tmp = Rect()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        bar.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(barHeight, MeasureSpec.EXACTLY))
        val exact = MeasureSpec.makeMeasureSpec(touch, MeasureSpec.EXACTLY)
        for (d in decors.values) {
            d.remove.measure(exact, exact)
            d.handle.measure(exact, exact)
            d.editApps?.let { b ->
                grid.cardRect(d.card, w, h, tmp)
                b.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), exact)
                val natural = b.measuredWidth
                val centred = tmp.width() - 2 * touch >= natural
                val room = if (centred) natural else maxOf(touch, tmp.width() - touch - dpi(8))
                b.measure(MeasureSpec.makeMeasureSpec(minOf(natural, room), MeasureSpec.EXACTLY), exact)
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        bar.layout(0, 0, r - l, barHeight)
        for (d in decors.values) {
            val rect = grid.cardRect(d.card, r - l, b - t, tmp)
            d.remove.layout(rect.right - touch, rect.top, rect.right, rect.top + touch)
            // Short cards (1 row): the handle stays inside the card, 4 dp above its bottom edge, and moves
            // left of the remove button when the two would otherwise overlap.
            val short = rect.height() < 2 * touch + dpi(4)
            val hy = if (short) rect.bottom - touch - dpi(4) else rect.bottom - touch
            val hx = if (short) rect.right - 2 * touch else rect.right - touch
            d.handle.layout(hx, hy, hx + touch, hy + touch)
            d.editApps?.let { btn ->
                // Vertically centred; horizontally centred if that clears the corner buttons' column,
                // else centred in the space left of it.
                val bw = btn.measuredWidth
                val x = if (rect.width() - 2 * touch >= bw) rect.centerX() - bw / 2
                else rect.left + maxOf(0, (rect.width() - touch - bw) / 2)
                val y = maxOf(rect.top, rect.centerY() - touch / 2)
                btn.layout(x, y, x + bw, y + touch)
            }
        }
    }

    private val previewFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val previewStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpi(2).toFloat()
    }
    private val ghostStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpi(2).toFloat()
        color = Palette.textSecondary
        pathEffect = DashPathEffect(floatArrayOf(dpi(8).toFloat(), dpi(6).toFloat()), 0f)
    }
    private val rf = RectF()

    override fun dispatchDraw(canvas: Canvas) {
        val radius = Style.cornerPx(context)
        preview?.let {
            val accent = Palette.accent
            previewFill.color = (accent and 0x00FFFFFF) or 0x33000000
            previewStroke.color = accent
            rf.set(it)
            canvas.drawRoundRect(rf, radius, radius, previewFill)
            canvas.drawRoundRect(rf, radius, radius, previewStroke)
        }
        ghost?.let {
            rf.set(it)
            canvas.drawRoundRect(rf, radius, radius, ghostStroke)
        }
        super.dispatchDraw(canvas)
    }

    private fun pill(label: String, filled: Boolean) = TextView(context).apply {
        text = label
        contentDescription = label
        gravity = Gravity.CENTER
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setPadding(dpi(28), 0, dpi(28), 0)
        minHeight = dpi(TOUCH_DP)
        val r = context.dp(32f)
        if (filled) {
            setTextColor(Palette.background)
            background = ripple(r, roundRect(Palette.accent, r))
        } else {
            setTextColor(Palette.textPrimary)
            background = ripple(r, GradientDrawable().apply {
                cornerRadius = r
                setColor(Palette.placeholder)
                setStroke(dpi(1), Palette.textSecondary)
            })
        }
        isClickable = true
    }

    companion object {
        const val BAR_DP = 72
        const val TOUCH_DP = 64

        /** 2 dp accent outline drawn over a card while editing (set as its foreground). */
        fun outline(ctx: Context): Drawable = GradientDrawable().apply {
            cornerRadius = Style.cornerPx(ctx)
            setColor(Color.TRANSPARENT)
            setStroke(ctx.dpi(2), Palette.accent)
        }
    }
}

/** A 64 dp touch target drawing a red circle with a white "×". */
internal class RemoveBadge(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E5484D") }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(2f)
        color = Palette.background
    }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(3f)
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    init {
        isClickable = true
        isFocusable = true
        background = ripple(-1f)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = context.dp(18f)
        canvas.drawCircle(cx, cy, r, fill)
        canvas.drawCircle(cx, cy, r, ring)
        val a = r * 0.42f
        canvas.drawLine(cx - a, cy - a, cx + a, cy + a, cross)
        canvas.drawLine(cx - a, cy + a, cx + a, cy - a, cross)
    }
}

/** A 64 dp touch target drawing an accent circle with a diagonal double arrow. */
internal class ResizeHandle(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(3f)
        strokeCap = Paint.Cap.ROUND
        color = Palette.background
    }

    init {
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        fill.color = Palette.accent
        val cx = width / 2f
        val cy = height / 2f
        val r = context.dp(18f)
        canvas.drawCircle(cx, cy, r, fill)
        val a = r * 0.45f
        val h = r * 0.3f
        canvas.drawLine(cx - a, cy - a, cx + a, cy + a, line)
        canvas.drawLine(cx + a, cy + a, cx + a - h, cy + a, line)
        canvas.drawLine(cx + a, cy + a, cx + a, cy + a - h, line)
        canvas.drawLine(cx - a, cy - a, cx - a + h, cy - a, line)
        canvas.drawLine(cx - a, cy - a, cx - a, cy - a + h, line)
    }
}

/** Empty dock slot in edit mode: dashed rounded square with a "+". */
internal class AddSlot(ctx: Context) : View(ctx) {
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(2f)
        color = Palette.textSecondary
        pathEffect = DashPathEffect(floatArrayOf(ctx.dp(8f), ctx.dp(6f)), 0f)
    }
    private val plus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(3f)
        strokeCap = Paint.Cap.ROUND
    }
    private val rf = RectF()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Add app to dock"
        background = ripple(ctx.dp(20f))
    }

    override fun onDraw(canvas: Canvas) {
        val inset = context.dp(2f)
        rf.set(inset, inset, width - inset, height - inset)
        val r = context.dp(20f)
        canvas.drawRoundRect(rf, r, r, dash)
        plus.color = Palette.accent
        val cx = width / 2f
        val cy = height / 2f
        val a = minOf(width, height) * 0.18f
        canvas.drawLine(cx - a, cy, cx + a, cy, plus)
        canvas.drawLine(cx, cy - a, cx, cy + a, plus)
    }
}

/**
 * Lets a view see every touch before its children and take over the rest of a gesture: the children
 * then get ACTION_CANCEL (so a long-press on an app tile never launches it).
 */
internal class TouchSteal {
    private var stolen = false

    fun dispatch(ev: MotionEvent, interceptor: ((MotionEvent) -> Boolean)?, superDispatch: (MotionEvent) -> Boolean): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) stolen = false
        if (interceptor == null) return superDispatch(ev)
        if (stolen) {
            interceptor(ev)
            return true
        }
        if (interceptor(ev)) {
            stolen = true
            if (action != MotionEvent.ACTION_DOWN) {
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                superDispatch(cancel)
                cancel.recycle()
            }
            return true
        }
        // Keep receiving the gesture even over plain card areas, so a long-press there is seen.
        return superDispatch(ev) || action == MotionEvent.ACTION_DOWN
    }
}
