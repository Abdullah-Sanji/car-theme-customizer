package app.songhome.launcher.look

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
}
