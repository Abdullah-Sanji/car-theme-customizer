package app.songhome.launcher.ui

import android.app.Application
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class StyleTest {
    private val ctx = ApplicationProvider.getApplicationContext<Application>()

    @Before fun resetStyle() = Style.resetForTest() // no Style state left over from an earlier test

    @After fun tearDown() = TestSupport.reset()

    @Test fun defaultsAreV04Look() {
        assertEquals(Corner.MEDIUM, Style.corner)
        assertEquals(24, Style.corner.dp)
        assertFalse(Style.glow)
        assertFalse(Style.shadow)
        assertEquals(Font.DEFAULT, Style.font)
        assertEquals(TextSize.NORMAL, Style.textSize)
        assertEquals(IconSize.MEDIUM, Style.iconSize)
        assertEquals(72, Style.iconSize.dp)
        assertEquals(IconShape.ORIGINAL, Style.iconShape)
        assertTrue(Style.showLabels)
        assertEquals("", Style.iconPack)
    }

    @Test fun enumValuesMatchTheSpec() {
        assertEquals(listOf(0, 12, 24, 36), Corner.values().map { it.dp })
        assertEquals(listOf("square", "small", "medium", "large"), Corner.values().map { it.key })
        assertEquals(listOf(1.0f, 1.15f, 1.3f), TextSize.values().map { it.scale })
        assertEquals(listOf("normal", "large", "xlarge"), TextSize.values().map { it.key })
        assertEquals(listOf(56, 72, 88), IconSize.values().map { it.dp })
        assertEquals(
            listOf(null, "sans-serif-light", "sans-serif-medium", "sans-serif-condensed", "serif", "monospace"),
            Font.values().map { it.family },
        )
        assertEquals(listOf("default", "light", "medium", "condensed", "serif", "mono"), Font.values().map { it.key })
        assertEquals(listOf("original", "round", "squircle", "square"), IconShape.values().map { it.key })
    }

    @Test fun unknownKeysReadAsDefault() {
        assertEquals(Corner.MEDIUM, Corner.of("huge"))
        assertEquals(Corner.MEDIUM, Corner.of(null))
        assertEquals(Font.DEFAULT, Font.of(null))
        assertEquals(Font.DEFAULT, Font.of("comic"))
        assertEquals(TextSize.NORMAL, TextSize.of("gigantic"))
        assertEquals(IconSize.MEDIUM, IconSize.of(""))
        assertEquals(IconShape.ORIGINAL, IconShape.of("hexagon"))
        assertEquals(Corner.LARGE, Corner.of("large"))
        assertEquals(Font.MONO, Font.of("mono"))
    }

    @Test fun typefaceDefaultKeepsGiven() {
        val t = Typeface.create("sans-serif-light", Typeface.NORMAL)
        assertSame(t, Style.typeface(t))
        assertNull(Style.typeface(null))
    }

    @Test fun typefaceKeepsBold() {
        Style.font = Font.SERIF
        val out = Style.typeface(Typeface.DEFAULT_BOLD)!!
        assertEquals(Typeface.BOLD, out.style)
        assertEquals("serif", app.songhome.launcher.ui.cards.StyleCheck.family(out))
    }

    @Test fun typefaceWithoutGivenUsesFamily() {
        Style.font = Font.MONO
        assertEquals("monospace", app.songhome.launcher.ui.cards.StyleCheck.family(Style.typeface(null)))
    }

    @Test fun spScales() {
        assertEquals(ctx.sp(20f), Style.sp(ctx, 20f), 0.001f)
        Style.textSize = TextSize.XLARGE
        assertEquals(ctx.sp(26f), Style.sp(ctx, 20f), 0.01f)
    }

    @Test fun cornerPxFollowsCorner() {
        assertEquals(ctx.dp(24f), Style.cornerPx(ctx), 0.001f)
        Style.corner = Corner.SQUARE
        assertEquals(0f, Style.cornerPx(ctx), 0f)
    }

    @Test fun signatureChangesWithEachField() {
        val base = Style.signature()
        val changes: List<() -> Unit> = listOf(
            { Style.corner = Corner.LARGE }, { Style.glow = true }, { Style.shadow = true }, { Style.font = Font.SERIF },
            { Style.textSize = TextSize.LARGE }, { Style.iconSize = IconSize.LARGE }, { Style.iconShape = IconShape.ROUND },
            { Style.showLabels = false }, { Style.iconPack = "com.pack" },
        )
        val seen = HashSet<String>().apply { add(base) }
        for (c in changes) {
            Style.resetForTest()
            c()
            assertTrue("signature must differ", seen.add(Style.signature()))
        }
        Style.resetForTest()
        assertEquals(base, Style.signature())
    }
}
