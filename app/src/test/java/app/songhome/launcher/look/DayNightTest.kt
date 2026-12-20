package app.songhome.launcher.look

import app.songhome.launcher.islamic.City
import app.songhome.launcher.islamic.Cities
import app.songhome.launcher.islamic.Method
import app.songhome.launcher.islamic.Methods
import app.songhome.launcher.islamic.Prayer
import app.songhome.launcher.islamic.PrayerTimes
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class DayNightTest {
    private val dec21 = LocalDate.of(2026, 12, 21)

    private fun ms(date: LocalDate, h: Int, m: Int) = date.atTime(h, m).toInstant(ZoneOffset.ofHours(3)).toEpochMilli()

    private fun assertNear(expected: String, actualMs: Long) {
        val a = LocalDateTime.ofEpochSecond(actualMs / 1000, 0, ZoneOffset.ofHours(3))
        val (h, m) = expected.split(":").map { it.toInt() }
        val diff = Math.abs((a.hour * 60 + a.minute) - (h * 60 + m))
        assertTrue("expected ~$expected, was ${a.toLocalTime()}", diff <= 2)
    }

    @Test fun sunTimesDecember21() {
        val (rise, set) = DayNight.sun(dec21)!!
        assertNear("07:33", rise)
        assertNear("17:36", set)
    }

    @Test fun sunTimesJune21() {
        val (rise, set) = DayNight.sun(LocalDate.of(2026, 6, 21))!!
        assertNear("05:31", rise)
        assertNear("19:45", set)
    }

    @Test fun phaseNoonIsDay() = assertEquals(DayNight.Phase.DAY, DayNight.phase(ms(dec21, 12, 0)))

    @Test fun phaseBeforeSunriseIsNight() = assertEquals(DayNight.Phase.NIGHT, DayNight.phase(ms(dec21, 6, 0)))

    @Test fun phaseAtSunsetIsNight() {
        val set = DayNight.sun(dec21)!!.second
        assertEquals(DayNight.Phase.DAY, DayNight.phase(set - 1))
        assertEquals(DayNight.Phase.NIGHT, DayNight.phase(set))
    }

    @Test fun nextChangeAtNoonIsSunset() {
        val set = DayNight.sun(dec21)!!.second
        assertEquals(set, DayNight.nextChange(ms(dec21, 12, 0)))
    }

    @Test fun nextChangeAfterSunsetIsTomorrowsSunrise() {
        val tomorrow = DayNight.sun(LocalDate.of(2026, 12, 22))!!.first
        assertEquals(tomorrow, DayNight.nextChange(ms(dec21, 20, 0)))
    }

    @Test fun nextChangeBeforeSunriseIsTodaysSunrise() {
        val rise = DayNight.sun(dec21)!!.first
        assertEquals(rise, DayNight.nextChange(ms(dec21, 3, 0)))
    }

    @Test fun ignoresPrayerOffsets() {
        val offset = Methods.JORDAN.copy(offsetsMin = mapOf(Prayer.MAGHRIB to 30, Prayer.SUNRISE to -20))
        val plain = PrayerTimes.forDate(dec21, Cities.AMMAN, Methods.JORDAN).times
        val (rise, set) = DayNight.sun(dec21, Cities.AMMAN, offset)!!
        assertEquals(plain.getValue(Prayer.SUNRISE), rise)
        assertEquals(plain.getValue(Prayer.MAGHRIB), set)
    }

    @Test fun farNorthNoSunIsDayAndHourly() {
        val city = City("Far north", 78.0, 15.0, 120)
        val date = LocalDate.of(2026, 6, 21)
        val now = date.atTime(12, 0).toInstant(ZoneOffset.ofHours(2)).toEpochMilli()
        assertNull(DayNight.sun(date, city))
        assertEquals(DayNight.Phase.DAY, DayNight.phase(now, city))
        assertEquals(now + 3_600_000L, DayNight.nextChange(now, city))
    }
}
