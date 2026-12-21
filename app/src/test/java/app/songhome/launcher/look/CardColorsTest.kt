package app.songhome.launcher.look

import androidx.core.graphics.ColorUtils
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CardColorsTest {
    @Test fun paletteHasTenColoursInOrder() {
        val p = CardColors.PALETTE
        assertEquals(listOf("", "accent", "navy", "teal", "green", "plum", "wine", "brown", "graphite", "black"), p.map { it.key })
        assertEquals(
            listOf("Default", "Accent", "Navy", "Teal", "Green", "Plum", "Wine", "Brown", "Graphite", "Black"),
            p.map { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(it.label) },
        )
        assertEquals(0xFF1A1F27.toInt(), p[0].value)
        assertNull(p[1].value)
        assertEquals(0xFF16233F.toInt(), p[2].value)
        assertEquals(0xFF0F3B3A.toInt(), p[3].value)
        assertEquals(0xFF183324.toInt(), p[4].value)
        assertEquals(0xFF2D1F3F.toInt(), p[5].value)
        assertEquals(0xFF3B1A24.toInt(), p[6].value)
        assertEquals(0xFF3A2A1A.toInt(), p[7].value)
        assertEquals(0xFF2A2D33.toInt(), p[8].value)
        assertEquals(0xFF000000.toInt(), p[9].value)
    }

    @Test fun unknownKeyIsDefault() {
        assertEquals(Palette.card, CardColors.resolve("nonsense", 0xFF3D8BFF.toInt()))
        assertEquals(Palette.card, CardColors.resolve("", 0xFF3D8BFF.toInt()))
    }

    @Test fun accentTintBlendsQuarterOverCard() {
        val a = 0xFFFFB020.toInt()
        val t = CardColors.accentTint(a)
        assertEquals(ColorUtils.blendARGB(Palette.card, a, 0.25f), t)
        assertEquals(0xFF, t ushr 24)
        assertEquals(t, CardColors.resolve("accent", a))
    }

    @Test fun everyCardColourKeepsTextReadable() {
        for (c in CardColors.PALETTE) for (acc in Prefs.ACCENTS) {
            val bg = CardColors.resolve(c.key, acc.color)
            val p = ColorUtils.calculateContrast(Palette.textPrimary, bg)
            val s = ColorUtils.calculateContrast(Palette.textSecondary, bg)
            assertTrue("${c.key}/${acc.name} primary $p", p >= 4.5)
            assertTrue("${c.key}/${acc.name} secondary $s", s >= 3.0)
        }
    }
}
