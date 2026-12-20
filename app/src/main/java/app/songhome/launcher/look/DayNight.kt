package app.songhome.launcher.look

import app.songhome.launcher.islamic.Cities
import app.songhome.launcher.islamic.City
import app.songhome.launcher.islamic.Method
import app.songhome.launcher.islamic.Methods
import app.songhome.launcher.islamic.Prayer
import app.songhome.launcher.islamic.PrayerTimes
import java.time.LocalDate

/**
 * Day or night for the "Change look at sunset" setting: night is from sunset (Maghrib's astronomical time, with
 * no prayer offsets) to the next sunrise. Uses v0.4's [PrayerTimes] maths for Amman by default. Pure: no clock,
 * no disk.
 */
object DayNight {
    enum class Phase { DAY, NIGHT }

    private const val HOUR_MS = 3_600_000L

    private val PLAIN: Method = Methods.JORDAN.copy(offsetsMin = emptyMap())

    /** Sunrise and sunset of [date] as epoch millis; null when the sun does not rise or set that day (polar). */
    fun sun(date: LocalDate, city: City = Cities.AMMAN, method: Method = PLAIN): Pair<Long, Long>? {
        val t = PrayerTimes.forDate(date, city, method.copy(offsetsMin = emptyMap())).times
        val rise = t[Prayer.SUNRISE] ?: return null
        val set = t[Prayer.MAGHRIB] ?: return null
        return rise to set
    }

    fun phase(nowMs: Long, city: City = Cities.AMMAN): Phase {
        val (rise, set) = sun(PrayerTimes.cityDate(nowMs, city), city) ?: return Phase.DAY
        return if (nowMs < rise || nowMs >= set) Phase.NIGHT else Phase.DAY
    }

    /** The next moment (after [nowMs]) the phase changes; an hour on when there is no sun time to go by. */
    fun nextChange(nowMs: Long, city: City = Cities.AMMAN): Long {
        val date = PrayerTimes.cityDate(nowMs, city)
        val (rise, set) = sun(date, city) ?: return nowMs + HOUR_MS
        if (nowMs < rise) return rise
        if (nowMs < set) return set
        return sun(date.plusDays(1), city)?.first ?: (nowMs + HOUR_MS)
    }
}
