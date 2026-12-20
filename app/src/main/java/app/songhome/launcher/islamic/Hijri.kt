package app.songhome.launcher.islamic

import android.icu.util.IslamicCalendar
import android.icu.util.TimeZone
import android.icu.util.ULocale
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

data class HijriDate(val year: Int, val month: Int, val day: Int)

object Hijri {
    val MONTHS = listOf(
        "Muharram", "Safar", "Rabi' al-Awwal", "Rabi' al-Thani", "Jumada al-Ula", "Jumada al-Akhirah",
        "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qa'dah", "Dhu al-Hijjah",
    )

    fun of(date: LocalDate, adjustDays: Int = 0): HijriDate? = try {
        val d = date.plusDays(adjustDays.coerceIn(-1, 1).toLong())
        val cal = IslamicCalendar(TimeZone.GMT_ZONE, ULocale.ROOT)
        cal.calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        cal.timeInMillis = d.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        HijriDate(cal.get(IslamicCalendar.YEAR), cal.get(IslamicCalendar.MONTH) + 1, cal.get(IslamicCalendar.DAY_OF_MONTH))
    } catch (t: Throwable) {
        null
    }

    fun format(h: HijriDate): String = "%d %s %d AH".format(Locale.US, h.day, MONTHS[h.month - 1], h.year)
}
