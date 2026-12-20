package app.songhome.launcher.ui.cards

import android.app.Application
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.look.CardColors
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class CardSurfaceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()
    private val base = Card("c", CardType.CLOCK, 0, 0, 2, 2)

    @After fun tearDown() { Palette.cardAlpha = Palette.alphaForTransparency(25); TestSupport.reset() }

    private fun fill(d: android.graphics.drawable.Drawable): GradientDrawable = when (d) {
        is GradientDrawable -> d
        is LayerDrawable -> d.getDrawable(0) as GradientDrawable
        else -> error("unexpected $d")
    }

    private fun colorOf(d: android.graphics.drawable.Drawable) = fill(d).color!!.defaultColor

    @Test fun defaultStyleSurfaceEqualsV04() {
        val d = CardSurface.build(ctx, null)
        assertTrue(d is GradientDrawable)
        assertEquals(Palette.cardColor(), colorOf(d))
        assertEquals(ctx.resources.displayMetrics.density * 24f, (d as GradientDrawable).cornerRadius, 0.001f)
        assertEquals(0f, CardSurface.elevationPx(ctx, null), 0f)
        // A card with only default fields looks the same.
        assertEquals(Palette.cardColor(), colorOf(CardSurface.build(ctx, base)))
        assertEquals(0f, CardSurface.elevationPx(ctx, base), 0f)
    }

    @Test fun cardTransparencyOverridesGlobal() {
        val c = base.copy(transparency = 60)
        assertEquals(Palette.alphaForTransparency(60), colorOf(CardSurface.build(ctx, c)) ushr 24)
        assertEquals(60, CardSurface.effectiveTransparency(c))
    }

    @Test fun minusOneUsesGlobal() {
        Palette.cardAlpha = Palette.alphaForTransparency(40)
        assertEquals(40, CardSurface.effectiveTransparency(base.copy(transparency = -1)))
        assertEquals(40, CardSurface.effectiveTransparency(null))
        assertEquals(Palette.cardAlpha, colorOf(CardSurface.build(ctx, base)) ushr 24)
    }

    @Test fun transparencyClampedTo90() {
        val c = base.copy(transparency = 150)
        assertEquals(90, CardSurface.effectiveTransparency(c))
        assertEquals(Palette.alphaForTransparency(90), colorOf(CardSurface.build(ctx, c)) ushr 24)
    }

    @Test fun accentColourUsesTint() {
        val c = base.copy(color = "accent", transparency = 0)
        assertEquals(CardColors.accentTint(Palette.accent), colorOf(CardSurface.build(ctx, c)))
        val navy = base.copy(color = "navy", transparency = 0)
        assertEquals(0xFF16233F.toInt(), colorOf(CardSurface.build(ctx, navy)))
    }

    @Test fun cornerSquareIsZero() {
        Style.corner = Corner.SQUARE
        assertEquals(0f, fill(CardSurface.build(ctx, base)).cornerRadius, 0f)
        Style.corner = Corner.LARGE
        assertEquals(ctx.resources.displayMetrics.density * 36f, fill(CardSurface.build(ctx, base)).cornerRadius, 0.001f)
    }

    @Test fun glowAddsTwoStrokeLayers() {
        Style.glow = true
        val d = CardSurface.build(ctx, base)
        assertTrue(d is LayerDrawable)
        assertEquals(3, (d as LayerDrawable).numberOfLayers)
        assertEquals(Palette.cardColor(), colorOf(d))
    }

    @Test fun shadowOnlyUpTo40Percent() {
        Style.shadow = true
        val dp8 = ctx.resources.displayMetrics.density * 8f
        assertEquals(dp8, CardSurface.elevationPx(ctx, base.copy(transparency = 40)), 0.001f)
        assertEquals(0f, CardSurface.elevationPx(ctx, base.copy(transparency = 50)), 0f)
        // Global 25 % applies to cards with no own value.
        assertEquals(dp8, CardSurface.elevationPx(ctx, base), 0.001f)
    }
}
