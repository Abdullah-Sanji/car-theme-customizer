package app.songhome.launcher.look

import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import app.songhome.launcher.R
import app.songhome.launcher.ui.Palette

/** A card surface colour a card can be given. [value] null means "the accent colour, tinted". */
data class CardColor(val key: String, @StringRes val label: Int, val value: Int?)

object CardColors {
    val PALETTE: List<CardColor> = listOf(
        CardColor("", R.string.colour_default, 0xFF1A1F27.toInt()),
        CardColor("accent", R.string.colour_accent, null),
        CardColor("navy", R.string.colour_navy, 0xFF16233F.toInt()),
        CardColor("teal", R.string.colour_teal, 0xFF0F3B3A.toInt()),
        CardColor("green", R.string.colour_green, 0xFF183324.toInt()),
        CardColor("plum", R.string.colour_plum, 0xFF2D1F3F.toInt()),
        CardColor("wine", R.string.colour_wine, 0xFF3B1A24.toInt()),
        CardColor("brown", R.string.colour_brown, 0xFF3A2A1A.toInt()),
        CardColor("graphite", R.string.colour_graphite, 0xFF2A2D33.toInt()),
        CardColor("black", R.string.colour_black, 0xFF000000.toInt()),
    )

    /** The opaque colour for [key] (unknown keys give the default card colour). */
    fun resolve(key: String, accent: Int): Int {
        val c = PALETTE.firstOrNull { it.key == key } ?: return Palette.card
        return c.value ?: accentTint(accent)
    }

    /** The accent blended 25 % over the default card colour. */
    fun accentTint(accent: Int): Int = ColorUtils.blendARGB(Palette.card, accent, 0.25f) or (0xFF shl 24)
}
