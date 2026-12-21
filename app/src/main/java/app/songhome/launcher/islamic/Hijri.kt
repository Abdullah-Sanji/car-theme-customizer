package app.songhome.launcher.islamic

import android.content.Context
import android.icu.util.IslamicCalendar
import android.icu.util.TimeZone
import android.icu.util.ULocale
import app.songhome.launcher.R
import app.songhome.launcher.util.Lang
import java.time.LocalDate
import java.time.ZoneOffset

data class HijriDate(val year: Int, val month: Int, val day: Int)

object Hijri {
    /** The month-name resources, January-style index 0 = Muharram. */
    val MONTHS = listOf(
        R.string.hijri_month_1, R.string.hijri_month_2, R.string.hijri_month_3, R.string.hijri_month_4,
        R.string.hijri_month_5, R.string.hijri_month_6, R.string.hijri_month_7, R.string.hijri_month_8,
        R.string.hijri_month_9, R.string.hijri_month_10, R.string.hijri_month_11, R.string.hijri_month_12,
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

    /** "1 Ramadan 1446 AH" / "1 رمضان 1446 هـ"; Arabic-Indic digits only when the language setting asks for them. */
    fun format(ctx: Context, h: HijriDate): String =
        Lang.digits(ctx, ctx.getString(R.string.hijri_format, h.day, ctx.getString(MONTHS[h.month - 1]), h.year))
}
