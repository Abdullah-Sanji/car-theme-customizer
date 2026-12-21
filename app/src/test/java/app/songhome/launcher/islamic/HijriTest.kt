package app.songhome.launcher.islamic

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HijriTest {
    @Test fun firstOfRamadan1446() = assertEquals(HijriDate(1446, 9, 1), Hijri.of(LocalDate.of(2025, 3, 1)))
    @Test fun firstOfShawwal1446() = assertEquals(HijriDate(1446, 10, 1), Hijri.of(LocalDate.of(2025, 3, 30)))
    @Test fun firstOfMuharram1447() = assertEquals(HijriDate(1447, 1, 1), Hijri.of(LocalDate.of(2025, 6, 26)))
    @Test fun adjustPlusOne() = assertEquals(HijriDate(1446, 9, 2), Hijri.of(LocalDate.of(2025, 3, 1), 1))

    @Test fun adjustMinusOne() {
        val h = Hijri.of(LocalDate.of(2025, 3, 1), -1)!!
        assertEquals(8, h.month); assertEquals(1446, h.year); assertTrue(h.day in 29..30)
    }

    @Test fun adjustIsClamped() =
        assertEquals(Hijri.of(LocalDate.of(2025, 3, 1), 1), Hijri.of(LocalDate.of(2025, 3, 1), 5))

    @Test fun formatUsesEnglishMonth() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("1 Ramadan 1446 AH", Hijri.format(ctx, HijriDate(1446, 9, 1)))
        assertEquals(
            listOf("Muharram", "Safar", "Rabi' al-Awwal", "Rabi' al-Thani", "Jumada al-Ula", "Jumada al-Akhirah",
                "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qa'dah", "Dhu al-Hijjah"), Hijri.MONTHS.map { ctx.getString(it) })
    }
}
