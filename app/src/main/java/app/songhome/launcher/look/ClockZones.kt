package app.songhome.launcher.look

import android.content.Context
import androidx.annotation.StringRes
import app.songhome.launcher.R
import app.songhome.launcher.util.Lang
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A city a clock card can show as its second time zone. */
data class ClockZone(@StringRes val label: Int, val id: String)

object ClockZones {
    val LIST: List<ClockZone> = listOf(
        ClockZone(R.string.zone_mecca, "Asia/Riyadh"),
        ClockZone(R.string.zone_dubai, "Asia/Dubai"),
        ClockZone(R.string.zone_cairo, "Africa/Cairo"),
        ClockZone(R.string.zone_istanbul, "Europe/Istanbul"),
        ClockZone(R.string.zone_london, "Europe/London"),
        ClockZone(R.string.zone_paris, "Europe/Paris"),
        ClockZone(R.string.zone_new_york, "America/New_York"),
        ClockZone(R.string.zone_los_angeles, "America/Los_Angeles"),
        ClockZone(R.string.zone_beijing, "Asia/Shanghai"),
        ClockZone(R.string.zone_tokyo, "Asia/Tokyo"),
    )

    fun find(id: String): ClockZone? = LIST.firstOrNull { it.id == id }

    /** "London 09:00" (or "9:00 AM"), plus " (+1 day)" / " (\u22121 day)" when its date differs from [localZone]'s. */
    fun line(ctx: Context, zone: ClockZone, nowMs: Long, is24: Boolean, localZone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(nowMs)
        val there = at.atZone(ZoneId.of(zone.id))
        val here = at.atZone(localZone)
        val loc = Lang.locale(ctx).let { if (it.language == "ar") it else Locale.US }
        val time = Lang.digits(ctx, there.format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", loc)))
        val day = there.toLocalDate().compareTo(here.toLocalDate())
        val mark = if (day > 0) " " + ctx.getString(R.string.zone_plus_day) else if (day < 0) " " + ctx.getString(R.string.zone_minus_day) else ""
        return ctx.getString(R.string.zone_line, ctx.getString(zone.label), time) + mark
    }
}
