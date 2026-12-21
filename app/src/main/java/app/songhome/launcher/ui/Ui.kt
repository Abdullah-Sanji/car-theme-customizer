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
import android.widget.TextView
import app.songhome.launcher.util.Lang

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

/**
 * Right-to-left rules in one place. The home grid, pages, dots, dock, media controls, clock faces, ADB commands, PIN and phone
 * fields are always left-to-right ([forceLtr]); everything else follows the app language.
 */
internal fun View.forceLtr() {
    layoutDirection = View.LAYOUT_DIRECTION_LTR
}

/** Left-to-right content (a time, a command, a number): the view and its text both. */
internal fun TextView.ltrText() {
    forceLtr()
    textDirection = View.TEXT_DIRECTION_LTR
    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
}

/**
 * A view whose own layout follows the app language even inside a [forceLtr] parent (card contents, the edit bar). In Arabic its
 * text paragraphs run right-to-left too, so "Song Home يعمل" does not turn into a left-to-right paragraph because it starts with
 * Latin letters; [userText] and [ltrText] views override that. English: nothing but the explicit left-to-right direction.
 */
internal fun View.followLanguage() {
    val rtl = Lang.isRtl(context)
    layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    if (rtl) textDirection = View.TEXT_DIRECTION_RTL
}

/** Call after `setContentView`: in Arabic the screen's own text runs right-to-left (see [followLanguage]). */
fun android.app.Activity.applyLanguageDirection() {
    if (Lang.isRtl(this)) window.decorView.textDirection = View.TEXT_DIRECTION_RTL
}

/** Text the driver typed (notes, names, labels): its own first strong letter decides direction and which side it sits on. */
internal fun TextView.userText() {
    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    textAlignment = View.TEXT_ALIGNMENT_TEXT_START
}
