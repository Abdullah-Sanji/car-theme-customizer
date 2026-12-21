package app.songhome.launcher.layout

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Robolectric only for android.util.Log (the store logs skipped cards). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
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

    // ---- v0.4 format ------------------------------------------------------------------------------

    /** Exactly what v0.3.1 wrote for the landscape default (compact, no new keys). */
    private fun v031Fixture(): String {
        val l = DefaultLayouts.forOrientation(Orientation.LANDSCAPE)
        val cards = l.cards.joinToString(",") { c ->
            val apps = if (c.apps.isEmpty()) "" else ""","apps":[${c.apps.joinToString(",") { "\"$it\"" }}]"""
            """{"id":"${c.id}","type":"${c.type.name}","col":${c.col},"row":${c.row},"w":${c.w},"h":${c.h}$apps}"""
        }
        val dock = l.dock.joinToString(",") { "\"$it\"" }
        return """{"cards":[$cards],"dock":[$dock]}"""
    }

    @Test fun v031FileRoundTripsByteIdentical() {
        val dir = tmp.newFolder("d")
        val fixture = v031Fixture()
        File(dir, "layout-landscape.json").writeText(fixture)
        val loaded = LayoutStore(dir).load(Orientation.LANDSCAPE)
        assertEquals(DefaultLayouts.forOrientation(Orientation.LANDSCAPE), loaded)
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        assertEquals(fixture, json.encodeToString(HomeLayout.serializer(), loaded))
    }

    @Test fun unknownCardTypeIsSkipped() {
        val dir = tmp.newFolder("d")
        File(dir, "layout-landscape.json").writeText(
            """{"cards":[{"id":"c","type":"CLOCK","col":0,"row":0,"w":2,"h":2},{"id":"x","type":"FUTURE","col":5,"row":0,"w":1,"h":1}],"dock":["a/b"]}""")
        assertEquals(HomeLayout(listOf(Card("c", CardType.CLOCK, 0, 0, 2, 2)), listOf("a/b")), LayoutStore(dir).load(Orientation.LANDSCAPE))
    }

    @Test fun damagedCardIsSkipped() {
        val dir = tmp.newFolder("d")
        File(dir, "layout-landscape.json").writeText(
            """{"cards":[{"id":"c","type":"CLOCK","col":0,"row":0,"w":2,"h":2},{"id":"m","col":2,"row":0,"w":2,"h":2}],"dock":[]}""")
        assertEquals(listOf("c"), LayoutStore(dir).load(Orientation.LANDSCAPE).cards.map { it.id })
    }

    @Test fun newFieldsRoundTrip() {
        val dir = tmp.newFolder("d")
        val places = listOf(Place("Home", "🏠", "Abdali", NavApp.MAPS), Place("Work", "🏢", "31.9,35.9", NavApp.WAZE))
        val l = HomeLayout(listOf(Card("p", CardType.PLACES, 0, 0, 2, 1, places = places), Card("c", CardType.CLOCK, 2, 0, 2, 2)), emptyList())
        val s = LayoutStore(dir)
        s.save(Orientation.LANDSCAPE, l)
        assertEquals(l, s.load(Orientation.LANDSCAPE))
        val text = File(dir, "layout-landscape.json").readText()
        val clock = text.substringAfter("""{"id":"c"""").substringBefore("}")
        assertFalse(clock.contains("widgetId") || clock.contains("provider") || clock.contains("places"))
    }

    @Test fun firstSaveKeepsPreV04CopyOnce() {
        val dir = tmp.newFolder("d")
        val s = LayoutStore(dir)
        val a = "{\"cards\":[],\"dock\":[]}"
        File(dir, "layout-landscape.json").writeText(a)
        s.save(Orientation.LANDSCAPE, custom)
        assertEquals(a, File(dir, "layout-landscape.json.pre-v0.4").readText())
        val b = File(dir, "layout-landscape.json").readText()
        assertNotEquals(a, b)
        s.save(Orientation.LANDSCAPE, custom.copy(dock = emptyList()))
        assertEquals(a, File(dir, "layout-landscape.json.pre-v0.4").readText())
        val d2 = tmp.newFolder("e")
        LayoutStore(d2).save(Orientation.PORTRAIT, custom)
        assertFalse(File(d2, "layout-portrait.json.pre-v0.4").exists())
    }

    @Test fun loadStrictReportsAbsentLoadedFailed() {
        val dir = tmp.newFolder("d")
        val s = LayoutStore(dir)
        assertEquals(LayoutStore.Strict.Absent, s.loadStrict(Orientation.LANDSCAPE))
        s.save(Orientation.LANDSCAPE, custom)
        assertEquals(LayoutStore.Strict.Loaded(custom), s.loadStrict(Orientation.LANDSCAPE))
        File(dir, "layout-landscape.json").writeText("garbage")
        assertEquals(LayoutStore.Strict.Failed, s.loadStrict(Orientation.LANDSCAPE))
        File(dir, "layout-landscape.json").writeText(
            """{"cards":[{"id":"a","type":"CLOCK","col":0,"row":0,"w":2,"h":2},{"id":"b","type":"MUSIC","col":1,"row":1,"w":2,"h":2}],"dock":[]}""")
        assertEquals(LayoutStore.Strict.Failed, s.loadStrict(Orientation.LANDSCAPE))
    }

    @Test fun loadStrictFailsWhenAnyCardWasSkipped() {
        val dir = tmp.newFolder("sk")
        val s = LayoutStore(dir)
        File(dir, "layout-landscape.json").writeText(
            """{"cards":[{"id":"a","type":"CLOCK","col":0,"row":0,"w":2,"h":2},{"id":"w","type":"NOPE","col":2,"row":0,"w":2,"h":2}],"dock":[]}""")
        // load() still shows the readable card; strict (used by widget cleanup) refuses, so no id is deleted.
        assertEquals(1, s.load(Orientation.LANDSCAPE).cards.size)
        assertEquals(LayoutStore.Strict.Failed, s.loadStrict(Orientation.LANDSCAPE))
    }

    private val clock = Card("c", CardType.CLOCK, 0, 0, 2, 2)

    @Test fun unstyledCardJsonHasNoNewKeys() {
        val text = kotlinx.serialization.json.Json.encodeToString(Card.serializer(), clock)
        for (k in listOf("color", "transparency", "face", "zone2")) assertFalse("$k in $text", text.contains("\"$k\""))
        val s = LayoutStore(tmp.newFolder("u"))
        s.save(Orientation.LANDSCAPE, HomeLayout(listOf(clock), emptyList()))
        val saved = File(tmp.root, "u/layout-landscape.json").readText()
        for (k in listOf("color", "transparency", "face", "zone2")) assertFalse("$k in $saved", saved.contains("\"$k\""))
    }

    @Test fun styledCardRoundTrips() {
        val styled = clock.copy(color = "navy", transparency = 40, face = "flip", zone2 = "Asia/Tokyo")
        val l = HomeLayout(listOf(styled), emptyList())
        val s = LayoutStore(tmp.newFolder("s"))
        s.save(Orientation.LANDSCAPE, l)
        assertEquals(l, s.load(Orientation.LANDSCAPE))
        assertEquals(LayoutStore.Strict.Loaded(l), s.loadStrict(Orientation.LANDSCAPE))
    }

    @kotlinx.serialization.Serializable
    private data class V04Card(
        val id: String, val type: CardType, val col: Int, val row: Int, val w: Int, val h: Int,
        val apps: List<String> = emptyList(), val widgetId: Int = 0, val provider: String = "", val places: List<Place> = emptyList(),
    )

    @Test fun v05FileReadByV04Shape() {
        val styled = clock.copy(color = "navy", transparency = 40, face = "flip", zone2 = "Asia/Tokyo")
        val s = LayoutStore(tmp.newFolder("v"))
        s.save(Orientation.LANDSCAPE, HomeLayout(listOf(styled), emptyList()))
        val text = File(tmp.root, "v/layout-landscape.json").readText()
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val root = json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
        val cards = (root["cards"] as kotlinx.serialization.json.JsonArray).map { json.decodeFromJsonElement(V04Card.serializer(), it) }
        assertEquals(listOf("c"), cards.map { it.id })
        assertEquals(listOf(0 to 0), cards.map { it.col to it.row })
        assertEquals(listOf(2 to 2), cards.map { it.w to it.h })
    }

    // ---- v0.7 personal cards ----------------------------------------------------------------------

    private val json7 = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** v0.6 shape: types it knows only. */
    @kotlinx.serialization.Serializable
    private enum class V06Type { CLOCK, MUSIC, SHORTCUTS, PLACES, PRAYER, WIDGET }

    @kotlinx.serialization.Serializable
    private data class V06Card(val id: String, val type: V06Type, val col: Int, val row: Int, val w: Int, val h: Int)

    private fun fileOf(dir: File) = File(dir, "layout-landscape.json")

    @Test fun unchangedCardsSerializeIdentically() {
        val dir = tmp.newFolder("u")
        val v06 = """{"cards":[{"id":"c","type":"CLOCK","col":0,"row":0,"w":2,"h":2,"color":"navy","transparency":40,"face":"flip","zone2":"Asia/Tokyo"},""" +
            """{"id":"s","type":"SHORTCUTS","col":0,"row":2,"w":4,"h":1,"apps":["a.b/a.b.Main"]},""" +
            """{"id":"p","type":"PLACES","col":4,"row":2,"w":2,"h":1,"places":[{"label":"Home","icon":"🏠","query":"Abdali"}]}],"dock":["c.d/c.d.Main"]}"""
        fileOf(dir).writeText(v06)
        val s = LayoutStore(dir)
        val loaded = s.load(Orientation.LANDSCAPE)
        assertEquals(3, loaded.cards.size)
        s.save(Orientation.LANDSCAPE, loaded)
        assertEquals(v06, fileOf(dir).readText())
    }

    private val newCards = listOf(
        Card("n", CardType.NOTE, 0, 0, 2, 1, text = "Buy bread"),
        Card("g", CardType.GREETING, 0, 1, 4, 1),
        Card("q", CardType.QUOTE, 0, 2, 4, 1),
        Card("t", CardType.TIMER, 4, 0, 2, 2),
        Card("c", CardType.CONTACTS, 4, 2, 3, 1, contacts = listOf(Contact("Sami", "+962790000000", "abcd1234.jpg", CallApp.WHATSAPP))),
        Card("f", CardType.PHOTOS, 6, 0, 2, 2, frame = "abcd1234", seconds = 30),
        Card("m", CardType.SOURCES, 0, 3, 3, 1, apps = listOf("com.spotify.music/.Main")),
    )

    @Test fun newCardsRoundTrip() {
        val l = HomeLayout(newCards, emptyList())
        val s = LayoutStore(tmp.newFolder("r"))
        s.save(Orientation.LANDSCAPE, l)
        assertEquals(l, s.load(Orientation.LANDSCAPE))
    }

    @Test fun noteTextClampedTo280() {
        val dir = tmp.newFolder("t")
        val s = LayoutStore(dir)
        s.save(Orientation.LANDSCAPE, HomeLayout(listOf(Card("n", CardType.NOTE, 0, 0, 2, 1, text = "x".repeat(400))), emptyList()))
        assertEquals(280, s.load(Orientation.LANDSCAPE).cards.single().text.length)
    }

    @Test fun contactsClampedToSixAndFieldsToLimits() {
        val many = (1..9).map { Contact("n$it".padEnd(40, 'x'), "1".repeat(40)) }
        val dir = tmp.newFolder("k")
        val s = LayoutStore(dir)
        s.save(Orientation.LANDSCAPE, HomeLayout(listOf(Card("c", CardType.CONTACTS, 0, 0, 3, 1, contacts = many)), emptyList()))
        val c = s.load(Orientation.LANDSCAPE).cards.single().contacts
        assertEquals(6, c.size)
        assertEquals(24, c[0].name.length)
        assertEquals(24, c[0].number.length)
    }

    @Test fun invalidFrameAndPhotoReadAsEmpty() {
        val dir = tmp.newFolder("i")
        val s = LayoutStore(dir)
        s.save(Orientation.LANDSCAPE, HomeLayout(listOf(
            Card("f", CardType.PHOTOS, 0, 0, 2, 2, frame = "../../etc"),
            Card("c", CardType.CONTACTS, 2, 0, 3, 1, contacts = listOf(Contact("A", "1", "../x.jpg"), Contact("B", "2", "abcd1234.jpg"))),
        ), emptyList()))
        val l = s.load(Orientation.LANDSCAPE)
        assertEquals("", l.cards[0].frame)
        assertEquals(listOf("", "abcd1234.jpg"), l.cards[1].contacts.map { it.photo })
    }

    @Test fun invalidSecondsReadAs60() {
        for (bad in listOf(0, 7, -5, 9999)) assertEquals(60, Card("f", CardType.PHOTOS, 0, 0, 2, 2, seconds = bad).frameSeconds())
        for (ok in listOf(10, 30, 60, 300)) assertEquals(ok, Card("f", CardType.PHOTOS, 0, 0, 2, 2, seconds = ok).frameSeconds())
    }

    @Test fun olderDecoderSkipsNewTypes() {
        val dir = tmp.newFolder("o")
        val s = LayoutStore(dir)
        val l = HomeLayout(listOf(Card("c", CardType.CLOCK, 0, 0, 2, 2), Card("n", CardType.NOTE, 2, 0, 2, 1, text = "hi")), listOf("x"))
        s.save(Orientation.LANDSCAPE, l)
        val root = json7.parseToJsonElement(fileOf(dir).readText()) as kotlinx.serialization.json.JsonObject
        val known = (root["cards"] as kotlinx.serialization.json.JsonArray).mapNotNull {
            try { json7.decodeFromJsonElement(V06Card.serializer(), it) } catch (e: Exception) { null }
        }
        assertEquals(listOf("c"), known.map { it.id })
    }

    @Test fun defaultSizes() {
        val want = mapOf(
            CardType.CONTACTS to (3 to 1), CardType.NOTE to (2 to 1), CardType.TIMER to (2 to 2), CardType.PHOTOS to (2 to 2),
            CardType.GREETING to (4 to 1), CardType.QUOTE to (4 to 1), CardType.SOURCES to (3 to 1),
        )
        for ((t, wh) in want) assertEquals(t.name, wh, LayoutEngine.defaultSize(t))
        assertEquals(2 to 2, LayoutEngine.defaultSize(CardType.CLOCK))
        assertEquals(2 to 1, LayoutEngine.defaultSize(CardType.PLACES))
    }
}
