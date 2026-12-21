package app.songhome.launcher

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringsParityTest {
    private val SAME_IN_BOTH = setOf(
        "app_name", "lang_english", "lang_arabic", "dock_song_home", "digits_western", "digits_arabic",
        "card_waze", "nav_waze", "zone_line", "share_file_line", "note_counter", "quote_by",
    )

    private fun res(dir: String): Map<String, String> {
        val f = File(System.getProperty("user.dir"), "src/main/res/$dir/strings.xml")
        assertTrue("missing $f", f.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            val n = nodes.item(i)
            n.attributes.getNamedItem("name").nodeValue to n.textContent
        }
    }

    private val placeholder = Regex("%(\\d+\\$)?[sd%]|%0\\d+d")
    private fun placeholders(s: String) = placeholder.findAll(s).map { it.value }.sorted().toList()

    @Test fun everyKeyTranslatedWithSamePlaceholders() {
        val en = res("values")
        val ar = res("values-ar")
        assertEquals(en.keys, ar.keys)
        for ((k, v) in en) assertEquals("placeholders of $k", placeholders(v), placeholders(ar.getValue(k)))
    }

    @Test fun arabicValuesAreArabic() {
        for ((k, v) in res("values-ar")) {
            assertTrue("$k is empty", v.isNotBlank())
            if (k in SAME_IN_BOTH) continue
            assertTrue("$k has no Arabic letters: $v", v.any { it in '\u0600'..'\u06FF' })
        }
    }
}
