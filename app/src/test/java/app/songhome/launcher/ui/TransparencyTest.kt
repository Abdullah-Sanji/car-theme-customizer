package app.songhome.launcher.ui

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.widget.TextView
import app.songhome.launcher.TestSupport
import app.songhome.launcher.ui.cards.ClockCardView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class TransparencyTest {
    @After fun tearDown() { Palette.cardAlpha = Palette.alphaForTransparency(25); TestSupport.reset() }

    private fun alphaOf(d: android.graphics.drawable.Drawable?): Int = when (d) {
        is GradientDrawable -> d.color!!.defaultColor ushr 24
        is ColorDrawable -> d.color ushr 24
        else -> error("unexpected $d")
    }

    private fun texts(v: android.view.View, out: MutableList<TextView> = ArrayList()): List<TextView> {
        if (v is TextView) out.add(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    @Test fun transparencyChangesBackgroundAlphaOnly() {
        val a = TestSupport.setUp(Activity::class.java).get()
        Palette.cardAlpha = Palette.alphaForTransparency(90)
        val card = ClockCardView(a)
        a.setContentView(FrameLayout(a).apply { addView(card, 600, 300) })
        TestSupport.idleMain()
        assertEquals(26, alphaOf(card.background))
        assertEquals(1f, card.alpha, 0f)
        val ts = texts(card)
        assert(ts.isNotEmpty())
        for (t in ts) {
            assertEquals(255, t.currentTextColor ushr 24)
            assertEquals(1f, t.alpha, 0f)
        }
        assertEquals(255, Palette.textPrimary ushr 24)
        assertEquals(255, Palette.textSecondary ushr 24)
    }

    @Test fun dockUsesSameAlpha() {
        val a = TestSupport.setUp(Activity::class.java).get()
        Palette.cardAlpha = Palette.alphaForTransparency(25)
        val dock = DockView(a)
        assertEquals(191, alphaOf(dock.background))
        assertEquals(191, Palette.cardColor() ushr 24)
        assertEquals(191, Palette.dockColor() ushr 24)
    }
}
