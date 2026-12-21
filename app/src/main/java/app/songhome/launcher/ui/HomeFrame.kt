package app.songhome.launcher.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/**
 * Holds the card area (first child) and the [DockView] (second child). Bottom mode puts the dock 112 dp tall
 * along the bottom, exactly as before; [dockLeft] puts it in a 112 dp column at the left with the cards to its right.
 */
class HomeFrame @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {
    init { forceLtr() } // the dock side ("left") and the whole home screen are the same in every language
    var dockLeft: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val barPx = dpi(112)

    private val content: View? get() = getChildAt(0)
    private val dockView: View? get() = getChildAt(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val dock = dockView
        val c = content
        if (dockLeft) {
            dock?.measure(MeasureSpec.makeMeasureSpec(barPx, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            c?.measure(MeasureSpec.makeMeasureSpec(maxOf(0, w - barPx), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        } else {
            dock?.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(barPx, MeasureSpec.EXACTLY))
            c?.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxOf(0, h - barPx), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        if (dockLeft) {
            dockView?.layout(0, 0, barPx, h)
            content?.layout(barPx, 0, w, h)
        } else {
            content?.layout(0, 0, w, h - barPx)
            dockView?.layout(0, h - barPx, w, h)
        }
    }
}
