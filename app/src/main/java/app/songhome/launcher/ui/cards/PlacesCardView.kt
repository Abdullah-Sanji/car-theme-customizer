package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place
import app.songhome.launcher.places.NavLauncher
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect

/**
 * Up to four destination buttons. A wide card lays them out in one row, a tall one in one column,
 * anything else in two columns. Tapping one starts navigation ([NavLauncher]); inert while editing.
 */
@SuppressLint("ViewConstructor")
class PlacesCardView(ctx: Context, places: List<Place>) : CardView(ctx) {

    val hint = TextView(ctx).apply {
        text = ctx.getString(EMPTY)
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 20f))
        gravity = Gravity.CENTER
    }

    private class Button(ctx: Context, val place: Place) : LinearLayout(ctx) {
        val emoji = TextView(ctx).apply { text = place.icon; typeface = Style.typeface(typeface); gravity = Gravity.CENTER; includeFontPadding = false }
        val label = TextView(ctx).apply {
            text = place.label
            typeface = Style.typeface(typeface)
            setTextColor(Palette.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        val caption = TextView(ctx).apply {
            text = ctx.getString(if (place.app == NavApp.WAZE) R.string.card_waze else R.string.card_maps)
            typeface = Style.typeface(typeface)
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 14f))
            maxLines = 1
            gravity = Gravity.CENTER
        }

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = ripple(ctx.dp(16f), roundRect(Palette.placeholder, ctx.dp(16f)))
            isClickable = true
            contentDescription = "${place.label}, ${caption.text}"
            setPadding(dpi(8), dpi(4), dpi(8), dpi(4))
            addView(emoji, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        fun fit(cellW: Int, cellH: Int) {
            val hDp = cellH / resources.displayMetrics.density
            val k = Style.textSize.scale
            emoji.setTextSize(TypedValue.COMPLEX_UNIT_SP, (hDp * 0.34f).coerceIn(24f * k, 48f * k))
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, (hDp * 0.16f).coerceIn(16f * k, 22f * k))
            caption.visibility = if (hDp < 92f) GONE else VISIBLE
            if (cellW < dpi(80)) label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * k)
        }
    }

    private val items = places.take(Place.MAX).map { p ->
        Button(ctx, p).also { b -> b.setOnClickListener { if (!editing) NavLauncher.navigate(context, p) } }
    }

    val buttons: List<View> get() = items

    private var editing = false
    private var cols = 1
    private var rows = 1
    private var cellW = 0
    private var cellH = 0
    private val gap = dpi(12)

    init {
        addView(hint)
        items.forEach { addView(it) }
        hint.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onEditModeChanged(editing: Boolean) {
        this.editing = editing
        hint.visibility = if (items.isEmpty() && !editing) View.VISIBLE else View.GONE
        items.forEach { it.alpha = if (editing) EDIT_ALPHA else 1f }
    }

    override fun measureContent(w: Int, h: Int) {
        hint.measureExactly(w, h)
        val n = items.size
        if (n == 0) return
        when {
            w >= 2 * h -> { cols = n; rows = 1 }
            h >= 2 * w -> { cols = 1; rows = n }
            else -> { cols = minOf(2, n); rows = (n + cols - 1) / cols }
        }
        cellW = (w - gap * (cols - 1)) / cols
        cellH = (h - gap * (rows - 1)) / rows
        for (b in items) {
            b.fit(cellW, cellH)
            b.measureExactly(cellW, cellH)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hint.place(pad, pad)
        items.forEachIndexed { i, v ->
            val x = pad + (i % cols) * (cellW + gap)
            val y = pad + (i / cols) * (cellH + gap)
            v.layout(x, y, x + cellW, y + cellH)
        }
    }

    companion object {
        val EMPTY = R.string.places_empty
        private const val EDIT_ALPHA = 0.3f
    }
}
