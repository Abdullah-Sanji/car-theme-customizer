package app.songhome.launcher.layout

import kotlinx.serialization.Serializable

@Serializable
enum class CardType { CLOCK, MUSIC, SHORTCUTS, PLACES, PRAYER, WIDGET }

/**
 * `apps` holds "package/activity" strings, used by SHORTCUTS cards. The four style fields are optional and
 * left out of the file when unset: [color] a `CardColors` key ("" = default), [transparency] percent 0..90 or
 * -1 for the global value, [face] the clock face ("" = digital), [zone2] a second clock time zone id ("" = none).
 */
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
    val color: String = "",
    val transparency: Int = -1,
    val face: String = "",
    val zone2: String = "",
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
