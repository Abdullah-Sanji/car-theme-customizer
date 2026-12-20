package app.songhome.launcher.layout

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PageStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val L = Orientation.LANDSCAPE

    private fun layout(id: String, x: Int = 0) =
        HomeLayout(listOf(Card(id, CardType.SHORTCUTS, x, 0, 2, 1, listOf("a.b/a.b.Main"))), emptyList())

    private fun manifest(dir: File, text: String) = File(dir, "pages-landscape.json").writeText(text)

    @Test fun noManifestIsPageOneOnly() {
        val dir = tmp.newFolder("d")
        LayoutStore(dir).save(L, layout("p1"))
        val set = PageStore(dir).loadPages(L)
        assertEquals(1, set.pages.size)
        assertTrue(set.manifestOk)
        assertEquals(PageStore.MAIN, set.pages[0].id)
        assertEquals(LayoutStore(dir).load(L), set.pages[0].layout)
    }

    @Test fun pagesLoadInManifestOrder() {
        val dir = tmp.newFolder("d")
        val s = PageStore(dir)
        s.savePage(L, "aaaaaaaa", layout("a"))
        s.savePage(L, "bbbbbbbb", layout("b", 3))
        manifest(dir, """{"pages":["bbbbbbbb","aaaaaaaa"]}""")
        val set = s.loadPages(L)
        assertEquals(listOf("bbbbbbbb", "aaaaaaaa"), set.ids())
        assertEquals(layout("b", 3), set.pages[1].layout)
        assertEquals(layout("a"), set.pages[2].layout)
    }

    @Test fun corruptManifestShowsPageOneKeepsFiles() {
        val dir = tmp.newFolder("d")
        val s = PageStore(dir)
        s.savePage(L, "aaaaaaaa", layout("a"))
        s.savePage(L, "bbbbbbbb", layout("b"))
        manifest(dir, "{not json")
        val set = s.loadPages(L)
        assertEquals(1, set.pages.size)
        assertFalse(set.manifestOk)
        assertTrue(File(dir, "page-landscape-aaaaaaaa.json").exists())
        assertTrue(File(dir, "page-landscape-bbbbbbbb.json").exists())
    }

    @Test fun badIdsRejectManifest() {
        val dir = tmp.newFolder("d")
        val s = PageStore(dir)
        for (m in listOf(
            """{"pages":["../x"]}""",
            """{"pages":["aaaaaaaa","aaaaaaaa"]}""",
            """{"pages":["aaaaaaa1","aaaaaaa2","aaaaaaa3","aaaaaaa4","aaaaaaa5"]}""",
        )) {
            manifest(dir, m)
            val set = s.loadPages(L)
            assertFalse(m, set.manifestOk)
            assertEquals(1, set.pages.size)
        }
    }

    @Test fun missingPageFileIsEmptyPage() {
        val dir = tmp.newFolder("d")
        manifest(dir, """{"pages":["aaaaaaaa"]}""")
        val set = PageStore(dir).loadPages(L)
        assertEquals(HomeLayout(emptyList(), emptyList()), set.pages[1].layout)
    }

    @Test fun extraPageDockAlwaysWrittenEmpty() {
        val dir = tmp.newFolder("d")
        PageStore(dir).savePage(L, "aaaaaaaa", layout("a").copy(dock = listOf("a/b")))
        assertTrue(File(dir, "page-landscape-aaaaaaaa.json").readText().contains("\"dock\":[]"))
    }

    @Test fun pageOneFileUntouched() {
        val dir = tmp.newFolder("d")
        val f = File(dir, "layout-landscape.json")
        f.writeText("""{"cards":[{"id":"x","type":"SHORTCUTS","col":1,"row":1,"colSpan":3,"rowSpan":1,"apps":["a.b/a.b.Main"]}],"dock":["c.d/c.d.Main"]}""")
        val before = f.readBytes()
        val s = PageStore(dir)
        s.loadPages(L)
        s.savePage(L, "aaaaaaaa", layout("a"))
        s.saveManifest(L, listOf("aaaaaaaa"))
        assertArrayEquals(before, f.readBytes())
        assertTrue(dir.list()!!.none { it.contains("pre-v0.6") })
    }

    @Test fun strictFailsOnUnreadableManifestOrPage() {
        val dir = tmp.newFolder("d")
        val s = PageStore(dir)
        manifest(dir, "{nope")
        assertEquals(listOf<LayoutStore.Strict>(LayoutStore.Strict.Failed), s.loadPagesStrict(L))
        s.saveManifest(L, listOf("aaaaaaaa"))
        File(dir, "page-landscape-aaaaaaaa.json").writeText("{broken")
        assertTrue(s.loadPagesStrict(L).contains(LayoutStore.Strict.Failed))
    }

    @Test fun manifestRoundTripAndNewIds() {
        val dir = tmp.newFolder("d")
        val s = PageStore(dir)
        val ids = List(4) { PageStore.newId() }
        assertTrue(ids.all { it.matches(Regex("^[a-z0-9]{8}$")) })
        s.saveManifest(L, ids.distinct())
        assertEquals(ids.distinct(), s.manifestIds(L))
        s.savePage(L, ids[0], layout("a"))
        s.deletePage(L, ids[0])
        assertFalse(File(dir, "page-landscape-${ids[0]}.json").exists())
    }

    @Test fun corruptPageKeptAsBadOnceBeforeOverwrite() {
        val dir = tmp.newFolder("d")
        val f = File(dir, "page-landscape-aaaaaaaa.json")
        f.writeText("{broken")
        val s = PageStore(dir)
        s.savePage(L, "aaaaaaaa", layout("a"))
        val bad = File(dir, f.name + ".bad")
        assertEquals("{broken", bad.readText())
        f.writeText("{broken2")
        s.savePage(L, "aaaaaaaa", layout("a"))
        assertEquals("{broken", bad.readText())
    }

    @Test fun referencedIdsSkipRemovedPageAndFailOnUnreadable() {
        val dir = tmp.newFolder("d")
        val s = PageStore(dir)
        fun w(id: Int) = HomeLayout(listOf(Card("w$id", CardType.WIDGET, 0, 0, 2, 2, widgetId = id, provider = "a/.B")), emptyList())
        LayoutStore(dir).save(L, w(1))
        s.savePage(L, "aaaaaaaa", w(2))
        s.savePage(L, "bbbbbbbb", w(3))
        s.saveManifest(L, listOf("aaaaaaaa", "bbbbbbbb"))
        assertEquals(setOf(1, 3), s.referencedWidgetIds(L, "aaaaaaaa", null, emptyMap()))
        File(dir, "page-landscape-bbbbbbbb.json").writeText("{x")
        assertNull(s.referencedWidgetIds(L, "aaaaaaaa", null, emptyMap()))
    }

    @Test fun saveManifestRejectsBadIds() {
        val s = PageStore(tmp.newFolder("d"))
        assertThrows(IllegalArgumentException::class.java) { s.saveManifest(L, listOf("../x")) }
    }
}
