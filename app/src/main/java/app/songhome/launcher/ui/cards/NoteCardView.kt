package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.content.Context
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.userText
import app.songhome.launcher.ui.sp

/**
 * A sticky note: [text], top-left aligned, in the card font. The size starts at 28 sp and shrinks in 2 sp steps
 * down to 16 sp until it fits; what still does not fit is ellipsized at the last fitting line. Empty: a hint.
 * An Arabic note reads right-to-left (first strong character decides).
 */
@SuppressLint("ViewConstructor")
class NoteCardView(ctx: Context, val text: String) : CardView(ctx) {
    private val empty = text.isBlank()

    val textView = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        gravity = Gravity.TOP or Gravity.START
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(if (empty) Palette.textSecondary else Palette.textPrimary)
        setText(if (empty) ctx.getString(HINT) else this@NoteCardView.text)
        if (!empty) userText() // the note's own first strong letter decides which side it sits on
    }

    init { addView(textView) }

    /** The size the text is drawn at now, in sp (including the card text size setting). */
    fun shownTextSizeSp(): Float = textView.textSize / context.sp(1f)

    override fun measureContent(w: Int, h: Int) {
        val max = Style.sp(context, if (empty) 20f else 28f)
        val min = Style.sp(context, 16f)
        val step = Style.sp(context, 2f)
        val paint = TextPaint(textView.paint)
        val size = TextFit.largestFitting(textView.text, paint, w, h, max, min, step) ?: min
        textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        textView.maxLines = maxOf(1, h / TextFit.lineHeight(paint, size))
        textView.measureExactly(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        textView.place(pad, pad)
    }

    companion object {
        val HINT = R.string.note_empty
    }
}
