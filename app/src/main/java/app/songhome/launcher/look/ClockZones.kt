package app.songhome.launcher.look

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A city a clock card can show as its second time zone. */
data class ClockZone(val label: String, val id: String)

object ClockZones {
    val LIST: List<ClockZone> = listOf(
        ClockZone("Mecca", "Asia/Riyadh"),
        ClockZone("Dubai", "Asia/Dubai"),
        ClockZone("Cairo", "Africa/Cairo"),
        ClockZone("Istanbul", "Europe/Istanbul"),
        ClockZone("London", "Europe/London"),
        ClockZone("Paris", "Europe/Paris"),
        ClockZone("New York", "America/New_York"),
        ClockZone("Los Angeles", "America/Los_Angeles"),
        ClockZone("Beijing", "Asia/Shanghai"),
        ClockZone("Tokyo", "Asia/Tokyo"),
    )

    fun find(id: String): ClockZone? = LIST.firstOrNull { it.id == id }

    /** "London 09:00" (or "9:00 AM"), plus " (+1 day)" / " (\u22121 day)" when its date differs from [localZone]'s. */
    fun line(zone: ClockZone, nowMs: Long, is24: Boolean, localZone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(nowMs)
        val there = at.atZone(ZoneId.of(zone.id))
        val here = at.atZone(localZone)
        val time = there.format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", Locale.US))
        val day = there.toLocalDate().compareTo(here.toLocalDate())
        val mark = if (day > 0) " (+1 day)" else if (day < 0) " (\u22121 day)" else ""
        return "${zone.label} $time$mark"
    }
}
