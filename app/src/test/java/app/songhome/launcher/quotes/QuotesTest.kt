package app.songhome.launcher.quotes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class QuotesTest {
    @Test fun quotesListIsExactly60() {
        assertEquals(60, Quotes.ALL.size)
        assertEquals(40, Quotes.ALL.count { it.arabic.isEmpty() })
        assertEquals(20, Quotes.ALL.count { it.arabic.isNotEmpty() })
    }

    @Test fun firstAndLastPinned() {
        assertEquals("Lao Tzu", Quotes.ALL[0].by)
        assertEquals("A journey of a thousand miles begins with a single step.", Quotes.ALL[0].text)
        assertEquals("Al-Mutanabbi", Quotes.ALL[59].by)
        assertEquals("ما كل ما يتمنى المرء يدركه", Quotes.ALL[59].arabic)
        assertEquals("Benjamin Franklin", Quotes.ALL[1].by)
        assertEquals("Proverb", Quotes.ALL[2].by)
        assertEquals("Japanese proverb", Quotes.ALL[34].by)
        assertEquals("Latin proverb", Quotes.ALL[38].by)
        assertEquals("Proverb", Quotes.ALL[39].by)
        assertEquals("Arabic proverb", Quotes.ALL[40].by)
        assertEquals("الصبر مفتاح الفرج", Quotes.ALL[40].arabic)
        assertEquals("Al-Mutanabbi", Quotes.ALL[58].by)
        assertEquals(40, Quotes.ALL.indexOfFirst { it.arabic.isNotEmpty() })
    }

    @Test fun noDuplicates() {
        assertEquals(60, Quotes.ALL.map { it.text }.toSet().size)
        assertEquals(20, Quotes.ALL.filter { it.arabic.isNotEmpty() }.map { it.arabic }.toSet().size)
    }

    @Test fun allShort() {
        for (q in Quotes.ALL) {
            if (q.arabic.isEmpty()) assertTrue(q.text, q.text.length <= 120) else assertTrue(q.arabic, q.arabic.length <= 60)
            assertTrue(q.text.isNotBlank() && q.by.isNotBlank())
        }
    }

    @Test fun arabicIsArabicScript() {
        for (q in Quotes.ALL.filter { it.arabic.isNotEmpty() }) {
            for (c in q.arabic) assertTrue("${q.arabic}: U+%04X".format(c.code), c == ' ' || c in '\u0600'..'\u06FF')
        }
    }

    @Test fun sameQuoteAllDay() {
        val d = LocalDate.of(2026, 12, 21)
        assertEquals(Quotes.forDate(d, "all"), Quotes.forDate(LocalDate.of(2026, 12, 21), "all"))
    }

    @Test fun consecutiveDaysDiffer() {
        var d = LocalDate.of(2026, 1, 1)
        repeat(120) {
            assertNotEquals(Quotes.forDate(d, "all"), Quotes.forDate(d.plusDays(1), "all"))
            d = d.plusDays(1)
        }
    }

    @Test fun setsFilter() {
        var d = LocalDate.of(2026, 1, 1)
        repeat(100) {
            assertTrue(Quotes.forDate(d, "en").arabic.isEmpty())
            assertTrue(Quotes.forDate(d, "ar").arabic.isNotEmpty())
            assertEquals(Quotes.forDate(d, "all"), Quotes.forDate(d, "bogus"))
            d = d.plusDays(1)
        }
    }

    @Test fun indexIsEpochDayModSize() {
        val d = LocalDate.of(2026, 12, 21)
        assertEquals(Quotes.EVERYTHING[Math.floorMod(d.toEpochDay(), 91L).toInt()], Quotes.forDate(d, "all"))
        assertEquals(Quotes.EVERYTHING[Math.floorMod(LocalDate.of(1969, 12, 31).toEpochDay(), 91L).toInt()], Quotes.forDate(LocalDate.of(1969, 12, 31), "all"))
        assertEquals(Quotes.QURAN[Math.floorMod(d.toEpochDay(), 31L).toInt()], Quotes.forDate(d, "quran"))
    }

    @Test fun quranSetIsOnlyVerses() {
        assertEquals(31, Quotes.QURAN.size)
        assertEquals(91, Quotes.EVERYTHING.size)
        var d = LocalDate.of(2026, 1, 1)
        repeat(100) {
            val q = Quotes.forDate(d, "quran")
            assertTrue(q.isQuran && q.text.isEmpty() && q.arabic.isNotEmpty())
            assertTrue(Quotes.forDate(d, "ar").let { !it.isQuran && it.arabic.isNotEmpty() })
            assertTrue(!Quotes.forDate(d, "en").isQuran)
            d = d.plusDays(1)
        }
    }

    @Test fun allIncludesVersesAndVersesAreNotProverbs() {
        assertEquals(60, Quotes.ALL.size) // proverbs unchanged
        assertTrue(Quotes.EVERYTHING.any { it.isQuran })
        assertEquals(1, Quotes.QURAN.count { it.sura == 21 && it.ayah == 87 })
    }
}
