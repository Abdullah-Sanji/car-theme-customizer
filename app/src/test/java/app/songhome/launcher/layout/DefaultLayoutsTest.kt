package app.songhome.launcher.layout

import org.junit.Assert.*
import org.junit.Test

class DefaultLayoutsTest {
    private fun frame(o: Orientation) = DefaultLayouts.preset(LayoutPreset.FRAME, o)

    @Test fun framePresetsAreValidForTheirGrids() {
        for (o in Orientation.values()) {
            assertTrue(LayoutEngine.isValid(frame(o), GridSpec.forOrientation(o)))
            assertEquals(DefaultLayouts.DOCK, frame(o).dock)
        }
    }

    @Test fun frameLandscapeLeavesColumns2To5Empty() {
        val cards = frame(Orientation.LANDSCAPE).cards
        assertEquals(4, cards.size)
        assertTrue(cards.none { it.col < 6 && it.col + it.w > 2 })
        assertEquals(listOf(CardType.CLOCK, CardType.SHORTCUTS, CardType.MUSIC, CardType.SHORTCUTS), cards.map { it.type })
    }

    @Test fun framePortraitLeavesRows2To5Empty() {
        val cards = frame(Orientation.PORTRAIT).cards
        assertEquals(3, cards.size)
        assertTrue(cards.none { it.row < 6 && it.row + it.h > 2 })
        assertEquals(listOf(CardType.CLOCK, CardType.SHORTCUTS, CardType.MUSIC), cards.map { it.type })
    }

    @Test fun classicPresetEqualsDefaultCards() {
        for (o in Orientation.values()) {
            val p = DefaultLayouts.preset(LayoutPreset.CLASSIC, o)
            val d = DefaultLayouts.forOrientation(o)
            assertEquals(d.cards.map { it.copy(id = "") }, p.cards.map { it.copy(id = "") })
            assertEquals(d.dock, p.dock)
        }
    }

    @Test fun presetIdsAreUnique() {
        for (o in Orientation.values()) for (p in LayoutPreset.values()) {
            val ids = DefaultLayouts.preset(p, o).cards.map { it.id }
            assertEquals(ids.size, ids.toSet().size)
            ids.forEach { java.util.UUID.fromString(it) }
        }
        assertNotEquals(frame(Orientation.LANDSCAPE).cards.map { it.id }, frame(Orientation.LANDSCAPE).cards.map { it.id })
    }
}
