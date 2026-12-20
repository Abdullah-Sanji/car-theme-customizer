package app.songhome.launcher.ui.cards

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import app.songhome.launcher.layout.Card
import app.songhome.launcher.look.CardColors
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi

/** Builds the background and elevation of a card from its own fields and the global [Style]. */
object CardSurface {
    /** The card's own see-through percent (clamped to 90) or, when unset (-1) or [card] is null, the global one. */
    fun effectiveTransparency(card: Card?): Int =
        if (card != null && card.transparency >= 0) card.transparency.coerceAtMost(Prefs.MAX_TRANSPARENCY) else globalTransparency()

    // Palette keeps only the alpha; this inverts Palette.alphaForTransparency.
    private fun globalTransparency(): Int =
        Math.round(100f - Palette.cardAlpha * 100f / 255f).coerceIn(0, Prefs.MAX_TRANSPARENCY)

    private fun alphaOf(card: Card?): Int =
        if (card != null && card.transparency >= 0) Palette.alphaForTransparency(effectiveTransparency(card)) else Palette.cardAlpha

    fun build(ctx: Context, card: Card?): Drawable {
        val radius = Style.cornerPx(ctx)
        val rgb = CardColors.resolve(card?.color ?: "", Palette.accent)
        val fill = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor((rgb and 0x00FFFFFF) or (alphaOf(card).coerceIn(0, 255) shl 24))
        }
        if (!Style.glow) return fill
        val accent = Palette.accent and 0x00FFFFFF
        val outer = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(ctx.dpi(2), accent or (0xCC shl 24))
        }
        val inner = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = maxOf(0f, radius - ctx.dp(2f))
            setColor(Color.TRANSPARENT)
            setStroke(ctx.dpi(4), accent or (0x33 shl 24))
        }
        return LayerDrawable(arrayOf(fill, outer, inner)).apply {
            setLayerInset(2, ctx.dpi(2), ctx.dpi(2), ctx.dpi(2), ctx.dpi(2))
        }
    }

    /** 8 dp when the shadow is on and the card is at most 40 % see-through, else 0. */
    fun elevationPx(ctx: Context, card: Card?): Float =
        if (Style.shadow && effectiveTransparency(card) <= SHADOW_MAX_TRANSPARENCY) ctx.dp(8f) else 0f

    private const val SHADOW_MAX_TRANSPARENCY = 40
}
