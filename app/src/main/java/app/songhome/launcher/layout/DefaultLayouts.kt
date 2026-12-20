package app.songhome.launcher.layout

import app.songhome.launcher.apps.AppLookup

enum class LayoutPreset { CLASSIC, FRAME }

object DefaultLayouts {
    /** Bare packages = "launch that app"; any that aren't installed are silently left out. */
    val DOCK = listOf("com.google.android.apps.maps", "com.waze", "com.byd.mediacenter", "com.byd.carsettings")

    /** BYD settings packages, in priority order. */
    val BYD_SETTINGS = listOf("com.byd.carsettings", "com.byd.systemsettings")

    /** [DOCK] with the first launchable BYD settings package in place of "com.byd.carsettings"; [DOCK] if none or no lookup. */
    fun dockFor(lookup: AppLookup?): List<String> {
        if (lookup == null) return DOCK
        val found = BYD_SETTINGS.firstOrNull { pkg ->
            try { lookup.launchComponent(pkg) != null } catch (e: RuntimeException) { false }
        } ?: return DOCK
        return DOCK.map { if (it == "com.byd.carsettings") found else it }
    }

    fun forOrientation(o: Orientation, dock: List<String> = DOCK): HomeLayout = when (o) {
        Orientation.LANDSCAPE -> HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 3, 2),
                Card("music", CardType.MUSIC, 3, 0, 5, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 2, 8, 2),
            ),
            dock = dock,
        )
        Orientation.PORTRAIT -> HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 4, 2),
                Card("music", CardType.MUSIC, 0, 2, 4, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 4, 4, 4),
            ),
            dock = dock,
        )
    }

    /** A starting layout for [o]. FRAME leaves the centre open for the animated background. Card ids are fresh UUIDs. */
    fun preset(p: LayoutPreset, o: Orientation): HomeLayout {
        val base = forOrientation(o)
        val cards = when (p) {
            LayoutPreset.CLASSIC -> base.cards
            LayoutPreset.FRAME -> when (o) {
                Orientation.LANDSCAPE -> listOf(
                    Card("", CardType.CLOCK, 0, 0, 2, 2),
                    Card("", CardType.SHORTCUTS, 0, 2, 2, 2),
                    Card("", CardType.MUSIC, 6, 0, 2, 2),
                    Card("", CardType.SHORTCUTS, 6, 2, 2, 2),
                )
                Orientation.PORTRAIT -> listOf(
                    Card("", CardType.CLOCK, 0, 0, 4, 1),
                    Card("", CardType.SHORTCUTS, 0, 1, 4, 1),
                    Card("", CardType.MUSIC, 0, 6, 4, 2),
                )
            }
        }
        return HomeLayout(cards.map { it.copy(id = java.util.UUID.randomUUID().toString()) }, base.dock)
    }
}
