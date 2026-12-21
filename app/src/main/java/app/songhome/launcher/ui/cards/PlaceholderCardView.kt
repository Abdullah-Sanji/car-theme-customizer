package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style

/** Stands in for a card kind whose view comes in a later step of v0.7 (people, timer, photos, music apps): just its name. */
@SuppressLint("ViewConstructor")
class PlaceholderCardView(ctx: Context, label: String) : CardView(ctx) {
    private val labelView = TextView(ctx).apply {
        text = label
        typeface = Style.typeface(typeface)
        gravity = Gravity.CENTER
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 20f))
    }

    init { addView(labelView) }

    override fun measureContent(w: Int, h: Int) = labelView.measureExactly(w, h)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = labelView.place(pad, pad)
}
