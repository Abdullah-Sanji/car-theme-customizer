package app.songhome.launcher.islamic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class PrayerTimesTest {
    private val order = listOf(Prayer.FAJR, Prayer.SUNRISE, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

    private fun assertNear(expected: String, actualMs: Long) {
        val (h, m) = expected.split(":").map { it.toInt() }
        val a = LocalDateTime.ofEpochSecond(actualMs / 1000, 0, ZoneOffset.ofHours(3))
        val diff = Math.abs((a.hour * 60 + a.minute) - (h * 60 + m))
        assertTrue("expected $expected got ${a.hour}:${a.minute}", diff <= 2)
    }

    private fun check(date: LocalDate, vararg exp: String) {
        val t = PrayerTimes.forDate(date).times
        order.forEachIndexed { i, p -> assertNear(exp[i], t.getValue(p)) }
    }

    private fun ms(date: LocalDate, h: Int, m: Int) =
        date.atTime(h, m).toInstant(ZoneOffset.ofHours(3)).toEpochMilli()

    @Test fun march20() = check(LocalDate.of(2026, 3, 20), "05:19", "06:40", "12:44", "16:11", "18:48", "20:09")
    @Test fun june21() = check(LocalDate.of(2026, 6, 21), "03:51", "05:31", "12:38", "16:18", "19:45", "21:26")
    @Test fun september22() = check(LocalDate.of(2026, 9, 22), "05:03", "06:24", "12:29", "15:57", "18:33", "19:55")
    @Test fun december21() = check(LocalDate.of(2026, 12, 21), "06:05", "07:33", "12:34", "15:18", "17:36", "19:04")
    @Test fun january15() = check(LocalDate.of(2027, 1, 15), "06:11", "07:37", "12:46", "15:35", "17:54", "19:20")

    @Test fun allSixPresentAndAscendingEveryDayOf2026() {
        var d = LocalDate.of(2026, 1, 1)
        while (d.year == 2026) {
            val t = PrayerTimes.forDate(d).times
            assertEquals(6, t.size)
            for (i in 0 until 5) assertTrue("$d", t.getValue(order[i]) < t.getValue(order[i + 1]))
            d = d.plusDays(1)
        }
    }

    @Test fun ishaWithMwlAngleIsEarlier() {
        val t = PrayerTimes.forDate(LocalDate.of(2026, 6, 21), m = Method(18.0, 17.0, 1)).times
        assertNear("21:19", t.getValue(Prayer.ISHA))
    }

    @Test fun offsetsAreApplied() {
        val date = LocalDate.of(2026, 6, 21)
        val plain = PrayerTimes.forDate(date).times.getValue(Prayer.MAGHRIB)
        val off = PrayerTimes.forDate(date, m = Methods.JORDAN.copy(offsetsMin = mapOf(Prayer.MAGHRIB to 3)))
            .times.getValue(Prayer.MAGHRIB)
        assertEquals(3 * 60_000L, off - plain)
    }

    @Test fun nextSkipsSunrise() {
        val d = LocalDate.of(2026, 12, 21)
        assertEquals(Prayer.DHUHR, PrayerTimes.next(ms(d, 6, 30)).first)
    }

    @Test fun nextBeforeFajrIsTodaysFajr() {
        val d = LocalDate.of(2026, 12, 21)
        val (p, t) = PrayerTimes.next(ms(d, 0, 10))
        assertEquals(Prayer.FAJR, p)
        assertEquals(PrayerTimes.forDate(d).times.getValue(Prayer.FAJR), t)
    }

    @Test fun nextAfterIshaIsTomorrowsFajr() {
        val d = LocalDate.of(2026, 12, 21)
        val (p, t) = PrayerTimes.next(ms(d, 22, 0))
        assertEquals(Prayer.FAJR, p)
        assertEquals(PrayerTimes.forDate(d.plusDays(1)).times.getValue(Prayer.FAJR), t)
    }

    @Test fun nextAtExactTimeMovesOn() {
        val d = LocalDate.of(2026, 12, 21)
        val asr = PrayerTimes.forDate(d).times.getValue(Prayer.ASR)
        assertEquals(Prayer.MAGHRIB, PrayerTimes.next(asr).first)
    }

    @Test fun cityDateUsesFixedUtcPlus3() {
        val ms = java.time.Instant.parse("2026-12-20T21:30:00Z").toEpochMilli()
        assertEquals(LocalDate.of(2026, 12, 21), PrayerTimes.cityDate(ms))
    }

    @Test fun noSolutionIsAbsentNotCrash() {
        val t = PrayerTimes.forDate(LocalDate.of(2026, 6, 21), City("Far north", 70.0, 25.0, 120)).times
        assertFalse(t.containsKey(Prayer.FAJR))
        assertFalse(t.containsKey(Prayer.ISHA))
        assertTrue(t.containsKey(Prayer.DHUHR))
    }
}
