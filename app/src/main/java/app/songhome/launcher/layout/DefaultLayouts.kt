package app.songhome.launcher.layout

object DefaultLayouts {
    /** Bare packages = "launch that app"; any that aren't installed are silently left out. */
    val DOCK = listOf("com.google.android.apps.maps", "com.waze", "com.byd.mediacenter", "com.byd.carsettings")

    fun forOrientation(o: Orientation): HomeLayout = when (o) {
        Orientation.LANDSCAPE -> HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 3, 2),
                Card("music", CardType.MUSIC, 3, 0, 5, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 2, 8, 2),
            ),
            dock = DOCK,
        )
        Orientation.PORTRAIT -> HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 4, 2),
                Card("music", CardType.MUSIC, 0, 2, 4, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 4, 4, 4),
            ),
            dock = DOCK,
        )
    }
}
