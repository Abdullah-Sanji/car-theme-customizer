package app.songhome.launcher.quotes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuranVersesTest {
    private fun resource(name: String): List<String> =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).readLines()

    private val oracle: Map<String, String> = resource("tanzil-selected.txt")
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .associate { l -> val (s, a, t) = l.split("|", limit = 3); "$s:$a" to t }

    @Test fun thirtyOneVerses() {
        assertEquals(31, QuranVerses.ALL.size)
        assertEquals(31, oracle.size)
    }

    @Test fun everyTextEqualsTheOracleExactly() {
        for (v in QuranVerses.ALL) assertEquals("${v.sura}:${v.ayah}", oracle["${v.sura}:${v.ayah}"], v.text)
    }

    @Test fun orderMatchesOrderFileWithNoDuplicatesOrMissing() {
        val order = resource("tanzil-order.txt").filter { it.isNotBlank() }
        assertEquals(order, QuranVerses.ALL.map { "${it.sura}:${it.ayah}" })
        assertEquals(31, order.toSet().size)
        assertEquals(oracle.keys, order.toSet())
    }

    @Test fun suraNamesPresent() {
        for (v in QuranVerses.ALL) assertTrue(v.suraName.isNotBlank())
        assertEquals("الأنبياء", QuranVerses.ALL.last().suraName)
        assertEquals(21 to 87, QuranVerses.ALL.last().sura to QuranVerses.ALL.last().ayah)
    }

    @Test fun copyrightNoticeIsInTheSource() {
        val src = java.io.File("src/main/java/app/songhome/launcher/quotes/QuranVerses.kt").readText()
        assertTrue(src.contains("CHANGING IT IS NOT ALLOWED"))
        assertTrue(src.contains("Tanzil Quran Text (Simple, Version 1.1)"))
    }
}
