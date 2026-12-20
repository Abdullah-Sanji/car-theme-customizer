package app.songhome.launcher.ui.cards

import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

/** Helpers the card view tests share for the style checks. */
object StyleCheck {
    fun texts(v: View, out: MutableList<TextView> = ArrayList()): List<TextView> {
        if (v is TextView) out.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    /** Text views that are visible and have something to show. */
    fun visibleTexts(card: View): List<TextView> =
        texts(card).filter { it.visibility == View.VISIBLE && it.text.isNotEmpty() && it.width > 0 }

    fun family(t: Typeface?): String? = t?.let { shadowOf(it).fontDescription.familyName }

    /** Every visible child lies inside the card's own bounds. */
    fun assertChildrenInside(card: ViewGroup) {
        fun walk(v: View, offX: Int, offY: Int) {
            if (v.visibility != View.VISIBLE) return
            val l = offX + v.left
            val t = offY + v.top
            val r = offX + v.right
            val b = offY + v.bottom
            if (v.width > 0 && v.height > 0) {
                assertTrue("$v ($l,$t,$r,$b) outside card ${card.width}x${card.height}", l >= 0 && t >= 0 && r <= card.width && b <= card.height)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), l, t)
        }
        for (i in 0 until card.childCount) walk(card.getChildAt(i), 0, 0)
    }
}
