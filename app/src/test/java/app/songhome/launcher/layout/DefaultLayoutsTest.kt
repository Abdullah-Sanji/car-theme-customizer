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

    private fun lookup(vararg launchable: String, throwing: Boolean = false) = object : app.songhome.launcher.apps.AppLookup {
        override fun hasActivity(component: String) = false
        override fun launchComponent(pkg: String): String? {
            if (throwing) throw RuntimeException("boom")
            return if (pkg in launchable) "$pkg/.Main" else null
        }
    }

    @Test fun dockForPrefersCarSettings() {
        val d = DefaultLayouts.dockFor(lookup("com.byd.carsettings", "com.byd.systemsettings"))
        assertTrue("com.byd.carsettings" in d)
        assertFalse("com.byd.systemsettings" in d)
    }

    @Test fun dockForFallsBackToSystemSettings() {
        val d = DefaultLayouts.dockFor(lookup("com.byd.systemsettings"))
        assertEquals(DefaultLayouts.DOCK.indexOf("com.byd.carsettings"), d.indexOf("com.byd.systemsettings"))
        assertFalse("com.byd.carsettings" in d)
    }

    @Test fun dockForNeitherIsV030Default() = assertEquals(DefaultLayouts.DOCK, DefaultLayouts.dockFor(lookup()))

    @Test fun dockForNullLookupIsV030Default() = assertEquals(DefaultLayouts.DOCK, DefaultLayouts.dockFor(null))

    @Test fun dockForLookupThrowingCountsAsMissing() =
        assertEquals(DefaultLayouts.DOCK, DefaultLayouts.dockFor(lookup("com.byd.carsettings", throwing = true)))
}
