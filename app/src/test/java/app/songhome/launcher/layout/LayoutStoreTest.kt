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
}
