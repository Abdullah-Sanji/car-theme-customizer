package app.songhome.launcher.layout

import kotlinx.serialization.Serializable

@Serializable
enum class CardType { CLOCK, MUSIC, SHORTCUTS, PLACES, PRAYER, WIDGET }

/** `apps` holds "package/activity" strings, used by SHORTCUTS cards. */
@Serializable
data class Card(
    val id: String,
    val type: CardType,
    val col: Int,
    val row: Int,
    val w: Int,
    val h: Int,
    val apps: List<String> = emptyList(),
    val widgetId: Int = 0,
    val provider: String = "",
    val places: List<Place> = emptyList(),
)

enum class Orientation { LANDSCAPE, PORTRAIT }

data class GridSpec(val cols: Int, val rows: Int) {
    companion object {
        val LANDSCAPE = GridSpec(8, 4)
        val PORTRAIT = GridSpec(4, 8)

        fun forOrientation(o: Orientation): GridSpec =
            if (o == Orientation.LANDSCAPE) LANDSCAPE else PORTRAIT
    }
}

@Serializable
data class HomeLayout(val cards: List<Card>, val dock: List<String>)
