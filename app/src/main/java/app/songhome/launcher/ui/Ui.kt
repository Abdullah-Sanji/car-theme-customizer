package app.songhome.launcher.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View

/** Small view helpers shared by the home screen views. */
internal fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
internal fun Context.dpi(v: Int): Int = Math.round(v * resources.displayMetrics.density)
internal fun View.dpi(v: Int): Int = context.dpi(v)
internal fun Context.sp(v: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

internal fun roundRect(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(color)
    }

/** Press feedback; [radiusPx] 0 gives a rectangular mask, negative an unbounded (circular) ripple. */
internal fun ripple(radiusPx: Float, content: Drawable? = null): RippleDrawable {
    val mask = if (radiusPx < 0) null else if (radiusPx == 0f) ColorDrawable(0xFFFFFFFF.toInt())
    else roundRect(0xFFFFFFFF.toInt(), radiusPx)
    return RippleDrawable(ColorStateList.valueOf(Palette.ripple), content, mask)
}

/** Largest text size <= [maxPx] at which [text] fits in [widthPx]. */
internal fun fitTextSize(paint: Paint, text: CharSequence, maxPx: Float, widthPx: Int): Float {
    if (widthPx <= 0 || text.isEmpty()) return maxPx
    val old = paint.textSize
    paint.textSize = maxPx
    val w = paint.measureText(text, 0, text.length)
    paint.textSize = old
    return if (w <= widthPx) maxPx else maxPx * widthPx / w
}
