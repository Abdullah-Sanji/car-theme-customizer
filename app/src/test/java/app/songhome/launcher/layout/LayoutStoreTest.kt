package app.songhome.launcher.layout

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LayoutStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val custom = HomeLayout(
        listOf(Card("x", CardType.SHORTCUTS, 1, 1, 3, 1, listOf("a.b/a.b.Main"))),
        listOf("c.d/c.d.Main"),
    )

    @Test fun roundTrip() {
        val s = LayoutStore(tmp.newFolder("d"))
        s.save(Orientation.LANDSCAPE, custom)
        assertEquals(custom, s.load(Orientation.LANDSCAPE))
    }

    @Test fun createsMissingDirAndLeavesNoTempFile() {
        val dir = File(tmp.root, "nested/dir")
        LayoutStore(dir).save(Orientation.PORTRAIT, custom)
        assertEquals(listOf("layout-portrait.json"), dir.list()!!.toList())
    }

    @Test fun overwriteReplacesPrevious() {
        val s = LayoutStore(tmp.newFolder("d"))
        s.save(Orientation.LANDSCAPE, custom)
        val other = custom.copy(dock = emptyList())
        s.save(Orientation.LANDSCAPE, other)
        assertEquals(other, s.load(Orientation.LANDSCAPE))
    }

    @Test fun orientationsAreIndependent() {
        val s = LayoutStore(tmp.newFolder("d"))
        s.save(Orientation.LANDSCAPE, custom)
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), s.load(Orientation.PORTRAIT))
        assertEquals(custom, s.load(Orientation.LANDSCAPE))
    }

    @Test fun corruptFileFallsBackToDefault() {
        val dir = tmp.newFolder("d")
        File(dir, "layout-landscape.json").writeText("{not json")
        assertEquals(DefaultLayouts.forOrientation(Orientation.LANDSCAPE), LayoutStore(dir).load(Orientation.LANDSCAPE))
    }

    @Test fun missingFileGivesDefault() {
        val s = LayoutStore(File(tmp.root, "nope"))
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), s.load(Orientation.PORTRAIT))
    }

    @Test fun invalidLayoutFallsBackToDefault() {
        val bad = listOf(
            HomeLayout(listOf(Card("a", CardType.CLOCK, 7, 0, 2, 2)), emptyList()),
            HomeLayout(listOf(Card("a", CardType.CLOCK, 0, 0, 2, 2), Card("b", CardType.MUSIC, 1, 1, 2, 2)), emptyList()),
            HomeLayout(listOf(Card("a", CardType.CLOCK, 0, 0, 1, 1), Card("a", CardType.MUSIC, 3, 0, 1, 1)), emptyList()),
        )
        for (l in bad) {
            val s = LayoutStore(tmp.newFolder())
            s.save(Orientation.LANDSCAPE, l)
            assertEquals(DefaultLayouts.forOrientation(Orientation.LANDSCAPE), s.load(Orientation.LANDSCAPE))
        }
    }

    private val sysOnly = object : app.songhome.launcher.apps.AppLookup {
        override fun hasActivity(component: String) = false
        override fun launchComponent(pkg: String) = if (pkg == "com.byd.systemsettings") "$pkg/.Main" else null
    }

    @Test fun savedDockIsNeverChanged() {
        val dir = tmp.newFolder("d")
        val saved = custom.copy(dock = listOf("com.waze"))
        LayoutStore(dir).save(Orientation.LANDSCAPE, saved)
        assertEquals(listOf("com.waze"), LayoutStore(dir, sysOnly).load(Orientation.LANDSCAPE).dock)
    }

    @Test fun missingFileUsesLookupDefault() {
        val d = LayoutStore(File(tmp.root, "nope"), sysOnly).load(Orientation.LANDSCAPE).dock
        assertTrue("com.byd.systemsettings" in d)
    }

    @Test fun corruptFileUsesLookupDefault() {
        val dir = tmp.newFolder("c")
        File(dir, "layout-landscape.json").writeText("{not json")
        assertTrue("com.byd.systemsettings" in LayoutStore(dir, sysOnly).load(Orientation.LANDSCAPE).dock)
    }

    @Test fun noLookupKeepsV030Default() {
        assertEquals(DefaultLayouts.DOCK, LayoutStore(File(tmp.root, "x")).load(Orientation.LANDSCAPE).dock)
    }
}
