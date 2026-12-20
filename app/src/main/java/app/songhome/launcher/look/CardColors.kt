package app.songhome.launcher.look

import androidx.core.graphics.ColorUtils
import app.songhome.launcher.ui.Palette

/** A card surface colour a card can be given. [value] null means "the accent colour, tinted". */
data class CardColor(val key: String, val label: String, val value: Int?)

object CardColors {
    val PALETTE: List<CardColor> = listOf(
        CardColor("", "Default", 0xFF1A1F27.toInt()),
        CardColor("accent", "Accent", null),
        CardColor("navy", "Navy", 0xFF16233F.toInt()),
        CardColor("teal", "Teal", 0xFF0F3B3A.toInt()),
        CardColor("green", "Green", 0xFF183324.toInt()),
        CardColor("plum", "Plum", 0xFF2D1F3F.toInt()),
        CardColor("wine", "Wine", 0xFF3B1A24.toInt()),
        CardColor("brown", "Brown", 0xFF3A2A1A.toInt()),
        CardColor("graphite", "Graphite", 0xFF2A2D33.toInt()),
        CardColor("black", "Black", 0xFF000000.toInt()),
    )

    /** The opaque colour for [key] (unknown keys give the default card colour). */
    fun resolve(key: String, accent: Int): Int {
        val c = PALETTE.firstOrNull { it.key == key } ?: return Palette.card
        return c.value ?: accentTint(accent)
    }

    /** The accent blended 25 % over the default card colour. */
    fun accentTint(accent: Int): Int = ColorUtils.blendARGB(Palette.card, accent, 0.25f) or (0xFF shl 24)
}
