package app.songhome.launcher.layout

object DefaultLayouts {
    fun forOrientation(o: Orientation): HomeLayout = when (o) {
        Orientation.LANDSCAPE -> HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 2, 2),
                Card("music", CardType.MUSIC, 2, 0, 3, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 2, 4, 1),
            ),
            dock = emptyList(),
        )
        Orientation.PORTRAIT -> HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 2, 2),
                Card("music", CardType.MUSIC, 0, 2, 4, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 4, 4, 1),
            ),
            dock = emptyList(),
        )
    }
}
