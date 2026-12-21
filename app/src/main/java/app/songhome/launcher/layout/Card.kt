package app.songhome.launcher.layout

import kotlinx.serialization.Serializable

@Serializable
enum class CardType { CLOCK, MUSIC, SHORTCUTS, PLACES, PRAYER, WIDGET, CONTACTS, NOTE, TIMER, PHOTOS, GREETING, QUOTE, SOURCES }

/**
 * `apps` holds "package/activity" strings, used by SHORTCUTS cards. The four style fields are optional and
 * left out of the file when unset: [color] a `CardColors` key ("" = default), [transparency] percent 0..90 or
 * -1 for the global value, [face] the clock face ("" = digital), [zone2] a second clock time zone id ("" = none).
 * v0.7: [contacts] (CONTACTS, up to [Contact.MAX]), [text] (NOTE, up to [MAX_TEXT] characters), [frame] (PHOTOS: the
 * `files/frames/<8 a-z0-9>` folder, "" = none) and [seconds] (PHOTOS: 10/30/60/300, anything else is read as 60). SOURCES reuses [apps].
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
    val contacts: List<Contact> = emptyList(),
    val text: String = "",
    val frame: String = "",
    val seconds: Int = 0,
) {
    /** The photo frame's seconds per picture: [seconds] when it is one of [FRAME_SECONDS], else 60. */
    fun frameSeconds(): Int = if (seconds in FRAME_SECONDS) seconds else 60

    companion object {
        const val MAX_TEXT = 280
        val FRAME_SECONDS = setOf(10, 30, 60, 300)
        val FRAME_NAME = Regex("^[a-z0-9]{8}$")
    }
}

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
