package app.songhome.launcher.ui

import android.app.Application
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
abstract class EditOverlayTestBase {
    protected val app: Application = ApplicationProvider.getApplicationContext()

    protected fun overlayFor(spec: GridSpec, w: Int, h: Int, cards: List<Card>): EditOverlay {
        val grid = CardGridView(app)
        grid.grid = spec
        grid.bind(HomeLayout(cards, emptyList())) { View(app) }
        grid.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        grid.layout(0, 0, w, h)
        val overlay = EditOverlay(app)
        overlay.grid = grid
        overlay.setCards(cards) { }
        overlay.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        overlay.layout(0, 0, w, h)
        return overlay
    }

    protected fun rect(v: View) = Rect(v.left, v.top, v.right, v.bottom)

    protected fun checkAllSizes(spec: GridSpec, w: Int, h: Int) {
        for (type in listOf(CardType.SHORTCUTS, CardType.CLOCK)) {
            for (cw in 1..spec.cols) for (ch in 1..spec.rows) {
                val card = Card("c", type, 0, 0, cw, ch)
                val o = overlayFor(spec, w, h, listOf(card))
                val cardRect = o.grid.cardRect(card, w, h, Rect())
                val d = o.decorFor("c")!!
                val views = listOfNotNull(d.style, d.remove, d.handle, d.editApps)
                val where = "$type ${cw}x$ch"
                for (v in views) assertTrue("$where: $v inside card ${rect(v)} vs $cardRect", cardRect.contains(rect(v)))
                for (i in views.indices) for (j in i + 1 until views.size) {
                    assertFalse("$where: ${views[i]} overlaps ${views[j]} ${rect(views[i])} ${rect(views[j])}", Rect.intersects(rect(views[i]), rect(views[j])))
                }
            }
        }
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class EditOverlayLandscapeTest : EditOverlayTestBase() {
    @Test fun everyCardHasStylePill() {
        val cards = CardType.values().mapIndexed { i, t -> Card("c$i", t, i, 0, 1, 1) }
        val o = overlayFor(GridSpec.LANDSCAPE, 1920, 912, cards)
        for (c in cards) assertEquals("Style", o.decorFor(c.id)!!.style.text.toString())
    }

    @Test fun stylePillNeverOverlapsOtherDecor() = checkAllSizes(GridSpec.LANDSCAPE, 1920, 912)

    @Test fun stylePillMovesWithDrag() {
        val o = overlayFor(GridSpec.LANDSCAPE, 1920, 912, listOf(Card("c", CardType.CLOCK, 0, 0, 2, 2)))
        o.translate("c", 30f, 40f)
        val s = o.decorFor("c")!!.style
        assertEquals(30f, s.translationX, 0f)
        assertEquals(40f, s.translationY, 0f)
        assertTrue(o.decorViews("c").contains(s))
        assertNotNull(o.decorFor("c"))
    }
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class EditOverlayPortraitTest : EditOverlayTestBase() {
    @Test fun stylePillNeverOverlapsOtherDecor() = checkAllSizes(GridSpec.PORTRAIT, 1080, 1752)
}
