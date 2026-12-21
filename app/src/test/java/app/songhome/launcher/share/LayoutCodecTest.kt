package app.songhome.launcher.share

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.layout.Place
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LayoutCodecTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private fun dir() = File(app.filesDir, "layouts")

    @Before fun setUp() { TestSupport.reset() }
    @After fun tearDown() { TestSupport.reset(); TestSupport.offMain { dir().deleteRecursively() } }

    private val personal = HomeLayout(
        listOf(
            Card("p", CardType.PLACES, 0, 0, 2, 2, places = listOf(Place("Home", "🏠", "home st", NavApp.WAZE)), color = "teal", transparency = 40),
            Card("c", CardType.CONTACTS, 2, 0, 2, 2, contacts = listOf(Contact("Mum", "123", "abcd1234.jpg", CallApp.WHATSAPP))),
            Card("n", CardType.NOTE, 4, 0, 2, 2, text = "secret"),
            Card("f", CardType.PHOTOS, 6, 0, 2, 2, frame = "abcd1234", seconds = 30),
            Card("w", CardType.WIDGET, 0, 2, 2, 2, widgetId = 77, provider = "x.y/Z"),
            Card("s", CardType.SHORTCUTS, 2, 2, 4, 2, apps = listOf("a.b/C", "folder:12345678"), face = "", zone2 = "Asia/Amman"),
        ),
        dock = listOf("a.b", "c.d"),
    )

    @Test fun themeStripsPersonalContent() {
        val out = LayoutCodec.forTheme(personal)
        val by = out.cards.associateBy { it.id }
        assertTrue(by.getValue("p").places.isEmpty())
        assertEquals("teal", by.getValue("p").color)
        assertEquals(40, by.getValue("p").transparency)
        assertTrue(by.getValue("c").contacts.isEmpty())
        assertEquals("", by.getValue("n").text)
        assertEquals("", by.getValue("f").frame)
        assertEquals(30, by.getValue("f").seconds)
        assertEquals(0, by.getValue("w").widgetId)
        assertEquals("x.y/Z", by.getValue("w").provider)
        val s = by.getValue("s")
        assertEquals(listOf("a.b/C", "folder:12345678"), s.apps)
        assertEquals("Asia/Amman", s.zone2)
        assertEquals(listOf(2, 2, 4, 2), listOf(s.col, s.row, s.w, s.h))
        assertEquals(personal.dock, out.dock)
        assertEquals(personal.cards.map { it.id }, out.cards.map { it.id })
    }

    @Test fun backupKeepsPersonalButZeroesWidgetIds() {
        val out = LayoutCodec.forExport(personal)
        assertEquals(personal.copy(cards = personal.cards.map { if (it.type == CardType.WIDGET) it.copy(widgetId = 0) else it }), out)
    }

    private fun write(block: () -> Unit) = TestSupport.offMain(block)

    @Test fun failedLayoutStopsExport() {
        write {
            LayoutStore(dir()).save(Orientation.LANDSCAPE, personal.copy(dock = emptyList()))
            File(dir(), "layout-portrait.json").writeText("{not json")
        }
        try {
            TestSupport.offMain { LayoutCodec.collectLayoutFiles(app) }
            fail("expected ExportException")
        } catch (e: ExportException) {
            assertEquals(ExportError.LAYOUT_DAMAGED, e.error)
        }
    }

    @Test fun allPagesBothOrientationsCollected() {
        val a = PageStore.newId()
        val b = PageStore.newId()
        write {
            val one = HomeLayout(listOf(Card("x", CardType.CLOCK, 0, 0, 2, 2)), listOf("d.e"))
            LayoutStore(dir()).save(Orientation.LANDSCAPE, one)
            LayoutStore(dir()).save(Orientation.PORTRAIT, one.copy(cards = listOf(Card("y", CardType.CLOCK, 0, 0, 4, 2))))
            val ps = PageStore(dir())
            ps.savePage(Orientation.LANDSCAPE, a, HomeLayout(listOf(Card("p1", CardType.NOTE, 0, 0, 2, 2, text = "hi")), emptyList()))
            ps.savePage(Orientation.LANDSCAPE, b, HomeLayout(emptyList(), emptyList()))
            ps.saveManifest(Orientation.LANDSCAPE, listOf(a, b))
        }
        var theme: Map<String, String> = emptyMap()
        var backup: Map<String, String> = emptyMap()
        TestSupport.offMain {
            theme = LayoutCodec.collectLayoutFiles(app, LayoutCodec::forTheme)
            backup = LayoutCodec.collectLayoutFiles(app)
        }
        val expected = setOf(
            "layouts/landscape.json", "layouts/pages-landscape.json", "layouts/page-landscape-$a.json",
            "layouts/page-landscape-$b.json", "layouts/portrait.json",
        )
        assertEquals(expected, backup.keys)
        assertEquals(expected, theme.keys)
        assertTrue(backup.getValue("layouts/page-landscape-$a.json").contains("hi"))
        assertTrue(!theme.getValue("layouts/page-landscape-$a.json").contains("hi"))
        assertEquals("""{"pages":["$a","$b"]}""", backup.getValue("layouts/pages-landscape.json"))
        for (k in backup.keys) assertTrue(k, ShareZip.isAllowed(k))
    }

    @Test fun absentLayoutIsTheDefaultOne() {
        var out: Map<String, String> = emptyMap()
        TestSupport.offMain { out = LayoutCodec.collectLayoutFiles(app) }
        assertEquals(setOf("layouts/landscape.json", "layouts/portrait.json"), out.keys)
    }
}
