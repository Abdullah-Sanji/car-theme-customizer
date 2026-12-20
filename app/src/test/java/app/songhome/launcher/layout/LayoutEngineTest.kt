package app.songhome.launcher.layout

import org.junit.Assert.*
import org.junit.Test

class LayoutEngineTest {
    private val g = GridSpec.LANDSCAPE
    private fun layout(vararg c: Card) = HomeLayout(c.toList(), emptyList())

    @Test fun moveRejectsOverlap() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2), Card("b", CardType.MUSIC, 4, 0, 2, 2))
        assertEquals(l, LayoutEngine.move(l, "a", 3, 0, g))
    }

    @Test fun moveClampsInsideGrid() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        val r = LayoutEngine.move(l, "a", 7, 3, g)
        assertEquals(6, r.cards[0].col)
        assertEquals(2, r.cards[0].row)
    }

    @Test fun moveUnknownIdUnchanged() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        assertEquals(l, LayoutEngine.move(l, "zz", 3, 0, g))
        assertEquals(l, LayoutEngine.resize(l, "zz", 3, 3, g))
        assertEquals(l, LayoutEngine.remove(l, "zz"))
    }

    @Test fun resizeRejectsOverlapAndClamps() {
        val l = layout(Card("a", CardType.CLOCK, 6, 0, 1, 1), Card("b", CardType.MUSIC, 0, 3, 2, 1))
        val r = LayoutEngine.resize(l, "a", 5, 9, g)
        assertEquals(2, r.cards[0].w)
        assertEquals(4, r.cards[0].h)
        assertEquals(1, LayoutEngine.resize(l, "a", 0, 0, g).cards[0].w)
        val o = layout(Card("a", CardType.CLOCK, 0, 0, 1, 1), Card("b", CardType.MUSIC, 1, 0, 2, 2))
        assertEquals(o, LayoutEngine.resize(o, "a", 2, 1, g))
    }

    @Test fun addPlacesInFirstFreeSlot() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        val m = LayoutEngine.add(l, CardType.MUSIC, g, "n")!!.cards.last()
        assertEquals(Card("n", CardType.MUSIC, 2, 0, 2, 2), m)
        val s = LayoutEngine.add(l, CardType.SHORTCUTS, g, "s")!!.cards.last()
        assertEquals(Card("s", CardType.SHORTCUTS, 2, 0, 2, 1), s)
        val e = LayoutEngine.add(HomeLayout(emptyList(), emptyList()), CardType.CLOCK, g, "c")!!
        assertEquals(0, e.cards[0].col); assertEquals(0, e.cards[0].row)
    }

    @Test fun addFullGridReturnsNull() {
        val full = layout(Card("a", CardType.CLOCK, 0, 0, 8, 4))
        assertNull(LayoutEngine.add(full, CardType.SHORTCUTS, g, "n"))
    }

    @Test fun removeDeletesCard() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        assertTrue(LayoutEngine.remove(l, "a").cards.isEmpty())
    }

    @Test fun defaultsDontOverlapAndFit() {
        for (o in Orientation.values()) {
            val grid = GridSpec.forOrientation(o)
            val cards = DefaultLayouts.forOrientation(o).cards
            for (c in cards) {
                assertTrue(c.col >= 0 && c.row >= 0 && c.col + c.w <= grid.cols && c.row + c.h <= grid.rows)
            }
            for (i in cards.indices) for (j in i + 1 until cards.size) {
                assertFalse(LayoutEngine.overlaps(cards[i], cards[j]))
            }
        }
    }

    @Test fun addWithDuplicateIdReturnsNull() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        assertNull(LayoutEngine.add(l, CardType.MUSIC, g, "a"))
    }

    @Test fun addWrapsToNextRow() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 8, 2))
        val c = LayoutEngine.add(l, CardType.MUSIC, g, "n")!!.cards.last()
        assertEquals(0, c.col); assertEquals(2, c.row)
    }

    @Test fun isValidAcceptsDefaults() {
        for (o in Orientation.values())
            assertTrue(LayoutEngine.isValid(DefaultLayouts.forOrientation(o), GridSpec.forOrientation(o)))
    }

    @Test fun isValidRejectsBadLayouts() {
        assertFalse(LayoutEngine.isValid(layout(Card("a", CardType.CLOCK, 7, 0, 2, 2)), g))
        assertFalse(LayoutEngine.isValid(layout(Card("a", CardType.CLOCK, -1, 0, 2, 2)), g))
        assertFalse(LayoutEngine.isValid(layout(Card("a", CardType.CLOCK, 0, 0, 0, 2)), g))
        assertFalse(LayoutEngine.isValid(layout(Card("a", CardType.CLOCK, 0, 0, 2, 2), Card("b", CardType.MUSIC, 1, 1, 2, 2)), g))
        assertFalse(LayoutEngine.isValid(layout(Card("a", CardType.CLOCK, 0, 0, 1, 1), Card("a", CardType.MUSIC, 3, 0, 1, 1)), g))
    }

    @Test fun placesCardDefaultsTo2x1() {
        val c = LayoutEngine.add(HomeLayout(emptyList(), emptyList()), CardType.PLACES, g, "p")!!.cards.single()
        assertEquals(2 to 1, c.w to c.h)
        assertEquals(2 to 1, LayoutEngine.defaultSize(CardType.PLACES))
        assertEquals(2 to 2, LayoutEngine.defaultSize(CardType.MUSIC))
    }

    @Test fun addWithExplicitSize() {
        val l = layout(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        val ok = LayoutEngine.add(l, CardType.CLOCK, g, "n", w = 6, h = 2)!!.cards.last()
        assertEquals(Card("n", CardType.CLOCK, 2, 0, 6, 2), ok)
        assertNull(LayoutEngine.add(l, CardType.CLOCK, g, "n", w = 8, h = 4))
    }
}
