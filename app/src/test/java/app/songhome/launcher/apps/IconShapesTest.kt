package app.songhome.launcher.apps

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import app.songhome.launcher.ui.IconShape
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29])
class IconShapesTest {
    private val red = ColorDrawable(Color.RED)

    @Test fun originalHasNoPath() {
        assertNull(IconShapes.path(IconShape.ORIGINAL, 96))
        assertNotNull(IconShapes.path(IconShape.ROUND, 96))
    }

    @Test fun roundPathCornersTransparent() {
        val b = IconShapes.render(red, IconShape.ROUND, 96)
        assertEquals(0, Color.alpha(b.getPixel(2, 2)))
        assertEquals(Color.RED, b.getPixel(48, 48))
    }

    @Test fun squareKeepsMostCorners() {
        val b = IconShapes.render(red, IconShape.SQUARE, 96)
        assertEquals(Color.RED, b.getPixel(10, 10))
        assertEquals(0, Color.alpha(b.getPixel(0, 0)))
    }

    @Test fun squircleBetweenRoundAndSquare() {
        val sq = IconShapes.render(red, IconShape.SQUIRCLE, 96)
        val round = IconShapes.render(red, IconShape.ROUND, 96)
        assertEquals(Color.RED, sq.getPixel(12, 12))
        assertEquals(0, Color.alpha(round.getPixel(12, 12)))
        assertEquals(0, Color.alpha(sq.getPixel(1, 1)))
    }

    @Test fun adaptiveIconLayersFillTheShape() {
        val d = AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.TRANSPARENT))
        val b = IconShapes.render(d, IconShape.SQUIRCLE, 96)
        assertEquals(Color.RED, b.getPixel(48, 48))
        assertEquals(0, Color.alpha(b.getPixel(1, 1)))
    }

    @Test fun restoresBounds() {
        red.bounds = Rect(3, 4, 5, 6)
        IconShapes.render(red, IconShape.ROUND, 96)
        assertEquals(Rect(3, 4, 5, 6), red.bounds)
        val d = AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.BLUE))
        d.bounds = Rect(1, 2, 3, 4)
        IconShapes.render(d, IconShape.SQUARE, 96)
        assertEquals(Rect(1, 2, 3, 4), d.bounds)
    }
}
