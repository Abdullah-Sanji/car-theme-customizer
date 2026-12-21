package app.songhome.launcher.islamic

import androidx.annotation.StringRes
import app.songhome.launcher.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

data class City(val name: String, val lat: Double, val lng: Double, val utcOffsetMinutes: Int)

object Cities {
    val AMMAN = City("Amman", 31.9539, 35.9106, 180)
}

enum class Prayer(@StringRes val label: Int) {
    FAJR(R.string.prayer_fajr), SUNRISE(R.string.prayer_sunrise), DHUHR(R.string.prayer_dhuhr), ASR(R.string.prayer_asr),
    MAGHRIB(R.string.prayer_maghrib), ISHA(R.string.prayer_isha)
}

data class Method(
    val fajrAngle: Double,
    val ishaAngle: Double,
    val asrFactor: Int,
    val offsetsMin: Map<Prayer, Int> = emptyMap(),
)

object Methods {
    val JORDAN = Method(18.0, 18.0, 1)
}

/** Epoch millis, minute-rounded; a time with no solution is absent. */
data class DayTimes(val date: LocalDate, val times: Map<Prayer, Long>)

object PrayerTimes {
    private fun rad(d: Double) = Math.toRadians(d)
    private fun dsin(d: Double) = sin(rad(d))
    private fun dcos(d: Double) = cos(rad(d))
    private fun dtan(d: Double) = tan(rad(d))
    private fun dasin(x: Double) = Math.toDegrees(asin(x))
    private fun dacos(x: Double) = Math.toDegrees(acos(x))
    private fun datan(x: Double) = Math.toDegrees(atan(x))
    private fun datan2(y: Double, x: Double) = Math.toDegrees(atan2(y, x))
    private fun fix(a: Double, b: Double) = a - b * floor(a / b)

    private fun julianDay(date: LocalDate): Double {
        var y = date.year
        var mo = date.monthValue
        if (mo <= 2) { y -= 1; mo += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (mo + 1)) + date.dayOfMonth + b - 1524.5
    }

    /** Returns (declination, equation of time in hours). */
    private fun sun(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fix(357.529 + 0.98560028 * d, 360.0)
        val q = fix(280.459 + 0.98564736 * d, 360.0)
        val l = fix(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g), 360.0)
        val e = 23.439 - 0.00000036 * d
        val ra = fix(datan2(dcos(e) * dsin(l), dcos(l)) / 15, 24.0)
        var eqt = q / 15 - ra
        while (eqt > 12) eqt -= 24
        while (eqt <= -12) eqt += 24
        return dasin(dsin(e) * dsin(l)) to eqt
    }

    fun localHours(date: LocalDate, city: City = Cities.AMMAN, m: Method = Methods.JORDAN): Map<Prayer, Double> {
        val j = julianDay(date) - city.lng / (15 * 24)
        val est = mutableMapOf(
            Prayer.FAJR to 5.0, Prayer.SUNRISE to 6.0, Prayer.DHUHR to 12.0,
            Prayer.ASR to 13.0, Prayer.MAGHRIB to 18.0, Prayer.ISHA to 18.0,
        )
        var result: Map<Prayer, Double> = emptyMap()
        repeat(2) {
            val out = mutableMapOf<Prayer, Double>()
            for (p in Prayer.values()) {
                val t = est.getValue(p)
                val (decl, eqt) = sun(j + t / 24)
                val noon = 12 - eqt
                fun at(h: Double, ccw: Boolean): Double? {
                    val cosH = (dsin(h) - dsin(city.lat) * dsin(decl)) / (dcos(city.lat) * dcos(decl))
                    if (cosH > 1 || cosH < -1) return null
                    val hh = dacos(cosH) / 15
                    return if (ccw) noon - hh else noon + hh
                }
                val r: Double? = when (p) {
                    Prayer.FAJR -> at(-m.fajrAngle, true)
                    Prayer.SUNRISE -> at(-0.833, true)
                    Prayer.DHUHR -> noon
                    Prayer.ASR -> at(datan(1 / (m.asrFactor + dtan(abs(city.lat - decl)))), false)
                    Prayer.MAGHRIB -> at(-0.833, false)
                    Prayer.ISHA -> at(-m.ishaAngle, false)
                }
                if (r != null) out[p] = r
            }
            result = out
            for ((p, v) in out) est[p] = v
        }
        return result.mapValues { (p, v) ->
            v + city.utcOffsetMinutes / 60.0 - city.lng / 15 + (m.offsetsMin[p] ?: 0) / 60.0
        }
    }

    fun forDate(date: LocalDate, city: City = Cities.AMMAN, m: Method = Methods.JORDAN): DayTimes {
        val midnight = date.atStartOfDay()
            .toInstant(ZoneOffset.ofTotalSeconds(city.utcOffsetMinutes * 60)).toEpochMilli()
        val times = localHours(date, city, m).mapValues { (_, h) -> midnight + (h * 60).roundToLong() * 60_000 }
        return DayTimes(date, times)
    }

    fun cityDate(nowMs: Long, city: City = Cities.AMMAN): LocalDate =
        Instant.ofEpochMilli(nowMs).atOffset(ZoneOffset.ofTotalSeconds(city.utcOffsetMinutes * 60)).toLocalDate()

    private val NEXT = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

    fun next(nowMs: Long, city: City = Cities.AMMAN, m: Method = Methods.JORDAN): Pair<Prayer, Long> {
        val today = cityDate(nowMs, city)
        val t = forDate(today, city, m).times
        for (p in NEXT) {
            val v = t[p] ?: continue
            if (v > nowMs) return p to v
        }
        val fajr = forDate(today.plusDays(1), city, m).times.getValue(Prayer.FAJR)
        return Prayer.FAJR to fajr
    }
}
