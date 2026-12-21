package app.songhome.launcher.ui.cards

import android.text.StaticLayout
import android.text.TextPaint

/** Multi-line text fitting for the note and quote cards. */
internal object TextFit {
    /**
     * The largest size from [maxPx] down to [minPx] in [stepPx] steps at which [text] wraps inside [w] x [h] with
     * [paint]'s typeface, or null when even [minPx] does not fit. [paint] itself is left unchanged.
     */
    fun largestFitting(text: CharSequence, paint: TextPaint, w: Int, h: Int, maxPx: Float, minPx: Float, stepPx: Float): Float? {
        if (w <= 0 || h <= 0) return null
        val p = TextPaint(paint)
        var size = maxPx
        while (true) {
            val s = maxOf(size, minPx)
            if (heightAt(text, p, s, w) <= h) return s
            if (s <= minPx) return null
            size = s - stepPx
        }
    }

    fun heightAt(text: CharSequence, paint: TextPaint, sizePx: Float, w: Int): Int {
        val p = TextPaint(paint).apply { textSize = sizePx }
        return StaticLayout.Builder.obtain(text, 0, text.length, p, maxOf(1, w))
            .setIncludePad(false)
            .setUseLineSpacingFromFallbacks(true) // as TextView does: matters for Arabic with diacritics
            .setEllipsize(null)
            .build().height
    }

    /** Line height at [sizePx], for the ellipsizing line count. */
    fun lineHeight(paint: TextPaint, sizePx: Float): Int {
        val p = TextPaint(paint).apply { textSize = sizePx }
        return maxOf(1, Math.round(p.fontMetrics.descent - p.fontMetrics.ascent))
    }

}
