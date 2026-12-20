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
import app.songhome.launcher.layout.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
abstract class CardGridViewTestBase {
    protected val app: Application = ApplicationProvider.getApplicationContext()

    protected fun laidOut(grid: GridSpec, w: Int, h: Int, cards: List<Card>, factory: (Card) -> View = { View(app) }): CardGridView {
        val v = CardGridView(app)
        v.grid = grid
        v.bind(HomeLayout(cards, emptyList()), factory)
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return v
    }

    protected fun rect(v: View) = Rect(v.left, v.top, v.right, v.bottom)
}

/** hdpi: 16 dp = 24 px. The grid gets the screen minus the 112 dp (168 px) dock. */
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class CardGridViewLandscapeTest : CardGridViewTestBase() {

    @Test fun cardIsLaidOutAtExactCellRect() {
        val card = Card("c", CardType.CLOCK, col = 2, row = 1, w = 2, h = 1)
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, listOf(card))
        assertEquals(24, v.gutterPx)
        // cell = (1920 - 9*24) / 8 = 213 wide, (912 - 5*24) / 4 = 198 tall
        val left = 24 + 2 * (213 + 24)
        val top = 24 + 1 * (198 + 24)
        assertEquals(Rect(left, top, left + 2 * 213 + 24, top + 198), rect(v.getChildAt(0)))
        assertEquals(426 + 24, v.getChildAt(0).measuredWidth)
    }

    @Test fun cornerCardsKeepTheGutterToTheEdges() {
        val a = Card("a", CardType.CLOCK, 0, 0, 1, 1)
        val b = Card("b", CardType.CLOCK, 7, 3, 1, 1)
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, listOf(a, b))
        assertEquals(Rect(24, 24, 237, 222), rect(v.getChildAt(0)))
        assertEquals(Rect(1920 - 24 - 213, 912 - 24 - 198, 1920 - 24, 912 - 24), rect(v.getChildAt(1)))
    }

    @Test fun cardOutsideTheGridIsNotShown() {
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, listOf(Card("x", CardType.CLOCK, 7, 0, 2, 1)))
        assertEquals(Rect(0, 0, 0, 0), rect(v.getChildAt(0)))
    }

    @Test fun failingCardFactorySkipsOnlyThatCard() {
        val cards = listOf(Card("bad", CardType.MUSIC, 0, 0, 1, 1), Card("ok", CardType.CLOCK, 1, 0, 1, 1))
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, cards) { c ->
            if (c.id == "bad") throw IllegalStateException("boom") else View(app)
        }
        assertEquals(1, v.childCount)
        assertNull(v.viewFor("bad"))
        assertEquals(Rect(24 + 237, 24, 24 + 237 + 213, 222), rect(v.viewFor("ok")!!))
    }

    @Test fun viewsAddedWithoutACardDoNotCrashAndAreNotShown() {
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, listOf(Card("a", CardType.CLOCK, 0, 0, 1, 1)))
        val plain = View(app)
        val withParams = View(app)
        v.addView(plain)
        v.addView(withParams, android.view.ViewGroup.LayoutParams(100, 100))
        v.addView(View(app), android.widget.FrameLayout.LayoutParams(10, 10))
        v.measure(MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(912, MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 912)
        assertEquals(4, v.childCount)
        assertEquals(Rect(0, 0, 0, 0), rect(plain))
        assertEquals(Rect(0, 0, 0, 0), rect(withParams))
        assertEquals(Rect(24, 24, 237, 222), rect(v.viewFor("a")!!))
        assertNull((plain.layoutParams as CardGridView.LayoutParams).card)
    }

    @Test fun rebindKeepsViewsOfUnchangedCardsAndMovesThem() {
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, listOf(Card("a", CardType.CLOCK, 0, 0, 1, 1), Card("s", CardType.SHORTCUTS, 1, 0, 1, 1)))
        val a = v.viewFor("a")
        val s = v.viewFor("s")
        var built = 0
        v.bind(HomeLayout(listOf(Card("a", CardType.CLOCK, 3, 1, 2, 1), Card("s", CardType.SHORTCUTS, 1, 0, 1, 1, apps = listOf("x/y.Z"))), emptyList())) { built++; View(app) }
        assertEquals(1, built) // only the shortcuts card whose apps changed is rebuilt
        org.junit.Assert.assertSame(a, v.viewFor("a"))
        org.junit.Assert.assertNotSame(s, v.viewFor("s"))
        v.measure(MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(912, MeasureSpec.EXACTLY))
        v.layout(0, 0, 1920, 912)
        assertEquals(v.cardRect(Card("a", CardType.CLOCK, 3, 1, 2, 1)), rect(a!!))
    }

    @Test fun nearestCellAndSpanRoundToCells() {
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, emptyList())
        // pitch = 213 + 24 = 237 px across, 198 + 24 = 222 px down
        assertEquals(android.graphics.Point(2, 1), v.nearestCell(24 + 2 * 237 + 100f, 24 + 222 - 100f))
        assertEquals(android.graphics.Point(3, 1), v.nearestCell(24 + 2 * 237 + 130f, 24 + 222f))
        assertEquals(android.graphics.Point(-1, 0), v.nearestCell(-200f, 0f))
        assertEquals(android.graphics.Point(2, 1), v.spanFor(213 * 2 + 24f, 198f))
        assertEquals(android.graphics.Point(1, 1), v.spanFor(10f, 10f))
        assertEquals(android.graphics.Point(3, 2), v.spanFor(213 * 2 + 24 + 130f, 198 + 120f))
    }

    @Test fun rebindReplacesCards() {
        val v = laidOut(GridSpec.LANDSCAPE, 1920, 912, listOf(Card("a", CardType.CLOCK, 0, 0, 1, 1)))
        v.bind(HomeLayout(listOf(Card("b", CardType.CLOCK, 1, 1, 1, 1), Card("c", CardType.CLOCK, 2, 2, 1, 1)), emptyList())) { View(app) }
        assertEquals(2, v.childCount)
        assertNull(v.viewFor("a"))
    }
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class CardGridViewPortraitTest : CardGridViewTestBase() {

    @Test fun cardIsLaidOutAtExactCellRect() {
        val card = Card("c", CardType.CLOCK, col = 2, row = 1, w = 2, h = 1)
        val v = laidOut(GridSpec.PORTRAIT, 1080, 1752, listOf(card))
        // cell = (1080 - 5*24) / 4 = 240 wide, (1752 - 9*24) / 8 = 192 tall
        val left = 24 + 2 * (240 + 24)
        val top = 24 + 1 * (192 + 24)
        assertEquals(Rect(left, top, left + 2 * 240 + 24, top + 192), rect(v.getChildAt(0)))
    }

    @Test fun bottomRowEndsOneGutterAboveTheEdge() {
        val v = laidOut(GridSpec.PORTRAIT, 1080, 1752, listOf(Card("c", CardType.MUSIC, 0, 6, 4, 2)))
        assertEquals(Rect(24, 24 + 6 * 216, 1080 - 24, 1752 - 24), rect(v.getChildAt(0)))
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class CardGridViewContentTest : CardGridViewTestBase() {
    @Test fun placesChangeRebuildsView() {
        val p1 = listOf(Place("A", "🏠", "x"))
        val v = CardGridView(app).apply { grid = GridSpec.LANDSCAPE }
        v.bind(HomeLayout(listOf(Card("p", CardType.PLACES, 0, 0, 2, 1, places = p1)), emptyList())) { View(app) }
        val first = v.viewFor("p")
        v.bind(HomeLayout(listOf(Card("p", CardType.PLACES, 1, 0, 3, 1, places = p1)), emptyList())) { View(app) }
        assertEquals("move/resize keeps the view", first, v.viewFor("p"))
        v.bind(HomeLayout(listOf(Card("p", CardType.PLACES, 1, 0, 3, 1, places = p1 + p1)), emptyList())) { View(app) }
        org.junit.Assert.assertNotSame(first, v.viewFor("p"))
    }
}
