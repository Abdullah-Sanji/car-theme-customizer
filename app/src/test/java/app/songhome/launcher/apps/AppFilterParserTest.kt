package app.songhome.launcher.apps

import android.util.Xml
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AppFilterParserTest {
    private fun parse(xml: String, max: Int = IconPacks.MAX_ITEMS): AppFilterParser.Result {
        val p = Xml.newPullParser()
        p.setInput(StringReader(xml))
        return AppFilterParser.parse(p, max)
    }

    private fun item(c: String, d: String) = """<item component="ComponentInfo{$c}" drawable="$d"/>"""

    @Test fun parsesItems() {
        val r = parse("<resources>${item("com.a/com.a.Main", "a")}${item("com.b/com.b.Home", "b")}</resources>")
        assertEquals(mapOf("com.a/com.a.Main" to "a", "com.b/com.b.Home" to "b"), r.byComponent)
    }

    @Test fun dotClassGetsPackage() {
        assertEquals("com.a/com.a.Main", AppFilterParser.component("ComponentInfo{com.a/.Main}"))
        val r = parse("<resources>${item("com.a/.Main", "a")}</resources>")
        assertEquals("a", r.byComponent["com.a/com.a.Main"])
    }

    @Test fun malformedComponentSkipped() {
        assertNull(AppFilterParser.component("com.a/Main"))
        assertNull(AppFilterParser.component("ComponentInfo{nope}"))
        assertNull(AppFilterParser.component("ComponentInfo{/Main}"))
        val r = parse("""<resources><item component="junk" drawable="x"/>${item("com.a/.M", "a")}<item drawable="y"/></resources>""")
        assertEquals(1, r.byComponent.size)
    }

    @Test fun nonItemTagsIgnored() {
        val r = parse("""<resources><iconback img1="back"/><scale factor="0.9"/><calendar component="ComponentInfo{com.c/.C}" prefix="cal"/>${item("com.a/.M", "a")}</resources>""")
        assertEquals(mapOf("com.a/com.a.M" to "a"), r.byComponent)
    }

    @Test fun stopsAtMaxItems() {
        val xml = "<resources>" + (1..10).joinToString("") { item("com.p$it/.M", "d$it") } + "</resources>"
        assertEquals(3, parse(xml, 3).byComponent.size)
    }

    @Test fun brokenXmlKeepsParsedPart() {
        val r = parse("<resources>${item("com.a/.M", "a")}${item("com.b/.M", "b")}<item component=")
        assertEquals(2, r.byComponent.size)
    }

    @Test fun packageFallbackIsFirstEntry() {
        val r = parse("<resources>${item("com.a/.First", "one")}${item("com.a/.Second", "two")}</resources>")
        assertEquals("one", r.byPackage["com.a"])
        assertEquals("two", r.byComponent["com.a/com.a.Second"])
    }
}
